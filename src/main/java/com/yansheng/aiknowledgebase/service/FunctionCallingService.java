package com.yansheng.aiknowledgebase.service;

import com.yansheng.aiknowledgebase.common.chat.ChatRun;
import com.yansheng.aiknowledgebase.entity.ToolTraceEvent;

import java.util.function.Consumer;

public interface FunctionCallingService {

    String execute(String prompt);

    /**
     * 带工具轨迹与用量记账的执行:每轮模型决策调用工具后回调 onTool(供 SSE 时间线),
     * userId 非空时按次记录 token 用量(Agent 模式一次对话含多次模型调用,记账必须覆盖)。
     */
    String execute(Long userId, String prompt, Consumer<ToolTraceEvent> onTool);

    String execute(Long userId, String prompt, Consumer<ToolTraceEvent> onTool, ChatRun run);

    /**
     * 流式执行 Agent Loop:纯文本回答轮次逐 chunk 回调 onToken,工具轮次合并 tool_calls 后执行并回调 onTool。
     * 默认实现降级调用 4 参同步接口并在结束时一次性推给 onToken。
     */
    default String execute(Long userId, String prompt,
                           Consumer<String> onToken,
                           Consumer<ToolTraceEvent> onTool,
                           ChatRun run) {
        String result = execute(userId, prompt, onTool, run);
        if (onToken != null && result != null && !result.isEmpty()) {
            if (run != null) {
                run.commit(() -> onToken.accept(result));
            } else {
                onToken.accept(result);
            }
        }
        return result;
    }
}
