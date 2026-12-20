package com.yansheng.aiknowledgebase.service.impl;

import com.yansheng.aiknowledgebase.entity.ChatResponse;
import com.yansheng.aiknowledgebase.common.chat.ChatRun;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import org.reactivestreams.Subscription;
import reactor.core.publisher.BaseSubscriber;
import com.yansheng.aiknowledgebase.entity.SearchResult;
import com.yansheng.aiknowledgebase.service.ChatService;
import com.yansheng.aiknowledgebase.service.ConversationHistoryService;
import com.yansheng.aiknowledgebase.service.FunctionCallingService;
import com.yansheng.aiknowledgebase.service.LongTermMemoryService;
import com.yansheng.aiknowledgebase.service.GenerationService;
import com.yansheng.aiknowledgebase.service.PromptService;
import com.yansheng.aiknowledgebase.service.RetrievalService;
import com.yansheng.aiknowledgebase.service.TokenUsageService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
@Slf4j
public class ChatServiceImpl implements ChatService {

    private final RetrievalService retrievalService;
    private final PromptService promptService;
    private final GenerationService generationService;
    private final ConversationHistoryService historyService;
    private final WebSearchTool webSearchTool;
    private final LongTermMemoryService longTermMemoryService;
    private final TokenUsageService tokenUsageService;
    private final FunctionCallingService functionCallingService;
    private com.yansheng.aiknowledgebase.mapper.KnowledgeMapper knowledgeMapper;

