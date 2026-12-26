package com.yansheng.aiknowledgebase.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/** 网页 URL 一键导入请求 */
@Getter
@Setter
public class UrlImportDTO {

    @NotBlank(message = "URL 不能为空")
    @Size(max = 2000, message = "URL 长度不能超过 2000 个字符")
    private String url;

    @Size(max = 200, message = "标题长度不能超过 200 个字符")
    private String title;
}
