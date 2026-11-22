package com.yansheng.aiknowledgebase.service;

import com.yansheng.aiknowledgebase.entity.LearningAnswerAttempt;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.LearningAttemptMapper;
import com.yansheng.aiknowledgebase.utils.UserContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

@Service
@Slf4j
public class LearningAttemptService {
    private static final Pattern UUID_KEY = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private final LearningRecordService records;
    private final LearningAttemptMapper attempts;
    public LearningAttemptService(LearningRecordService records, LearningAttemptMapper attempts) {
        this.records=records; this.attempts=attempts;
    }
    public boolean available() {
        user();
        if (!records.status().isAvailable()) return false;
        try { return attempts.schemaAvailable(); }
        catch (DataAccessException failure) {
            log.warn("再次回答结构不可用: {}", failure.getClass().getSimpleName());
            return false;
        }
    }
    private void requireAvailable() {
        if (!available()) throw new BusinessException("再次回答尚未启用，请先完成独立数据库迁移");
    }
    public List<LearningAnswerAttempt> list(Long recordId) {
        requireAvailable();
        records.get(recordId); // Validate ownership and the saved source snapshot before any child reads.
        return attempts.selectRecent(recordId,user());
    }
    public LearningAnswerAttempt save(Long recordId, String requestId, String answer) {
        requireAvailable();
        if (requestId == null || !UUID_KEY.matcher(requestId).matches())
            throw new BusinessException("请提供有效的一次作答请求标识");
        if (answer == null || answer.isBlank() || answer.length()>4000)
            throw new BusinessException("回答不能为空且最多 4000 字");
        var original=records.get(recordId);
        if (original.getAnswer()==null) throw new BusinessException("请先保存首次回答，再开始再次作答");
        Long userId=user();
        String key=requestId.toLowerCase(Locale.ROOT);
        LearningAnswerAttempt found=attempts.selectByRequest(recordId,userId,key);
        if (found!=null) return identical(found,answer);
        LearningAnswerAttempt next=new LearningAnswerAttempt();
        next.setRecordId(recordId); next.setRequestId(key); next.setAnswer(answer);
        try {
            if (attempts.insert(next,userId)!=1) throw new BusinessException("原答未保存或记录不可访问，本次未保存");
        } catch (DuplicateKeyException duplicate) {
            // A concurrent retry may win. Never upsert or rewrite its answer, timestamp or reveal fact.
        } catch (DataAccessException failure) {
            throw new BusinessException("再次回答保存失败，请保留本次内容并重试");
        }
        found=attempts.selectByRequest(recordId,userId,key);
        if (found==null) throw new BusinessException("未能确认再次回答已保存，请保留本次内容并重试");
        return identical(found,answer);
    }
    private LearningAnswerAttempt identical(LearningAnswerAttempt found, String answer) {
        if (!answer.equals(found.getAnswer()))
            throw new BusinessException("此作答请求已保存另一份内容，不能覆盖；请刷新核对");
        return found;
    }
    private Long user() {
        if (UserContext.getUserId()==null || UserContext.getUsername()==null) throw new BusinessException("请先登录");
        return UserContext.getUserId();
    }
}
