package com.aic4j.model;

import com.aic4j.entity.RetrievalModel;
import com.alibaba.dashscope.embeddings.TextEmbedding;
import com.alibaba.dashscope.embeddings.TextEmbeddingParam;
import com.alibaba.dashscope.embeddings.TextEmbeddingResult;
import com.alibaba.dashscope.embeddings.TextEmbeddingResultItem;
import com.alibaba.dashscope.exception.ApiException;
import com.alibaba.dashscope.rerank.TextReRank;
import com.alibaba.dashscope.rerank.TextReRankOutput;
import com.alibaba.dashscope.rerank.TextReRankParam;
import com.alibaba.dashscope.rerank.TextReRankResult;
import java.util.*;
import org.springframework.stereotype.Component;

/**
 * 百炼检索模型适配器：通过 DashScope SDK 调用文本向量化和文本重排序模型。
 * 调用前使用配置中的地址、模型名和密钥；调用后检查结果数量、向量维度和候选下标。
 */
@Component
public class BailianRetrievalAdapter implements RetrievalAdapter {
    /**
     * 返回当前检索适配器支持的服务商编码。
     *
     * @return BAILIAN
     */
    public String provider() {
        return "BAILIAN";
    }

    /**
     * 调用百炼向量模型，将输入文本转换为指定维度的向量。
     * 根据 query 参数设置 QUERY 或 DOCUMENT 文本类型，并校验返回条数和每条向量的维度。
     *
     * @param model 包含模型名、接口地址和向量维度的配置
     * @param key 百炼接口密钥
     * @param texts 待向量化的文本列表
     * @param query true 表示查询问题，false 表示待索引的文档内容
     * @return 与输入文本数量一致的向量列表
     * @throws IllegalStateException 模型调用失败、返回向量缺失或维度不一致时抛出
     */
    public List<List<Double>> embed(
            RetrievalModel model, String key, List<String> texts, boolean query) {
        try {
            // 查询和文档使用不同的 textType，便于模型采用对应的向量化方式。
            TextEmbeddingParam param =
                    TextEmbeddingParam.builder()
                            .apiKey(key)
                            .model(model.model)
                            .texts(texts)
                            .dimension(model.dimension)
                            .textType(
                                    query
                                            ? TextEmbeddingParam.TextType.QUERY
                                            : TextEmbeddingParam.TextType.DOCUMENT)
                            .build();
            TextEmbeddingResult response = new TextEmbedding(model.baseUrl).call(param);
            if (response.getOutput() == null || response.getOutput().getEmbeddings() == null)
                throw new IllegalStateException("百炼没有返回向量");
            List<List<Double>> vectors = new ArrayList<List<Double>>();
            for (TextEmbeddingResultItem item : response.getOutput().getEmbeddings())
                vectors.add(item.getEmbedding());
            // 入库或召回前验证向量数量及维度，避免错误索引与不兼容的相似度计算。
            if (vectors.size() != texts.size()) throw new IllegalStateException("百炼返回的向量数量不匹配");
            for (List<Double> vector : vectors)
                if (vector == null || vector.size() != model.dimension)
                    throw new IllegalStateException("模型返回的向量维度与配置不一致");
            return vectors;
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw unavailable("向量", error);
        }
    }

    /**
     * 调用百炼重排序模型，按问题与候选文本的相关性返回候选原始下标和分数。
     *
     * @param model 包含模型名及接口地址的检索模型配置
     * @param key 百炼接口密钥
     * @param query 用户检索问题
     * @param documents 按输入顺序排列的候选文本
     * @param topN 请求返回的最多候选数
     * @return 包含 index 和 score 的排序结果列表
     * @throws IllegalStateException 模型调用失败、结果缺失或候选下标越界时抛出
     */
    public List<Map<String, Object>> rerank(
            RetrievalModel model, String key, String query, List<String> documents, int topN) {
        try {
            TextReRankParam param =
                    TextReRankParam.builder()
                            .apiKey(key)
                            .model(model.model)
                            .query(query)
                            .documents(documents)
                            .topN(topN)
                            .returnDocuments(false)
                            .build();
            TextReRankResult response = new TextReRank("http", model.baseUrl).call(param);
            if (response.getOutput() == null || response.getOutput().getResults() == null)
                throw new IllegalStateException("百炼没有返回排序结果");
            List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
            for (TextReRankOutput.Result item : response.getOutput().getResults()) {
                if (item.getIndex() == null
                        || item.getIndex() < 0
                        || item.getIndex() >= documents.size())
                    throw new IllegalStateException("百炼返回的排序序号无效");
                result.add(Map.of("index", item.getIndex(), "score", item.getRelevanceScore()));
            }
            return result;
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw unavailable("重排序", error);
        }
    }

    /**
     * 将 SDK 异常转成可供管理员处理的固定提示。供应商原始报文中可能带有请求标识或输入片段，
     * 不将原始消息拼到接口响应中。账户暂停时换密钥或立即重试同一任务都不能消除原因。
     *
     * @param capability 平台内部固定的能力名称，向量或重排序
     * @param error 当前调用抛出的 SDK 异常
     * @return 保留原始异常链的服务异常，响应只暴露明确识别的中文原因
     */
    static IllegalStateException unavailable(String capability, Exception error) {
        Throwable cause = error;
        // SDK 可能再次包装上游异常。限制遍历深度，避免异常链成环导致请求无法结束。
        for (int depth = 0; depth < 5 && cause != null; depth++) {
            if (cause instanceof ApiException api && api.getStatus() != null
                    && "Arrearage".equals(api.getStatus().getCode())) {
                return new IllegalStateException("百炼账户欠费，" + capability + "服务已暂停。请恢复账户后再测试。", error);
            }
            cause = cause.getCause();
        }
        return new IllegalStateException("百炼" + capability + "模型调用失败，请检查服务地址、密钥、模型和权限", error);
    }
}
