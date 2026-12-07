/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.vector;

import java.util.ArrayList;
import java.util.List;

/**
 * 向量化模型：把文本压成定长向量。
 *
 * <p>抽象出来是为了三件事可替换：模型（OpenAI / 通义 / BGE / 本地）、维度、批大小。
 * 换模型必须整库重建索引——维度不同就不能混存，这一点由 {@link #dimension()} 和
 * collection/index 名里的模型版本号保证。</p>
 *
 * @author devon
 */
public interface EmbeddingModel {

    /** 单条向量化（内部按批调用时用 {@link #embedBatch}）。 */
    float[] embed(String text);

    /** 批量向量化；默认逐条实现，HTTP 模型应覆写成一次请求。 */
    default List<float[]> embedBatch(List<String> texts) {
        List<float[]> out = new ArrayList<>(texts.size());
        for (String t : texts) {
            out.add(embed(t));
        }
        return out;
    }

    /** 向量维度；collection 名与模型版本绑定，维度变更必须重建。 */
    int dimension();

    /** 模型标识（含版本），用于索引命名与审计。 */
    String modelId();
}
