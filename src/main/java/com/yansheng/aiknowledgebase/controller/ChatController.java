package com.yansheng.aiknowledgebase.controller;

import com.yansheng.aiknowledgebase.common.Result;
import com.yansheng.aiknowledgebase.common.chat.ChatRun;
import com.yansheng.aiknowledgebase.common.chat.ChatRunRegistry;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import org.springframework.web.bind.annotation.PathVariable;
import com.yansheng.aiknowledgebase.dto.ChatDTO;
import com.yansheng.aiknowledgebase.entity.ChatResponse;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.service.ChatService;
import com.yansheng.aiknowledgebase.service.ChatQuotaService;
import com.yansheng.aiknowledgebase.service.RateLimitService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/chat")
public class ChatController {

    /** 单条消息最大字符数 */
    private static final int MAX_MESSAGE_LENGTH = 2000;
    /** 单次对话允许限定的最大知识条目数 */
    private static final int MAX_SCOPED_KNOWLEDGE_IDS = 50;
    /** 每用户每分钟最大请求数(LLM 调用花钱,防滥用) */
    private static final int MAX_PER_MINUTE = 10;

    private final ChatService chatService;
    private final RateLimitService rateLimitService;
    private final ChatQuotaService chatQuotaService;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    private final ChatRunRegistry runs;

    /** SSE 超时(毫秒):DeepSeek 长回答可能超过 2 分钟,部署后可按需调大 */
    @org.springframework.beans.factory.annotation.Value("${chat.sse-timeout-ms:300000}")
    private long sseTimeoutMs;

    public ChatController(ChatService chatService, RateLimitService rateLimitService,
                          ChatQuotaService chatQuotaService,
                          com.fasterxml.jackson.databind.ObjectMapper objectMapper, ChatRunRegistry runs) {
        this.chatService = chatService;
        this.rateLimitService = rateLimitService;
        this.chatQuotaService = chatQuotaService;
        this.objectMapper = objectMapper;
        this.runs = runs;
    }

