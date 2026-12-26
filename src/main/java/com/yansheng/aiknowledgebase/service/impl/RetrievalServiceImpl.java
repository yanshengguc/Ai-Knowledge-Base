package com.yansheng.aiknowledgebase.service.impl;

import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.entity.SearchResult;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.KnowledgeMapper;
import com.yansheng.aiknowledgebase.mapper.OutlineMapper;
import com.yansheng.aiknowledgebase.service.RerankService;
import com.yansheng.aiknowledgebase.service.RetrievalService;
import com.yansheng.aiknowledgebase.service.VectorSearchService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.RetrievalMeta;
import com.yansheng.aiknowledgebase.vo.RetrievalOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;


@Service
public class RetrievalServiceImpl implements RetrievalService {

    private static final Logger log = LoggerFactory.getLogger(RetrievalServiceImpl.class);

    /** 旧 generation 的结果不再被新请求使用,由短 TTL 回收。 */
    private static final long RESULT_CACHE_TTL_MINUTES = 5;

    /**
     * B-114 Phase2 树路由加权:query 切词后的最小词长与最大词数。
     * 只取长度 ≥2 的词(单字/符号噪声大,易误提权);最多 5 个词,避免 OR 条件爆炸与误命中。
     * 命中节点上限 50:锚定 chunk 集合只做"提权/前置",不改变召回规模,过宽的匹配交由 rerank 兜底。
     */
    private static final int TREE_MIN_KEYWORD_LENGTH = 2;
    private static final int TREE_MAX_KEYWORDS = 5;
    private static final int TREE_MAX_NODES = 50;
    /** 仅路由召回补入、未被 rerank 选中的锚定项的"前置"名额上限(防泛词误命中越权 min-score 灌满 topK) */
    private static final int TREE_FALLBACK_ANCHOR_QUOTA = 1;
    /** 单次对话允许限定的最大知识条目数量 */
    private static final int MAX_SCOPED_KNOWLEDGE_IDS = 50;
    /** P1-3 父子上下文回填后单条扩展上限(保留完整命中切片,裁剪前后邻居) */
    private static final int MAX_EXPANDED_CONTEXT_LENGTH = 1100;

    private final VectorSearchService vectorSearchService;
    private final RerankService rerankService;
    private final RedisTemplate<String, Object> redisTemplate;
    private final ChunkMapper chunkMapper;
    private final com.yansheng.aiknowledgebase.mapper.FileMapper fileMapper;
    /** B-114 Outline 导航层只读查询(树路由加权用;失败降级不影响主链路) */
    private final OutlineMapper outlineMapper;
    private KnowledgeMapper knowledgeMapper;

    @Autowired(required = false)
    public void setKnowledgeMapper(KnowledgeMapper knowledgeMapper) {
        this.knowledgeMapper = knowledgeMapper;
    }

    @Value("${retrieval.top-k}")
    private int topK;

    @Value("${retrieval.similarity-threshold}")
    private double similarityThreshold;

    @Value("${retrieval.rerank.enabled:true}")
    private boolean rerankEnabled;

    @Value("${retrieval.hybrid.enabled:true}")
    private boolean hybridEnabled;

    /** B-114 Phase2 树路由加权开关:默认 false —— 关闭时与 Sprint 8(纯 RAG)行为逐位一致(零回归) */
    @Value("${retrieval.tree-boost.enabled:false}")
    private boolean treeBoostEnabled;

    public RetrievalServiceImpl(VectorSearchService vectorSearchService,
                                RerankService rerankService,
                                RedisTemplate<String, Object> redisTemplate,
                                ChunkMapper chunkMapper,
                                com.yansheng.aiknowledgebase.mapper.FileMapper fileMapper,
                                OutlineMapper outlineMapper) {
        this.vectorSearchService = vectorSearchService;
        this.rerankService = rerankService;
        this.redisTemplate = redisTemplate;
        this.chunkMapper = chunkMapper;
        this.fileMapper = fileMapper;
        this.outlineMapper = outlineMapper;
    }

