package com.yansheng.aiknowledgebase.service;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.yansheng.aiknowledgebase.entity.LearningFeedbackHistoryEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.LearningFeedbackHistoryMapper;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.*;
import org.springframework.dao.*;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/** One durable claim per immutable first answer. No automatic re-claim after timeouts or restart. */
@Service
@Slf4j
public class LearningFeedbackHistoryService {
    private static final Pattern UUID_KEY=Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private final LearningRecordService records;
    private final LearningFeedbackService generation;
    private final LearningFeedbackHistoryMapper mapper;
    private final ObjectMapper json;
    private final boolean enabled;
    private final Clock clock;
    @Autowired
    public LearningFeedbackHistoryService(LearningRecordService records,LearningFeedbackService generation,
        LearningFeedbackHistoryMapper mapper,ObjectMapper json,@Value("${learning.feedback.history.enabled:false}") boolean enabled) {
        this(records,generation,mapper,json,enabled,Clock.systemDefaultZone());
    }
    public LearningFeedbackHistoryService(LearningRecordService records,LearningFeedbackService generation,
        LearningFeedbackHistoryMapper mapper,ObjectMapper json,boolean enabled,Clock clock) {
        this.records=records;this.generation=generation;this.mapper=mapper;this.json=json;this.enabled=enabled;this.clock=clock;
    }
    public LearningRecordStatusVO status() {
        user();
        if(!enabled)return new LearningRecordStatusVO(false,false);
        try {return new LearningRecordStatusVO(true,generation.available() && mapper.schemaAvailable());}
        catch(DataAccessException failure){return new LearningRecordStatusVO(true,false);}
    }
    public SavedLearningFeedbackVO get(Long id) {
        requireAvailable();var record=parent(id);
        try {return view(mapper.selectOwned(id,user()),record);}
        catch(DataAccessException failure){throw unavailable();}
    }
    public SavedLearningFeedbackVO start(Long id,String requestId) {
        if(requestId==null || !UUID_KEY.matcher(requestId).matches())throw new BusinessException("请提供有效的生成请求标识");
        requireAvailable();var record=parent(id);Long uid=user();
        String key=requestId.toLowerCase(Locale.ROOT),hash=fingerprint(record);
        final LearningFeedbackHistoryEntity existing;
        try {existing=mapper.selectOwned(id,uid);}
        catch(DataAccessException failure){throw unavailable();}
        if(existing!=null)return view(existing,record);
        generation.validateForGeneration(id);
        generation.checkGenerationLimits();
        // This INSERT commits before the model call. Only the unique-record winner may generate.
        try {if(mapper.claim(id,uid,key,hash)!=1)throw unavailable();}
        catch(DuplicateKeyException race){return requireClaim(id,record);}
        catch(DataAccessException failure){throw new BusinessException("生成请求登记未确认，请刷新状态，不要重复生成");}
        try {
            var result=generation.generatePrepared(record);
            var current=parent(id);
            if(!hash.equals(fingerprint(current)))throw new BusinessException("本题状态已变化");
            validateResult(result,current);
            String raw=json.writeValueAsString(result);
            if(mapper.complete(id,uid,key,hash,raw)!=1)throw new BusinessException("结果保存未确认");
        } catch(Exception failure) {
            // Never return an in-memory result as saved. The commit may already have succeeded.
            log.warn("保存反馈请求未确认: {}",failure.getClass().getSimpleName());
            try {mapper.markUnknown(id,uid,key);}catch(DataAccessException ignored){}
        }
        return requireClaim(id,parent(id));
    }
    public SavedLearningFeedbackVO questioned(Long id,boolean value) {
        var prior=get(id);
        if(prior==null || !"SUCCEEDED".equals(prior.state()))throw new BusinessException("请先查看已保存的反馈");
        if(prior.questioned()==value)return prior;
        try {if(mapper.setQuestioned(id,user(),value)!=1)throw new BusinessException("疑问标记未确认，请刷新后核对");}
        catch(DataAccessException failure){throw new BusinessException("疑问标记保存未确认，请刷新后核对");}
        var result=get(id);
        if(result==null || result.questioned()!=value)throw new BusinessException("疑问标记未确认，请刷新后核对");
        return result;
    }
    private SavedLearningFeedbackVO requireClaim(Long id,LearningRecordVO record) {
        try {var row=mapper.selectOwned(id,user());if(row==null)throw unavailable();return view(row,record);}
        catch(DataAccessException failure){throw new BusinessException("结果保存状态未确认，请刷新状态，不要重复生成");}
    }
    private SavedLearningFeedbackVO view(LearningFeedbackHistoryEntity row,LearningRecordVO record) {
        if(row==null)return null;
        if(!record.getId().equals(row.getRecordId()) || !fingerprint(record).equals(row.getInputHash())
            || row.getRequestId()==null || !UUID_KEY.matcher(row.getRequestId()).matches() || row.getCreatedAt()==null
            || row.getQuestioned()==null || row.getState()==null || !Set.of("PENDING","SUCCEEDED","FAILED","UNKNOWN").contains(row.getState()))throw invalid();
        String state=row.getState();LearningFeedbackVO result=null;
        if("SUCCEEDED".equals(state)) {
            if(row.getResultJson()==null || row.getResultJson().length()>30000 || row.getCompletedAt()==null)throw invalid();
            try {result=json.readerFor(LearningFeedbackVO.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).readValue(row.getResultJson());}
            catch(Exception failure){throw invalid();}
            validateResult(result,record);result.setSourceState(record.getSourceState());
        } else if(row.getResultJson()!=null || Boolean.TRUE.equals(row.getQuestioned()))throw invalid();
        if("PENDING".equals(state) && row.getCreatedAt().isBefore(LocalDateTime.now(clock).minusMinutes(15)))state="UNKNOWN";
        return new SavedLearningFeedbackVO(record.getId(),user(),row.getRequestId(),state,Boolean.TRUE.equals(row.getQuestioned()),row.getCreatedAt(),row.getCompletedAt(),result);
    }
    private void validateResult(LearningFeedbackVO result,LearningRecordVO record) {
        if(result==null || !record.getId().equals(result.getRecordId()) || !user().equals(result.getUserId())
            || !LearningFeedbackProtocol.VERSION.equals(result.getPromptVersion()) || result.getModel()==null || result.getModel().isBlank()
            || result.getModel().length()>128 || result.getSourceState()==null || !Set.of("current","changed").contains(result.getSourceState()) || result.getItems()==null)throw invalid();
        try {
            var tree=json.valueToTree(result);var wire=json.createObjectNode();
            for(String field:List.of("overall","summary","followUp"))wire.set(field,tree.get(field));
            var items=wire.putArray("items");
            for(var item:result.getItems()) {
                var node=json.valueToTree(item);var entry=items.addObject();
                for(String field:List.of("criterionIndex","status","answerQuote","sourceQuote","reason"))entry.set(field,node.get(field));
            }
            var checked=LearningFeedbackProtocol.parse(json,json.writeValueAsString(wire),record);
            if(!checked.getItems().equals(result.getItems()))throw invalid();
        }catch(BusinessException failure){throw invalid();}
        catch(Exception failure){throw invalid();}
    }
    private LearningRecordVO parent(Long id) {
        if(id==null || id<=0)throw new BusinessException("请选择有效学习记录");
        var record=records.get(id);
        if(record==null || !id.equals(record.getId()) || !user().equals(record.getUserId()) || record.getAnswer()==null
            || record.getAnswer().isBlank() || !record.isReferenceRevealed() || !"available".equals(record.getCriteriaState()))
            throw new BusinessException("请先保存本人的首次回答并查看完整解释");
        LearningCriteriaValidation.fromSnapshot(json.valueToTree(record.getCriteria()),record.getSources());return record;
    }
    private String fingerprint(LearningRecordVO record) {
        try {
            // Stable insertion order, including across JVM restarts. Current source state is not a frozen input.
            var fields=new LinkedHashMap<String,Object>();fields.put("recordId",record.getId());fields.put("userId",record.getUserId());
            fields.put("question",record.getQuestion());fields.put("answer",record.getAnswer());fields.put("criteria",record.getCriteria());
            fields.put("sources",record.getSources());fields.put("protocol",LearningFeedbackProtocol.VERSION);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(fields).getBytes(StandardCharsets.UTF_8)));
        }catch(Exception failure){throw invalid();}
    }
    private void requireAvailable(){if(!status().isAvailable())throw unavailable();}
    private Long user(){if(UserContext.getUserId()==null || UserContext.getUsername()==null)throw new BusinessException("请先登录");return UserContext.getUserId();}
    private BusinessException invalid(){return new BusinessException("已保存反馈与本题无法核对，请保留原答，不要重新生成");}
    private BusinessException unavailable(){return new BusinessException("保存反馈暂不可用，请核对迁移与开关，原答仍保留");}
}
