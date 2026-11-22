package com.yansheng.aiknowledgebase.vo;

import lombok.Getter;
import lombok.Setter;
import java.util.List;

@Getter @Setter
public class LearningQuestionDraftVO extends LearningSelfCheckVO {
    private List<LearningCriterionVO> criteria;
}
