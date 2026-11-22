package com.yansheng.aiknowledgebase.service;

import com.aliyun.dashvector.DashVectorCollection;
import com.aliyun.dashvector.models.CollectionMeta;
import com.aliyun.dashvector.proto.Status;

/** Local validation only; never creates, deletes, polls or migrates a collection. */
public final class VectorCollectionInitializer {
    private VectorCollectionInitializer() {}

    public static void requireReady(CollectionMeta meta, int expectedDimension) {
        if (meta == null) throw new IllegalStateException("向量集合缺少元信息");
        if (meta.getDimension() != expectedDimension) {
            throw new IllegalStateException("向量集合维度不匹配，期望=" + expectedDimension + "，实际=" + meta.getDimension());
        }
        if (!Status.SERVING.name().equals(meta.getStatus())) {
            throw new IllegalStateException("向量集合尚未就绪，status=" + meta.getStatus());
        }
    }

    public static DashVectorCollection requireReady(DashVectorCollection collection, int expectedDimension) {
        if (collection == null || !collection.isSuccess()) {
            throw new IllegalStateException("向量集合获取失败或返回失败句柄");
        }
        requireReady(collection.getCollectionMeta(), expectedDimension);
        return collection;
    }
}
