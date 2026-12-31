package com.aic4j.service.impl.conversation;

import com.aic4j.security.SecretCipher;
import com.aic4j.service.GraphTurn;
import com.aic4j.service.MemoryConflictException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Component;

/**
 * 请求重试的短期回执。键由服务端会话和请求号共同决定，值加密保存。
 * 图检查点负责断点恢复，回执只用于识别同一请求，绝不凭回执执行工具。
 */
@Component
public class TurnReceipts {
    private final RedissonClient redis;
    private final SecretCipher cipher;
    private final ObjectMapper json;

    /**
     * @param redis 与检查点使用同一逻辑库
     * @param cipher 使用项目主密钥保护可能包含个人信息的结果
     * @param mapper 独立复制排序设置，保证相同字段不同顺序仍产生相同摘要
     */
    public TurnReceipts(RedissonClient redis, SecretCipher cipher, ObjectMapper mapper) {
        this.redis = redis;
        this.cipher = cipher;
        this.json = mapper.copy().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    }

    /** 先序列化再计算摘要，避免靠拼接分隔符区分字段边界。 */
    String digest(Object value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(json.writeValueAsBytes(value)));
        } catch (Exception error) { throw new IllegalArgumentException("无法建立请求摘要", error); }
    }

    /**
     * 为一次模型读取快照生成稳定版本。原始密钥和调用地址不进入图状态。
     * @param config 当前租户的配置和同版本路由，演示模型为空
     * @return 可用于图节点间一致性校验的摘要
     */
    public String modelVersion(com.aic4j.entity.ModelConfig config) {
        if (config == null) return "";
        return digest(java.util.Arrays.asList(config.id, config.provider, config.model, config.route, config.keyCiphertext));
    }

    /** 只记录可安全比较的配置摘要，提示词中的用户输入替换值由原始消息恢复。 */
    String configScope(Map<String, Object> state) {
        Map<String, Object> selected = new java.util.TreeMap<>();
        for (String key : List.of("agentId", "knowledgeId", "memoryLibraryId", "entityBindings", "provider", "model",
                "agentConfigHash", "reviewMode", "historyTurns", "historyArchiveEnabled", "permissionScope", "toolScope"))
            selected.put(key, state.get(key));
        return digest(selected);
    }

    /** @return 调用者实际提交的信息指纹，同一个请求号改变问题或技能时必须拒绝 */
    String fingerprint(GraphTurn turn) { return digest(turn); }

    /** 用于重复发送请求时核实是否仍然指向同一次提问。 */
    boolean matches(Map<String, Object> data, GraphTurn turn) {
        return fingerprint(turn).equals(data.get("requestHash"));
    }

    /** 仅在配置和消息都一致时返回加密回执，防止旧授权范围的答案跨上下文复用。 */
    @SuppressWarnings("unchecked")
    Map<String, Object> load(String id, GraphTurn turn, Map<String, Object> input) {
        String raw = bucket(id).get();
        if (raw == null) return null;
        try {
            Map<String, Object> entry = json.readValue(cipher.decrypt(raw), new TypeReference<Map<String, Object>>() {});
            if (!Objects.equals(id, entry.get("turnId")) || !matches(entry, turn)
                    || !configScope(input).equals(entry.get("configScope")))
                throw new MemoryConflictException("请求号重复且本轮输入或权限已变化");
            return (Map<String, Object>) entry.get("result");
        } catch (java.io.IOException error) {
            throw new IllegalStateException("无法读取本轮回执", error);
        }
    }

    /** 仅缓存已完成的轮次，过期后由会话检查点负责最近一轮的恢复。 */
    void save(String id, Map<String, Object> data, Map<String, Object> result, boolean compatible) {
        Map<String, Object> entry = Map.of("turnId", id, "requestHash", data.get("requestHash"),
                "configScope", data.get("configScope"), "result", result);
        try {
            bucket(id).set(cipher.encrypt(json.writeValueAsString(entry)),
                    compatible ? 60 : 1440, TimeUnit.MINUTES);
        } catch (java.io.IOException error) {
            throw new IllegalStateException("无法保存对话回执", error);
        }
    }

    /** 轮次摘要已经绑定会话与调用主体，键中不使用明文用户标识。 */
    /** 只有在已核实会话归属并持有锁时，才清除该轮的加密回执。 */
    void clear(String turnId) {
        if (turnId.matches("[a-f0-9]{64}")) bucket(turnId).delete();
    }

    private RBucket<String> bucket(String id) {
        return redis.getBucket("aic4j:v2:receipt:" + id, StringCodec.INSTANCE);
    }
}
