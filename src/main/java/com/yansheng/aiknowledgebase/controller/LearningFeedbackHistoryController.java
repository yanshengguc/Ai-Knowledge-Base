package com.yansheng.aiknowledgebase.controller;
import com.yansheng.aiknowledgebase.common.Result;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.service.LearningFeedbackHistoryService;
import com.yansheng.aiknowledgebase.vo.*;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/learning")
public class LearningFeedbackHistoryController {
    public record Generate(String requestId) {}
    public record Questioned(Boolean questioned) {}
    private final LearningFeedbackHistoryService service;
    public LearningFeedbackHistoryController(LearningFeedbackHistoryService service){this.service=service;}
    @GetMapping("/feedback/history/status") public Result<LearningRecordStatusVO> status(){return Result.success(service.status());}
    @GetMapping("/records/{id}/feedback/saved") public Result<SavedLearningFeedbackVO> get(@PathVariable Long id){return Result.success(service.get(id));}
    @PostMapping("/records/{id}/feedback/saved") public Result<SavedLearningFeedbackVO> generate(@PathVariable Long id,@RequestBody(required=false) Generate input){
        if(input==null)throw new BusinessException("请提供生成请求标识");return Result.success(service.start(id,input.requestId()));
    }
    @PutMapping("/records/{id}/feedback/saved/questioned") public Result<SavedLearningFeedbackVO> questioned(@PathVariable Long id,@RequestBody(required=false) Questioned input){
        if(input==null || input.questioned()==null)throw new BusinessException("请提供疑问标记");return Result.success(service.questioned(id,input.questioned()));
    }
}
