package com.yansheng.aiknowledgebase.dto;

import java.util.List;

public class ChatDTO {
    private String message;
    private String runId;

    /**
     * 可选：限定本次问答检索的知识条目(书目) ID 列表（借鉴 NotebookLM）。
     * 为 null 或空列表时表示检索当前用户全部知识库。
     */
    private List<Long> knowledgeIds;

    public String getRunId() { return runId; }
    public void setRunId(String runId) { this.runId = runId; }

    public List<Long> getKnowledgeIds() {
        return knowledgeIds;
    }

    public void setKnowledgeIds(List<Long> knowledgeIds) {
        this.knowledgeIds = knowledgeIds;
    }

    /**
     * 是否启用联网搜索(前端"🌐联网"开关控制,用户显式授权)
     * true = 回答前先联网搜索,把最新信息注入上下文
     */
    private boolean enableWebSearch;

    /**
     * 是否启用 Agent 模式(前端"🤖 Agent"开关控制)
     * true = 走手写 ReAct 循环,模型自主决策调用工具,工具轨迹随 SSE tool 事件推给前端
     */
    private boolean enableAgent;

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public boolean isEnableWebSearch() {
        return enableWebSearch;
    }

    public void setEnableWebSearch(boolean enableWebSearch) {
        this.enableWebSearch = enableWebSearch;
    }

    public boolean isEnableAgent() {
        return enableAgent;
    }

    public void setEnableAgent(boolean enableAgent) {
        this.enableAgent = enableAgent;
    }
}
