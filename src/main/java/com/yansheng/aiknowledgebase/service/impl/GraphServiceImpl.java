package com.yansheng.aiknowledgebase.service.impl;

import com.yansheng.aiknowledgebase.entity.ChunkEntity;
import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.entity.KnowledgeEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.KnowledgeMapper;
import com.yansheng.aiknowledgebase.mapper.LearningAttemptMapper;
import com.yansheng.aiknowledgebase.mapper.LearningRecordMapper;
import com.yansheng.aiknowledgebase.mapper.LearningReviewScheduleMapper;
import com.yansheng.aiknowledgebase.mapper.WaypointMapper;
import com.yansheng.aiknowledgebase.service.EmbeddingService;
import com.yansheng.aiknowledgebase.service.GraphService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.GraphVO;
import com.yansheng.aiknowledgebase.vo.WaypointVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 知识图谱实现(B-107 L3)。
 *
 * 设计决策(为什么不查 DashVector 里现成的 chunk 向量):
 * 1. 共引边(chat references 落库)依赖 B-110,未做,当前唯一可用的真实边来源是文件级语义相似;
 * 2. DashVector 的存量向量是 chunk 级且只支持近邻查询,拿不到"全量向量"做两两相似;
 * 3. 文件级向量用"文件名+首切片"现场 embedding(一次 embedBatch,65 文件毫秒级),
 *    两两余弦在内存算 O(n^2/2),n 为百级完全可接受——Obsidian 的"相关笔记"本质也是局部相似。
 * 降级:embedding 调用失败时只返回结构边,不阻断整个图(与 Redis 降级直查 DB 同一哲学)。
 */
@Slf4j
@Service
public class GraphServiceImpl implements GraphService {

    /** 相似边阈值:低于该余弦值的关联不建边(过滤"只是都提到 Java"这类弱相关) */
    static final double SIM_THRESHOLD = 0.45;
    /** 每个文件保留 top-K 最相似邻居(Obsidian 相关笔记通常也就三五条) */
    static final int TOP_K_NEIGHBORS = 2;
    /** 参与 embedding 的首切片截断长度,控 token 成本 */
    private static final int EMBED_TEXT_MAX_LEN = 500;
    /**
     * embedding 分批大小。text-embedding-v3 实测单请求上限 10 条
     * (9/21 线上:65 条报 "input texts limit 25"(网关层),20 条报
     * "batch size is invalid, it should not be larger than 10"(算法层)),留余量取 8。
     */
    static final int EMBED_BATCH_SIZE = 8;

    private final KnowledgeMapper knowledgeMapper;
    private final FileMapper fileMapper;
    private final ChunkMapper chunkMapper;
    private final EmbeddingService embeddingService;
    private LearningRecordMapper learningRecordMapper;
    private LearningAttemptMapper learningAttemptMapper;
    private LearningReviewScheduleMapper learningReviewScheduleMapper;
    private WaypointMapper waypointMapper;

    public GraphServiceImpl(KnowledgeMapper knowledgeMapper, FileMapper fileMapper,
                            ChunkMapper chunkMapper, EmbeddingService embeddingService) {
        this.knowledgeMapper = knowledgeMapper;
        this.fileMapper = fileMapper;
        this.chunkMapper = chunkMapper;
        this.embeddingService = embeddingService;
    }

    @Autowired(required = false)
    public void setLearningRecordMapper(LearningRecordMapper learningRecordMapper) {
        this.learningRecordMapper = learningRecordMapper;
    }

    @Autowired(required = false)
    public void setLearningAttemptMapper(LearningAttemptMapper learningAttemptMapper) {
        this.learningAttemptMapper = learningAttemptMapper;
    }

    @Autowired(required = false)
    public void setLearningReviewScheduleMapper(LearningReviewScheduleMapper learningReviewScheduleMapper) {
        this.learningReviewScheduleMapper = learningReviewScheduleMapper;
    }

    @Autowired(required = false)
    public void setWaypointMapper(WaypointMapper waypointMapper) {
        this.waypointMapper = waypointMapper;
    }

