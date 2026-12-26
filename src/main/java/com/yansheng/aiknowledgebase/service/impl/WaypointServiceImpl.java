package com.yansheng.aiknowledgebase.service.impl;

import com.yansheng.aiknowledgebase.dto.WaypointCreateDTO;
import com.yansheng.aiknowledgebase.dto.WaypointUpdateDTO;
import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.entity.KnowledgeEntity;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.entity.WaypointEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.KnowledgeMapper;
import com.yansheng.aiknowledgebase.mapper.WaypointMapper;
import com.yansheng.aiknowledgebase.service.WaypointService;
import com.yansheng.aiknowledgebase.utils.UserContext;
import com.yansheng.aiknowledgebase.vo.WaypointVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Slf4j
@Service
public class WaypointServiceImpl implements WaypointService {

    private static final String DEFAULT_TAG = "concept";
    private static final Set<String> PRESET_TAGS = Set.of("concept", "pitfall", "prerequisite", "exam");
    private static final int MAX_TITLE_LEN = 120;
    private static final int MAX_EXCERPT_LEN = 600;
    private static final int MAX_NOTE_LEN = 500;
    private static final int MAX_TAG_LEN = 32;
    private static final int MAX_CHAIN_STEPS = 50;

    private final WaypointMapper waypointMapper;
    private final FileMapper fileMapper;
    private final KnowledgeMapper knowledgeMapper;

    public WaypointServiceImpl(WaypointMapper waypointMapper,
                               FileMapper fileMapper,
                               KnowledgeMapper knowledgeMapper) {
        this.waypointMapper = waypointMapper;
        this.fileMapper = fileMapper;
        this.knowledgeMapper = knowledgeMapper;
    }

