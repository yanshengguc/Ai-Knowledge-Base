package com.yansheng.aiknowledgebase.entity;

import com.yansheng.aiknowledgebase.vo.RetrievalMeta;
import java.util.List;

/**
 * 聊天响应:回答 + 引用来源(供前端展示"回答出自哪些资料")
 */
public class ChatResponse {
    private String answer;
    private List<SearchResult> references;
    private RetrievalMeta retrievalMeta;

    public ChatResponse() {
    }

    public ChatResponse(String answer, List<SearchResult> references) {
        this.answer = answer;
        this.references = references;
    }

    public ChatResponse(String answer, List<SearchResult> references, RetrievalMeta retrievalMeta) {
        this.answer = answer;
        this.references = references;
        this.retrievalMeta = retrievalMeta;
    }

    public String getAnswer() {
        return answer;
    }

    public void setAnswer(String answer) {
        this.answer = answer;
    }

    public List<SearchResult> getReferences() {
        return references;
    }

    public void setReferences(List<SearchResult> references) {
        this.references = references;
    }

    public RetrievalMeta getRetrievalMeta() {
        return retrievalMeta;
    }

    public void setRetrievalMeta(RetrievalMeta retrievalMeta) {
        this.retrievalMeta = retrievalMeta;
    }
}
