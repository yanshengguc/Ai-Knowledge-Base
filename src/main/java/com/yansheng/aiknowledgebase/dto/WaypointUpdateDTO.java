package com.yansheng.aiknowledgebase.dto;

import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class WaypointUpdateDTO {
    @Size(max = 120, message = "跳转点名称不能超过120个字符")
    private String title;

    @Size(max = 500, message = "备注不能超过500个字符")
    private String note;

    @Size(max = 32, message = "标签不能超过32个字符")
    private String tag;

    /** 目标跳转点ID；配合 clearTarget=true 可显式解除关联 */
    private Long targetWaypointId;

    private Boolean clearTarget;
}