    @Override
    public GraphVO getGraph() {
        Long userId = UserContext.getUserId();
        if (userId == null || userId <= 0) {
            throw new BusinessException("未登录");
        }

        List<GraphVO.NodeVO> nodes = new ArrayList<>();
        List<GraphVO.EdgeVO> edges = new ArrayList<>();
        List<FileEntity> allFiles = new ArrayList<>();
        Set<Long> ownedFileIds = new HashSet<>();

        Map<Long, QuestStats> fileQuestStats = loadQuestStatsByFile(userId);
        boolean waypointAvailable = isWaypointAvailable();
        List<WaypointVO> waypoints = waypointAvailable ? loadUserWaypoints(userId) : List.of();
        Map<Long, Integer> fileWaypointCounts = waypointAvailable
                ? loadWaypointCountMap(() -> waypointMapper.countByFileForUser(userId), "fileId")
                : null;
        boolean usedFileCountQuery = fileWaypointCounts != null;
        if (fileWaypointCounts == null) {
            fileWaypointCounts = countWaypointsFromList(waypoints, WaypointVO::getFileId);
        }
        Map<Long, Integer> knowledgeWaypointCounts = waypointAvailable
                ? loadWaypointCountMap(() -> waypointMapper.countByKnowledgeForUser(userId), "knowledgeId")
                : null;
        boolean usedKnowledgeCountQuery = knowledgeWaypointCounts != null;
        if (knowledgeWaypointCounts == null) {
            knowledgeWaypointCounts = countWaypointsFromList(waypoints, WaypointVO::getKnowledgeId);
        }

        List<KnowledgeEntity> knowledges = knowledgeMapper.selectByUserId(userId);
        if (knowledges == null) {
            knowledges = List.of();
        }
        for (KnowledgeEntity k : knowledges) {
            GraphVO.NodeVO kn = new GraphVO.NodeVO();
            kn.setId("k-" + k.getId());
            kn.setType("knowledge");
            kn.setName(k.getTitle());
            kn.setGroup(k.getId());
            kn.setCategory(k.getCategory());
            nodes.add(kn);

            int kRecords = 0, kAnswered = 0, kDue = 0, kMastered = 0, kWaypoints = 0;

            List<FileEntity> files = fileMapper.selectFileByKnowledgeId(k.getId());
            if (files == null) {
                files = List.of();
            }
            for (FileEntity f : files) {
                GraphVO.NodeVO fn = new GraphVO.NodeVO();
                fn.setId("f-" + f.getId());
                fn.setType("file");
                fn.setName(f.getFileName());
                fn.setGroup(k.getId());
                fn.setStatus(f.getStatus());
                fn.setFileType(f.getFileType());
                QuestStats qs = fileQuestStats.get(f.getId());
                int rec = qs == null ? 0 : qs.recordCount;
                int ans = qs == null ? 0 : qs.answeredCount;
                int due = qs == null ? 0 : qs.dueCount;
                int mastered = qs == null ? 0 : qs.masteredCount;
                int fileWaypoints = fileWaypointCounts.getOrDefault(f.getId(), 0);
                fn.setRecordCount(rec);
                fn.setAnsweredCount(ans);
                fn.setDueCount(due);
                fn.setQuestState(resolveQuestState(rec, mastered, due));
                fn.setWaypointCount(fileWaypoints);
                nodes.add(fn);
                allFiles.add(f);
                ownedFileIds.add(f.getId());

                kRecords += rec;
                kAnswered += ans;
                kDue += due;
                kMastered += mastered;
                kWaypoints += fileWaypoints;

                GraphVO.EdgeVO edge = new GraphVO.EdgeVO();
                edge.setSource(kn.getId());
                edge.setTarget(fn.getId());
                edge.setType("structure");
                edge.setWeight(1.0);
                edges.add(edge);
            }
            kn.setRecordCount(kRecords);
            kn.setAnsweredCount(kAnswered);
            kn.setDueCount(kDue);
            kn.setQuestState(resolveQuestState(kRecords, kMastered, kDue));
            kn.setWaypointCount(usedKnowledgeCountQuery
                    ? knowledgeWaypointCounts.getOrDefault(k.getId(), 0)
                    : (usedFileCountQuery ? kWaypoints : knowledgeWaypointCounts.getOrDefault(k.getId(), 0)));
        }

        // 修复:仅对非 FAILED/PROCESSING 的有效文件计算语义相似边，避免失败上传制造伪关联并浪费向量调用
        List<FileEntity> embeddableFiles = allFiles.stream()
                .filter(f -> f.getStatus() == null
                        || (!"FAILED".equalsIgnoreCase(f.getStatus()) && !"PROCESSING".equalsIgnoreCase(f.getStatus())))
                .toList();
        edges.addAll(buildSimilarEdges(embeddableFiles));
        edges.addAll(buildWaypointEdges(waypoints, ownedFileIds));

        GraphVO vo = new GraphVO();
        vo.setNodes(nodes);
        vo.setEdges(edges);
        return vo;
    }

    private record QuestStats(int recordCount, int answeredCount, int dueCount, int masteredCount) {}

    private static String resolveQuestState(int recordCount, int masteredCount, int dueCount) {
        if (recordCount <= 0) {
            return "unexplored";
        }
        if (dueCount > 0) {
            return "due";
        }
        if (masteredCount >= recordCount) {
            return "mastered";
        }
        return "in_progress";
    }

