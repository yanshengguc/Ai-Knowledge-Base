package com.yansheng.aiknowledgebase.service;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.vo.LearningFeedbackVO;
import com.yansheng.aiknowledgebase.vo.LearningRecordVO;
import com.yansheng.aiknowledgebase.vo.LearningSourceVO;
import org.springframework.core.io.ClassPathResource;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

/** Shared production and public-fixture evaluation boundary. */
public final class LearningFeedbackProtocol {
    public static final String VERSION = "learning-feedback-v2";
    private static final Set<String> OVERALL = Set.of("acceptable","partial","conflict","insufficient_material",
        "criterion_unsupported","criterion_out_of_scope","needs_review");
    private static final Set<String> STATUS = Set.of("supported","partial","conflict","not_addressed",
        "criterion_unsupported","criterion_out_of_scope","needs_review");
    private static final Pattern FORBIDDEN_PROSE = Pattern.compile(
        "(?i)(?:[0-9]+(?:\\.[0-9]+)?\\s*分(?!钟|米|贝)|(?:评分|得分|分数|掌握率|掌握度|正确率|score|mastery)[^。\\n]{0,24}(?:[0-9]|百分之)|(?:本题结果|结果为|成绩)[^。\\n]{0,24}[0-9]+\\s*[/／]\\s*[0-9]+|https?://|www\\.|(?:chunkId|userId|recordId)\\s*(?:[=:]|[0-9]))");
    private LearningFeedbackProtocol() {}
    public static String prompt(ObjectMapper json, LearningRecordVO record) {
        try {
            List<Map<String,Object>> materials = new ArrayList<>();
            for (int i=0;i<record.getSources().size();i++)
                materials.add(Map.of("label",i+1,"text",record.getSources().get(i).getContent()));
            List<Map<String,Object>> criteria = new ArrayList<>();
            for (int i=0;i<record.getCriteria().size();i++) {
                var point=record.getCriteria().get(i);
                int source=-1;
                for(int j=0;j<record.getSources().size();j++)
                    if(Objects.equals(record.getSources().get(j).getChunkId(),point.chunkId())) source=j+1;
                if(source<1) throw invalid();
                criteria.add(Map.of("criterionIndex",i+1,"point",point.point(),"source",source,"quote",point.quote()));
            }
            String input=json.writeValueAsString(Map.of("question",record.getQuestion(),"learnerAnswer",record.getAnswer(),
                "fixedCriteria",criteria,"materials",materials));
            try(var stream=new ClassPathResource("prompts/" + VERSION + ".txt").getInputStream()) {
                return new String(stream.readAllBytes(),StandardCharsets.UTF_8).replace("{{INPUT_JSON}}",input);
            }
        } catch (BusinessException failure) { throw failure; }
        catch (Exception failure) { throw new BusinessException("无法准备本题反馈"); }
    }
    public static LearningFeedbackVO parse(ObjectMapper json, String raw, LearningRecordVO record) {
        try {
            if(raw==null || raw.isBlank() || raw.length()>20000) throw invalid();
            JsonNode tree=json.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).readValue(raw);
            keys(tree,Set.of("overall","summary","followUp","items"));
            String overall=text(tree.get("overall"),100,false);
            if(!OVERALL.contains(overall)) throw invalid();
            String summary=text(tree.get("summary"),1000,false);
            String followUp=text(tree.get("followUp"),300,true);
            prose(summary);prose(followUp);
            JsonNode items=tree.get("items");
            if(!items.isArray() || items.size()!=record.getCriteria().size()) throw invalid();
            List<LearningFeedbackVO.Item> mapped=new ArrayList<>();
            Set<Integer> seen=new HashSet<>();
            for(JsonNode item:items) {
                keys(item,Set.of("criterionIndex","status","answerQuote","sourceQuote","reason"));
                JsonNode number=item.get("criterionIndex");
                if(!number.isIntegralNumber() || !number.canConvertToInt()) throw invalid();
                int index=number.asInt();
                if(index<1 || index>record.getCriteria().size() || !seen.add(index)) throw invalid();
                var criterion=record.getCriteria().get(index-1);
                LearningSourceVO source=record.getSources().stream()
                    .filter(value->Objects.equals(value.getChunkId(),criterion.chunkId())).findFirst().orElseThrow(LearningFeedbackProtocol::invalid);
                String status=text(item.get("status"),100,false);
                if(!STATUS.contains(status)) throw invalid();
                String answerQuote=text(item.get("answerQuote"),800,true);
                String sourceQuote=text(item.get("sourceQuote"),800,true);
                String reason=text(item.get("reason"),1000,false);
                prose(reason);
                if(!answerQuote.isEmpty() && !record.getAnswer().contains(answerQuote)) throw invalid();
                if(!sourceQuote.isEmpty() && !source.getContent().contains(sourceQuote)) throw invalid();
                if(Set.of("supported","partial","conflict").contains(status)
                    && (answerQuote.isBlank() || sourceQuote.isBlank())) throw invalid();
                mapped.add(new LearningFeedbackVO.Item(index,criterion.point(),criterion.chunkId(),status,answerQuote,sourceQuote,reason));
            }
            if("acceptable".equals(overall) && (mapped.isEmpty() || mapped.stream().anyMatch(item->!"supported".equals(item.status()))))
                throw invalid();
            mapped.sort(Comparator.comparingInt(LearningFeedbackVO.Item::criterionIndex));
            var result=new LearningFeedbackVO(); result.setOverall(overall); result.setSummary(summary);
            result.setFollowUp(followUp); result.setItems(List.copyOf(mapped)); return result;
        } catch (BusinessException failure) { throw failure; }
        catch (Exception failure) { throw invalid(); }
    }
    private static String text(JsonNode node,int max,boolean emptyAllowed) {
        if(node==null || !node.isTextual() || node.asText().length()>max || (!emptyAllowed && node.asText().isBlank())) throw invalid();
        return node.asText();
    }
    private static void keys(JsonNode node,Set<String> allowed) {
        if(node==null || !node.isObject() || node.size()!=allowed.size()) throw invalid();
        node.fieldNames().forEachRemaining(name->{if(!allowed.contains(name)) throw invalid();});
    }
    private static void prose(String value) {
        if(FORBIDDEN_PROSE.matcher(value).find()) throw invalid();
    }
    private static BusinessException invalid() {
        return new BusinessException("反馈结构或引用无法核对，原答已保留，请稍后重试");
    }
}