    @Override
    public boolean isAvailable() {
        try {
            return waypointMapper.schemaAvailable();
        } catch (DataAccessException e) {
            log.warn("跳转点表结构不可用: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public List<WaypointVO> list(Long fileId, Long knowledgeId, String tag, String keyword) {
        Long userId = requireUser().getId();
        if (!isAvailable()) {
            return List.of();
        }
        String cleanTag = normalizeFilter(tag, MAX_TAG_LEN);
        String cleanKeyword = normalizeFilter(keyword, 100);
        try {
            List<WaypointVO> rows = waypointMapper.selectByUser(userId, fileId, knowledgeId, cleanTag, cleanKeyword);
            return rows == null ? List.of() : rows;
        } catch (DataAccessException e) {
            log.warn("查询跳转点降级为空: {}", e.getClass().getSimpleName());
            return List.of();
        }
    }

    @Override
    public WaypointVO create(WaypointCreateDTO dto) {
        UserEntity user = requireUser();
        Long userId = user.getId();
        requireAvailable();
        if (dto == null || dto.getFileId() == null || dto.getFileId() <= 0) {
            throw new BusinessException("文件ID无效");
        }
        String title = sanitizeRequired(dto.getTitle(), MAX_TITLE_LEN, "跳转点名称不能为空");
        String excerpt = sanitizeRequired(dto.getExcerpt(), MAX_EXCERPT_LEN, "定位摘录不能为空");
        String note = sanitizeOptional(dto.getNote(), MAX_NOTE_LEN);
        String tag = normalizeTag(dto.getTag());

        FileEntity file = fileMapper.selectById(dto.getFileId());
        if (file == null) {
            throw new BusinessException("文件不存在");
        }
        if (file.getUserId() != null && !userId.equals(file.getUserId())) {
            throw new BusinessException("无权在该文件下创建跳转点");
        }
        KnowledgeEntity knowledge = knowledgeMapper.selectById(file.getKnowledgeId());
        if (knowledge == null
                || !userId.equals(knowledge.getUserId())
                || !user.getUsername().equals(knowledge.getAuthor())) {
            throw new BusinessException("无权在该文件下创建跳转点");
        }

        Long targetId = dto.getTargetWaypointId();
        if (targetId != null) {
            verifyTargetOwned(targetId, userId, null);
        }

        WaypointEntity entity = new WaypointEntity();
        entity.setUserId(userId);
        entity.setKnowledgeId(knowledge.getId());
        entity.setFileId(file.getId());
        entity.setTitle(title);
        entity.setExcerpt(excerpt);
        entity.setNote(note);
        entity.setTag(tag);
        entity.setTargetWaypointId(targetId);
        entity.setSortOrder(0);

        int inserted;
        try {
            inserted = waypointMapper.insert(entity);
        } catch (DataAccessException e) {
            log.warn("创建跳转点写库失败: userId={}, fileId={}, targetId={}, err={}",
                    userId, file.getId(), targetId, e.getClass().getSimpleName());
            throw new BusinessException("保存跳转点失败，关联文件或目标跳转点可能已变更，请刷新后重试");
        }
        if (inserted != 1 || entity.getId() == null) {
            throw new BusinessException("保存跳转点失败，请重试");
        }
        return waypointMapper.selectOwnedById(entity.getId(), userId);
    }

    @Override
    public WaypointVO update(Long id, WaypointUpdateDTO dto) {
        Long userId = requireUser().getId();
        requireAvailable();
        if (id == null || id <= 0) {
            throw new BusinessException("跳转点ID无效");
        }
        if (dto == null) {
            throw new BusinessException("请求参数不能为空");
        }
        WaypointVO existing = waypointMapper.selectOwnedById(id, userId);
        if (existing == null) {
            throw new BusinessException("跳转点不存在或无权限");
        }

        String title = dto.getTitle() != null
                ? sanitizeRequired(dto.getTitle(), MAX_TITLE_LEN, "跳转点名称不能为空")
                : existing.getTitle();
        String note = dto.getNote() != null
                ? sanitizeOptional(dto.getNote(), MAX_NOTE_LEN)
                : existing.getNote();
        String tag = dto.getTag() != null
                ? normalizeTag(dto.getTag())
                : existing.getTag();

        Long targetId = existing.getTargetWaypointId();
        if (Boolean.TRUE.equals(dto.getClearTarget())) {
            targetId = null;
        } else if (dto.getTargetWaypointId() != null) {
            verifyTargetOwned(dto.getTargetWaypointId(), userId, id);
            targetId = dto.getTargetWaypointId();
        }

        WaypointEntity entity = new WaypointEntity();
        entity.setId(id);
        entity.setTitle(title);
        entity.setNote(note);
        entity.setTag(tag);
        entity.setTargetWaypointId(targetId);

        int updated;
        try {
            updated = waypointMapper.updateOwned(entity, userId);
        } catch (DataAccessException e) {
            log.warn("更新跳转点写库失败: id={}, userId={}, targetId={}, err={}",
                    id, userId, targetId, e.getClass().getSimpleName());
            throw new BusinessException("更新跳转点失败，目标跳转点可能已被删除，请刷新后重试");
        }
        if (updated != 1) {
            throw new BusinessException("更新跳转点失败");
        }
        return waypointMapper.selectOwnedById(id, userId);
    }

    @Override
    public void delete(Long id) {
        Long userId = requireUser().getId();
        requireAvailable();
        if (id == null || id <= 0) {
            throw new BusinessException("跳转点ID无效");
        }
        int deleted = waypointMapper.deleteOwned(id, userId);
        if (deleted != 1) {
            throw new BusinessException("跳转点不存在或无权限");
        }
    }

    private void verifyTargetOwned(Long targetId, Long userId, Long selfId) {
        if (targetId <= 0) {
            throw new BusinessException("关联目标跳转点无效");
        }
        if (selfId != null && selfId.equals(targetId)) {
            throw new BusinessException("不能将跳转点关联到自身");
        }
        WaypointVO target = waypointMapper.selectOwnedById(targetId, userId);
        if (target == null) {
            throw new BusinessException("关联的目标跳转点不存在或无权限");
        }
        if (selfId != null) {
            Set<Long> visited = new HashSet<>();
            visited.add(targetId);
            Long cursorId = target.getTargetWaypointId();
            int steps = 0;
            while (cursorId != null) {
                if (selfId.equals(cursorId) || !visited.add(cursorId)) {
                    throw new BusinessException("不能形成循环跳转链");
                }
                if (++steps >= MAX_CHAIN_STEPS) {
                    throw new BusinessException("跳转链层级过深，最多支持" + MAX_CHAIN_STEPS + "级");
                }
                WaypointVO next = waypointMapper.selectOwnedById(cursorId, userId);
                if (next == null) {
                    break;
                }
                cursorId = next.getTargetWaypointId();
            }
        }
    }

    private void requireAvailable() {
        if (!isAvailable()) {
            throw new BusinessException("跳转点数据表尚未初始化，请先执行 20261222-knowledge-waypoint.sql 迁移");
        }
    }

    private UserEntity requireUser() {
        UserEntity user = UserContext.get();
        if (user == null || user.getId() <= 0
                || user.getUsername() == null || user.getUsername().isBlank()) {
            throw new BusinessException("未登录");
        }
        return user;
    }

    private String sanitizeRequired(String raw, int maxLen, String emptyMsg) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) {
            throw new BusinessException(emptyMsg);
        }
        if (s.length() > maxLen) {
            throw new BusinessException("内容长度不能超过" + maxLen + "个字符");
        }
        return s;
    }

    private String sanitizeOptional(String raw, int maxLen) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return null;
        }
        if (s.length() > maxLen) {
            throw new BusinessException("备注不能超过" + maxLen + "个字符");
        }
        return s;
    }

    private String normalizeTag(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_TAG;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > MAX_TAG_LEN) {
            throw new BusinessException("标签不能超过" + MAX_TAG_LEN + "个字符");
        }
        String lower = trimmed.toLowerCase();
        return PRESET_TAGS.contains(lower) ? lower : trimmed;
    }

    private String normalizeFilter(String raw, int maxLen) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.trim();
        return s.length() > maxLen ? s.substring(0, maxLen) : s;
    }
}