    public ChatServiceImpl(RetrievalService retrievalService,
                           PromptService promptService,
                           GenerationService generationService,
                           ConversationHistoryService historyService,
                           WebSearchTool webSearchTool,
                           LongTermMemoryService longTermMemoryService,
                           TokenUsageService tokenUsageService,
                           FunctionCallingService functionCallingService) {
        this.retrievalService = retrievalService;
        this.promptService = promptService;
        this.generationService = generationService;
        this.historyService = historyService;
        this.webSearchTool = webSearchTool;
        this.longTermMemoryService = longTermMemoryService;
        this.tokenUsageService = tokenUsageService;
        this.functionCallingService = functionCallingService;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setKnowledgeMapper(com.yansheng.aiknowledgebase.mapper.KnowledgeMapper knowledgeMapper) {
        this.knowledgeMapper = knowledgeMapper;
    }

    @Override
    public ChatResponse ask(Long userId, String question) {
        return ask(userId, question, false);
    }

    @Override
    public ChatResponse ask(Long userId, String question, boolean enableWebSearch) {
        // 1. 知识库检索(当前问题)
        List<SearchResult> searchResults = retrievalService.retrieveTopK(question);

        // 2. 读取会话历史(动态上下文)
        List<Map<String, String>> history = historyService.getHistory(userId);

        // 3. 拼接带历史的 Prompt(可选:附加联网搜索结果,用户显式授权)
        String prompt = prependKnowledgeCatalog(userId, promptService.buildChatPrompt(question, searchResults, history));
        if (enableWebSearch) {
            prompt = appendWebSearchContext(prompt, question);
        }

        // 4. 生成回答(回调记录 token 用量)
        String answer = generationService.generate(prompt,
                (p, c) -> tokenUsageService.recordChat(userId, p, c));
        String safeAnswer = answer == null ? "" : answer;

        // 5. 保存本轮对话到历史 + 写入长期记忆(问题+回答摘要,供跨会话召回)
        historyService.append(userId, "user", question);
        historyService.append(userId, "assistant", safeAnswer);
        String memoryContent = "用户问过：" + question + "\n回答要点：" +
                (safeAnswer.length() > 100 ? safeAnswer.substring(0, 100) : safeAnswer);
        longTermMemoryService.remember(userId, memoryContent);

        // 6. 返回回答 + 引用来源(供前端展示"回答出自哪些资料")
        return new ChatResponse(safeAnswer, searchResults);
    }

    /**
     * 联网搜索并附加到 Prompt(用户显式开启"🌐联网"开关才调用)。
     * 容错:搜索失败不阻塞主流程,降级为纯知识库回答。
     */
    private String appendWebSearchContext(String prompt, String question) {
        try {
            String webContext = webSearchTool.execute(java.util.Map.of("query", question));
            log.info("联网搜索完成,注入上下文,question={}", question);
            return prompt + "\n\n【联网搜索结果】\n" + webContext
                    + "\n请结合以上最新联网信息回答;若与知识库内容冲突,以联网搜索结果为准。"
                    + "\n不要在回答中生成[来源:xxx]之类的引用标记,直接给出内容即可。";
        } catch (Exception e) {
            // 搜索失败降级:纯知识库回答,不中断对话
            log.warn("联网搜索失败,降级为纯知识库回答: {}", e.getMessage());
            return prompt;
        }
    }

    @Override
    public void streamAsk(Long userId, String question,
                          java.util.function.Consumer<String> onToken,
                          java.util.function.Consumer<java.util.List<com.yansheng.aiknowledgebase.entity.SearchResult>> onDone) {
        streamAsk(userId, question, onToken, onDone, false);
    }

    @Override
    public void streamAsk(Long userId, String question,
                          java.util.function.Consumer<String> onToken,
                          java.util.function.Consumer<java.util.List<com.yansheng.aiknowledgebase.entity.SearchResult>> onDone,
                          boolean enableWebSearch) {
        streamAsk(userId, question, onToken, onDone, enableWebSearch, new ChatRun());
    }

    @Override
    public void streamAsk(Long userId, String question, java.util.function.Consumer<String> onToken,
                          java.util.function.Consumer<List<SearchResult>> onDone,
                          boolean enableWebSearch, ChatRun run) {
        run.checkActive();
        ChatContext ctx = buildChatContext(userId, question, run);
        String prompt = ctx.prompt();
        if (enableWebSearch) prompt = appendWebSearchContext(prompt, question);
        run.checkActive();
        StringBuilder fullAnswer = new StringBuilder();
        beginTurn(userId, question, fullAnswer, run);
        CountDownLatch settled = new CountDownLatch(1);
        BaseSubscriber<String> subscriber = new BaseSubscriber<>() {
            @Override protected void hookOnSubscribe(Subscription subscription) { requestUnbounded(); }
            @Override protected void hookOnNext(String token) {
                run.commit(() -> { fullAnswer.append(token); onToken.accept(token); });
            }
            @Override protected void hookOnError(Throwable error) {
                try {
                    if (error instanceof CancellationException || Thread.currentThread().isInterrupted()) {
                        run.cancel();
                    } else {
                        log.error("流式生成失败,userId={}", userId, error);
                        run.finish(() -> {
                            if (!fullAnswer.isEmpty()) historyService.append(userId, "assistant", fullAnswer.toString());
                            onDone.accept(ctx.searchResults());
                        });
                    }
                } catch (CancellationException ignored) { run.cancel(); }
                finally { settled.countDown(); }
            }
            @Override protected void hookOnComplete() {
                try { finishTurn(userId, question, fullAnswer.toString(), ctx.searchResults(), onDone, run); }
                catch (CancellationException ignored) { run.cancel(); }
                finally { settled.countDown(); }
            }
        };
        // Register before subscribe: cancellation while the upstream connection opens is not lost.
        run.onCancel(() -> { subscriber.dispose(); settled.countDown(); });
        run.checkActive();
        generationService.generateStream(prompt, (p, c) -> tokenUsageService.recordChat(userId, p, c)).subscribe(subscriber);
        try { settled.await(); }
        catch (InterruptedException interrupted) { run.cancel(); Thread.currentThread().interrupt(); }
    }

    private void beginTurn(Long userId, String question, StringBuilder partial, ChatRun run) {
        run.commit(() -> {
            historyService.append(userId, "user", question);
            run.onCancel(() -> historyService.append(userId, "assistant", partial + "\n\n[用户已停止生成]"));
        });
    }

    private void finishTurn(Long userId, String question, String answer, List<SearchResult> refs,
                            java.util.function.Consumer<List<SearchResult>> onDone, ChatRun run) {
        run.checkActive();
        // A memory write already in progress cannot be undone; cancelled generation never starts one.
        String memory = "用户问过：" + question + "\n回答要点：" + answer.substring(0, Math.min(100, answer.length()));
        longTermMemoryService.remember(userId, memory);
        run.finish(() -> {
            historyService.append(userId, "assistant", answer);
            onDone.accept(refs);
        });
    }
    @Override
    public void streamAskWithAgent(Long userId, String question,
                                   java.util.function.Consumer<String> onToken,
                                   java.util.function.Consumer<com.yansheng.aiknowledgebase.entity.ToolTraceEvent> onTool,
                                   java.util.function.Consumer<java.util.List<com.yansheng.aiknowledgebase.entity.SearchResult>> onDone) {
        streamAskWithAgent(userId, question, onToken, onTool, onDone, new ChatRun());
    }

    @Override
    public void streamAskWithAgent(Long userId, String question, java.util.function.Consumer<String> onToken,
                                   java.util.function.Consumer<com.yansheng.aiknowledgebase.entity.ToolTraceEvent> onTool,
                                   java.util.function.Consumer<List<SearchResult>> onDone, ChatRun run) {
        run.checkActive();
        // 与快速路径同一段前置:检索 + 历史 + 长期记忆 + Prompt(保证两条模式上下文一致)
        ChatContext ctx = buildChatContext(userId, question, run);
        List<com.yansheng.aiknowledgebase.entity.SearchResult> searchResults = ctx.searchResults();
        String prompt = ctx.prompt();

        StringBuilder partial = new StringBuilder();
        beginTurn(userId, question, partial, run);

        // ReAct 循环(非流式执行,工具轨迹实时回调);失败容错与快速路径口径一致:部分结果也收尾,不让 SSE 挂死
        String answer;
        try {
            answer = functionCallingService.execute(userId, prompt, onTool, run);
        } catch (CancellationException cancelled) {
            run.cancel();
            return;
        } catch (Exception e) {
            if (Thread.currentThread().isInterrupted() || "stopped".equals(run.status())) {
                run.cancel();
                return;
            }
            log.error("Agent 模式执行失败,userId={}", userId, e);
            answer = "抱歉,Agent 模式执行出错,请稍后重试或关闭 Agent 开关使用普通模式。";
        }

        String output = answer;
        run.commit(() -> { partial.append(output); onToken.accept(output); });
        finishTurn(userId, question, answer, searchResults, onDone, run);
    }

    /**
     * 抽出快速路径与 Agent 路径共用的前置:检索 + 历史 + 长期记忆 + 拼 Prompt。
     * 抽取前后行为逐字等价(语句顺序与副作用均不变);web 搜索追加与 user 消息落库仍留在各自调用点。
     */
    private ChatContext buildChatContext(Long userId, String question, ChatRun run) {
        run.checkActive();
        List<SearchResult> searchResults = retrievalService.retrieveTopK(question);
        run.checkActive();
        List<Map<String, String>> history = historyService.getHistory(userId);
        run.checkActive();
        List<String> memories = longTermMemoryService.recall(userId, question, 3);
        run.checkActive();
        String prompt = prependKnowledgeCatalog(userId, promptService.buildChatPrompt(question, searchResults, history, memories));
        return new ChatContext(searchResults, prompt);
    }

    /**
     * 注入当前用户的轻量知识库目录(按 userId 严格隔离,上限 30 条):
     * 解决"有几本书/有哪些资料"这类全局概况问题在切片级向量检索中无法命中正文切片的盲区。
     */
    private String prependKnowledgeCatalog(Long userId, String prompt) {
        if (knowledgeMapper == null || userId == null || userId <= 0) {
            return prompt;
        }
        try {
            List<Map<String, Object>> rows = knowledgeMapper.selectCatalogByUserId(userId, 30);
            Map<String, Object> stats = knowledgeMapper.selectStatsByUserId(userId);
            long totalKnowledge = stats != null && stats.get("knowledgeCount") instanceof Number n
                    ? n.longValue() : (rows == null ? 0L : rows.size());
            long totalFiles = stats != null && stats.get("fileCount") instanceof Number n
                    ? n.longValue() : 0L;

            StringBuilder catalog = new StringBuilder();
            catalog.append("【当前用户知识库目录】\n");
            if (totalKnowledge == 0 || rows == null || rows.isEmpty()) {
                catalog.append("当前账号知识库为空（共 0 个知识库条目、0 份文件）。\n\n");
                return catalog + prompt;
            }
            catalog.append("当前账号共有 ").append(totalKnowledge)
                    .append(" 个知识库条目（共 ").append(totalFiles).append(" 份文件）：\n");
            int idx = 1;
            for (Map<String, Object> row : rows) {
                if (row == null) continue;
                String title = row.get("title") == null ? "未命名" : String.valueOf(row.get("title")).trim();
                String category = row.get("category") == null ? "" : String.valueOf(row.get("category")).trim();
                int fc = row.get("fileCount") instanceof Number n ? n.intValue() : 0;
                catalog.append(idx++).append(". ").append(title);
                if (!category.isEmpty()) {
                    catalog.append("（分类：").append(category).append("，").append(fc).append(" 份文件）");
                } else {
                    catalog.append("（").append(fc).append(" 份文件）");
                }
                catalog.append("\n");
            }
            if (totalKnowledge > rows.size()) {
                catalog.append("…其余条目已省略（总计 ").append(totalKnowledge).append(" 个知识库条目）。\n");
            }
            catalog.append("（当用户询问知识库有几本书、有哪些书/资料或概况时，直接依据以上目录如实回答；具体章节正文内容仍以【参考资料】为准。）\n\n");
            return catalog + prompt;
        } catch (Exception e) {
            log.warn("加载用户知识库目录失败,降级跳过目录注入: userId={}, err={}", userId, e.getMessage());
            return prompt;
        }
    }

    /** 聊天前置上下文的轻量载体:仅承载调用点后续真正用到的检索结果与 Prompt。 */
    private record ChatContext(List<SearchResult> searchResults, String prompt) {
    }

    @Override
    public void clear(Long userId) {
        historyService.clear(userId);
    }

    @Override
    public java.util.List<java.util.Map<String, String>> history(Long userId) {
        return historyService.getHistory(userId);
    }
}