    @Override
    public List<SearchResult> retrieveTopK(String queryText) {
        return retrieveWithMeta(queryText, null).results();
    }

    @Override
    public List<SearchResult> retrieveTopK(String queryText, List<Long> knowledgeIds) {
        return retrieveWithMeta(queryText, knowledgeIds).results();
    }

    @Override
    public RetrievalOutcome retrieveWithMeta(String queryText, List<Long> knowledgeIds) {
        long startNanos = System.nanoTime();
        if (knowledgeIds == null || knowledgeIds.isEmpty()) {
            Long userId = requireUserId();
            return executeRetrievalWithMeta(queryText, userId, null, null, startNanos);
        }
        Long userId = requireUserId();
        List<Long> sortedIds = validateAndNormalizeKnowledgeIds(knowledgeIds);
        // Fail-Closed 归属校验:任一知识条目不存在或不属于当前用户,立即拒绝,绝不静默回退全库
        if (knowledgeMapper == null || knowledgeMapper.countOwnedByIds(userId, sortedIds) != sortedIds.size()) {
            throw new BusinessException("无权访问指定知识条目");
        }
        List<Long> rawFileIds = fileMapper.selectFileIdsByUserIdAndKnowledgeIds(userId, sortedIds);
        List<Long> scopedFileIds = rawFileIds == null
                ? List.of()
                : rawFileIds.stream().filter(Objects::nonNull).distinct().toList();
        // 合法书目下尚无文件时直接返回空列表,绝不回退全库检索
        if (scopedFileIds.isEmpty()) {
            RetrievalMeta emptyMeta = new RetrievalMeta();
            emptyMeta.setScopedCount(sortedIds.size());
            emptyMeta.setElapsedMs(elapsedMsSince(startNanos));
            return new RetrievalOutcome(List.of(), emptyMeta);
        }
        return executeRetrievalWithMeta(queryText, userId, sortedIds, scopedFileIds, startNanos);
    }

