package com.yansheng.aiknowledgebase.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class WaypointCreateDTO {
    @NotNull(message = "文件ID不能为空")
    private Long fileId;

    @NotBlank(message = "跳转点名称不能为空")
    @Size(max = 120, message = "跳转点名称不能超过120个字符")
    private String title;

    @NotBlank(message = "定位摘录不能为空")
    @Size(max = 600, message = "定位摘录不能超过600个字符")
    private String excerpt;

    @Size(max = 500, message = "备注不能超过500个字符")
    private String note;

    /** concept | pitfall | prerequisite | exam (允许自定义短标签，最多 32 字) */
    @Size(max = 32, message = "标签不能超过32个字符")
    private String tag;

    /** 可选：串联的下一跳目标跳转点ID（须归属当前用户） */
    private Long targetWaypointId;
}