    private Long requireUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BusinessException("用户未登录");
        }
        return userId;
    }

    /** Reserve before opening SSE so stopping during connection setup cannot race registration. */
    @PostMapping("/runs")
    public Result<Map<String, String>> reserveRun() {
        Long userId = requireUserId();
        rateLimitService.check(userId, "chat-runs", MAX_PER_MINUTE);
        return Result.success(Map.of("runId", runs.reserve(userId).id()));
    }

    @PostMapping("/runs/{runId}/cancel")
    public Result<Map<String, String>> cancelRun(@PathVariable String runId) {
        Long userId = requireUserId();
        return Result.success(Map.of("status", runs.cancel(userId, runId)));
    }

    /** 多轮对话:结合会话历史 + 知识库检索回答(需登录,会话按用户隔离) */
    @PostMapping
    public Result<ChatResponse> chat(@RequestBody ChatDTO dto) {
        Long userId = requireUserId();

        // 输入校验:消息非空 + 长度上限 + 限定书目边界
        String message = dto == null ? null : dto.getMessage();
        if (message == null || message.isBlank()) {
            throw new BusinessException("消息不能为空");
        }
        if (message.length() > MAX_MESSAGE_LENGTH) {
            throw new BusinessException("消息过长,请控制在" + MAX_MESSAGE_LENGTH + "字以内");
        }
        List<Long> knowledgeIds = dto.getKnowledgeIds();
        validateKnowledgeIdsInput(knowledgeIds);

        // 频率限制:每用户每分钟 MAX_PER_MINUTE 次(独立组件,防刷)
        rateLimitService.check(userId, "chat", MAX_PER_MINUTE);

        // 每日配额:限流挡突发,配额挡"脚本全天匀速烧 key"(豁免用户不限)
        chatQuotaService.check(userId, UserContext.getUsername());

        ChatResponse response = (knowledgeIds != null && !knowledgeIds.isEmpty())
                ? chatService.ask(userId, message, dto.isEnableWebSearch(), knowledgeIds)
                : chatService.ask(userId, message, dto.isEnableWebSearch());
        return Result.success(response);
    }

    /** 流式多轮对话(SSE 打字机效果):token 事件 + refs 事件(引用来源) */
    @PostMapping("/stream")
    public SseEmitter stream(@RequestBody ChatDTO dto) {
        Long userId = requireUserId();

        // 输入校验(与 chat 相同)
        String message = dto == null ? null : dto.getMessage();
        if (message == null || message.isBlank()) {
            throw new BusinessException("消息不能为空");
        }
        if (message.length() > MAX_MESSAGE_LENGTH) {
            throw new BusinessException("消息过长,请控制在" + MAX_MESSAGE_LENGTH + "字以内");
        }
        List<Long> knowledgeIds = dto.getKnowledgeIds();
        validateKnowledgeIdsInput(knowledgeIds);

        // 频率限制(独立组件,与 chat 共用计数)
        rateLimitService.check(userId, "chat", MAX_PER_MINUTE);

        // 每日配额(与 chat 同口径,两条入口都不漏)
        chatQuotaService.check(userId, UserContext.getUsername());

        SseEmitter emitter = new SseEmitter(sseTimeoutMs);
        ChatRun scope = runs.start(userId, dto.getRunId());
        UserEntity user = UserContext.get();
        emitter.onCompletion(scope::cancel);
        emitter.onTimeout(() -> { scope.cancel(); emitter.complete(); });
        emitter.onError(error -> scope.cancel());
        scope.onCancel(() -> {
            safeSend(emitter, scope, SseEmitter.event().name("stopped").data("stopped"));
            emitter.complete();
        });
        safeSend(emitter, scope, SseEmitter.event().name("run").data(Map.of("runId", scope.id())));
        scope.onMeta(meta -> safeSend(emitter, scope, SseEmitter.event().name("meta").data(meta)));
        java.util.function.Consumer<com.yansheng.aiknowledgebase.entity.ToolTraceEvent> onTool =
                dto.isEnableAgent()
                        ? evt -> safeSend(emitter, scope, SseEmitter.event().name("tool").data(toJson(evt)))
                        : evt -> { };

        boolean scoped = knowledgeIds != null && !knowledgeIds.isEmpty();
        Runnable run = dto.isEnableAgent()
                ? (scoped
                    ? () -> chatService.streamAskWithAgent(userId, message,
                            token -> safeSend(emitter, scope, SseEmitter.event().name("token").data(padTokenLines(token))),
                            onTool,
                            refs -> {
                                safeSend(emitter, scope, SseEmitter.event().name("refs").data(refs));
                                // 流结束:引用发完后关闭连接,前端 reader 收到 done
                                emitter.complete();
                            }, scope, knowledgeIds)
                    : () -> chatService.streamAskWithAgent(userId, message,
                            token -> safeSend(emitter, scope, SseEmitter.event().name("token").data(padTokenLines(token))),
                            onTool,
                            refs -> {
                                safeSend(emitter, scope, SseEmitter.event().name("refs").data(refs));
                                // 流结束:引用发完后关闭连接,前端 reader 收到 done
                                emitter.complete();
                            }, scope))
                : (scoped
                    ? () -> chatService.streamAsk(userId, message,
                            token -> safeSend(emitter, scope, SseEmitter.event().name("token").data(padTokenLines(token))),
                            refs -> {
                                safeSend(emitter, scope, SseEmitter.event().name("refs").data(refs));
                                emitter.complete();
                            },
                            dto.isEnableWebSearch(), scope, knowledgeIds)
                    : () -> chatService.streamAsk(userId, message,
                            token -> safeSend(emitter, scope, SseEmitter.event().name("token").data(padTokenLines(token))),
                            refs -> {
                                safeSend(emitter, scope, SseEmitter.event().name("refs").data(refs));
                                emitter.complete();
                            },
                            dto.isEnableWebSearch(), scope));
        runs.monitor(scope, () -> safeSend(emitter, scope, SseEmitter.event().comment("keepalive")));
        runs.execute(scope, () -> {
            // Retrieval/tools read ThreadLocal identity; explicitly restore and always clear it on workers.
            UserContext.set(user);
            try { scope.checkActive(); run.run(); }
            catch (CancellationException cancelled) { scope.cancel(); }
            catch (Exception error) {
                if (!"stopped".equals(scope.status())) {
                    safeSend(emitter, scope, SseEmitter.event().name("error").data("回答失败,请稍后重试。"));
                }
                scope.cancel(); emitter.complete();
            } finally { UserContext.remove(); }
        });
        return emitter;
    }

    /** ToolTraceEvent → JSON(SSE data 载荷);序列化失败降级为最小信息,不阻塞流 */
    private String toJson(com.yansheng.aiknowledgebase.entity.ToolTraceEvent evt) {
        try {
            return objectMapper.writeValueAsString(evt);
        } catch (Exception e) {
            return "{\"step\":" + evt.step() + ",\"tool\":\"" + evt.tool() + "\"}";
        }
    }

    /** Prefix one SSE formatting space to every logical token line, preserving all original whitespace. */
    private String padTokenLines(String token) {
        String normalized = (token == null ? "" : token).replace("\r\n", "\n").replace('\r', '\n');
        return " " + normalized.replace("\n", "\n ");
    }

    private void validateKnowledgeIdsInput(List<Long> knowledgeIds) {
        if (knowledgeIds == null || knowledgeIds.isEmpty()) {
            return;
        }
        for (Long id : knowledgeIds) {
            if (id == null || id <= 0) {
                throw new BusinessException("知识条目ID非法");
            }
        }
        long distinctCount = knowledgeIds.stream().distinct().count();
        if (distinctCount > MAX_SCOPED_KNOWLEDGE_IDS) {
            throw new BusinessException("一次最多选择" + MAX_SCOPED_KNOWLEDGE_IDS + "个知识条目");
        }
    }

    private void safeSend(SseEmitter emitter, ChatRun run, SseEmitter.SseEventBuilder builder) {
        try {
            emitter.send(builder);
        } catch (Exception ignored) {
            run.cancel();
        }
    }

    /** 读取会话历史(前端刷新后恢复多轮上下文) */
    @GetMapping("/history")
    public Result<java.util.List<java.util.Map<String, String>>> history() {
        Long userId = requireUserId();
        return Result.success(chatService.history(userId));
    }

    /** 清空当前用户的会话历史 */
    @PostMapping("/clear")
    public Result<Void> clear() {
        Long userId = requireUserId();
        runs.clear(userId, () -> chatService.clear(userId));
        return Result.success();
    }
}
