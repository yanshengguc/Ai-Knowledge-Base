package com.yansheng.aiknowledgebase.util;

import java.util.List;

/**
 * 线程局部检索范围上下文（仅保存已通过归属校验的 scopedFileIds）。
 * 供 Agent 模式下的工具（如 file_search）在当前对话线程内执行严格文件范围隔离。
 * null 表示未限定范围（全库检索）；空列表表示已限定范围但该范围内暂无文件（应返回空结果）。
 */
public final class RetrievalScopeContext {

    private static final ThreadLocal<List<Long>> SCOPED_FILE_IDS = new ThreadLocal<>();

    private RetrievalScopeContext() {
    }

    public static void setScopedFileIds(List<Long> fileIds) {
        if (fileIds == null) {
            SCOPED_FILE_IDS.remove();
            return;
        }
        SCOPED_FILE_IDS.set(List.copyOf(fileIds));
    }

    public static List<Long> getScopedFileIds() {
        return SCOPED_FILE_IDS.get();
    }

    public static void clear() {
        SCOPED_FILE_IDS.remove();
    }
}
