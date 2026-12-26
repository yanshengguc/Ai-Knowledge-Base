package com.yansheng.aiknowledgebase.mapper;

import com.yansheng.aiknowledgebase.entity.MemoryEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface MemoryMapper {
    int tableCount();
    boolean schemaAvailable();
    boolean userExists(@Param("userId") Long userId);
    Long lockUser(@Param("userId") Long userId);
    LocalDateTime now();
    MemoryEntity lockRecord(@Param("id") String id);
    MemoryEntity selectAny(@Param("id") String id);
    MemoryEntity findLive(@Param("userId") Long userId, @Param("hash") String hash);
    int insert(@Param("row") MemoryEntity row, @Param("retentionDays") int days);
    int expire(@Param("userId") Long userId);
    long countLive(@Param("userId") Long userId);
    List<MemoryEntity> oldest(@Param("userId") Long userId, @Param("limit") int limit);
    int tombstone(@Param("id") String id, @Param("userId") Long userId, @Param("reason") String reason);
    int tombstoneUser(@Param("userId") Long userId);
    int busyCount(@Param("userId") Long userId);
    int claim(@Param("id") String id, @Param("userId") Long userId, @Param("token") String token,
              @Param("seconds") int seconds, @Param("explicit") boolean explicit);
    int finishIndex(@Param("id") String id, @Param("userId") Long userId, @Param("token") String token);
    int finishDelete(@Param("id") String id, @Param("userId") Long userId, @Param("token") String token,
                     @Param("claimedUpdatedAt") LocalDateTime claimedUpdatedAt);
    int release(@Param("id") String id, @Param("userId") Long userId, @Param("token") String token,
                @Param("error") String error);
    int flagTombstone(@Param("id") String id, @Param("userId") Long userId);
    int semanticDuplicate(@Param("id") String id, @Param("userId") Long userId, @Param("token") String token);
    List<MemoryEntity> visibleReady(@Param("userId") Long userId, @Param("ids") List<String> ids);
    List<MemoryEntity> page(@Param("userId") Long userId, @Param("includeDeleted") boolean deleted,
                            @Param("limit") int limit, @Param("offset") long offset);
    long countPage(@Param("userId") Long userId, @Param("includeDeleted") boolean deleted);
    List<MemoryEntity> pageSearch(@Param("userId") Long userId, @Param("includeDeleted") boolean deleted,
                                  @Param("query") String query, @Param("limit") int limit, @Param("offset") long offset);
    long countPageSearch(@Param("userId") Long userId, @Param("includeDeleted") boolean deleted,
                         @Param("query") String query);
    int updateContent(@Param("id") String id, @Param("userId") Long userId,
                      @Param("content") String content, @Param("hash") String hash);
    List<MemoryEntity> candidates(@Param("userId") Long userId, @Param("tombstonesOnly") boolean tombstonesOnly,
                                  @Param("limit") int limit);
}
