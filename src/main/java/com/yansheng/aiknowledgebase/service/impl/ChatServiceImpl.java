package com.yansheng.aiknowledgebase.service.impl;

import com.yansheng.aiknowledgebase.entity.ChatResponse;
import com.yansheng.aiknowledgebase.common.chat.ChatRun;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.util.RetrievalScopeContext;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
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
import com.yansheng.aiknowledgebase.vo.RetrievalMeta;
import com.yansheng.aiknowledgebase.vo.RetrievalOutcome;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Service
@Slf4j
public class ChatServiceImpl implements ChatService {

    private static final int MAX_REWRITE_QUESTION_LENGTH = 120;
    private static final int SHORT_FOLLOW_UP_LENGTH = 28;
    private static final int MAX_REWRITE_OUTPUT_LENGTH = 200;
    private static final int REWRITE_HISTORY_LIMIT = 4;
    private static final List<String> CHINESE_FOLLOW_UP_CUES = List.of(
            "它", "他", "她", "这个", "那个", "这些", "那些", "上述", "上面", "前面",
            "刚才", "刚刚", "继续", "展开", "再说说", "第二个", "第一个", "前者", "后者",
            "区别", "对比", "为什么", "详细", "举个例子", "举例", "补充"
    );
    private static final Pattern ENGLISH_FOLLOW_UP_PATTERN = Pattern.compile(
            "\\b(it|this|that|they|them|former|latter|above|more|further|elaborate|example)\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final String REWRITE_SYSTEM_PROMPT = """
            你是检索问句改写助手。请结合最近对话上下文，将用户的最新追问改写为一句语义完整、可直接用于知识库检索的独立问句。
            要求：
            1. 消解代词并补全省略的主语或主题。
            2. 只输出1句改写后的独立检索问句，不要回答问题，不要加引号或任何解释。""";

    private final RetrievalService retrievalService;
    private final PromptService promptService;
    private final GenerationService generationService;
    private final ConversationHistoryService historyService;
    private final WebSearchTool webSearchTool;
    private final LongTermMemoryService longTermMemoryService;
    private final TokenUsageService tokenUsageService;
    private final FunctionCallingService functionCallingService;
    private com.yansheng.aiknowledgebase.mapper.KnowledgeMapper knowledgeMapper;
    private FileMapper fileMapper;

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

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setFileMapper(FileMapper fileMapper) {
        this.fileMapper = fileMapper;
    }

    @Override
    public ChatResponse ask(Long userId, String question) {
        return ask(userId, question, false);
    }

    @Override
    public ChatResponse ask(Long userId, String question, boolean enableWebSearch) {
        return ask(userId, question, enableWebSearch, null);
    }

    @Override
    public ChatResponse ask(Long userId, String question, boolean enableWebSearch, List<Long> knowledgeIds) {
        // 1. 先读取会话历史(供追问指代消解与 Prompt 拼接共用)
        List<Map<String, String>> history = historyService.getHistory(userId);

        // 2. 多轮追问轻量改写(仅用于本次检索与联网搜索;原文保留用于 Prompt/历史/记忆)
        String retrievalQuery = rewriteQueryIfNeeded(userId, question, history, null);

        // 3. 知识库检索(可选按 knowledgeIds 限定书目范围)
        RetrievalOutcome outcome = retrieveWithMetaOrFallback(retrievalQuery, knowledgeIds);
        List<SearchResult> searchResults = outcome.results();
        RetrievalMeta meta = applyRewrittenQueryMeta(outcome.meta(), question, retrievalQuery);

        // 4. 拼接带历史的 Prompt(可选:附加联网搜索结果,用户显式授权)
        String prompt = prependKnowledgeCatalog(
                userId,
                promptService.buildChatPrompt(question, searchResults, history),
                knowledgeIds);
        if (enableWebSearch) {
            prompt = appendWebSearchContext(prompt, retrievalQuery);
        }

        // 5. 生成回答(回调记录 token 用量)
        String answer = generationService.generate(prompt,
                (p, c) -> tokenUsageService.recordChat(userId, p, c));
        String safeAnswer = answer == null ? "" : answer;

        // 6. 保存本轮对话到历史 + 写入长期记忆(问题+回答摘要,供跨会话召回)
        historyService.append(userId, "user", question);
        historyService.append(userId, "assistant", safeAnswer);
        String memoryContent = "用户问过：" + question + "\n回答要点：" +
                (safeAnswer.length() > 100 ? safeAnswer.substring(0, 100) : safeAnswer);
        longTermMemoryService.remember(userId, memoryContent);

        // 7. 返回回答 + 引用来源 + 检索透明元数据
        return new ChatResponse(safeAnswer, searchResults, meta);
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
                    + "\n注意:联网搜索结果不需要添加知识库编号角标([1]、[2]),也不要生成[来源:xxx]格式;引用【参考资料】内容时仍按前述 [1]、[2] 规则标注。";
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
        streamAsk(userId, question, onToken, onDone, enableWebSearch, run, null);
    }

    @Override
    public void streamAsk(Long userId, String question, java.util.function.Consumer<String> onToken,
                          java.util.function.Consumer<List<SearchResult>> onDone,
                          boolean enableWebSearch, ChatRun run, List<Long> knowledgeIds) {
        run.checkActive();
        ChatContext ctx = buildChatContext(userId, question, run, knowledgeIds);
        run.commit(() -> run.emitMeta(ctx.meta()));
        String prompt = ctx.prompt();
        if (enableWebSearch) prompt = appendWebSearchContext(prompt, ctx.retrievalQuery());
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
        streamAskWithAgent(userId, question, onToken, onTool, onDone, run, null);
    }

    @Override
    public void streamAskWithAgent(Long userId, String question, java.util.function.Consumer<String> onToken,
                                   java.util.function.Consumer<com.yansheng.aiknowledgebase.entity.ToolTraceEvent> onTool,
                                   java.util.function.Consumer<List<SearchResult>> onDone, ChatRun run,
                                   List<Long> knowledgeIds) {
        run.checkActive();
        // 与快速路径同一段前置:检索 + 历史 + 长期记忆 + Prompt(保证两条模式上下文一致)
        ChatContext ctx = buildChatContext(userId, question, run, knowledgeIds);
        List<com.yansheng.aiknowledgebase.entity.SearchResult> searchResults = ctx.searchResults();
        String prompt = ctx.prompt();
        List<Long> scopedFileIds = resolveScopedFileIdsForAgent(userId, knowledgeIds);
        run.commit(() -> run.emitMeta(ctx.meta()));

        StringBuilder partial = new StringBuilder();
        beginTurn(userId, question, partial, run);

        // ReAct 循环(流式执行,纯文本轮次逐 chunk 推给 onToken,工具轨迹实时回调)
        String answer;
        AtomicBoolean streamedAny = new AtomicBoolean(false);
        boolean executionFailed = false;
        if (scopedFileIds != null) {
            RetrievalScopeContext.setScopedFileIds(scopedFileIds);
        } else {
            RetrievalScopeContext.clear();
        }
        try {
            answer = functionCallingService.execute(
                    userId,
                    prompt,
                    token -> {
                        if (token != null && !token.isEmpty()) {
                            run.commit(() -> {
                                streamedAny.set(true);
                                partial.append(token);
                                onToken.accept(token);
                            });
                        }
                    },
                    onTool,
                    run);
        } catch (CancellationException cancelled) {
            run.cancel();
            return;
        } catch (Exception e) {
            if (Thread.currentThread().isInterrupted() || "stopped".equals(run.status())) {
                run.cancel();
                return;
            }
            log.error("Agent 模式执行失败,userId={}", userId, e);
            executionFailed = true;
            answer = "抱歉,Agent 模式执行出错,请稍后重试或关闭 Agent 开关使用普通模式。";
        } finally {
            RetrievalScopeContext.clear();
        }

        String finalAnswer;
        if (streamedAny.get()) {
            if (executionFailed) {
                String suffix = "\n\n" + answer;
                run.commit(() -> {
                    partial.append(suffix);
                    onToken.accept(suffix);
                });
            }
            finalAnswer = partial.toString();
        } else {
            String output = answer == null ? "" : answer;
            if (!output.isEmpty()) {
                run.commit(() -> {
                    partial.append(output);
                    onToken.accept(output);
                });
            }
            finalAnswer = output;
        }
        finishTurn(userId, question, finalAnswer, searchResults, onDone, run);
    }

    /**
     * 抽出快速路径与 Agent 路径共用的前置:历史 + 追问改写 + 检索 + 长期记忆 + 拼 Prompt。
     */
    private ChatContext buildChatContext(Long userId, String question, ChatRun run, List<Long> knowledgeIds) {
        run.checkActive();
        List<Map<String, String>> history = historyService.getHistory(userId);
        run.checkActive();
        String retrievalQuery = rewriteQueryIfNeeded(userId, question, history, run);
        run.checkActive();
        RetrievalOutcome outcome = retrieveWithMetaOrFallback(retrievalQuery, knowledgeIds);
        List<SearchResult> searchResults = outcome.results();
        RetrievalMeta meta = applyRewrittenQueryMeta(outcome.meta(), question, retrievalQuery);
        run.checkActive();
        List<String> memories = longTermMemoryService.recall(userId, question, 3);
        run.checkActive();
        String prompt = prependKnowledgeCatalog(
                userId,
                promptService.buildChatPrompt(question, searchResults, history, memories),
                knowledgeIds);
        return new ChatContext(searchResults, prompt, meta, retrievalQuery);
    }

    private RetrievalOutcome retrieveWithMetaOrFallback(String retrievalQuery, List<Long> knowledgeIds) {
        long startNanos = System.nanoTime();
        RetrievalOutcome outcome = retrievalService.retrieveWithMeta(retrievalQuery, knowledgeIds);
        if (outcome != null && outcome.results() != null) {
            RetrievalMeta meta = outcome.meta() != null ? outcome.meta() : new RetrievalMeta();
            return new RetrievalOutcome(outcome.results(), meta);
        }
        List<SearchResult> results = hasScope(knowledgeIds)
                ? retrievalService.retrieveTopK(retrievalQuery, knowledgeIds)
                : retrievalService.retrieveTopK(retrievalQuery);
        List<SearchResult> safeResults = results == null ? List.of() : results;
        RetrievalMeta fallbackMeta = new RetrievalMeta();
        fallbackMeta.setFinalCount(safeResults.size());
        fallbackMeta.setScopedCount(knowledgeIds == null ? 0
                : (int) knowledgeIds.stream().filter(Objects::nonNull).distinct().count());
        fallbackMeta.setElapsedMs(Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L));
        return new RetrievalOutcome(safeResults, fallbackMeta);
    }

    private RetrievalMeta applyRewrittenQueryMeta(RetrievalMeta meta, String originalQuestion, String retrievalQuery) {
        RetrievalMeta target = meta != null ? meta : new RetrievalMeta();
        String trimmedOriginal = originalQuestion == null ? "" : originalQuestion.trim();
        if (retrievalQuery != null && !retrievalQuery.isBlank()
                && !retrievalQuery.equals(originalQuestion)
                && !retrievalQuery.equals(trimmedOriginal)) {
            target.setRewrittenQuery(retrievalQuery);
        } else {
            target.setRewrittenQuery(null);
        }
        return target;
    }

    private String rewriteQueryIfNeeded(Long userId, String question, List<Map<String, String>> history, ChatRun run) {
        if (!shouldRewriteQuery(question, history)) {
            return question;
        }
        if (run != null) {
            run.checkActive();
        }
        String rewritePrompt = buildRewriteUserPrompt(question, history);
        try {
            String raw = generationService.generateWithSystem(
                    REWRITE_SYSTEM_PROMPT,
                    rewritePrompt,
                    (p, c) -> {
                        if (userId != null) {
                            tokenUsageService.recordChat(userId, p, c);
                        }
                    });
            return sanitizeRewrittenQuery(raw, question);
        } catch (CancellationException e) {
            throw e;
        } catch (Exception e) {
            if (Thread.currentThread().isInterrupted() || (run != null && "stopped".equals(run.status()))) {
                throw new CancellationException("Chat run stopped");
            }
            log.warn("Query改写失败,降级使用原问题: userId={}, err={}", userId, e.getMessage());
            return question;
        }
    }

    private boolean shouldRewriteQuery(String question, List<Map<String, String>> history) {
        if (question == null || question.isBlank() || history == null || history.isEmpty()) {
            return false;
        }
        boolean hasNonEmptyHistory = history.stream()
                .anyMatch(msg -> msg != null && msg.get("content") != null && !msg.get("content").isBlank());
        if (!hasNonEmptyHistory) {
            return false;
        }
        String trimmed = question.trim();
        if (trimmed.length() > MAX_REWRITE_QUESTION_LENGTH) {
            return false;
        }
        if (trimmed.length() <= SHORT_FOLLOW_UP_LENGTH) {
            return true;
        }
        for (String cue : CHINESE_FOLLOW_UP_CUES) {
            if (trimmed.contains(cue)) {
                return true;
            }
        }
        return ENGLISH_FOLLOW_UP_PATTERN.matcher(trimmed).find();
    }

    private String buildRewriteUserPrompt(String question, List<Map<String, String>> history) {
        int fromIndex = Math.max(0, history.size() - REWRITE_HISTORY_LIMIT);
        List<Map<String, String>> recent = history.subList(fromIndex, history.size());
        StringBuilder sb = new StringBuilder("【最近对话】\n");
        for (Map<String, String> msg : recent) {
            if (msg == null || msg.get("content") == null || msg.get("content").isBlank()) {
                continue;
            }
            String role = "user".equals(msg.get("role")) ? "用户" : "助手";
            sb.append(role).append("：").append(msg.get("content").trim()).append("\n");
        }
        sb.append("\n【当前问题】\n").append(question.trim());
        return sb.toString();
    }

    private String sanitizeRewrittenQuery(String raw, String originalQuestion) {
        if (raw == null) {
            return originalQuestion;
        }
        String cleaned = stripOuterWhitespaceAndQuotes(raw)
                .replaceAll("\\s*[\\r\\n]+\\s*", " ");
        cleaned = stripOuterWhitespaceAndQuotes(cleaned);
        if (cleaned.isEmpty() || cleaned.length() > MAX_REWRITE_OUTPUT_LENGTH) {
            return originalQuestion;
        }
        if (cleaned.contains("未找到相关信息")
                || cleaned.contains("没有找到相关信息")
                || cleaned.contains("无法回答")) {
            return originalQuestion;
        }
        String trimmedOriginal = originalQuestion == null ? "" : originalQuestion.trim();
        if (cleaned.equals(trimmedOriginal)) {
            return originalQuestion;
        }
        return cleaned;
    }

    private String stripOuterWhitespaceAndQuotes(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && isTrimOrQuoteChar(text.charAt(start))) {
            start++;
        }
        while (end > start && isTrimOrQuoteChar(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end);
    }

    private boolean isTrimOrQuoteChar(char c) {
        return Character.isWhitespace(c)
                || c == '"' || c == '\'' || c == '`'
                || c == '“' || c == '”' || c == '‘' || c == '’';
    }

    private boolean hasScope(List<Long> knowledgeIds) {
        return knowledgeIds != null && !knowledgeIds.isEmpty();
    }

    private List<Long> resolveScopedFileIdsForAgent(Long userId, List<Long> knowledgeIds) {
        if (!hasScope(knowledgeIds)) {
            return null;
        }
        if (userId == null || userId <= 0) {
            throw new BusinessException("用户未登录");
        }
        for (Long id : knowledgeIds) {
            if (id == null || id <= 0) {
                throw new BusinessException("知识条目ID非法");
            }
        }
        List<Long> sortedDistinct = knowledgeIds.stream().distinct().sorted().toList();
        if (sortedDistinct.size() > 50) {
            throw new BusinessException("一次最多选择50个知识条目");
        }
        if (knowledgeMapper != null && knowledgeMapper.countOwnedByIds(userId, sortedDistinct) != sortedDistinct.size()) {
            throw new BusinessException("无权访问指定知识条目");
        }
        if (fileMapper == null) {
            // Fail-Closed:未注入 FileMapper 时不回退全库检索
            return List.of();
        }
        List<Long> raw = fileMapper.selectFileIdsByUserIdAndKnowledgeIds(userId, sortedDistinct);
        return raw == null ? List.of() : raw.stream().filter(Objects::nonNull).distinct().toList();
    }

    /**
     * 注入当前用户的轻量知识库目录(按 userId 严格隔离,上限 30 条):
     * 解决"有几本书/有哪些资料"这类全局概况问题在切片级向量检索中无法命中正文切片的盲区。
     * 限定 knowledgeIds 时仅展示已勾选书目,避免无关书目干扰回答。
     */
    private String prependKnowledgeCatalog(Long userId, String prompt, List<Long> knowledgeIds) {
        if (knowledgeMapper == null || userId == null || userId <= 0) {
            return prompt;
        }
        try {
            boolean scoped = hasScope(knowledgeIds);
            List<Map<String, Object>> rows;
            long totalKnowledge;
            long totalFiles;
            if (scoped) {
                List<Long> distinctIds = knowledgeIds.stream()
                        .filter(Objects::nonNull)
                        .distinct()
                        .sorted()
                        .toList();
                if (distinctIds.isEmpty()) {
                    return prompt;
                }
                rows = knowledgeMapper.selectCatalogByUserIdAndIds(userId, distinctIds, 30);
                totalKnowledge = rows == null ? 0L : rows.size();
                totalFiles = 0L;
                if (rows != null) {
                    for (Map<String, Object> row : rows) {
                        if (row != null && row.get("fileCount") instanceof Number n) {
                            totalFiles += n.longValue();
                        }
                    }
                }
            } else {
                rows = knowledgeMapper.selectCatalogByUserId(userId, 30);
                Map<String, Object> stats = knowledgeMapper.selectStatsByUserId(userId);
                totalKnowledge = stats != null && stats.get("knowledgeCount") instanceof Number n
                        ? n.longValue() : (rows == null ? 0L : rows.size());
                totalFiles = stats != null && stats.get("fileCount") instanceof Number n
                        ? n.longValue() : 0L;
            }

            StringBuilder catalog = new StringBuilder();
            catalog.append(scoped ? "【当前用户知识库目录（已限定范围）】\n" : "【当前用户知识库目录】\n");
            if (totalKnowledge == 0 || rows == null || rows.isEmpty()) {
                catalog.append(scoped
                        ? "当前已选定范围下暂无知识库条目（共 0 个知识库条目、0 份文件）。\n\n"
                        : "当前账号知识库为空（共 0 个知识库条目、0 份文件）。\n\n");
                return catalog + prompt;
            }
            catalog.append(scoped ? "当前已选定 " : "当前账号共有 ")
                    .append(totalKnowledge)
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

    /** 聊天前置上下文的轻量载体:承载检索结果、Prompt、检索透明元数据与最终检索问句。 */
    private record ChatContext(List<SearchResult> searchResults, String prompt,
                               RetrievalMeta meta, String retrievalQuery) {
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
