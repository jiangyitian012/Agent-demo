package com.aic4j.model;

import com.aic4j.entity.RetrievalModel;
import java.util.List;
import java.util.Map;

/**
 * 检索模型适配器接口：屏蔽各厂商向量化与重排序接口的差异。
 * 向量化供索引和召回使用，重排序用于对已召回的候选重新评分。
 */
public interface RetrievalAdapter {
    /**
     * 标识当前适配器支持的模型服务商。
     *
     * @return 服务商编码
     */
    String provider();

    /**
     * 调用厂商向量模型，将一批查询文本或文档内容转换为数值向量。
     *
     * @param model 向量模型的名称、地址与维度配置
     * @param key 本次调用使用的模型接口密钥
     * @param texts 按输入顺序排列的待向量化文本
     * @param query true 表示查询文本，false 表示文档内容
     * @return 与输入文本对应的向量列表
     */
    List<List<Double>> embed(RetrievalModel model, String key, List<String> texts, boolean query);

    /**
     * 调用厂商重排序模型，对查询和候选文本之间的相关性重新评分。
     *
     * @param model 重排序模型配置
     * @param key 本次调用使用的模型接口密钥
     * @param query 用户查询文本
     * @param documents 待排序的候选文本列表
     * @param topN 期望返回的候选数量
     * @return 每项包含原始候选下标和相关性分数的排序结果
     */
    List<Map<String, Object>> rerank(
            RetrievalModel model, String key, String query, List<String> documents, int topN);
}
