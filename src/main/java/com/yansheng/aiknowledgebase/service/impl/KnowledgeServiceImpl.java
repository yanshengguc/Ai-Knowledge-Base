package com.yansheng.aiknowledgebase.service.impl;

import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.exception.IndexingFailureException;
import com.yansheng.aiknowledgebase.service.FileOperationClaims;
import com.yansheng.aiknowledgebase.common.RedisKey;
import com.yansheng.aiknowledgebase.dto.KnowledgeAddDTO;
import com.yansheng.aiknowledgebase.dto.KnowledgeUpdateDTO;
import com.yansheng.aiknowledgebase.entity.ChunkEntity;
import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.entity.FileStatus;
import com.yansheng.aiknowledgebase.entity.KnowledgeEntity;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.KnowledgeMapper;
import com.yansheng.aiknowledgebase.mapper.LearningAttemptMapper;
import com.yansheng.aiknowledgebase.mapper.LearningRecordMapper;
import com.yansheng.aiknowledgebase.mapper.LearningReviewScheduleMapper;
import com.yansheng.aiknowledgebase.mapper.WaypointMapper;
import com.yansheng.aiknowledgebase.service.DocumentService;
import com.yansheng.aiknowledgebase.service.KnowledgeService;
import com.yansheng.aiknowledgebase.service.RetrievalService;
import com.yansheng.aiknowledgebase.service.VectorStoreService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.KnowledgeDetailVO;
import com.yansheng.aiknowledgebase.vo.KnowledgePageVO;
import com.yansheng.aiknowledgebase.vo.KnowledgeVO;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Slf4j
@Service
public class KnowledgeServiceImpl implements KnowledgeService {

    private final KnowledgeMapper knowledgeMapper;
    private final FileMapper fileMapper;
    private final ChunkMapper chunkMapper;
    private final VectorStoreService vectorStoreService;
    private final DocumentService documentService;
    private RetrievalService retrievalService;

    private FileOperationClaims fileOperations;
    private WaypointMapper waypointMapper;
    private LearningRecordMapper learningRecordMapper;
    private LearningAttemptMapper learningAttemptMapper;
    private LearningReviewScheduleMapper learningReviewScheduleMapper;
    @Autowired public void setFileOperations(FileOperationClaims claims) { this.fileOperations=claims; }
    @Autowired(required = false) public void setWaypointMapper(WaypointMapper waypointMapper) { this.waypointMapper = waypointMapper; }
    @Autowired(required = false) public void setLearningRecordMapper(LearningRecordMapper learningRecordMapper) { this.learningRecordMapper = learningRecordMapper; }
    @Autowired(required = false) public void setLearningAttemptMapper(LearningAttemptMapper learningAttemptMapper) { this.learningAttemptMapper = learningAttemptMapper; }
    @Autowired(required = false) public void setLearningReviewScheduleMapper(LearningReviewScheduleMapper learningReviewScheduleMapper) { this.learningReviewScheduleMapper = learningReviewScheduleMapper; }
    /** Required in Spring; preserves the existing constructor for standalone callers. */
    @Autowired
    public void setRetrievalService(RetrievalService retrievalService) {
        this.retrievalService = retrievalService;
    }
    @Getter
    private final RedisTemplate<String, Object> redisTemplate;
    private final Random random = new Random();
    private static final String UNLOCK_SCRIPT = "if redis.call('get', KEYS[1]) == ARGV[1] " +
            "then " +
            "return redis.call('del', KEYS[1]) " +
            "else " +
            "return 0 " +
            "end";

    /** B-104 分页护栏:与管理端 admin/users 口径一致(默认 10 / 上限 50) */
    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 50;
    /** MySQL TEXT 最大 65,535 UTF-8 字节 */
    private static final int MAX_CONTENT_UTF8_BYTES = 65535;

    public KnowledgeServiceImpl(KnowledgeMapper knowledgeMapper, FileMapper fileMapper, ChunkMapper chunkMapper,
                                VectorStoreService vectorStoreService,
                                DocumentService documentService,
                                RedisTemplate<String, Object> redisTemplate) {

        this.knowledgeMapper = knowledgeMapper;
        this.fileMapper = fileMapper;
        this.fileOperations = new FileOperationClaims(fileMapper,null);
        this.chunkMapper = chunkMapper;
        this.vectorStoreService = vectorStoreService;
        this.documentService = documentService;
        this.redisTemplate = redisTemplate;

    }



