package com.yansheng.aiknowledgebase.vo;

import lombok.Getter;
import lombok.Setter;

/** 网页 URL 导入结果 */
@Getter
@Setter
public class UrlImportResultVO {
    private String title;
    private String sourceUrl;
    private int contentLength;
    private String preview;
}
