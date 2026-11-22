package com.yansheng.aiknowledgebase;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.service.LearningFeedbackProtocol;
import com.yansheng.aiknowledgebase.vo.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class LearningFeedbackProtocolTest {
    private final ObjectMapper json = new ObjectMapper();
    static LearningRecordVO record() {
        var record = new LearningRecordVO();
        record.setId(9L); record.setUserId(5L); record.setQuestion("有效JWT是否直接授权资源？");
        record.setAnswer("  不直接授权。\n仍要核对归属。  ");
        record.setReferenceRevealed(true); record.setSourceState("current"); record.setCriteriaState("available");
        var source = new LearningSourceVO(); source.setFileId(2L); source.setChunkId(31L);
        source.setContent("有效JWT确认身份。资源授权还要核对归属。"); source.setHash("fixture"); source.setFileName("资料.md");
        var criterion = new LearningCriterionVO("认证不等于授权", 31L, "资源授权还要核对归属。");
        record.setSources(List.of(source)); record.setCriteria(List.of(criterion)); return record;
    }
    static String valid() {
        return """
            {"overall":"acceptable","summary":"回答区分身份和资源归属。","followUp":"",
             "items":[{"criterionIndex":1,"status":"supported","answerQuote":"不直接授权。\n仍要核对归属。",
              "sourceQuote":"资源授权还要核对归属。","reason":"两者一致。"}]}
            """.replace("不直接授权。\n仍要核对归属。", "不直接授权。\\n仍要核对归属。");
    }
    @Test void acceptsEquivalentAnswerAndMapsOnlyServerOwnedPointAndChunk() {
        var result = LearningFeedbackProtocol.parse(json, valid(), record());
        assertEquals("acceptable", result.getOverall());
        assertEquals(31L, result.getItems().get(0).chunkId());
        assertEquals("认证不等于授权", result.getItems().get(0).point());
        assertEquals("不直接授权。\n仍要核对归属。", result.getItems().get(0).answerQuote());
    }
    @Test void rejectsInventedAnswerQuotation() {
        assertThrows(BusinessException.class, () -> LearningFeedbackProtocol.parse(json,
            valid().replace("不直接授权。\\n仍要核对归属。", "合法JWT就能读所有资料。"), record()));
    }
    @Test void rejectsInventedSourceQuotation() {
        assertThrows(BusinessException.class, () -> LearningFeedbackProtocol.parse(json,
            valid().replace("资源授权还要核对归属。", "JWT载荷已加密。"), record()));
    }
    @Test void rejectsQuoteFromAnotherSourceEvenIfItExistsInSnapshot() {
        var record = record();
        var other = new LearningSourceVO(); other.setChunkId(32L); other.setContent("JWT载荷已加密。");
        record.setSources(List.of(record.getSources().get(0), other));
        assertThrows(BusinessException.class, () -> LearningFeedbackProtocol.parse(json,
            valid().replace("资源授权还要核对归属。", "JWT载荷已加密。"), record));
    }
    @ParameterizedTest @ValueSource(strings = {"unknown", "100", "null"})
    void rejectsUnknownOverall(String overall) {
        assertThrows(BusinessException.class, () -> LearningFeedbackProtocol.parse(json,
            valid().replace("\"acceptable\"", "\"" + overall + "\""), record()));
    }
    @Test void rejectsExtraFieldsTrailingObjectsAndDuplicateKeys() {
        for (String raw : List.of(valid().replace("\"summary\":", "\"score\":100,\"summary\":"),
                valid() + "{}", valid().replace("\"overall\":", "\"overall\":\"conflict\",\"overall\":"))) {
            assertThrows(BusinessException.class, () -> LearningFeedbackProtocol.parse(json, raw, record()));
        }
    }
    @Test void rejectsMissingCriterionOrInvalidIndexAndUnsupportedPositiveEvidence() {
        for (String raw : List.of(valid().replace("\"criterionIndex\":1", "\"criterionIndex\":2"),
                valid().replace("\"sourceQuote\":\"资源授权还要核对归属。\"", "\"sourceQuote\":\"\""),
                "{\"overall\":\"acceptable\",\"summary\":\"一致\",\"followUp\":\"\",\"items\":[]}")) {
            assertThrows(BusinessException.class, () -> LearningFeedbackProtocol.parse(json, raw, record()));
        }
    }
    @Test void acceptsMaterialInsufficiencyInEvaluationWithoutInventingStandards() {
        var record = record(); record.setCriteria(List.of());
        var result = LearningFeedbackProtocol.parse(json,
            "{\"overall\":\"insufficient_material\",\"summary\":\"资料未提供该参数。\",\"followUp\":\"\",\"items\":[]}", record);
        assertEquals("insufficient_material", result.getOverall()); assertTrue(result.getItems().isEmpty());
    }
    @ParameterizedTest @ValueSource(strings={"评分100分，掌握率100%","https://example.test/source","来源chunkId=31","本题结果为 8/10","来源 chunkId 31"})
    void rejectsInventedScoreOrLinkInModelExplanation(String unsafe) {
        assertThrows(BusinessException.class,()->LearningFeedbackProtocol.parse(json,valid().replace("回答区分身份和资源归属。",unsafe),record()));
        assertThrows(BusinessException.class,()->LearningFeedbackProtocol.parse(json,valid().replace("两者一致。",unsafe),record()));
    }
    @Test void promptContainsExactDataButNeverReferenceAnswerOrFixtureJudgment() throws Exception {
        var record = record(); record.setReferenceAnswer("不应成为模型核对依据的生成解释");
        String prompt = LearningFeedbackProtocol.prompt(json, record);
        var input = json.readTree(prompt.substring(prompt.indexOf("【输入数据】") + "【输入数据】".length()).trim());
        assertEquals("  不直接授权。\n仍要核对归属。  ", input.get("learnerAnswer").asText());
        assertEquals("有效JWT确认身份。资源授权还要核对归属。", input.get("materials").get(0).get("text").asText());
        assertFalse(input.has("referenceAnswer")); assertFalse(input.has("expected")); assertFalse(input.has("userId"));
    }
}