    private Long requireUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null || userId <= 0) {
            throw new BusinessException("权限不足");
        }
        return userId;
    }

    @Override
    public List<KnowledgeVO> getKnowledgeList() {
        Long userId = requireUserId();
        // 只返回当前用户自己的知识(修复越权:此前 selectAll 返回全部用户的知识)
        List<KnowledgeEntity> knowledgeList = knowledgeMapper.selectByUserId(userId);
        if (knowledgeList == null || knowledgeList.isEmpty()) {
            return List.of();
        }
        List<KnowledgeVO> result = new ArrayList<>();
        for (KnowledgeEntity knowledgeEntity : knowledgeList) {
            result.add(toVO(knowledgeEntity));
        }
        return result;
    }

    /**
     * B-104 服务端分页:按当前用户 + 关键词(title/content) + 分类过滤,返回一页。
     * 分页参数护栏与 admin/users 一致:page 下限 1,size 默认 10 / 上限 50。
     */
    @Override
    public KnowledgePageVO getKnowledgePage(int page, int size, String keyword, String category) {
        Long userId = requireUserId();
        int safePage = Math.max(page, 1);
        int safeSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
        String safeKeyword = keyword == null || keyword.isBlank() ? null : keyword.trim();
        String safeCategory = category == null || category.isBlank() ? null : category.trim();

        KnowledgePageVO pageVO = new KnowledgePageVO();
        pageVO.setPage(safePage);
        pageVO.setSize(safeSize);
        pageVO.setTotal(knowledgeMapper.countPageByUserId(userId, safeKeyword, safeCategory));
        List<KnowledgeVO> list = new ArrayList<>();
        List<KnowledgeEntity> entities = knowledgeMapper.selectPageByUserId(userId, safeKeyword, safeCategory,
                safeSize, (long) (safePage - 1) * safeSize);
        if (entities != null) {
            for (KnowledgeEntity entity : entities) {
                list.add(toVO(entity));
            }
            enrichKnowledgeCards(userId, list);
        }
        pageVO.setList(list);
        return pageVO;
    }

    /** 书目卡片聚合元信息(文件数/自定义跳转点数/任务书进度),失败时静默降级不阻断主列表 */
    private void enrichKnowledgeCards(Long userId, List<KnowledgeVO> list) {
        if (list == null || list.isEmpty()) {
            return;
        }
        Map<Long, Integer> fileCounts = safeCountMap(() -> knowledgeMapper.countFilesByKnowledgeForUser(userId), "knowledgeId", "cnt");
        Map<Long, Integer> waypointCounts = Map.of();
        if (waypointMapper != null) {
            waypointCounts = safeCountMap(() -> waypointMapper.schemaAvailable()
                    ? waypointMapper.countByKnowledgeForUser(userId) : List.of(), "knowledgeId", "cnt");
        }
        Map<Long, Integer> questTotals = new HashMap<>();
        Map<Long, Integer> questMastered = new HashMap<>();
        if (learningRecordMapper != null) {
            try {
                if (learningRecordMapper.schemaAvailable()
                        && (learningAttemptMapper == null || learningAttemptMapper.schemaAvailable())) {
                    List<Map<String, Object>> rows = isReviewScheduleAvailable()
                            ? learningRecordMapper.selectQuestProgressWithScheduleByUser(userId)
                            : learningRecordMapper.selectQuestProgressByUser(userId);
                    if (rows != null) {
                        for (Map<String, Object> row : rows) {
                            if (row == null) continue;
                            Object kidObj = row.get("knowledgeId");
                            if (!(kidObj instanceof Number kn)) continue;
                            long kid = kn.longValue();
                            int rec = row.get("recordCount") instanceof Number n ? n.intValue() : 0;
                            int mas = row.get("masteredCount") instanceof Number n ? n.intValue() : 0;
                            questTotals.merge(kid, rec, Integer::sum);
                            questMastered.merge(kid, mas, Integer::sum);
                        }
                    }
                }
            } catch (Exception e) {
                log.debug("书目卡片任务书进度聚合降级: {}", e.getMessage());
            }
        }
        for (KnowledgeVO vo : list) {
            if (vo == null) continue;
            Long kid = vo.getId();
            if (kid == null) continue;
            vo.setFileCount(fileCounts.getOrDefault(kid, 0));
            vo.setWaypointCount(waypointCounts.getOrDefault(kid, 0));
            vo.setQuestTotal(questTotals.getOrDefault(kid, 0));
            vo.setQuestMastered(questMastered.getOrDefault(kid, 0));
        }
    }

    private boolean isReviewScheduleAvailable() {
        if (learningReviewScheduleMapper == null) {
            return false;
        }
        try {
            return learningReviewScheduleMapper.schemaAvailable();
        } catch (Exception e) {
            log.debug("SM-2 复习调度不可用，书目卡片进度降级为 24h 口径: {}", e.getMessage());
            return false;
        }
    }

    private Map<Long, Integer> safeCountMap(java.util.function.Supplier<List<Map<String, Object>>> supplier,
                                            String keyCol, String valCol) {
        try {
            List<Map<String, Object>> rows = supplier.get();
            if (rows == null || rows.isEmpty()) return Map.of();
            Map<Long, Integer> result = new HashMap<>();
            for (Map<String, Object> row : rows) {
                if (row == null) continue;
                Object k = row.get(keyCol);
                Object v = row.get(valCol);
                if (k instanceof Number kn && v instanceof Number vn) {
                    result.put(kn.longValue(), vn.intValue());
                }
            }
            return result;
        } catch (Exception e) {
            log.debug("书目卡片计数聚合降级: {}", e.getMessage());
            return Map.of();
        }
    }

    /** B-130 分类下拉候选:当前用户去重非空分类(无分类时返回空列表,前端降级为无选项) */
    @Override
    public List<String> getCategories() {
        Long userId = requireUserId();
        List<String> categories = knowledgeMapper.selectDistinctCategoriesByUserId(userId);
        return categories == null ? List.of() : categories;
    }

    /** 知识实体 -> VO(列表与分页共用同一映射口径,避免两处漂移) */
    private KnowledgeVO toVO(KnowledgeEntity knowledgeEntity) {
        KnowledgeVO knowledgeVO = new KnowledgeVO();
        knowledgeVO.setId(knowledgeEntity.getId());
        knowledgeVO.setTitle(knowledgeEntity.getTitle());
        knowledgeVO.setCategory(knowledgeEntity.getCategory());
        knowledgeVO.setAuthor(knowledgeEntity.getAuthor());
        knowledgeVO.setCreateTime(knowledgeEntity.getCreateTime());
        knowledgeVO.setUpdateTime(knowledgeEntity.getUpdateTime());
        return knowledgeVO;
    }

    @Override
    public KnowledgeDetailVO getKnowledgeById(Long id) throws InterruptedException {

        String key = RedisKey.knowledge(id);

        KnowledgeDetailVO cached = readCache(key);
        if (cached != null) {
            log.info("走缓存");
            return cached;
        }

        String lockKey = "lock:" + key;
        String lockValue = UUID.randomUUID().toString();
        Boolean success;
        try {
            success = redisTemplate.opsForValue().setIfAbsent(
                    lockKey,
                    lockValue,
                    10,
                    TimeUnit.SECONDS
            );
        } catch (Exception e) {
            // Redis 仅用于缓存与互斥锁,不可用时直接回源,不能阻断知识详情和权限校验。
            log.warn("Redis锁不可用,降级直查数据库: id={}, error={}", id, e.getMessage());
            KnowledgeDetailVO degraded = loadFromDb(id);
            if (degraded == null) {
                throw new BusinessException("不存在");
            }
            return degraded;
        }

        if (Boolean.TRUE.equals(success)) {
            try {
                // 双重检查:等锁期间缓存可能已被其他线程写入
                cached = readCache(key);
                if (cached != null) {
                    log.info("走缓存");
                    return cached;
                }
                log.info("走MYSQL");
                KnowledgeDetailVO vo = loadFromDb(id);
                if (vo == null) {
                    try {
                        redisTemplate.opsForValue().set(key, "NULL", 5, TimeUnit.MINUTES);
                    } catch (Exception e) {
                        log.warn("Redis写入异常");
                    }
                    throw new BusinessException("不存在");
                }
                try {
                    redisTemplate.opsForValue().set(key, vo, 31 + random.nextInt(5), TimeUnit.MINUTES);
                } catch (Exception e) {
                    log.warn("Redis写入异常");
                }

                return vo;

            } finally {
                try {
                    redisTemplate.execute(
                            new DefaultRedisScript<>(UNLOCK_SCRIPT, Long.class),
                            Collections.singletonList(lockKey),
                            lockValue
                    );
                } catch (Exception e) {
                    log.warn("Redis锁释放失败,不影响本次知识读取: id={}, error={}", id, e.getMessage());
                }
            }
        } else {
            log.info("等待锁: id={}", id);
            Thread.sleep(100);
            for (int i = 1; i <= 3; i++) {
                Thread.sleep(100);
                // 等锁重试同样要走哨兵判断 + 归属校验(readCache 统一入口)
                KnowledgeDetailVO waited = readCache(key);
                if (waited != null) {
                    log.info("等锁后命中缓存: id={}, attempt={}/3", id, i);
                    return waited;
                }
                log.debug("等锁重试: id={}, attempt={}/3", id, i);
            }
            /*
             * 降级:等锁 ~400ms 仍未拿到缓存(持锁线程可能异常或慢查询)。
             * 互斥锁是防击穿手段,不是正确性依赖——宁可极少数请求直查 DB,
             * 不能让用户拿到"系统繁忙"。降级不写缓存,避免与持锁线程写回互相覆盖。
             */
            log.warn("锁等待超时,降级直查数据库: id={}", id);
            KnowledgeDetailVO degraded = loadFromDb(id);
            if (degraded == null) {
                throw new BusinessException("不存在");
            }
            return degraded;
        }
    }

    /**
     * 回源查库(不带缓存写入,调用方自行决定是否写缓存)。
     * 返回 null 表示不存在;归属校验不通过直接抛权限不足。
     */
    private KnowledgeDetailVO loadFromDb(Long id) {
        KnowledgeEntity entity = knowledgeMapper.selectById(id);
        if (entity == null) {
            return null;
        }
        KnowledgeDetailVO vo = new KnowledgeDetailVO();
        vo.setId(entity.getId());
        vo.setUserId(entity.getUserId());
        vo.setTitle(entity.getTitle());
        vo.setCategory(entity.getCategory());
        vo.setContent(entity.getContent());
        vo.setAuthor(entity.getAuthor());
        vo.setCreateTime(entity.getCreateTime());
        vo.setUpdateTime(entity.getUpdateTime());
        // 归属校验(修复越权:同时校验真实 userId 与用户名,防同用户名删号重建后的旧 JWT 越权)
        UserEntity userEntity = UserContext.get();
        Long ownerId = UserContext.getUserId();
        if (userEntity == null || ownerId == null || ownerId <= 0 || userEntity.getUsername() == null
                || !ownerId.equals(entity.getUserId())
                || !userEntity.getUsername().equals(vo.getAuthor())) {
            throw new BusinessException("权限不足");
        }
        return vo;
    }

    /**
     * 统一的缓存读取:NULL 哨兵判断 + 归属校验,返回 null 表示未命中需回源。
     * 所有读缓存路径必须收敛到这里,防止某条并发分支漏掉归属校验或误强转哨兵。
     */
    private KnowledgeDetailVO readCache(String key) {
        Object obj;
        try {
            obj = redisTemplate.opsForValue().get(key);
            log.debug("Redis查询: {}", obj);
        } catch (Exception e) {
            log.warn("Redis异常: {}", e.getMessage());
            return null;
        }
        if ("NULL".equals(obj)) {
            throw new BusinessException("不存在");
        }
        if (obj == null) {
            return null;
        }
        // 归属校验(修复越权:知道 id 即可查看任意知识;同时校验真实 userId 与用户名)
        KnowledgeDetailVO cachedVO = (KnowledgeDetailVO) obj;
        UserEntity userEntity = UserContext.get();
        Long ownerId = UserContext.getUserId();
        if (userEntity == null || ownerId == null || ownerId <= 0 || userEntity.getUsername() == null) {
            throw new BusinessException("权限不足");
        }
        // 兼容升级前未携带 userId 的历史缓存:回源查库并按真实 user_id 校验
        if (cachedVO.getUserId() == null) {
            return null;
        }
        if (!ownerId.equals(cachedVO.getUserId())
                || !userEntity.getUsername().equals(cachedVO.getAuthor())) {
            throw new BusinessException("权限不足");
        }
        return cachedVO;
    }

    @Override
    public void addKnowledge(KnowledgeAddDTO dto) {
        // 参数校验:防"POST /knowledge {action:list}"这类非法请求写脏数据(空知识)
        if (dto == null || dto.getTitle() == null || dto.getTitle().trim().isEmpty()) {
            throw new BusinessException("标题不能为空");
        }
        if (dto.getContent() == null || dto.getContent().trim().isEmpty()) {
            throw new BusinessException("内容不能为空");
        }
        validateContentLength(dto.getContent());
        String title = sanitizeTitle(dto.getTitle());
        if (title.isEmpty()) {
            throw new BusinessException("标题不能为空");
        }
        UserEntity userEntity = UserContext.get();
        Long userId = UserContext.getUserId();
        if (userEntity == null || userId == null || userId <= 0 || userEntity.getUsername() == null) {
            throw new BusinessException("权限不足");
        }
        KnowledgeEntity knowledgeEntity = new KnowledgeEntity();
        knowledgeEntity.setTitle(title);
        knowledgeEntity.setCategory(dto.getCategory());
        knowledgeEntity.setAuthor(userEntity.getUsername());
        knowledgeEntity.setContent(dto.getContent());
        LocalDateTime now = LocalDateTime.now();
        knowledgeEntity.setCreateTime(now);
        knowledgeEntity.setUpdateTime(now);
        knowledgeEntity.setUserId(userId);
        knowledgeMapper.insert(knowledgeEntity);

    }

    @Override
    public void updateKnowledge(Long id, KnowledgeUpdateDTO dto) {
        if (dto == null || dto.getTitle() == null || dto.getTitle().trim().isEmpty()) {
            throw new BusinessException("标题不能为空");
        }
        if (dto.getContent() == null || dto.getContent().trim().isEmpty()) {
            throw new BusinessException("内容不能为空");
        }
        validateContentLength(dto.getContent());
        String title = sanitizeTitle(dto.getTitle());
        if (title.isEmpty()) {
            throw new BusinessException("标题不能为空");
        }

        KnowledgeEntity knowledgeEntity = knowledgeMapper.selectById(id);

        UserEntity userEntity = UserContext.get();
        Long ownerId = UserContext.getUserId();
        if (knowledgeEntity == null) {
            throw new BusinessException("不存在");
        } else if (userEntity == null || ownerId == null || ownerId <= 0 || userEntity.getUsername() == null
                || !ownerId.equals(knowledgeEntity.getUserId())
                || !userEntity.getUsername().equals(knowledgeEntity.getAuthor())) {
            throw new BusinessException("权限不足");
        } else {
            knowledgeEntity.setTitle(title);
            knowledgeEntity.setCategory(dto.getCategory());
            knowledgeEntity.setContent(dto.getContent());
            LocalDateTime now = LocalDateTime.now();
            knowledgeEntity.setUpdateTime(now);
        }
        int rows = knowledgeMapper.update(knowledgeEntity);
        if (rows <= 0) {
            throw new BusinessException("修改失败");
        }
        String key = RedisKey.knowledge(id);
        try {
            redisTemplate.delete(key);
        } catch (Exception e) {
            log.warn("Redis缓存删除失败,不影响知识更新: id={}, error={}", id, e.getMessage());
        }
    }

    @Override
    public void deleteKnowledge(Long id) {
        KnowledgeEntity knowledgeEntity = knowledgeMapper.selectById(id);
        UserEntity userEntity = UserContext.get();
        Long ownerId = UserContext.getUserId();
        if(knowledgeEntity ==null){
            throw new BusinessException("不存在");
        }else if (ownerId == null || userEntity == null || userEntity.getUsername() == null
                || !ownerId.equals(knowledgeEntity.getUserId())
                || !userEntity.getUsername().equals(knowledgeEntity.getAuthor())){
            throw new BusinessException("权限不足");
        }
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new BusinessException("请在当前事务结束后重试知识库删除");
        }
        List<FileEntity> files = fileMapper.selectFileByKnowledgeId(id);
        if (files.stream().anyMatch(file -> FileStatus.PROCESSING.name().equals(file.getStatus()))) {
            throw new BusinessException("知识库有文件处理中,完成后才能删除");
        }
        FileOperationClaims.Claim claim=fileOperations.claimKnowledgeCleanup(files.stream().map(FileEntity::getId).toList(),id);
        try {
            // 全部目标向量确认清空后，才开始本地级联；失败保留全部原ID供重试。
            if (claim.originals().stream().anyMatch(file -> !ownerId.equals(file.getUserId()))) {
                throw new BusinessException("权限不足");
            }
            for (FileEntity file : claim.originals()) {
                try {
                    vectorStoreService.deleteByFileId(file.getId());
                } catch (Exception cleanupError) {
                    log.error("知识库向量清理失败，保留全部本地资料，knowledgeId={}, fileId={}", id, file.getId(), cleanupError);
                    throw new BusinessException("向量清理未完成，本地资料保留，可稍后重试");
                }
            }
            fileOperations.finishKnowledgeCleanup(id, ownerId, claim, () -> {
                for (FileEntity file : claim.originals()) chunkMapper.deleteByFileId(file.getId());
                if (fileMapper.deleteByKnowledgeId(id) != claim.originals().size() || knowledgeMapper.delete(id) != 1) {
                    throw new BusinessException("本地删除未完成，请重试");
                }
            });
            String key= RedisKey.knowledge(id);
            try {
                redisTemplate.delete(key);
            } catch (Exception e) {
                log.warn("Redis缓存删除失败,不影响知识删除: id={}, error={}", id, e.getMessage());
            }
        } catch(RuntimeException e) {
            fileOperations.restore(claim); throw e;
        } finally {
            // 写入可能部分成功后抛错;空知识库没有检索来源,不推进版本。
            if (!files.isEmpty() && retrievalService != null) retrievalService.invalidate(knowledgeEntity.getUserId());
        }
    }

    @Override
    public void createNote(Long knowledgeId, String title, String content, String source) {
        // 写优先:笔记 = 特殊文件(不入 OSS),内容同步切片+向量化,写完立刻可检索
        if (title == null || title.trim().isEmpty()) {
            throw new BusinessException("笔记标题不能为空");
        }
        if (content == null || content.trim().isEmpty()) {
            throw new BusinessException("笔记内容不能为空");
        }
        String noteTitle = sanitizeTitle(title);
        if (noteTitle.isEmpty()) {
            throw new BusinessException("笔记标题不能为空");
        }
        String normalizedSource = (source == null || source.isBlank()) ? "manual" : source.trim();
        if (normalizedSource.length() > 233) {
            throw new BusinessException("笔记来源长度不能超过 233 个字符");
        }
        Long userId = UserContext.getUserId();
        KnowledgeEntity knowledge = knowledgeMapper.selectById(knowledgeId);
        if (knowledge == null) {
            throw new BusinessException("不存在");
        }
        if (userId == null || !userId.equals(knowledge.getUserId())) {
            throw new BusinessException("权限不足");
        }

        FileEntity note = new FileEntity();
        note.setUserId(userId);
        note.setKnowledgeId(knowledgeId);
        note.setFileName(noteTitle);
        // 来源编码进 fileType:普通笔记 text/markdown;AI 对话保存 text/markdown;source=ai-chat
        // (前端列表据此显示 AI 徽标;不额外加列,避免动表结构)
        note.setFileType("text/markdown;source=" + normalizedSource);
        note.setFileSize((long) content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        note.setFileUrl(null); // 笔记无 OSS 对象
        note.setStatus(FileStatus.PROCESSING.name());
        LocalDateTime now = LocalDateTime.now();
        note.setCreateTime(now);
        note.setUpdateTime(now);
        try {
            fileMapper.saveFile(note);
            // 同步索引:切片 → 保存 chunk → 批量向量化入库
            documentService.indexPlainText(note.getId(), content);
            fileOperations.updateStatus(note.getId(), FileStatus.SUCCESS.name(), null, null);
        } catch (RuntimeException e) {
            // chunks保留供BM25与后续重试使用；错误终态在重新抛出前持久化。
            if (note.getId() != null) {
                String reason = e.getMessage() == null ? "笔记索引失败" : e.getMessage();
                int points = reason.codePointCount(0, reason.length());
                if (points > 500) reason = reason.substring(0, reason.offsetByCodePoints(0, 500));
                try {
                    fileOperations.updateStatus(note.getId(), FileStatus.FAILED.name(), reason, e instanceof IndexingFailureException?"INDEX":"UNKNOWN");
                } catch (Exception statusError) {
                    log.error("笔记置FAILED失败，降级仅写状态，fileId={}", note.getId(), statusError);
                    try {
                        fileOperations.updateStatus(note.getId(), FileStatus.FAILED.name(), null, e instanceof IndexingFailureException?"INDEX":"UNKNOWN");
                    } catch (Exception fallbackError) {
                        log.error("笔记置FAILED完全失败，fileId={}", note.getId(), fallbackError);
                    }
                }
            }
            throw e;
        } finally {
            // 索引失败前可能已保存 chunk/向量,也必须使后续检索回源。
            if (retrievalService != null) retrievalService.invalidate(userId);
        }
        log.info("笔记创建并索引完成, noteFileId={}, knowledgeId={}, title={}",
                note.getId(), knowledgeId, title);
    }

    private void validateContentLength(String content) {
        if (content != null && content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_CONTENT_UTF8_BYTES) {
            throw new BusinessException("正文内容过长，请控制在 65535 字节以内");
        }
    }

    /**
     * 标题净化(XSS 纵深防御):剥离 HTML 标签后返回 trim 结果。
     * 标题是纯文本展示位(列表/详情/文件名),渲染端另有 DOMPurify,这里保证存储侧不带活性标签。
     */
    private String sanitizeTitle(String title) {
        if (title == null) {
            return "";
        }
        // script 块连内容一起删(只剥标签会留下 alert(1) 这类脚本文本),再剥其余标签
        return title.replaceAll("(?i)<script[^>]*>.*?</script>", "")
                .replaceAll("<[^>]*>", "")
                .trim();
    }

    @Override
    public String exportMarkdown() {
        // 数据主权:导出当前用户全部知识 + 文件/笔记清单
        Long userId = requireUserId();
        List<KnowledgeEntity> knowledges = knowledgeMapper.selectByUserId(userId);
        if (knowledges == null) {
            knowledges = List.of();
        }
        StringBuilder sb = new StringBuilder();
        sb.append("# 知识库导出\n\n");
        sb.append("- 导出时间: ").append(LocalDateTime.now()).append("\n");
        sb.append("- 知识条目数: ").append(knowledges.size()).append("\n\n");

        for (KnowledgeEntity k : knowledges) {
            sb.append("## ").append(k.getTitle()).append("\n\n");
            sb.append("**分类**: ").append(k.getCategory() == null ? "-" : k.getCategory())
                    .append(" | **作者**: ").append(k.getAuthor()).append("\n\n");
            if (k.getContent() != null && !k.getContent().isBlank()) {
                sb.append(k.getContent()).append("\n\n");
            }
            List<FileEntity> files = fileMapper.selectFileByKnowledgeId(k.getId());
            if (files != null && !files.isEmpty()) {
                sb.append("### 文件与笔记(").append(files.size()).append(")\n\n");
                for (FileEntity f : files) {
                    sb.append("- ").append(f.getFileName())
                            .append(" [").append(f.getStatus()).append("]");
                    if (f.getFileUrl() != null) {
                        sb.append(" <").append(f.getFileUrl()).append(">");
                    }
                    sb.append("\n");
                    // 笔记正文:内容就在 MySQL(切片),导出带上——数据主权不只清单,还要拿得走内容
                    if (isNote(f) && FileStatus.SUCCESS.name().equals(f.getStatus())) {
                        String noteContent = readNoteContent(f.getId());
                        if (!noteContent.isBlank()) {
                            sb.append("\n").append(indentBlockquote(noteContent)).append("\n\n");
                        }
                    }
                }
                sb.append("\n");
            }
        }
        sb.append("---\n*由 Ai-Knowledge-Base 导出*");
        return sb.toString();
    }

    private boolean isNote(FileEntity f) {
        String type = f.getFileType();
        return type != null && type.startsWith("text/markdown");
    }

    /** 笔记正文 = 该文件全部切片按序拼接(笔记经 indexPlainText 落库,内容只在 chunk 表) */
    private String readNoteContent(Long fileId) {
        List<ChunkEntity> chunks = chunkMapper.selectByFileId(fileId);
        if (chunks == null || chunks.isEmpty()) {
            return "";
        }
        return chunks.stream()
                .sorted(Comparator.comparingInt(ChunkEntity::getChunkIndex))
                .map(ChunkEntity::getContent)
                .collect(Collectors.joining("\n"));
    }

    /** 笔记正文缩进为引用块:与文件清单行视觉区分,导出的 md 仍是一份合法 Markdown */
    private String indentBlockquote(String content) {
        return Arrays.stream(content.strip().split("\n", -1))
                .map(line -> "> " + line)
                .collect(Collectors.joining("\n"));
    }


}
