package com.aic4j.service.impl.agent;

import com.aic4j.entity.AgentOptions;
import com.aic4j.entity.AgentContextOptions;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.AgentOptionsMapper;
import com.aic4j.mapper.AgentContextOptionsMapper;
import com.aic4j.service.AgentOptionsService;
import com.aic4j.service.CatalogService;
import com.aic4j.service.ToolModelService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 保存短期历史窗口与三段式语音模型绑定。 */
@Service
public class AgentOptionsServiceImpl implements AgentOptionsService {
    private final com.aic4j.mapper.GraphPolicyMapper policies;
    private final AgentMapper agents;
    private final AgentOptionsMapper options;
    private final AgentContextOptionsMapper contextOptions;
    private final ToolModelService tools;
    private final CatalogService catalog;

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param agents 智能体配置表，保存模型、提示词、知识库和记忆库绑定对应的数据访问接口。
     * @param options 智能体运行选项表，保存对话轮数和语音能力配置对应的数据访问接口。
     * @param contextOptions 智能体上下文选项表，保存较早对话摘录开关对应的数据访问接口。
     * @param tools 语音和文档识别等工具模型服务。
     * @param catalog 资源目录管理服务。
     */
    public AgentOptionsServiceImpl(
            AgentMapper agents,
            AgentOptionsMapper options,
            AgentContextOptionsMapper contextOptions,
            ToolModelService tools,
            CatalogService catalog, com.aic4j.mapper.GraphPolicyMapper policies) {
        this.policies = policies;
        this.agents = agents;
        this.options = options;
        this.contextOptions = contextOptions;
        this.tools = tools;
        this.catalog = catalog;
    }

    /**
     * 读取智能体选项服务Impl所需的数据并返回结果。
     * @param id 记录标识。
     * @return 返回本次操作生成的结果字段映射。
     */
    public Map<String, Object> get(long id) {
        if (agents.selectById(id) == null) throw new IllegalArgumentException("智能体不存在");
        AgentOptions item = options.selectById(id);
        AgentContextOptions context = contextOptions.selectById(id);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put(
                "historyTurns", item == null || item.historyTurns == null ? 6 : item.historyTurns);
        com.aic4j.entity.GraphPolicy policy = policies.selectById(id);
        result.put("reviewMode", policy == null ? "EVIDENCE" : policy.reviewMode);
        result.put("voiceMode", item == null ? "TEXT" : item.voiceMode);
        result.put("asrConfigId", item == null ? null : item.asrConfigId);
        result.put("ttsConfigId", item == null ? null : item.ttsConfigId);
        result.put("voiceId", item == null ? "stella" : item.voiceId);
        result.put("historyArchiveEnabled", context != null && Boolean.TRUE.equals(context.archiveEnabled));
        return result;
    }

    /**
     * 创建或保存智能体选项服务Impl操作，并返回操作结果。
     * @param id 记录标识。
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    @Transactional
    public Map<String, Object> save(long id, JsonNode body) {
        if (agents.selectById(id) == null) throw new IllegalArgumentException("智能体不存在");
        int turns = body.path("historyTurns").asInt(-1);
        if (!body.path("historyTurns").isIntegralNumber() || turns < 0 || turns > 30)
            throw new IllegalArgumentException("短期记忆轮数应为 0 至 30 的整数");
        String mode = body.path("voiceMode").asText("TEXT");
        if (!List.of("TEXT", "CASCADE").contains(mode))
            throw new IllegalArgumentException("语音管线无效");
        String voice = body.path("voiceId").asText("stella");
        if (!List.of("stella", "tide").contains(voice)) throw new IllegalArgumentException("音色无效");
        Long asr = body.path("asrConfigId").isNumber() ? body.path("asrConfigId").asLong() : null;
        Long tts = body.path("ttsConfigId").isNumber() ? body.path("ttsConfigId").asLong() : null;
        if (asr != null) tools.require(asr, "ASR");
        if (tts != null) tools.require(tts, "TTS");
        if ("CASCADE".equals(mode) && (asr == null || tts == null))
            throw new IllegalArgumentException("三段式语音需选择识别和合成配置");
        AgentOptions item = options.selectById(id);
        boolean create = item == null;
        if (create) {
            item = new AgentOptions();
            item.id = id;
        }
        item.historyTurns = turns;
        item.voiceMode = mode;
        item.asrConfigId = asr;
        item.ttsConfigId = tts;
        item.voiceId = voice;
        if (create) options.insert(item);
        else options.updateById(item);
        // 旧客户端不会提交校对策略，此时保留当前配置。
        if (body.has("reviewMode")) {
            String review = body.path("reviewMode").asText("");
            if (!List.of("EVIDENCE", "ALWAYS", "OFF").contains(review))
                throw new IllegalArgumentException("回答校对策略无效");
            com.aic4j.entity.GraphPolicy policy = new com.aic4j.entity.GraphPolicy();
            policy.id = id;
            policy.reviewMode = review;
            if (policies.selectById(id) == null) policies.insert(policy);
            else policies.updateById(policy);
        }
        if (body.has("historyArchiveEnabled")) {
            if (!body.path("historyArchiveEnabled").isBoolean())
                throw new IllegalArgumentException("对话摘录开关无效");
            AgentContextOptions context = contextOptions.selectById(id);
            boolean createContext = context == null;
            if (createContext) { context = new AgentContextOptions(); context.id = id; }
            context.archiveEnabled = body.path("historyArchiveEnabled").asBoolean(false);
            if (createContext) contextOptions.insert(context); else contextOptions.updateById(context);
        }
        return get(id);
    }

    /** 模型、知识和语音选项在同一个事务内保存，失败时一起回滚。
     * @param id 记录标识。
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    @Transactional
    public Map<String, Object> saveWorkspace(long id, JsonNode body) {
        catalog.save("agents", id, body.path("agent"));
        return save(id, body.path("options"));
    }
}