    private long elapsedMsSince(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    private Long requireUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BusinessException("用户未登录");
        }
        return userId;
    }

    private List<Long> validateAndNormalizeKnowledgeIds(List<Long> knowledgeIds) {
        for (Long id : knowledgeIds) {
            if (id == null || id <= 0) {
                throw new BusinessException("知识条目ID非法");
            }
        }
        List<Long> sortedDistinct = knowledgeIds.stream().distinct().sorted().toList();
        if (sortedDistinct.size() > MAX_SCOPED_KNOWLEDGE_IDS) {
            throw new BusinessException("一次最多选择" + MAX_SCOPED_KNOWLEDGE_IDS + "个知识条目");
        }
        return sortedDistinct;
    }

    private RetrievalOutcome executeRetrievalWithMeta(String queryText, Long userId,
                                                      List<Long> sortedKnowledgeIds, List<Long> scopedFileIds,
                                                      long startNanos) {
        int scopedCount = sortedKnowledgeIds == null ? 0 : sortedKnowledgeIds.size();
        Set<Long> scopedFileSet = scopedFileIds == null ? null : Set.copyOf(scopedFileIds);
        // 缓存:同用户 + 同问题(归一化) + 同书目范围直接命中,省去重复的 embedding/检索/重排开销
        String cacheKey = resultCacheKey(userId, queryText, sortedKnowledgeIds);
        List<SearchResult> cached = readCache(cacheKey);
        if (cached != null && fillFileNames(cached, userId, scopedFileSet)) {
            hydrateParentChildContext(cached, userId);
            log.info("检索缓存命中, key={}", cacheKey);
            RetrievalMeta cacheMeta = new RetrievalMeta(
                    0, 0, false, 0, cached.size(), true, scopedCount, elapsedMsSince(startNanos), null);
            return new RetrievalOutcome(cached, cacheMeta);
        }

        // 1. 粗召回(向量检索,多召回一些留给重排)
        //    多用户隔离:仅在当前用户(或已限定书目)拥有的文件范围内召回(防横向越权)
        List<SearchResult> rawResults;
        try {
            rawResults = scopedFileIds == null
                    ? vectorSearchService.searchForUser(queryText, topK * 3, userId)
                    : vectorSearchService.searchForUser(queryText, topK * 3, userId, scopedFileIds);
        } catch (Exception e) {
            // 供应商故障降级:向量库不可用(额度过期/网络异常)时退化为 BM25 单路,问答不中断
            log.error("向量检索失败,降级为BM25单路: userId={}, error={}", userId, e.getMessage());
            rawResults = List.of();
        }
        if (rawResults == null) {
            rawResults = List.of();
        }

        // 2. 阈值过滤(去掉明显不相关的噪声邻居)——只对向量路(score 是距离,越小越相关)
        List<SearchResult> filtered = rawResults.stream()
                .filter(r -> r != null && r.getScore() <= similarityThreshold)
                .filter(r -> scopedFileSet == null || (r.getFileId() != null && scopedFileSet.contains(r.getFileId())))
                .collect(Collectors.toList());
        int vectorHits = filtered.size();

        // 3. 混合检索:BM25 全文检索并入(精确匹配/专有名词兜底,按用户或限定文件范围)
        //    BM25 的 score 是相关度(越大越相关),语义与向量距离相反,不过阈值,直接并入去重
        int bm25Hits = 0;
        if (hybridEnabled && userId != null) {
            List<SearchResult> bm25Results = scopedFileIds == null
                    ? chunkMapper.selectByFullText(userId, queryText, topK * 3)
                    : chunkMapper.selectByFullTextInFiles(userId, queryText, topK * 3, scopedFileIds);
            if (bm25Results != null && !bm25Results.isEmpty()) {
                Map<Long, SearchResult> merged = new LinkedHashMap<>();
                for (SearchResult r : filtered) {
                    merged.put(r.getChunkId(), r);
                }
                for (SearchResult r : bm25Results) {
                    if (r == null || r.getChunkId() == null) continue;
                    if (scopedFileSet != null && (r.getFileId() == null || !scopedFileSet.contains(r.getFileId()))) {
                        continue;
                    }
                    bm25Hits++;
                    merged.putIfAbsent(r.getChunkId(), r);
                }
                filtered = new ArrayList<>(merged.values());
                log.info("混合检索:向量 {} 条 + BM25 {} 条 → 合并 {} 条, userId={}",
                        rawResults.size(), bm25Results.size(), filtered.size(), userId);
            }
        }

        // 3.5 B-114 Phase2 树路由召回:命中标题树锚定的 chunk 补入候选池。
        //     关键:补召回必须发生在 rerank 截断之前,否则锚定 chunk 会被 rerank 丢弃 → 提权无效。
        //     开关关闭 / 无用户 / 无命中 / 任一步异常 → 降级纯 RAG(池子原样,后续与 Sprint 8 逐位一致)。
        List<SearchResult> pool = filtered;
        Set<Long> treeAnchorChunkIds = Collections.emptySet();
        if (treeBoostEnabled && userId != null) {
            try {
                TreeBoostResult boost = enrichPoolWithTreeAnchors(queryText, filtered, userId, scopedFileSet);
                pool = boost.pool();
                treeAnchorChunkIds = boost.anchorChunkIds();
            } catch (Exception e) {
                // 树检索失败不得中断问答:对齐 RerankServiceImpl 的 warn 降级风格
                log.warn("标题树路由召回失败,降级为纯 RAG: userId={}, error={}", userId, e.getMessage());
                pool = filtered;
                treeAnchorChunkIds = Collections.emptySet();
            }
        }

        // 4. 重排(精排):粗召回 → 交叉编码器重打分 → 取 topK;失败降级按原分排序
        List<SearchResult> finalResults;
        boolean reranked = false;
        if (rerankEnabled && !pool.isEmpty()) {
            finalResults = rerankService.rerank(queryText, pool, topK);
            reranked = true;
        } else {
            // 兜底排序(无重排时):保持合并顺序——向量段(DashVector 距离升序)在前,
            // BM25 段(SQL 相关度降序)在后,两段各自天然有序。
            // 不可整体按 score 排序:两路 score 语义相反(距离 vs 相关度),混排必错一路。
            finalResults = pool.size() > topK
                    ? new ArrayList<>(pool.subList(0, topK))
                    : pool;
        }

        // 4.5 树提权/前置:命中锚定 chunk 稳定前移,保证能进入最终 topK(「预留槽位」)。
        //     命中项若已被 rerank 截断丢弃,则从补召回池中找回 → 锚定 chunk 必进 topK。
        //     与 3.5 同级降级:提权任一步失败只 log.warn,返回未加权的 rerank/兜底结果,问答不中断。
        int treeBoostHits = 0;
        if (treeBoostEnabled && userId != null && !treeAnchorChunkIds.isEmpty()) {
            try {
                finalResults = applyTreeBoost(pool, finalResults, treeAnchorChunkIds);
                Set<Long> finalAnchorIds = treeAnchorChunkIds;
                treeBoostHits = (int) finalResults.stream()
                        .filter(r -> r.getChunkId() != null && finalAnchorIds.contains(r.getChunkId()))
                        .count();
            } catch (Exception e) {
                log.warn("标题树提权前置失败,降级为未加权结果: userId={}, error={}", userId, e.getMessage());
                // finalResults 保持未加权原值(不重新赋值),语义不变
            }
        }

        fillFileNames(finalResults, null, null);
        hydrateParentChildContext(finalResults, userId);
        writeCache(cacheKey, finalResults);
        RetrievalMeta meta = new RetrievalMeta(
                vectorHits,
                bm25Hits,
                reranked,
                treeBoostHits,
                finalResults.size(),
                false,
                scopedCount,
                elapsedMsSince(startNanos),
                null
        );
        return new RetrievalOutcome(finalResults, meta);
    }

    /**
     * B-114 Phase2 树路由召回:定位节点 → 取锚定 chunk → 不在候选池内的按 chunkId 点查补入。
     *
     * 匹配口径:query 按空白/标点切词后,只保留长度 ≥ {@link #TREE_MIN_KEYWORD_LENGTH} 的词(最多
     * {@link #TREE_MAX_KEYWORDS} 个),以 title / heading_path 的 LIKE 匹配定位「当前用户文件范围」内的节点
     * (归属链路 knowledge_outline_node → knowledge_file → knowledge,校验 knowledge.user_id)。
     * 只对 md 建树的文件有效;无结构文档(如 pdf)建不出树 → 天然无加成。
     *
     * 说明:本方法只"补召回 + 返回锚定 id",不改动候选池内既有条目与分数;真正的前置在
     * {@link #applyTreeBoost} 中完成(rerank 之后),故即便锚定 chunk 被 rerank 低分淘汰,
     * 也能借补召回池找回并前置。
     */
    private TreeBoostResult enrichPoolWithTreeAnchors(String query, List<SearchResult> pool, Long userId,
                                                     Set<Long> scopedFileSet) {
        List<String> keywords = extractKeywords(query);
        if (keywords.isEmpty()) {
            log.warn("标题树路由:query 无可匹配词(切词后为空),降级纯 RAG: userId={}", userId);
            return new TreeBoostResult(pool, Collections.emptySet());
        }

        // 1. 定位节点(用户文件范围 + LIKE 匹配 title/heading_path)
        List<Long> nodeIds = outlineMapper.selectNodeIdsByUserKeywords(userId, keywords, TREE_MAX_NODES);
        if (nodeIds == null || nodeIds.isEmpty()) {
            log.warn("标题树路由:未命中 outline 节点,降级纯 RAG: userId={}, keywords={}", userId, keywords);
            return new TreeBoostResult(pool, Collections.emptySet());
        }

        // 2. 取锚定 chunk(nodeIds 批量查,空集合不查库)
        List<Long> anchorIds = outlineMapper.selectChunkIdsByNodeIds(nodeIds);
        if (anchorIds == null || anchorIds.isEmpty()) {
            log.warn("标题树路由:命中节点但无关联 chunk,降级纯 RAG: userId={}, nodeCount={}", userId, nodeIds.size());
            return new TreeBoostResult(pool, Collections.emptySet());
        }
        Set<Long> anchorSet = new LinkedHashSet<>(anchorIds);

        // 3. 路由召回:锚定 chunk 不在候选池内 → 按 chunkId 点查补入(点查同样校验归属该用户)
        Set<Long> poolChunkIds = pool.stream()
                .map(SearchResult::getChunkId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        List<Long> missing = anchorIds.stream()
                .filter(Objects::nonNull)
                .filter(id -> !poolChunkIds.contains(id))
                .distinct()
                .collect(Collectors.toList());
        if (missing.isEmpty()) {
            log.info("标题树路由:命中节点 {} 个,锚定 chunk {} 条(均已在候选池内)", nodeIds.size(), anchorSet.size());
            return new TreeBoostResult(pool, anchorSet);
        }

        List<SearchResult> extra = chunkMapper.selectSearchResultsByIds(userId, missing);
        if (scopedFileSet == null) {
            if (extra == null || extra.isEmpty()) {
                log.warn("标题树路由:锚定 chunk 点查为空(疑似归属不符/已删除),降级纯 RAG: userId={}, missing={}",
                        userId, missing.size());
                return new TreeBoostResult(pool, Collections.emptySet());
            }
            List<SearchResult> enriched = new ArrayList<>(pool);
            enriched.addAll(extra);
            log.info("标题树路由召回:命中节点 {} 个,补入候选 {} 条, userId={}", nodeIds.size(), extra.size(), userId);
            return new TreeBoostResult(enriched, anchorSet);
        }

        // 限定书目范围:过滤掉非选定书目文件的树路由补召回与锚定集合
        List<SearchResult> scopedExtra = extra == null
                ? List.of()
                : extra.stream()
                        .filter(r -> r != null && r.getFileId() != null && scopedFileSet.contains(r.getFileId()))
                        .collect(Collectors.toList());
        List<SearchResult> enriched = new ArrayList<>(pool);
        enriched.addAll(scopedExtra);
        Set<Long> enrichedIds = enriched.stream()
                .map(SearchResult::getChunkId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> scopedAnchors = anchorSet.stream()
                .filter(enrichedIds::contains)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (scopedAnchors.isEmpty()) {
            return new TreeBoostResult(pool, Collections.emptySet());
        }
        log.info("标题树路由召回(限定范围):命中节点 {} 个,补入候选 {} 条,有效锚定 {} 条, userId={}",
                nodeIds.size(), scopedExtra.size(), scopedAnchors.size(), userId);
        return new TreeBoostResult(enriched, scopedAnchors);
    }

    /**
     * B-114 Phase2 稳定前置:命中锚定 chunk 优先且靠前,其余保持 reranked 原相对顺序,最后截断到 topK。
     *
     * 防越权 min-score(评审 medium):树前置不得把 rerank 判为不相关的项顶进 topK ——
     *  - 已被 rerank 评分且未被淘汰的锚定项(出现在 reranked 里):行内项,可自由前置;
     *  - 仅靠「路由召回」补入池子、未被 rerank 选中的锚定项:最多前置 1 个(预留槽位只在无 rerank
     *    结果覆盖时兜底),防止 LIKE 泛词误命中把 topK 灌满。
     * 命中项顺序 = 先按其在 reranked 中的顺序,再按其在补召回池中的顺序。
     * topK 设计:生产 topK=5;锚定前置至多占 min(锚定数, topK) 位,不改变非锚定结果的相对排序。
     */
    private List<SearchResult> applyTreeBoost(List<SearchResult> pool, List<SearchResult> reranked, Set<Long> anchorChunkIds) {
        if (anchorChunkIds == null || anchorChunkIds.isEmpty()) {
            return reranked;
        }
        LinkedHashMap<Long, SearchResult> ordered = new LinkedHashMap<>();
        // 已被 rerank 评分且未淘汰的锚定项:自由前置(顺序按其 reranked 排名)
        for (SearchResult r : reranked) {
            if (r.getChunkId() != null && anchorChunkIds.contains(r.getChunkId())) {
                ordered.putIfAbsent(r.getChunkId(), r);
            }
        }
        // 仅路由召回补入、未被 rerank 选中的锚定项:限流最多 1 个(防泛词误命中灌满 topK)
        int fallbackQuota = TREE_FALLBACK_ANCHOR_QUOTA;
        for (SearchResult r : pool) {
            if (fallbackQuota <= 0) {
                break;
            }
            if (r.getChunkId() != null && anchorChunkIds.contains(r.getChunkId())
                    && !ordered.containsKey(r.getChunkId())) {
                ordered.put(r.getChunkId(), r);
                fallbackQuota--;
            }
        }
        // 其余保持 reranked 原相对顺序(过滤 chunkId == null 的条目,避免污染合并结果)
        for (SearchResult r : reranked) {
            if (r.getChunkId() != null) {
                ordered.putIfAbsent(r.getChunkId(), r);
            }
        }
        List<SearchResult> merged = new ArrayList<>(ordered.values());
        List<SearchResult> result = merged.size() > topK
                ? new ArrayList<>(merged.subList(0, topK))
                : merged;
        long inTopK = result.stream()
                .filter(r -> r.getChunkId() != null && anchorChunkIds.contains(r.getChunkId()))
                .count();
        log.info("标题树提权前置:锚定 {} 条,最终 topK 内命中 {} 条", anchorChunkIds.size(), inTopK);
        return result;
    }

    /** query 切词:按空白/标点/符号切分,仅保留长度 ≥2 的词,去重后最多取 TREE_MAX_KEYWORDS 个 */
    private List<String> extractKeywords(String query) {
        if (query == null || query.isBlank()) {
            return Collections.emptyList();
        }
        return Arrays.stream(query.split("[\\s\\p{P}\\p{S}]+"))
                .map(String::trim)
                .filter(w -> w.length() >= TREE_MIN_KEYWORD_LENGTH)
                .distinct()
                .limit(TREE_MAX_KEYWORDS)
                .collect(Collectors.toList());
    }

    /** 树路由结果:补召回后的候选池 + 锚定 chunkId 集合(集合用于最终稳定前置;池子用于找回被截断的锚定项) */
    private record TreeBoostResult(List<SearchResult> pool, Set<Long> anchorChunkIds) {
    }

    /** 填充引用元数据。缓存结果必须逐项确认文件仍属于该用户(且若限定范围则仍在范围集合内)；新召回的文件名允许降级。 */
    private boolean fillFileNames(List<SearchResult> results, Long cacheOwner, Set<Long> scopedFileSet) {
        if (results == null || results.isEmpty()) return true;
        Map<Long, FileEntity> files = new LinkedHashMap<>();
        // chunkIndex 补齐:向量检索(DashVector)不回传 chunk_index,按 chunkId 批量查库补齐
        List<Long> missingIndex = results.stream()
                .filter(r -> r.getChunkId() != null && r.getChunkIndex() == null)
                .map(SearchResult::getChunkId)
                .distinct()
                .collect(Collectors.toList());
        if (!missingIndex.isEmpty()) {
            try {
                chunkMapper.selectByIds(missingIndex).forEach(chunk -> {
                    results.stream()
                            .filter(r -> chunk.getId().equals(r.getChunkId()))
                            .forEach(r -> r.setChunkIndex(chunk.getChunkIndex()));
                });
            } catch (Exception e) {
                log.warn("补齐切片序号失败(引用面板退化为仅文件名): {}", e.getMessage());
            }
        }
        for (SearchResult r : results) {
            if (r.getFileId() == null || files.containsKey(r.getFileId())) continue;
            try {
                files.put(r.getFileId(), fileMapper.selectById(r.getFileId()));
            } catch (Exception e) {
                log.warn("填充引用文件名失败, fileId={}", r.getFileId());
                files.put(r.getFileId(), null);
            }
        }
        for (SearchResult r : results) {
            FileEntity file = files.get(r.getFileId());
            if (cacheOwner != null && (file == null || !cacheOwner.equals(file.getUserId()))) return false;
            if (scopedFileSet != null && (r.getFileId() == null || !scopedFileSet.contains(r.getFileId()))) return false;
            if (r.getFileId() != null) r.setFileName(file == null ? null : file.getFileName());
        }
        return true;
    }

    /**
     * P1-3 零成本父子上下文回填:按命中条目的 (fileId, chunkIndex ± 1) 一次批量查库拼接前后文到 expandedContent。
     * - 空结果、userId 为空或所有条目缺少 (fileId, chunkIndex) 时直接短路零查库；
     * - 原始 content 保持不变,不影响前端引用展示与原文高亮；查库异常时静默降级。
     */
    private void hydrateParentChildContext(List<SearchResult> results, Long userId) {
        if (results == null || results.isEmpty() || userId == null) {
            return;
        }
        Set<ChunkMapper.FileChunkPair> pairSet = new LinkedHashSet<>();
        for (SearchResult r : results) {
            if (r == null || r.getFileId() == null || r.getChunkIndex() == null || r.getChunkIndex() < 0) {
                continue;
            }
            Long fileId = r.getFileId();
            int idx = r.getChunkIndex();
            if (idx > 0) {
                pairSet.add(new ChunkMapper.FileChunkPair(fileId, idx - 1));
            }
            pairSet.add(new ChunkMapper.FileChunkPair(fileId, idx + 1));
        }
        if (pairSet.isEmpty()) {
            return;
        }

        List<com.yansheng.aiknowledgebase.entity.ChunkEntity> neighbors;
        try {
            neighbors = chunkMapper.selectByFileChunkPairs(userId, new ArrayList<>(pairSet));
        } catch (Exception e) {
            log.warn("父子上下文回填查询失败,降级保留原切片: userId={}, error={}", userId, e.getMessage());
            return;
        }
        if (neighbors == null || neighbors.isEmpty()) {
            return;
        }

        Map<ChunkMapper.FileChunkPair, String> neighborMap = new LinkedHashMap<>();
        for (var chunk : neighbors) {
            if (chunk == null || chunk.getFileId() == null || chunk.getChunkIndex() == null
                    || chunk.getContent() == null || chunk.getContent().isBlank()) {
                continue;
            }
            neighborMap.putIfAbsent(
                    new ChunkMapper.FileChunkPair(chunk.getFileId(), chunk.getChunkIndex()),
                    chunk.getContent().trim());
        }
        if (neighborMap.isEmpty()) {
            return;
        }

        for (SearchResult r : results) {
            if (r == null || r.getFileId() == null || r.getChunkIndex() == null || r.getChunkIndex() < 0) {
                continue;
            }
            Long fileId = r.getFileId();
            int idx = r.getChunkIndex();
            String prev = idx > 0 ? neighborMap.get(new ChunkMapper.FileChunkPair(fileId, idx - 1)) : null;
            String next = neighborMap.get(new ChunkMapper.FileChunkPair(fileId, idx + 1));
            String expanded = buildExpandedContent(prev, r.getContent(), next);
            if (expanded != null) {
                r.setExpandedContent(expanded);
            }
        }
    }

    private String buildExpandedContent(String prev, String current, String next) {
        String p = (prev == null || prev.isBlank()) ? null : prev.trim();
        String n = (next == null || next.isBlank()) ? null : next.trim();
        if (p == null && n == null) {
            return null;
        }
        String cur = current == null ? "" : current;
        int sepCount = (p != null ? 1 : 0) + (n != null ? 1 : 0);
        int remaining = MAX_EXPANDED_CONTEXT_LENGTH - cur.length() - sepCount;
        if (remaining <= 0) {
            return null;
        }

        String pSlice = "";
        String nSlice = "";
        if (p != null && n != null) {
            if (p.length() + n.length() <= remaining) {
                pSlice = p;
                nSlice = n;
            } else {
                int half = remaining / 2;
                int pAlloc = Math.min(p.length(), half);
                int nAlloc = Math.min(n.length(), remaining - pAlloc);
                if (pAlloc + nAlloc < remaining) {
                    pAlloc = Math.min(p.length(), remaining - nAlloc);
                }
                pSlice = p.substring(p.length() - pAlloc);
                nSlice = n.substring(0, nAlloc);
            }
        } else if (p != null) {
            int pAlloc = Math.min(p.length(), remaining);
            pSlice = p.substring(p.length() - pAlloc);
        } else {
            int nAlloc = Math.min(n.length(), remaining);
            nSlice = n.substring(0, nAlloc);
        }

        StringBuilder sb = new StringBuilder();
        if (!pSlice.isEmpty()) {
            sb.append(pSlice).append('\n');
        }
        sb.append(cur);
        if (!nSlice.isEmpty()) {
            sb.append('\n').append(nSlice);
        }
        return sb.toString();
    }

    @Override
    public void invalidate(Long userId) {
        if (userId == null) {
            return;
        }
        // REQUIRED 可能参与外层事务:仅实际提交后切换版本,回滚不改变缓存可见性。
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { advanceGeneration(userId); }
            });
        } else {
            advanceGeneration(userId);
        }
    }

    private void advanceGeneration(Long userId) {
        try {
            redisTemplate.opsForValue().set(generationKey(userId), UUID.randomUUID().toString());
            log.info("已失效用户检索缓存, userId={}", userId);
        } catch (Exception e) {
            // 失效失败不影响主流程:短 TTL 会自动过期兜底
            log.warn("检索缓存失效失败, userId={}, error={}", userId, e.getMessage());
        }
    }

    private String resultCacheKey(Long userId, String queryText) {
        return resultCacheKey(userId, queryText, null);
    }

    private String resultCacheKey(Long userId, String queryText, List<Long> sortedKnowledgeIds) {
        if (userId == null) return null;
        String generation;
        try {
            Object current = redisTemplate.opsForValue().get(generationKey(userId));
            if (current == null) {
                String candidate = UUID.randomUUID().toString();
                // 无 TTL;随机版本防止逐 key 淘汰后重新引用仍存活的旧结果。
                if (Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(generationKey(userId), candidate))) {
                    current = candidate;
                } else {
                    current = redisTemplate.opsForValue().get(generationKey(userId));
                }
            }
            if (!(current instanceof String value) || value.isBlank()) return null;
            generation = value;
        } catch (Exception e) {
            log.warn("检索缓存版本不可用,本次绕过缓存: userId={}, error={}", userId, e.getMessage());
            return null;
        }
        String normalized = queryText == null ? "" : queryText.trim().toLowerCase();
        String scopePart = (sortedKnowledgeIds == null || sortedKnowledgeIds.isEmpty())
                ? "sc=all"
                : "sc=" + md5(sortedKnowledgeIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
        // 树开关状态与书目范围并入 key:翻转 tree-boost 或切换勾选书目都不会命中旧缓存
        // 请求全程持有同一个版本 key;迟到回写只进入旧版本,不污染失效后的新请求。
        return "retrieval:" + userId + ":g=" + generation + ":tb=" + (treeBoostEnabled ? "1" : "0")
                + ":" + scopePart + ":" + md5(normalized);
    }

    private String generationKey(Long userId) { return "retrieval:generation:" + userId; }

    private List<SearchResult> readCache(String key) {
        if (key == null) return null;
        try {
            Object value = redisTemplate.opsForValue().get(key);
            if (value instanceof List<?> list && list.stream().allMatch(SearchResult.class::isInstance)) {
                return (List<SearchResult>) list;
            }
        } catch (Exception e) {
            // 缓存故障降级为不缓存,直接走全链路检索
            log.warn("检索缓存读取失败, key={}, error={}", key, e.getMessage());
        }
        return null;
    }

    private void writeCache(String key, List<SearchResult> results) {
        if (key == null) return;
        try {
            redisTemplate.opsForValue().set(key, results, RESULT_CACHE_TTL_MINUTES, TimeUnit.MINUTES);
        } catch (Exception e) {
            log.warn("检索缓存写入失败, key={}, error={}", key, e.getMessage());
        }
    }

    private String md5(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            return Integer.toHexString(input.hashCode());
        }
    }


}
