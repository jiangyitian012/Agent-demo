package com.aic4j.model;

import com.aic4j.entity.RetrievalModel;
import com.alibaba.dashscope.embeddings.TextEmbedding;
import com.alibaba.dashscope.embeddings.TextEmbeddingParam;
import com.alibaba.dashscope.embeddings.TextEmbeddingResult;
import com.alibaba.dashscope.embeddings.TextEmbeddingResultItem;
import com.alibaba.dashscope.rerank.TextReRank;
import com.alibaba.dashscope.rerank.TextReRankOutput;
import com.alibaba.dashscope.rerank.TextReRankParam;
import com.alibaba.dashscope.rerank.TextReRankResult;
import java.util.*;
import org.springframework.stereotype.Component;

/** 使用百炼官方 SDK 调用文本向量和文本重排序模型。 */
@Component
public class BailianRetrievalAdapter implements RetrievalAdapter {
    public String provider() {
        return "BAILIAN";
    }

    public List<List<Double>> embed(
            RetrievalModel model, String key, List<String> texts, boolean query) {
        try {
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
            if (vectors.size() != texts.size()) throw new IllegalStateException("百炼返回的向量数量不匹配");
            for (List<Double> vector : vectors)
                if (vector == null || vector.size() != model.dimension)
                    throw new IllegalStateException("模型返回的向量维度与配置不一致");
            return vectors;
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException("百炼向量模型调用失败，请检查服务地址、密钥、模型和权限", error);
        }
    }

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
            throw new IllegalStateException("百炼重排序模型调用失败，请检查服务地址、密钥、模型和权限", error);
        }
    }
}
