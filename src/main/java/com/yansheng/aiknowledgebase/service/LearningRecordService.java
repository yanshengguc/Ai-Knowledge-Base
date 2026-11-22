package com.yansheng.aiknowledgebase.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.yansheng.aiknowledgebase.entity.LearningRecordEntity;
import com.yansheng.aiknowledgebase.entity.SearchResult;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.ChunkMapper;
import com.yansheng.aiknowledgebase.mapper.LearningRecordMapper;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningRecordStatusVO;
import com.yansheng.aiknowledgebase.vo.LearningRecordVO;
import com.yansheng.aiknowledgebase.vo.LearningSelfCheckVO;
import com.yansheng.aiknowledgebase.vo.LearningQuestionDraftVO;
import com.yansheng.aiknowledgebase.vo.LearningSourceVO;
import com.yansheng.aiknowledgebase.vo.OutlineNodeDetailVO;
import com.yansheng.aiknowledgebase.vo.OutlineSourceChunkVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Optional durable facts, without correctness scores or claimed independent mastery. */
@Service
@Slf4j
public class LearningRecordService {
    private static final String PROMPT_VERSION = "chapter-self-check-v2";
    private final LearningRecordMapper records;
    private final LearningSelfCheckService questions;
    private final OutlineIndexService outlines;
    private final ChunkMapper chunks;
    private final ObjectMapper json;
    private final boolean enabled;
    private final String model;
    private final LearningCriteriaService criteria;

    public LearningRecordService(LearningRecordMapper records, LearningSelfCheckService questions,
                                 OutlineIndexService outlines, ChunkMapper chunks, ObjectMapper json,
                                 @Value("${learning.records.enabled:false}") boolean enabled,
                                 @Value("${spring.ai.openai.chat.options.model:unknown}") String model,
                                 LearningCriteriaService criteria) {
        this.records = records;
        this.questions = questions;
        this.outlines = outlines;
        this.chunks = chunks;
        this.json = json;
        this.enabled = enabled;
        this.model = model;
        this.criteria = criteria;
    }

    public LearningRecordStatusVO status() {
        requireUser();
        if (!enabled) return new LearningRecordStatusVO(false, false);
        try {
            return new LearningRecordStatusVO(true, records.schemaAvailable());
        } catch (DataAccessException failure) {
            log.warn("学习记录结构不可用: {}", failure.getClass().getSimpleName());
            return new LearningRecordStatusVO(true, false);
        }
    }

    public void requireAvailable() {
        if (!status().isAvailable()) {
            throw new BusinessException("学习记录尚未启用，请先完成独立数据库迁移和配置");
        }
    }

    public LearningRecordVO create(Long nodeId) {
        requireAvailable();
        requireId(nodeId);
        Long userId = requireUser();
        // Never hold a DB transaction across the paid model call.
        boolean withCriteria = criteria.isEnabled();
        if (withCriteria) criteria.requireAvailable();
        LearningSelfCheckVO generated = withCriteria ? questions.generateWithCriteria(nodeId) : questions.generate(nodeId);
        List<LearningSourceVO> sources = snapshot(generated.getFileId(), generated.getSources());
        LearningRecordEntity record = new LearningRecordEntity();
        record.setUserId(userId);
        record.setFileId(generated.getFileId());
        record.setOriginalNodeId(nodeId);
        record.setChapterTitle(generated.getTitle());
        record.setQuestion(generated.getQuestion());
        record.setReferenceAnswer(generated.getReferenceAnswer());
        record.setSourcesSnapshot(serialize(sources));
        record.setSourceHash(aggregateHash(sources));
        record.setReferenceRevealed(false);
        record.setPromptVersion(withCriteria ? LearningCriteriaService.PROMPT_VERSION : PROMPT_VERSION);
        record.setGenerationModel(model);
        record.setGeneratedAt(LocalDateTime.now());
        // Re-read ownership/node/chunks after generation, before any persistence.
        if (!isCurrent(record, sources)) {
            throw new BusinessException("资料在出题期间发生变化，未保存练习，请刷新后重试");
        }
        try {
            if (withCriteria) {
                criteria.persistRecord(record, ((LearningQuestionDraftVO) generated).getCriteria(), sources);
            } else if (records.insert(record) != 1 || record.getId() == null) {
                throw new BusinessException("未能保存练习，请刷新后重试");
            }
        } catch (DataAccessException failure) {
            throw new BusinessException("练习保存失败，请稍后重试");
        }
        return toVO(record, sources, "current");
    }

