package com.yansheng.aiknowledgebase.dto;

import lombok.Data;

/** A self-check is limited to one server-validated outline node. */
@Data
public class LearningSelfCheckDTO {
    private Long nodeId;
}
