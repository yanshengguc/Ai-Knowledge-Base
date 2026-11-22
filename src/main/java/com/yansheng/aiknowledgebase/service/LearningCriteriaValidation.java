package com.yansheng.aiknowledgebase.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yansheng.aiknowledgebase.entity.SearchResult;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.vo.LearningCriterionVO;
import com.yansheng.aiknowledgebase.vo.LearningSourceVO;
import java.util.*;

public final class LearningCriteriaValidation {
    private LearningCriteriaValidation() { }
    public static List<LearningCriterionVO> fromModel(JsonNode array, List<SearchResult> sources) {
        if(array==null || !array.isArray() || array.size()<1 || array.size()>3) throw invalid();
        List<LearningCriterionVO> result=new ArrayList<>();
        for(JsonNode item:array) {
            if(!item.isObject() || item.size()!=3 || !text(item.get("point"),300)
                || !text(item.get("quote"),800) || item.get("material")==null
                || !item.get("material").isIntegralNumber() || !item.get("material").canConvertToInt()) throw invalid();
            int number=item.get("material").asInt();
            if(number<1 || number>sources.size()) throw invalid();
            SearchResult source=sources.get(number-1);
            String quote=item.get("quote").asText();
            if(!source.getContent().contains(quote)) throw invalid();
            result.add(new LearningCriterionVO(item.get("point").asText().trim(),source.getChunkId(),quote));
        }
        unique(result);
        return List.copyOf(result);
    }
    public static List<LearningCriterionVO> fromSnapshot(JsonNode array, List<LearningSourceVO> sources) {
        if(array==null || !array.isArray() || array.size()<1 || array.size()>3) throw invalid();
        List<LearningCriterionVO> result=new ArrayList<>();
        for(JsonNode item:array) {
            if(!item.isObject() || item.size()!=3 || !text(item.get("point"),300) || !text(item.get("quote"),800)
                || item.get("chunkId")==null || !item.get("chunkId").isIntegralNumber()
                || !item.get("chunkId").canConvertToLong()) throw invalid();
            Long chunkId=item.get("chunkId").asLong(); String quote=item.get("quote").asText();
            if(chunkId<=0 || sources.stream().noneMatch(s->chunkId.equals(s.getChunkId()) && s.getContent().contains(quote))) throw invalid();
            result.add(new LearningCriterionVO(item.get("point").asText().trim(),chunkId,quote));
        }
        unique(result);
        return List.copyOf(result);
    }
    private static void unique(List<LearningCriterionVO> values) {
        Set<String> seen=new HashSet<>();
        for(var item:values) if(!seen.add(item.point())) throw invalid();
    }
    private static boolean text(JsonNode node,int max) {
        return node!=null && node.isTextual() && !node.asText().isBlank() && node.asText().length()<=max;
    }
    private static BusinessException invalid() { return new BusinessException("核对要点与本题原文不一致，请重新选择章节出题"); }
}
