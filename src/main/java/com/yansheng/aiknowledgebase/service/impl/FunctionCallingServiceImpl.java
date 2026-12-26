package com.yansheng.aiknowledgebase.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.common.chat.ChatRun;
import com.yansheng.aiknowledgebase.common.tool.Tool;
import com.yansheng.aiknowledgebase.common.tool.ToolCallbackAdapter;
import com.yansheng.aiknowledgebase.common.tool.ToolRegistry;
import com.yansheng.aiknowledgebase.common.tool.ToolTraceSummarizer;
import com.yansheng.aiknowledgebase.entity.ToolTraceEvent;
import com.yansheng.aiknowledgebase.service.FunctionCallingService;
import com.yansheng.aiknowledgebase.service.TokenUsageService;
import lombok.extern.slf4j.Slf4j;
import org.reactivestreams.Subscription;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import reactor.core.publisher.BaseSubscriber;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

@Slf4j
@Service
public class FunctionCallingServiceImpl implements FunctionCallingService {

    /** 轨迹里参数/结果的展示截断:时间线只要"发生了什么",不要全文 */
    private static final int TRACE_MAX_LEN = 120;

    private final OpenAiChatModel openAiChatModel;
    private final TokenUsageService tokenUsageService;

    /**
     * Agent Loop 死循环防护:工具调用最多执行 maxSteps 轮,超限强制终止
     * (面试:死循环怎么掐 = 最大步数 + 进展校验 + 人工介入,这里是第一重)
     */
    private final int maxSteps;

    /**
     * 工具回调集合:工具在注册中心构造期已固定,这里构造时构建一次缓存,
     * 避免每次 execute() 重复适配(原先每次调用都重建)。
     */
    private final List<ToolCallback> toolCallbacks;

    public FunctionCallingServiceImpl(
            OpenAiChatModel openAiChatModel,
            ToolRegistry toolRegistry,
            ObjectMapper objectMapper,
            TokenUsageService tokenUsageService,
            @Value("${agent.max-steps:5}") int maxSteps) {

        this.openAiChatModel = openAiChatModel;
        this.tokenUsageService = tokenUsageService;
        this.maxSteps = maxSteps;

        List<ToolCallback> callbacks = new ArrayList<>();
        for (Tool tool : toolRegistry.getAllTools()) {
            // Schema 由每个工具自带(开闭原则:新增工具不改编排层)
            callbacks.add(new ToolCallbackAdapter(
                    tool,
                    objectMapper,
                    tool.getInputSchema()
            ));
        }
        this.toolCallbacks = List.copyOf(callbacks);
    }

    @Override
    public String execute(String prompt) {
        return execute(null, prompt, event -> { });
    }

    @Override
    public String execute(Long userId, String prompt, Consumer<ToolTraceEvent> onTool) {
        return execute(userId, prompt, onTool, new ChatRun());
    }

