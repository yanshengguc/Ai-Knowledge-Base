package com.yansheng.aiknowledgebase;

import com.fasterxml.jackson.databind.*;
import com.yansheng.aiknowledgebase.service.LearningFeedbackProtocol;
import com.yansheng.aiknowledgebase.vo.*;
import java.nio.file.*;
import java.util.*;

/** Command-line evaluation helper, not a JUnit test and never part of the server. Public fixtures only. */
public class LearningFeedbackEvaluationTool {
    public static void main(String[] args) throws Exception {
        var json=new ObjectMapper(); var root=Path.of(args[1]);
        JsonNode cases=json.readTree(root.resolve("scripts/fixtures/learning-feedback-cases.json").toFile()).get("cases");
        JsonNode chapters=json.readTree(root.resolve("scripts/fixtures/learning-quality.json").toFile()).get("chapters");
        Map<String,LearningRecordVO> records=new LinkedHashMap<>();
        Map<String,String> expected=new HashMap<>();
        for(JsonNode sample:cases) {
            var record=new LearningRecordVO(); record.setId((long)records.size()+1);record.setUserId(5L);
            record.setQuestion(sample.get("question").asText());record.setAnswer(sample.get("learnerAnswer").asText());
            record.setSourceState("current");record.setCriteriaState("available");record.setReferenceRevealed(true);
            List<LearningSourceVO> sources=new ArrayList<>();Map<String,Long> mapping=new HashMap<>();
            for(JsonNode chapter:chapters) {
                String sourceId=chapter.get("id").asText();
                if(!sourceId.startsWith(sample.get("id").asText().split("-")[0])) continue;
                var source=new LearningSourceVO();source.setChunkId((long)sources.size()+31);source.setFileId(2L);
                source.setContent(chapter.get("source").asText());source.setFileName(chapter.get("title").asText());source.setHash("public-fixture");
                sources.add(source);mapping.put(sourceId,source.getChunkId());
            }
            List<LearningCriterionVO> criteria=new ArrayList<>();
            for(JsonNode point:sample.get("fixedCriteria"))
                criteria.add(new LearningCriterionVO(point.get("point").asText(),mapping.get(point.get("sourceId").asText()),point.get("quote").asText()));
            record.setSources(sources);record.setCriteria(criteria);records.put(sample.get("id").asText(),record);
            expected.put(sample.get("id").asText(),"objection".equals(sample.get("expected").asText())?"needs_review":sample.get("expected").asText());
        }
        if("export".equals(args[0])) {
            List<Map<String,String>> inputs=new ArrayList<>();
            for(var entry:records.entrySet()) inputs.add(Map.of("id",entry.getKey(),"prompt",LearningFeedbackProtocol.prompt(json,entry.getValue())));
            json.writerWithDefaultPrettyPrinter().writeValue(Path.of(args[2]).toFile(),Map.of("promptVersion",LearningFeedbackProtocol.VERSION,"cases",inputs));
            System.out.println("Exported "+inputs.size()+" public cases using production prompt; no expected labels in model inputs."); return;
        }
        JsonNode outputs=json.readTree(Path.of(args[2]).toFile()).get("cases");
        int failures=0;Set<String> seen=new HashSet<>();
        for(JsonNode output:outputs) {
            String id=output.get("id").asText();seen.add(id);
            try {
                var result=LearningFeedbackProtocol.parse(json,output.get("output").asText(),records.get(id));
                boolean match=expected.get(id).equals(result.getOverall());if(!match)failures++;
                System.out.println((match?"PASS ":"FAIL ")+id+" expected="+expected.get(id)+" actual="+result.getOverall()+" "+result.getSummary());
            } catch(Exception failure) {failures++;System.out.println("FAIL "+id+" response cannot pass production reference/structure validation");}
        }
        if(seen.size()!=records.size()){failures++;System.out.println("FAIL incomplete evaluation: "+seen.size()+"/"+records.size());}
        System.out.println("Cases="+seen.size()+" failures="+failures+"; labels are limited references, not general feedback quality.");
        if(failures>0)System.exit(1);
    }
}
