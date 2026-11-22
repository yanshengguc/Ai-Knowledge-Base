package com.yansheng.aiknowledgebase.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.LearningFeedbackVO;
import com.yansheng.aiknowledgebase.vo.LearningRecordVO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.util.Objects;

@Service
public class LearningFeedbackService {
    private final LearningRecordService records;
    private final LearningCriteriaService criteria;
    private final GenerationService generation;
    private final TokenUsageService usage;
    private final RateLimitService rate;
    private final ChatQuotaService quota;
    private final ObjectMapper json;
    private final boolean enabled;
    private final String model;
    @Value("${learning.feedback.history.enabled:false}")
    private boolean historyEnabled;
    public LearningFeedbackService(LearningRecordService records,LearningCriteriaService criteria,
        GenerationService generation,TokenUsageService usage,RateLimitService rate,ChatQuotaService quota,ObjectMapper json,
        @Value("${learning.feedback.enabled:false}") boolean enabled,
        @Value("${spring.ai.openai.chat.options.model:unknown}") String model) {
        this.records=records;this.criteria=criteria;this.generation=generation;this.usage=usage;
        this.rate=rate;this.quota=quota;this.json=json;this.enabled=enabled;this.model=model;
    }
    public boolean available() {
        user();
        return enabled && criteria.isEnabled() && records.status().isAvailable();
    }
    public LearningFeedbackVO generate(Long id) {
        if(historyEnabled) throw new BusinessException("请使用保存反馈入口，避免重复生成");
        var record=validateForGeneration(id);
        checkGenerationLimits();
        return generatePrepared(record);
    }
    public LearningRecordVO validateForGeneration(Long id) {
        Long userId=user();
        if(id==null || id<=0) throw new BusinessException("请选择有效学习记录");
        if(!available()) throw new BusinessException("AI反馈预览尚未启用");
        var record=records.get(id);
        if(!id.equals(record.getId()) || !userId.equals(record.getUserId())) throw new BusinessException("学习记录不存在或无权访问");
        if(record.getAnswer()==null || record.getAnswer().isBlank() || !record.isReferenceRevealed())
            throw new BusinessException("请先保存首次回答并主动查看本题解释");
        if(!"available".equals(record.getCriteriaState()) || record.getCriteria()==null || record.getSources()==null)
            throw new BusinessException("本题没有可核对的固定要点，暂不生成反馈");
        LearningCriteriaValidation.fromSnapshot(json.valueToTree(record.getCriteria()),record.getSources());
        LearningFeedbackProtocol.prompt(json,record);
        return record;
    }
    public void checkGenerationLimits() {
        Long userId=user();
        rate.check(userId,"chat",10);
        quota.check(userId,UserContext.getUsername());
    }
    public LearningFeedbackVO generatePrepared(com.yansheng.aiknowledgebase.vo.LearningRecordVO record) {
        Long userId=user();Long id=record.getId();
        String prompt=LearningFeedbackProtocol.prompt(json,record);
        final String raw;
        try { raw=generation.generate(prompt,(input,output)->usage.recordChat(userId,input,output)); }
        catch (RuntimeException failure) { throw new BusinessException("暂时无法生成反馈，原答已保留，请稍后重试"); }
        var result=LearningFeedbackProtocol.parse(json,raw,record);
        // The model call does not hold a DB transaction; deleted or changed facts cannot be served afterwards.
        var current=records.get(id);
        if(!userId.equals(current.getUserId()) || !id.equals(current.getId()) || !current.isReferenceRevealed()
            || !"available".equals(current.getCriteriaState()) || !Objects.equals(record.getAnswer(),current.getAnswer())
            || !Objects.equals(record.getQuestion(),current.getQuestion())
            || !Objects.equals(record.getSources(),current.getSources()) || !Objects.equals(record.getCriteria(),current.getCriteria()))
            throw new BusinessException("本题状态已变化，请刷新后重新核对");
        result.setRecordId(id);result.setUserId(userId);result.setModel(model);
        result.setPromptVersion(LearningFeedbackProtocol.VERSION);result.setSourceState(current.getSourceState());
        return result;
    }
    private Long user() {
        if(UserContext.getUserId()==null || UserContext.getUsername()==null) throw new BusinessException("请先登录");
        return UserContext.getUserId();
    }
}