    @Override
    public String execute(Long userId, String prompt, Consumer<ToolTraceEvent> onTool, ChatRun run) {
        run.checkActive();

        if (!StringUtils.hasText(prompt)) {
            throw new IllegalArgumentException("Prompt不能为空");
        }

        /*
         * 1. 工具回调已构造期缓存(工具集合运行期不变)
         * 2. 把 ToolCallback 配置到本次模型请求
         *    关闭框架的"自动工具执行",改为手动控制循环 —— 这样才能加 max_steps 死循环防护
         */
        ToolCallingChatOptions options =
                ToolCallingChatOptions.builder()
                        .toolCallbacks(toolCallbacks)
                        .internalToolExecutionEnabled(false)
                        .build();

        /*
         * 3. Agent Loop:模型 → 工具 → 观察 → 再决策
         *    (面试:这就是"循环工程"——自动化+工具+验证,外加 max_steps 死循环防护)
         */
        List<Message> messages = new ArrayList<>();
        messages.add(new UserMessage(prompt));

        int step = 0;
        String finalAnswer = null;
        boolean emptyResponse = false;
        while (step < maxSteps) {
            run.checkActive();
            ChatResponse response = openAiChatModel.call(new Prompt(messages, options));
            recordUsage(userId, response);
            run.checkActive();
            if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
                log.warn("Agent Loop 第 {} 轮模型返回空响应", step + 1);
                emptyResponse = true;
                break;
            }
            AssistantMessage assistantMsg = response.getResult().getOutput();
            messages.add(assistantMsg);

            // 模型要调工具 → 逐个执行,结果回填对话,进入下一轮
            if (assistantMsg.hasToolCalls()) {
                log.info("Agent Loop 第 {} 轮:模型调用 {} 个工具", step + 1, assistantMsg.getToolCalls().size());
                int traceStep = step + 1;
                for (AssistantMessage.ToolCall toolCall : assistantMsg.getToolCalls()) {
                    run.checkActive();
                    String result = executeTool(toolCall, toolCallbacks);
                    run.checkActive();
                    messages.add(ToolResponseMessage.builder()
                            .responses(List.of(new ToolResponseMessage.ToolResponse(toolCall.id(), toolCall.name(), result)))
                            .build());
                    // 工具轨迹回调:执行完再推,事件里带结果摘要(失败也有摘要,前端时间线如实展示)
                    // summary 由 ToolTraceSummarizer 按 toolName 翻译成人话,解析失败降级截断原文;
                    // 回传给模型的 ToolResponse 仍是原始 result,摘要只影响前端展示
                    run.commit(() -> onTool.accept(new ToolTraceEvent(
                            traceStep,
                            toolCall.name(),
                            truncate(toolCall.arguments()),
                            ToolTraceSummarizer.summarize(toolCall.name(), result))));
                }
                step++;
                continue;
            }

            // 模型不再调工具 = 最终答案
            String text = assistantMsg.getText();
            finalAnswer = text == null ? "" : text;
            break;
        }

        if (emptyResponse) {
            return "模型未返回有效回答，请稍后重试。";
        }

        /*
         * 4. 死循环防护:超限强制终止(不返回空,给用户明确提示)
         */
        if (finalAnswer == null) {
            finalAnswer = "任务已达到最大执行步数(" + maxSteps + "),已强制终止。建议拆分为更小的子问题重试。";
        }