    private Map<Long, QuestStats> loadQuestStatsByFile(Long userId) {
        if (learningRecordMapper == null) {
            return Map.of();
        }
        try {
            if (!learningRecordMapper.schemaAvailable()) {
                return Map.of();
            }
            if (learningAttemptMapper != null && !learningAttemptMapper.schemaAvailable()) {
                return Map.of();
            }
            List<Map<String, Object>> rows = isReviewScheduleAvailable()
                    ? learningRecordMapper.selectQuestProgressWithScheduleByUser(userId)
                    : learningRecordMapper.selectQuestProgressByUser(userId);
            if (rows == null || rows.isEmpty()) {
                return Map.of();
            }
            Map<Long, QuestStats> map = new HashMap<>();
            for (Map<String, Object> row : rows) {
                if (row == null) {
                    continue;
                }
                Long fileId = toLong(row.get("fileId"));
                if (fileId == null) {
                    continue;
                }
                map.put(fileId, new QuestStats(
                        toInt(row.get("recordCount")),
                        toInt(row.get("answeredCount")),
                        toInt(row.get("dueCount")),
                        toInt(row.get("masteredCount"))
                ));
            }
            return map;
        } catch (DataAccessException e) {
            log.warn("加载图谱任务书进度降级: {}", e.getClass().getSimpleName());
            return Map.of();
        }
    }