    public LearningRecordVO get(Long id) {
        requireAvailable();
        return toVO(requireRecord(id));
    }

    public LearningRecordVO saveAnswer(Long id, String answer) {
        requireAvailable();
        if (answer == null || answer.isBlank() || answer.length() > 4000) {
            throw new BusinessException("回答不能为空且最多 4000 字");
        }
        LearningRecordEntity record = requireRecord(id);
        if (record.getAnswer() != null) {
            if (record.getAnswer().equals(answer)) return toVO(record);
            throw new BusinessException("本次回答已保存，不能覆盖原答；请开始新的练习");
        }
        try {
            records.saveAnswer(id, requireUser(), answer);
        } catch (DataAccessException failure) {
            throw new BusinessException("回答保存失败，请保留原答并重试");
        }
        // Conditional SQL captures reference_revealed and forbids overwriting a racing answer.
        LearningRecordEntity saved = requireRecord(id);
        if (!answer.equals(saved.getAnswer())) {
            throw new BusinessException("已有另一份回答保存成功，本次未覆盖，请刷新查看");
        }
        return toVO(saved);
    }

    public LearningRecordVO reveal(Long id) {
        requireAvailable();
        LearningRecordEntity record = requireRecord(id);
        if (!Boolean.TRUE.equals(record.getReferenceRevealed())) {
            try {
                records.reveal(id, requireUser());
            } catch (DataAccessException failure) {
                throw new BusinessException("未能记录查看参考解释，请重试");
            }
            record = requireRecord(id);
        }
        if (!Boolean.TRUE.equals(record.getReferenceRevealed())) {
            throw new BusinessException("未能记录查看参考解释，请重试");
        }
        return toVO(record);
    }

    public List<LearningRecordVO> list(Long fileId) {
        requireAvailable();
        if (fileId != null) requireId(fileId);
        List<LearningRecordEntity> found = records.selectRecent(requireUser(), fileId);
        if (found == null) return List.of();
        List<LearningRecordVO> result = new ArrayList<>();
        for (LearningRecordEntity record : found) {
            if (!requireUser().equals(record.getUserId())) throw inaccessible();
            result.add(toVO(record));
        }
        return result;
    }

    public void delete(Long id) {
        requireAvailable();
        requireId(id);
        if (records.delete(id, requireUser()) != 1) throw inaccessible();
    }

    private Long requireUser() {
        Long userId = UserContext.getUserId();
        if (userId == null || UserContext.getUsername() == null) throw new BusinessException("请先登录");
        return userId;
    }

    private void requireId(Long id) {
        if (id == null || id <= 0) throw new BusinessException("请选择有效学习记录或章节");
    }

    private LearningRecordEntity requireRecord(Long id) {
        requireId(id);
        LearningRecordEntity record = records.selectById(id, requireUser());
        if (record == null || !requireUser().equals(record.getUserId())) throw inaccessible();
        return record;
    }

    private BusinessException inaccessible() {
        return new BusinessException("学习记录不存在或无权访问");
    }

    private LearningRecordVO toVO(LearningRecordEntity record) {
        List<LearningSourceVO> sources = parseSnapshot(record);
        return toVO(record, sources, isCurrent(record, sources) ? "current" : "changed");
    }

    private LearningRecordVO toVO(LearningRecordEntity record, List<LearningSourceVO> sources, String state) {
        LearningRecordVO result = new LearningRecordVO();
        result.setId(record.getId()); result.setUserId(record.getUserId());
        result.setNodeId(record.getOriginalNodeId()); result.setFileId(record.getFileId());
        result.setTitle(record.getChapterTitle()); result.setQuestion(record.getQuestion());
        result.setAnswer(record.getAnswer());
        result.setReferenceRevealed(Boolean.TRUE.equals(record.getReferenceRevealed()));
        result.setAnsweredAfterReveal(record.getAnsweredAfterReveal());
        result.setReferenceAnswer(result.isReferenceRevealed() ? record.getReferenceAnswer() : null);
        result.setSources(List.copyOf(sources)); result.setSourceState(state);
        result.setCreatedAt(record.getGeneratedAt()); result.setAnsweredAt(record.getAnsweredAt());
        criteria.decorate(record, result, sources);
        return result;
    }

