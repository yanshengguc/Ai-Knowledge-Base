package com.yansheng.aiknowledgebase.service;

import com.aliyun.dashvector.*;
import com.aliyun.dashvector.common.ErrorCode;
import com.aliyun.dashvector.models.*;
import com.aliyun.dashvector.models.requests.*;
import com.aliyun.dashvector.models.responses.Response;
import com.yansheng.aiknowledgebase.entity.MemoryEntity;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.util.*;

/** Only long_term_memory_durable; no content body and no eager application-start provider calls. */
@Service
@Slf4j
public class DurableMemoryVectorStore {
    public record Hit(String id, float distance) {}

    private static final String COLLECTION = "long_term_memory_durable";
    private final String apiKey;
    private final String endpoint;
    private final int dimensions;
    private boolean attempted;
    private volatile DashVectorCollection collection;

    public DurableMemoryVectorStore(@Value("${dashvector.api-key}") String apiKey,
                                    @Value("${dashvector.endpoint}") String endpoint,
                                    @Value("${spring.ai.dashscope.embedding.options.dimensions}") int dimensions) {
        this.apiKey = apiKey;
        this.endpoint = endpoint;
        this.dimensions = dimensions;
    }

    public synchronized boolean ensureAvailable(boolean explicit) {
        if (collection != null) return true;
        if (attempted && !explicit) return false;
        attempted = true;
        collection = null;
        if (dimensions <= 0) return false;
        try {
            DashVectorClient client = new DashVectorClient(apiKey, endpoint);
            Response<CollectionMeta> described = client.describe(COLLECTION);
            if (described == null) return false;
            if (described.isSuccess()) {
                VectorCollectionInitializer.requireReady(described.getOutput(), dimensions);
            } else if (described.getCode() == ErrorCode.INEXISTENT_COLLECTION.getCode()) {
                Response<Void> created = client.create(CreateCollectionRequest.builder()
                        .name(COLLECTION).dimension(dimensions).timeout(30).build());
                if (created == null || !created.isSuccess()) return false;
            } else {
                return false;
            }
            collection = VectorCollectionInitializer.requireReady(client.get(COLLECTION), dimensions);
            return true;
        } catch (Exception failure) {
            log.warn("持久记忆向量初始化未确认: {}", failure.getClass().getSimpleName());
            return false;
        }
    }

    private DashVectorCollection require() {
        DashVectorCollection ready = collection;
        if (ready == null) throw new IllegalStateException("持久记忆向量不可用");
        return ready;
    }

    private static boolean ok(Response<?> response) {
        return response != null && response.isSuccess() && response.getOutput() != null;
    }

    private static boolean operation(Response<List<DocOpResult>> response, String id) {
        return ok(response) && response.getOutput().size() == 1 && response.getOutput().get(0) != null
                && id.equals(response.getOutput().get(0).getId()) && response.getOutput().get(0).getCode() == 0;
    }

    private Response<Map<String, Doc>> fetch(String id) {
        return require().fetch(FetchDocRequest.builder().ids(List.of(id)).build());
    }

    public boolean upsert(MemoryEntity row, float[] vector) {
        if (vector == null || vector.length != dimensions) return false;
        List<Float> values = new ArrayList<>();
        for (float value : vector) values.add(value);
        Doc doc = Doc.builder().id(row.getId())
                .vector(com.aliyun.dashvector.models.Vector.builder().value(values).build())
                .field("user_id", row.getUserId()).field("content_hash", row.getContentHash())
                .field("created_at", row.getCreatedAt().toString()).build();
        if (!operation(require().upsert(UpsertDocRequest.builder().doc(doc).build()), row.getId())) return false;
        Response<Map<String, Doc>> read = fetch(row.getId());
        if (!ok(read)) return false;
        Doc actual = read.getOutput().get(row.getId());
        if (actual == null || !row.getId().equals(actual.getId()) || actual.getFields() == null) return false;
        try {
            return new BigDecimal(String.valueOf(actual.getFields().get("user_id")))
                    .compareTo(BigDecimal.valueOf(row.getUserId())) == 0
                    && row.getContentHash().equals(actual.getFields().get("content_hash"));
        } catch (Exception malformed) {
            return false;
        }
    }

    public boolean delete(String id) {
        Response<Map<String, Doc>> before = fetch(id);
        if (!ok(before)) return false;
        if (before.getOutput().isEmpty()) return true;
        if (before.getOutput().size() != 1 || before.getOutput().get(id) == null
                || !id.equals(before.getOutput().get(id).getId())) return false;
        if (!operation(require().delete(DeleteDocRequest.builder().ids(List.of(id)).build()), id)) return false;
        Response<Map<String, Doc>> after = fetch(id);
        return ok(after) && after.getOutput().isEmpty();
    }

    public List<Hit> query(Long userId, float[] vector, int topK) {
        if (vector == null || vector.length != dimensions) throw new IllegalStateException("记忆查询维度无效");
        List<Float> values = new ArrayList<>();
        for (float value : vector) values.add(value);
        Response<List<Doc>> response = require().query(QueryDocRequest.builder()
                .vector(com.aliyun.dashvector.models.Vector.builder().value(values).build())
                .filter("user_id = " + userId).topk(Math.min(100, Math.max(1, topK))).build());
        if (!ok(response)) throw new IllegalStateException("记忆查询未确认");
        List<Hit> result = new ArrayList<>();
        for (Doc doc : response.getOutput()) {
            if (doc == null || doc.getId() == null || doc.getId().isBlank()) {
                throw new IllegalStateException("记忆查询返回无效ID");
            }
            result.add(new Hit(doc.getId(), doc.getScore()));
        }
        return result;
    }
}