    private boolean isReviewScheduleAvailable() {
        if (learningReviewScheduleMapper == null) {
            return false;
        }
        try {
            return learningReviewScheduleMapper.schemaAvailable();
        } catch (DataAccessException e) {
            log.warn("加载图谱 SM-2 调度降级为 24h 口径: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    private boolean isWaypointAvailable() {
        if (waypointMapper == null) {
            return false;
        }
        try {
            return waypointMapper.schemaAvailable();
        } catch (DataAccessException e) {
            log.warn("加载图谱自定义跳转点降级: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    private List<WaypointVO> loadUserWaypoints(Long userId) {
        try {
            List<WaypointVO> list = waypointMapper.selectByUser(userId, null, null, null, null);
            return list == null ? List.of() : list;
        } catch (DataAccessException e) {
            log.warn("加载图谱自定义跳转点降级: {}", e.getClass().getSimpleName());
            return List.of();
        }
    }

    private Map<Long, Integer> loadWaypointCountMap(
            java.util.function.Supplier<List<Map<String, Object>>> supplier,
            String idKey) {
        try {
            List<Map<String, Object>> rows = supplier.get();
            if (rows == null || rows.isEmpty()) {
                return null;
            }
            Map<Long, Integer> map = new HashMap<>();
            for (Map<String, Object> row : rows) {
                if (row == null) {
                    continue;
                }
                Long id = toLong(row.get(idKey));
                if (id != null) {
                    map.put(id, toInt(row.get("cnt")));
                }
            }
            return map;
        } catch (DataAccessException e) {
            log.warn("加载图谱跳转点计数降级: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    private static Map<Long, Integer> countWaypointsFromList(
            List<WaypointVO> waypoints,
            java.util.function.Function<WaypointVO, Long> keyExtractor) {
        Map<Long, Integer> counts = new HashMap<>();
        for (WaypointVO wp : waypoints) {
            if (wp == null) {
                continue;
            }
            Long key = keyExtractor.apply(wp);
            if (key != null) {
                counts.merge(key, 1, Integer::sum);
            }
        }
        return counts;
    }

    private List<GraphVO.EdgeVO> buildWaypointEdges(List<WaypointVO> waypoints, Set<Long> ownedFileIds) {
        if (waypoints == null || waypoints.isEmpty()) {
            return List.of();
        }
        List<GraphVO.EdgeVO> result = new ArrayList<>();
        Set<String> seenPairs = new HashSet<>();
        for (WaypointVO wp : waypoints) {
            if (wp == null || wp.getFileId() == null || wp.getTargetFileId() == null) {
                continue;
            }
            if (wp.getFileId().equals(wp.getTargetFileId())) {
                continue;
            }
            if (!ownedFileIds.contains(wp.getFileId()) || !ownedFileIds.contains(wp.getTargetFileId())) {
                continue;
            }
            String pairKey = wp.getFileId() + "->" + wp.getTargetFileId() + ":" + wp.getId();
            if (!seenPairs.add(pairKey)) {
                continue;
            }
            GraphVO.EdgeVO edge = new GraphVO.EdgeVO();
            edge.setSource("f-" + wp.getFileId());
            edge.setTarget("f-" + wp.getTargetFileId());
            edge.setType("waypoint");
            edge.setWeight(1.0);
            String label = (wp.getTitle() == null ? "" : wp.getTitle())
                    + (wp.getTargetTitle() != null ? " → " + wp.getTargetTitle() : "");
            edge.setLabel(label);
            edge.setSourceWaypointId(wp.getId());
            edge.setTargetWaypointId(wp.getTargetWaypointId());
            edge.setSourceTitle(wp.getTitle());
            edge.setSourceExcerpt(wp.getExcerpt());
            edge.setTargetTitle(wp.getTargetTitle());
            edge.setTargetExcerpt(wp.getTargetExcerpt());
            result.add(edge);
        }
        return result;
    }

    private static Long toLong(Object val) {
        if (val instanceof Number n) return n.longValue();
        return null;
    }

    private static int toInt(Object val) {
        if (val instanceof Number n) return n.intValue();
        return 0;
    }

    /**
     * 相似边:文件级 embedding 余弦相似,每个文件取 top-K 且过阈值,对去重(无向边只出一次)。
     * embedding 失败降级为空列表(图仍可渲染,只是少了相似边)。
     */
    private List<GraphVO.EdgeVO> buildSimilarEdges(List<FileEntity> files) {
        if (files.size() < 2) {
            return List.of();
        }
        List<String> texts = new ArrayList<>(files.size());
        for (FileEntity f : files) {
            texts.add(buildEmbedText(f));
        }

        List<float[]> vectors = new ArrayList<>(files.size());
        try {
            // 分批调用:DashScope 单请求上限 25 条,超限整包被拒(9/21 线上实测)
            for (int start = 0; start < texts.size(); start += EMBED_BATCH_SIZE) {
                List<String> batch = texts.subList(start, Math.min(start + EMBED_BATCH_SIZE, texts.size()));
                vectors.addAll(embeddingService.embedBatch(batch));
            }
        } catch (Exception e) {
            log.warn("知识图谱相似边 embedding 失败,降级为仅结构边: {}", e.getMessage());
            return List.of();
        }
        if (vectors == null || vectors.size() != files.size()) {
            log.warn("知识图谱 embedding 返回数量不符: files={}, vectors={}",
                    files.size(), vectors == null ? 0 : vectors.size());
            return List.of();
        }

        // 每个 i 的 top-K 邻居(i<j 的 pairKey 去重,无向边只出一次)
        List<GraphVO.EdgeVO> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < files.size(); i++) {
            // 收集 i 与所有其他文件的相似度,过阈值后按相似度降序取 top-K
            Map<Integer, Double> simByIdx = new HashMap<>();
            for (int j = 0; j < files.size(); j++) {
                if (i != j) {
                    double sim = cosine(vectors.get(i), vectors.get(j));
                    if (sim >= SIM_THRESHOLD) {
                        simByIdx.put(j, sim);
                    }
                }
            }
            List<Integer> top = simByIdx.entrySet().stream()
                    .sorted(Map.Entry.<Integer, Double>comparingByValue().reversed())
                    .limit(TOP_K_NEIGHBORS)
                    .map(Map.Entry::getKey)
                    .toList();
            for (int j : top) {
                String key = i < j ? i + ":" + j : j + ":" + i;
                if (!seen.add(key)) {
                    continue;
                }
                GraphVO.EdgeVO edge = new GraphVO.EdgeVO();
                edge.setSource("f-" + files.get(i).getId());
                edge.setTarget("f-" + files.get(j).getId());
                edge.setType("similar");
                edge.setWeight(simByIdx.get(j));
                result.add(edge);
            }
        }
        return result;
    }

    /**
     * 文件级 embedding 文本 = 文件名 + 首切片(按 chunkIndex 取最早一段,截断控成本)。
     * 首切片比文件名有区分度得多(同名/相似名文件也能靠内容分开)。
     */
    private String buildEmbedText(FileEntity f) {
        StringBuilder sb = new StringBuilder(f.getFileName() == null ? "" : f.getFileName());
        List<ChunkEntity> chunks = chunkMapper.selectByFileId(f.getId());
        if (chunks != null && !chunks.isEmpty()) {
            String first = chunks.stream()
                    .min(Comparator.comparingInt(ChunkEntity::getChunkIndex))
                    .map(ChunkEntity::getContent)
                    .orElse("");
            if (first != null && first.length() > EMBED_TEXT_MAX_LEN) {
                first = first.substring(0, EMBED_TEXT_MAX_LEN);
            }
            if (first != null && !first.isBlank()) {
                sb.append('\n').append(first);
            }
        }
        String text = sb.toString().trim();
        // embedding 要求非空:极端情况(无名无切片)退化为 id 占位
        return text.isEmpty() ? String.valueOf(f.getId()) : text;
    }

    /** 余弦相似度;零向量返回 0(不参与建边)。public 供单测直接验证数学正确性(维度无关) */
    public static double cosine(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length || a.length == 0) {
            return 0;
        }
        double dot = 0, normA = 0, normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
            normA += (double) a[i] * a[i];
            normB += (double) b[i] * b[i];
        }
        if (normA == 0 || normB == 0) {
            return 0;
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }
}