        return finalAnswer;
    }

    @Override
    public String execute(Long userId, String prompt,
                          Consumer<String> onToken,
                          Consumer<ToolTraceEvent> onTool,
                          ChatRun run) {
        ChatRun activeRun = run != null ? run : new ChatRun();
        Consumer<String> tokenConsumer = onToken != null ? onToken : t -> { };
        Consumer<ToolTraceEvent> toolConsumer = onTool != null ? onTool : e -> { };

        activeRun.checkActive();

        if (!StringUtils.hasText(prompt)) {
            throw new IllegalArgumentException("Prompt不能为空");
        }

        ToolCallingChatOptions options = ToolCallingChatOptions.builder()
                .toolCallbacks(toolCallbacks)
                .internalToolExecutionEnabled(false)
                .build();

        List<Message> messages = new ArrayList<>();
        messages.add(new UserMessage(prompt));

        int step = 0;
        StringBuilder accumulatedAnswer = new StringBuilder();
        boolean hasFinalAnswer = false;
        boolean emptyResponse = false;

        while (step < maxSteps) {
            activeRun.checkActive();
            StreamTurnResult turn = executeStreamTurn(
                    userId, new Prompt(messages, options), tokenConsumer, activeRun, accumulatedAnswer);
            activeRun.checkActive();

            if (!turn.sawOutput()) {
                log.warn("Agent Loop(流式) 第 {} 轮模型返回空响应", step + 1);
                emptyResponse = true;
                break;
            }

            AssistantMessage assistantMsg = AssistantMessage.builder()
                    .content(turn.text())
                    .toolCalls(turn.toolCalls())
                    .build();
            messages.add(assistantMsg);

            if (assistantMsg.hasToolCalls()) {
                log.info("Agent Loop(流式) 第 {} 轮:模型调用 {} 个工具", step + 1, assistantMsg.getToolCalls().size());
                int traceStep = step + 1;
                for (AssistantMessage.ToolCall toolCall : assistantMsg.getToolCalls()) {
                    activeRun.checkActive();
                    String result = executeTool(toolCall, toolCallbacks);
                    activeRun.checkActive();
                    messages.add(ToolResponseMessage.builder()
                            .responses(List.of(new ToolResponseMessage.ToolResponse(toolCall.id(), toolCall.name(), result)))
                            .build());
                    activeRun.commit(() -> toolConsumer.accept(new ToolTraceEvent(
                            traceStep,
                            toolCall.name(),
                            truncate(toolCall.arguments()),
                            ToolTraceSummarizer.summarize(toolCall.name(), result))));
                }
                step++;
                continue;
            }

            hasFinalAnswer = true;
            break;
        }

        if (emptyResponse) {
            return "模型未返回有效回答，请稍后重试。";
        }
        if (!hasFinalAnswer) {
            return "任务已达到最大执行步数(" + maxSteps + "),已强制终止。建议拆分为更小的子问题重试。";
        }
        if (accumulatedAnswer.isEmpty()) {
            return "模型未返回有效回答，请稍后重试。";
        }
        return accumulatedAnswer.toString();
    }

    private StreamTurnResult executeStreamTurn(Long userId, Prompt prompt,
                                               Consumer<String> onToken,
                                               ChatRun run,
                                               StringBuilder accumulatedAnswer) {
        Flux<ChatResponse> stream = openAiChatModel.stream(prompt);
        if (stream == null) {
            return new StreamTurnResult(false, "", List.of());
        }

        StringBuilder turnText = new StringBuilder();
        Map<String, AssistantMessage.ToolCall> toolCallsById = new LinkedHashMap<>();
        List<AssistantMessage.ToolCall> anonymousToolCalls = new ArrayList<>();
        AtomicBoolean sawOutput = new AtomicBoolean(false);
        AtomicReference<Usage> lastUsage = new AtomicReference<>();
        AtomicReference<Throwable> streamError = new AtomicReference<>();
        AtomicBoolean turnFinished = new AtomicBoolean(false);
        CountDownLatch settled = new CountDownLatch(1);

        BaseSubscriber<ChatResponse> subscriber = new BaseSubscriber<>() {
            @Override
            protected void hookOnSubscribe(Subscription subscription) {
                requestUnbounded();
            }

            @Override
            protected void hookOnNext(ChatResponse response) {
                if (response == null) {
                    return;
                }
                Usage usage = response.getMetadata() != null ? response.getMetadata().getUsage() : null;
                if (hasUsageData(usage)) {
                    lastUsage.set(usage);
                }
                var result = response.getResult();
                if (result == null || result.getOutput() == null) {
                    return;
                }
                sawOutput.set(true);
                AssistantMessage output = result.getOutput();
                String text = output.getText();
                if (text != null && !text.isEmpty()) {
                    run.commit(() -> {
                        turnText.append(text);
                        accumulatedAnswer.append(text);
                        onToken.accept(text);
                    });
                }
                if (output.hasToolCalls() && output.getToolCalls() != null) {
                    for (AssistantMessage.ToolCall tc : output.getToolCalls()) {
                        if (tc == null) {
                            continue;
                        }
                        if (StringUtils.hasText(tc.id())) {
                            toolCallsById.put(tc.id(), tc);
                        } else {
                            anonymousToolCalls.add(tc);
                        }
                    }
                }
            }

            @Override
            protected void hookOnError(Throwable error) {
                turnFinished.set(true);
                if (error instanceof CancellationException
                        || Thread.currentThread().isInterrupted()
                        || "stopped".equals(run.status())) {
                    run.cancel();
                    streamError.set(new CancellationException("Chat run stopped"));
                } else {
                    streamError.set(error);
                }
                settled.countDown();
            }

            @Override
            protected void hookOnComplete() {
                turnFinished.set(true);
                settled.countDown();
            }
        };

        run.onCancel(() -> {
            if (turnFinished.compareAndSet(false, true)) {
                subscriber.dispose();
                settled.countDown();
            }
        });
        run.checkActive();
        stream.subscribe(subscriber);

        try {
            settled.await();
        } catch (InterruptedException interrupted) {
            run.cancel();
            Thread.currentThread().interrupt();
            throw new CancellationException("Chat run stopped");
        } finally {
            turnFinished.set(true);
        }

        run.checkActive();
        Throwable err = streamError.get();
        if (err != null) {
            if (err instanceof CancellationException ce) {
                throw ce;
            }
            if (err instanceof RuntimeException re) {
                throw re;
            }
            throw new RuntimeException("Agent 流式调用失败", err);
        }

        recordUsage(userId, lastUsage.get());

        List<AssistantMessage.ToolCall> collectedTools = new ArrayList<>(toolCallsById.values());
        collectedTools.addAll(anonymousToolCalls);
        return new StreamTurnResult(sawOutput.get(), turnText.toString(), collectedTools);
    }

    private boolean hasUsageData(Usage usage) {
        if (usage == null) {
            return false;
        }
        Integer p = usage.getPromptTokens();
        Integer c = usage.getCompletionTokens();
        Integer t = usage.getTotalTokens();
        return (t != null && t > 0) || (p != null && p > 0) || (c != null && c > 0);
    }

    private record StreamTurnResult(boolean sawOutput, String text, List<AssistantMessage.ToolCall> toolCalls) {
    }

    /** Agent 模式的模型调用也记账:否则每次对话被拆成多轮 LLM 调用反而绕过了成本治理 */
    private void recordUsage(Long userId, ChatResponse response) {
        if (userId == null || response == null || response.getMetadata() == null) {
            return;
        }
        recordUsage(userId, response.getMetadata().getUsage());
    }

    private void recordUsage(Long userId, Usage usage) {
        if (userId == null || usage == null) {
            return;
        }
        try {
            tokenUsageService.recordChat(userId,
                    usage.getPromptTokens() == null ? 0 : usage.getPromptTokens(),
                    usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens());
        } catch (Exception e) {
            log.warn("Agent 模式 token 记账失败: {}", e.getMessage());
        }
    }

    private String truncate(String s) {
        if (s == null) {
            return "";
        }
        String flat = s.replaceAll("\\s+", " ").trim();
        return flat.length() <= TRACE_MAX_LEN ? flat : flat.substring(0, TRACE_MAX_LEN) + "…";
    }

    /**
     * 执行单个工具调用(按名字匹配回调)。
     * 失败时把错误信息回传模型 —— 让模型"自愈"(换个参数或换工具),这是 loop 的容错。
     */
    private String executeTool(AssistantMessage.ToolCall toolCall, List<ToolCallback> callbacks) {
        String name = toolCall.name();
        for (ToolCallback cb : callbacks) {
            if (cb.getToolDefinition().name().equals(name)) {
                try {
                    return cb.call(toolCall.arguments());
                } catch (Exception e) {
                    log.warn("工具执行失败: {}, 错误: {}", name, e.getMessage());
                    // ToolCallbackAdapter 已包一层"工具执行失败: <工具名>"前缀,这里去重防文案叠罗汉
                    String msg = e.getMessage() == null ? name : e.getMessage();
                    String prefix = "工具执行失败: ";
                    String body = msg.startsWith(prefix) ? msg.substring(prefix.length()) : msg;
                    return prefix + body + "(请换一种方式处理或如实告知用户)";
                }
            }
        }
        return "工具不存在: " + name;
    }
}
