package com.yansheng.aiknowledgebase.controller;

import com.yansheng.aiknowledgebase.common.Result;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.service.*;
import com.yansheng.aiknowledgebase.utils.UserContext;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class MemoryController {
    private final DurableMemoryService memory;
    private final AdminService admin;
    private final RateLimitService limits;

    public MemoryController(DurableMemoryService memory, AdminService admin, RateLimitService limits) {
        this.memory = memory;
        this.admin = admin;
        this.limits = limits;
    }

    private Long user() {
        Long id = UserContext.getUserId();
        if (id == null) throw new BusinessException("权限不足");
        memory.requireUser(id);
        return id;
    }

    @GetMapping("/memory/status")
    public Result<?> status() {
        return Result.success(memory.status(user()));
    }

    @GetMapping("/memory")
    public Result<?> list(@RequestParam(defaultValue = "1") int page,
                          @RequestParam(defaultValue = "10") int size,
                          @RequestParam(defaultValue = "false") boolean includeDeleted) {
        return Result.success(memory.list(user(), page, size, includeDeleted));
    }

    @DeleteMapping("/memory/{id}")
    public Result<?> delete(@PathVariable String id) {
        return Result.success(memory.delete(user(), id));
    }

    @PostMapping("/memory/retry")
    public Result<?> retry(@RequestParam(defaultValue = "10") int limit) {
        Long user = user();
        limits.check(user, "memory-retry", 3);
        return Result.success(memory.retry(user, limit));
    }

    @PostMapping("/admin/memory/retry-deletions")
    public Result<?> cleanup(@RequestParam(defaultValue = "10") int limit) {
        Long user = user();
        admin.requireAdmin();
        limits.check(user, "memory-delete-retry", 3);
        return Result.success(memory.retryDeletions(user, limit));
    }
}
