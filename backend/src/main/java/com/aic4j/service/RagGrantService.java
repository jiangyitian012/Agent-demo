package com.aic4j.service;

import com.aic4j.entity.RagWindow;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 第三方接入凭据的文档版本授权，统计与原文访问相互独立。 */
public interface RagGrantService {
    /** 列出该接入凭据可配置的自动导入发布版本，不读取正文。 */
    List<Map<String, Object>> list(long keyId);

    /** 仅更新绑定智能体所在知识库的生效版本。 */
    void save(long keyId, long versionId, boolean text, boolean stats);

    /** 以受控行列范围替换整版授权，规则保存前再次检查字段及版本归属。 */
    void restrict(long keyId, long versionId, JsonNode window);

    /** 仅返回当前凭据在绑定知识库内的已配置范围，用于内部图统计。 */
    Map<Long, RagWindow> windows(long keyId, long knowledgeId);

    /** 外部访问只允许经过身份校验的受限查询。 */
    Map<String, Object> query(long keyId, long tableId, JsonNode body);

    /** 计算第三方允许访问的版本集合，空集合必须保持为拒绝全部。 */
    Set<Long> allowed(long keyId, long knowledgeId, boolean stats);

    /** 可查询的统计候选，仅用于缩小范围，执行前仍必须带凭据校验行列约束。 */
    default Set<Long> statisticalVersions(long keyId, long knowledgeId) {
        var ids = new java.util.LinkedHashSet<>(allowed(keyId, knowledgeId, true));
        for (var rule : windows(keyId, knowledgeId).values()) {
            if (Boolean.TRUE.equals(rule.allowStats)) ids.add(rule.versionId);
        }
        return ids;
    }

    /** 计算第三方会话的知识授权范围标识，授权变化后旧检查点不得自动带入。 */
    String scope(long keyId, long knowledgeId);
}
