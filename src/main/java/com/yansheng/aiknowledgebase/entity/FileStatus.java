package com.yansheng.aiknowledgebase.entity;

/**
 * 文件处理状态(替代散落的字符串魔法值)。
 * 与 knowledge_file.status 列存储值一致。
 */
public enum FileStatus {

    /** 上传或笔记已保存，正在解析/切片/向量化/清理旧版 */
    PROCESSING,

    /** 主索引写入且回读完整、旧版清理完成；可选大纲可降级 */
    SUCCESS,

    /** 处理或旧向量清理失败；保留chunks，外部清理失败保留旧版本地ID供重试 */
    FAILED
}