    private List<LearningSourceVO> snapshot(Long fileId, List<SearchResult> raw) {
        if (fileId == null || raw == null || raw.isEmpty()) throw new BusinessException("学习来源不完整");
        List<LearningSourceVO> result = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        int length = 0;
        for (SearchResult source : raw) {
            if (source == null || source.getChunkId() == null || source.getChunkIndex() == null
                    || !fileId.equals(source.getFileId()) || !seen.add(source.getChunkId())
                    || source.getContent() == null || source.getContent().isBlank()) {
                throw new BusinessException("学习来源不完整");
            }
            if (source.getContent().length() > 12000 - length) throw new BusinessException("学习范围过大");
            length += source.getContent().length();
            LearningSourceVO item = new LearningSourceVO();
            item.setFileId(fileId); item.setChunkId(source.getChunkId()); item.setChunkIndex(source.getChunkIndex());
            item.setContent(source.getContent()); item.setHash(hash(source.getContent()));
            item.setFileName(source.getFileName()); result.add(item);
        }
        return result;
    }

    private List<LearningSourceVO> parseSnapshot(LearningRecordEntity record) {
        try {
            List<LearningSourceVO> sources = json.readerFor(new TypeReference<List<LearningSourceVO>>() { })
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).readValue(record.getSourcesSnapshot());
            if (sources == null || sources.isEmpty()) throw new BusinessException("学习记录来源快照不可用");
            Set<Long> ids = new HashSet<>();
            int length = 0;
            for (LearningSourceVO source : sources) {
                if (source == null || source.getChunkId() == null || source.getChunkIndex() == null
                        || !Objects.equals(record.getFileId(), source.getFileId()) || !ids.add(source.getChunkId())
                        || source.getContent() == null || source.getContent().isBlank()
                        || !hash(source.getContent()).equals(source.getHash())) {
                    throw new BusinessException("学习记录来源快照不可用");
                }
                if (source.getContent().length() > 12000 - length) throw new BusinessException("学习记录来源快照不可用");
                length += source.getContent().length();
            }
            if (!aggregateHash(sources).equals(record.getSourceHash())) {
                throw new BusinessException("学习记录来源快照不可用");
            }
            return sources;
        } catch (JsonProcessingException | IllegalArgumentException failure) {
            throw new BusinessException("学习记录来源快照不可用");
        }
    }

    private boolean isCurrent(LearningRecordEntity record, List<LearningSourceVO> snapshot) {
        OutlineNodeDetailVO node;
        try {
            node = outlines.getNodeDetail(record.getOriginalNodeId());
        } catch (BusinessException missing) {
            return false;
        }
        if (node == null || !Objects.equals(node.getFileId(), record.getFileId())
                || !Objects.equals(node.getId(), record.getOriginalNodeId()) || node.getSourceChunks() == null) return false;
        Set<Long> expected = new HashSet<>();
        for (LearningSourceVO source : snapshot) expected.add(source.getChunkId());
        Set<Long> currentRefs = new HashSet<>();
        for (OutlineSourceChunkVO ref : node.getSourceChunks()) {
            if (ref == null || ref.getChunkId() == null) return false;
            currentRefs.add(ref.getChunkId());
        }
        if (!expected.equals(currentRefs)) return false;
        List<Long> ids = snapshot.stream().map(LearningSourceVO::getChunkId).toList();
        List<SearchResult> current = chunks.selectSearchResultsByIds(record.getUserId(), ids);
        if (current == null || current.size() != snapshot.size()) return false;
        Map<Long, SearchResult> byId = new HashMap<>();
        for (SearchResult source : current) {
            if (source == null || !expected.contains(source.getChunkId())
                    || !record.getFileId().equals(source.getFileId())
                    || byId.putIfAbsent(source.getChunkId(), source) != null) return false;
        }
        for (LearningSourceVO original : snapshot) {
            SearchResult actual = byId.get(original.getChunkId());
            if (actual == null || actual.getContent() == null
                    || !Objects.equals(actual.getChunkIndex(), original.getChunkIndex())
                    || !hash(actual.getContent()).equals(original.getHash())) return false;
        }
        return true;
    }

    private String serialize(List<LearningSourceVO> sources) {
        try {
            return json.writeValueAsString(sources);
        } catch (JsonProcessingException failure) {
            throw new BusinessException("无法保存学习来源快照");
        }
    }

    private String aggregateHash(List<LearningSourceVO> sources) {
        StringBuilder material = new StringBuilder();
        for (LearningSourceVO source : sources) {
            material.append(source.getFileId()).append(':').append(source.getChunkId()).append(':')
                    .append(source.getChunkIndex()).append(':').append(source.getHash()).append('\n');
        }
        return hash(material.toString());
    }

    private String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}
