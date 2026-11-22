package com.yansheng.aiknowledgebase.service;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.entity.LearningRecordEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.LearningCriteriaMapper;
import com.yansheng.aiknowledgebase.mapper.LearningRecordMapper;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.List;

/** Immutable question standards tied to the saved source, never to a learner's answer. */
@Service
@Slf4j
public class LearningCriteriaService {
    public static final String PROMPT_VERSION = "chapter-self-check-v3-criteria";
    private final LearningCriteriaMapper mapper;
    private final LearningRecordMapper records;
    private final TransactionTemplate transaction;
    private final ObjectMapper json;
    private final boolean enabled;

    public LearningCriteriaService(LearningCriteriaMapper mapper, LearningRecordMapper records,
                                   PlatformTransactionManager transactions, ObjectMapper json,
                                   @Value("${learning.criteria.enabled:false}") boolean enabled) {
        this.mapper=mapper; this.records=records; this.transaction=new TransactionTemplate(transactions);
        this.json=json; this.enabled=enabled;
    }
    public boolean isEnabled() { return enabled; }
    public void requireAvailable() {
        user();
        if (!enabled || !schemaAvailable())
            throw new BusinessException("本题核对要点尚未启用，请先完成独立数据库迁移和配置");
    }
    private boolean schemaAvailable() {
        try { return mapper.schemaAvailable(); }
        catch (DataAccessException failure) {
            log.warn("核对要点结构不可用: {}",failure.getClass().getSimpleName());
            return false;
        }
    }
    public void persistRecord(LearningRecordEntity record, List<LearningCriterionVO> criteria, List<LearningSourceVO> sources) {
        requireAvailable();
        Long userId=user();
        if (!userId.equals(record.getUserId()) || !PROMPT_VERSION.equals(record.getPromptVersion()))
            throw new BusinessException("无法保存本题核对要点");
        // Revalidate and serialize outside the short write transaction; no model or remote work inside it.
        List<LearningCriterionVO> validated=LearningCriteriaValidation.fromSnapshot(json.valueToTree(criteria),sources);
        final String raw;
        try { raw=json.writeValueAsString(validated); }
        catch (JsonProcessingException failure) { throw new BusinessException("无法保存本题核对要点"); }
        try {
            transaction.executeWithoutResult(status -> {
                if (records.insert(record)!=1 || record.getId()==null)
                    throw new BusinessException("未能保存练习，请刷新后重试");
                if (mapper.insert(record.getId(),userId,raw)!=1)
                    throw new BusinessException("核对要点未能保存，本次练习已回滚，请重试");
            });
        } catch (DataAccessException failure) { throw new BusinessException("练习保存失败，本次已回滚，请稍后重试"); }
    }
    public void decorate(LearningRecordEntity parent, LearningRecordVO result, List<LearningSourceVO> sources) {
        result.setCriteria(List.of());
        if (!PROMPT_VERSION.equals(parent.getPromptVersion())) {
            result.setCriteriaState("legacy");
            return;
        }
        result.setCriteriaState("unavailable");
        if (!enabled || !schemaAvailable()) return;
        try {
            String raw=mapper.selectByRecord(parent.getId(),user());
            if (raw==null) return;
            JsonNode tree=json.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).readValue(raw);
            List<LearningCriterionVO> criteria=LearningCriteriaValidation.fromSnapshot(tree,sources);
            if (!Boolean.TRUE.equals(parent.getReferenceRevealed())) {
                result.setCriteriaState("hidden");
            } else {
                result.setCriteriaState("available"); result.setCriteria(criteria);
            }
        } catch (JsonProcessingException | IllegalArgumentException | BusinessException | DataAccessException failure) {
            // A broken optional child must not break original answers, history or review.
            log.warn("本题核对要点不可用: {}",failure.getClass().getSimpleName());
        }
    }
    private Long user() {
        if (UserContext.getUserId()==null || UserContext.getUsername()==null) throw new BusinessException("请先登录");
        return UserContext.getUserId();
    }
}
