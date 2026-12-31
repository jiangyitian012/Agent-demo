package com.aic4j.service.impl.tool;

import com.aic4j.service.impl.outbound.OutboundLimits;

import com.aic4j.entity.AgentOptions;
import com.aic4j.entity.ModelConfig;
import com.aic4j.entity.ModelRoute;
import com.aic4j.model.ModelEndpoints;
import com.aic4j.model.ProviderCatalog;
import com.aic4j.entity.ToolModelConfig;
import com.aic4j.mapper.AgentOptionsMapper;
import com.aic4j.mapper.ModelConfigMapper;
import com.aic4j.mapper.ToolModelConfigMapper;
import com.aic4j.model.MultimodalAdapter;
import com.aic4j.security.SecretCipher;
import com.aic4j.service.ToolModelService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import java.util.List;
import javax.imageio.ImageIO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 管理 OCR、语音识别和语音合成模型配置，并通过服务商适配器调用对应能力。
 * 配置存入本项目 MySQL，密钥加密保存，调用时才解密；配置视图不返回密钥。
 */
@Service
public class ToolModelServiceImpl implements ToolModelService {
    private final ToolModelConfigMapper configs;
    private final ModelConfigMapper chatModels;
    private final ModelEndpoints endpoints;
    private final OutboundLimits limits;
    private final AgentOptionsMapper options;
    private final SecretCipher cipher;
    private final List<MultimodalAdapter> adapters;

    /**
     * 注入模型配置、智能体绑定、密钥保护及多模态适配器依赖。
     * @param configs 工具模型配置表，保存文档解析和语音模型密文配置对应的数据访问接口。
     * @param endpoints 校验历史直连凭据的实际来源地址
     * @param limits 当前服务实例和租户的并发上限
     * @param chatModels 对话模型配置表，保存服务商、模型标识和加密后的密钥对应的数据访问接口。
     * @param options 智能体运行选项表，保存对话轮数和语音能力配置对应的数据访问接口。
     * @param cipher 加密和解密受保护配置或任务载荷的组件。
     * @param adapters 按服务商选择的多模态模型适配器列表
     */
    public ToolModelServiceImpl(
            ToolModelConfigMapper configs,
            ModelConfigMapper chatModels, ModelEndpoints endpoints, OutboundLimits limits,
            AgentOptionsMapper options,
            SecretCipher cipher,
            List<MultimodalAdapter> adapters) {
        this.configs = configs;
        this.chatModels = chatModels;
        this.endpoints = endpoints;
        this.limits = limits;
        this.options = options;
        this.cipher = cipher;
        this.adapters = adapters;
    }

    /**
     * 查询当前租户的工具模型配置，按标识升序返回；不暴露密钥明文或密文。
     *
     * @return 模型名称、服务商、能力类型和密钥已配置标记
     */
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (ToolModelConfig item :
                configs.selectList(new QueryWrapper<ToolModelConfig>().orderByAsc("id")))
            result.add(view(item));
        return result;
    }

    /**
     * 创建或更新 DeepSeek 的 OCR、ASR 或 TTS 配置。
     * 可输入新密钥，也可复用同服务商的对话模型密钥；更新时均未提供则保留原值。
     * 配置已被智能体使用时不允许更改服务商或能力类型。
     *
     * @param id 待更新的工具模型配置标识；null 表示创建
     * @param body 名称、服务商、能力类型以及可选 apiKey 或 chatConfigId
     * @return 不包含密钥的模型配置视图
     */
    @Transactional
    public Map<String, Object> save(Long id, JsonNode body) {
        String name = required(body, "name", 120);
        String provider = required(body, "provider", 30);
        String capability = required(body, "capability", 16);
        if (!"DEEPSEEK".equals(provider) || !List.of("OCR", "ASR", "TTS").contains(capability))
            throw new IllegalArgumentException("服务商或能力类型不支持");
        ToolModelConfig existing = id == null ? null : config(id, null);
        if (existing != null
                && (!existing.provider.equals(provider) || !existing.capability.equals(capability))
                && used(id)) throw new IllegalArgumentException("配置正在被智能体使用，不能更改能力类型");
        String key = body.path("apiKey").asText("").trim();
        if (key.length() > 4096 || !key.isBlank() && !key.matches("[!-~]+"))
            throw new IllegalArgumentException("API Key 格式无效");
        String ciphertext = existing == null ? null : existing.keyCiphertext;
        if (body.path("clearKey").asBoolean(false)) ciphertext = "";
        else if (!key.isEmpty()) ciphertext = cipher.encrypt(key);
        else if (body.path("chatConfigId").isNumber()) {
            // 密文、启用状态与地址必须来自同一条查询。不得将代理网关的凭据转给官方语音接口。
            ModelConfig source = chatModels.findWithRoute(body.path("chatConfigId").asLong());
            if (source == null || !provider.equals(source.provider))
                throw new IllegalArgumentException("请选择同一服务商的对话模型密钥");
            ModelRoute route = source.route;
            ProviderCatalog.Provider vendor = ProviderCatalog.require(provider);
            boolean official = route == null ? endpoints.legacyUsesOfficial(vendor)
                    : Boolean.TRUE.equals(route.enabled) && vendor.baseUrl().equals(route.baseUrl);
            if (source.keyCiphertext == null || source.keyCiphertext.isBlank() || !official)
                throw new IllegalArgumentException("只能复制已启用的官方对话模型密钥");
            ciphertext = source.keyCiphertext;
        }
        // 允许先保存待配置草稿，实际调用或挂载时必须具备密钥。
        if (ciphertext == null) ciphertext = "";
        ToolModelConfig item = new ToolModelConfig();
        item.id = id;
        item.name = name;
        item.provider = provider;
        item.capability = capability;
        item.keyCiphertext = ciphertext;
        if (id == null) configs.insert(item);
        else configs.updateById(item);
        return view(item);
    }

    /**
     * 删除未被智能体语音配置引用的工具模型配置。
     *
     * @param id 待删除的工具模型配置标识
     * @throws IllegalArgumentException 配置不存在或仍被智能体使用时抛出
     */
    @Transactional
    public void delete(long id) {
        config(id, null);
        if (used(id)) throw new IllegalArgumentException("该配置正在被智能体使用，请先解除绑定");
        configs.deleteById(id);
    }

    /**
     * 检查工具模型配置存在且能力类型符合要求。
     *
     * @param id 工具模型配置标识
     * @param capability 要求的能力类型；null 表示不限制类型
     */
    public void require(long id, String capability) {
        config(id, capability);
    }

    /**
     * 查找 ASR 配置、解密密钥并调用对应服务商的语音识别适配器。
     *
     * @param id ASR 模型配置标识
     * @param audio 待识别的音频字节
     * @param filename 音频文件名
     * @return 适配器返回的识别文本及相关信息
     */
    public Map<String, Object> asr(long id, byte[] audio, String filename) {
        ToolModelConfig item = config(id, "ASR");
        try (OutboundLimits.Permit permit = limits.acquire()) {
            return adapter(item).recognizeSpeech(cipher.decrypt(item.keyCiphertext), audio, filename);
        }
    }

    /**
     * 查找 TTS 配置、解密密钥并调用对应服务商的语音合成适配器。
     *
     * @param id TTS 模型配置标识
     * @param text 待合成的文本
     * @param voice 请求的语音音色
     * @return 合成的音频字节
     */
    public byte[] tts(long id, String text, String voice) {
        ToolModelConfig item = config(id, "TTS");
        try (OutboundLimits.Permit permit = limits.acquire()) {
            return adapter(item).synthesizeSpeech(cipher.decrypt(item.keyCiphertext), text, voice);
        }
    }

    /**
     * 查找 OCR 配置、解密密钥并调用对应服务商的文档识别适配器。
     *
     * @param id OCR 模型配置标识
     * @param file 待识别的文件字节
     * @param filename 原始文件名
     * @return 适配器识别出的文本
     */
    public String ocr(long id, byte[] file, String filename) {
        ToolModelConfig item = config(id, "OCR");
        try (OutboundLimits.Permit permit = limits.acquire()) {
            return adapter(item).recognizeDocument(cipher.decrypt(item.keyCiphertext), file, filename);
        }
    }

    /**
     * 根据能力执行一次实际连通性调用：TTS 合成短句、ASR 提交测试音频、OCR 识别测试图片。
     *
     * @param id 待测试的工具模型配置标识
     * @return 连通状态、提示信息及对应的音频时长或识别字符数等结果
     */
    public Map<String, Object> test(long id) {
        ToolModelConfig item = config(id, null);
        if ("TTS".equals(item.capability))
            return Map.of(
                    "connected",
                    true,
                    "message",
                    "语音合成连接成功，音频 " + tts(id, "你好，这是连接测试。", "stella").length + " 字节");
        if ("ASR".equals(item.capability)) {
            Map<String, Object> result = asr(id, tone(), "test.wav");
            return Map.of(
                    "connected",
                    true,
                    "message",
                    "语音识别接口连接成功，已提交测试音频",
                    "durationMs",
                    result.get("durationMs"));
        }
        try {
            BufferedImage image = new BufferedImage(360, 100, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, 360, 100);
            graphics.setColor(Color.BLACK);
            graphics.setFont(new Font("SansSerif", Font.BOLD, 26));
            graphics.drawString("OCR TEST 123", 25, 58);
            graphics.dispose();
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            ImageIO.write(image, "png", output);
            String text = ocr(id, output.toByteArray(), "test.png");
            return Map.of(
                    "connected", true, "message", "OCR 连接成功，已识别测试图片", "characters", text.length());
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException("无法生成 OCR 测试图片", error);
        }
    }

    /**
     * 生成一秒钟的 440 Hz、16 kHz 单声道 WAV 测试音频，供 ASR 连通性调用使用。
     *
     * @return 带 WAV 文件头的测试音频字节
     */
    private byte[] tone() {
        int rate = 16000, samples = rate, length = samples * 2;
        ByteBuffer data = ByteBuffer.allocate(44 + length).order(ByteOrder.LITTLE_ENDIAN);
        data.put("RIFF".getBytes(java.nio.charset.StandardCharsets.US_ASCII))
                .putInt(36 + length)
                .put("WAVEfmt ".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        data.putInt(16)
                .putShort((short) 1)
                .putShort((short) 1)
                .putInt(rate)
                .putInt(rate * 2)
                .putShort((short) 2)
                .putShort((short) 16);
        data.put("data".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(length);
        for (int i = 0; i < samples; i++)
            data.putShort((short) (Math.sin(i * 2 * Math.PI * 440 / rate) * 1200));
        return data.array();
    }

    /**
     * 检查工具模型配置是否被智能体的 ASR 或 TTS 设置引用。
     *
     * @param id 工具模型配置标识
     * @return 存在语音配置引用时为 true
     */
    private boolean used(long id) {
        return options.selectCount(
                        new QueryWrapper<AgentOptions>()
                                .eq("asr_config_id", id)
                                .or()
                                .eq("tts_config_id", id))
                > 0;
    }

    /**
     * 读取工具模型配置，并按需校验 OCR、ASR 或 TTS 能力类型。
     *
     * @param id 工具模型配置标识
     * @param capability 要求的能力类型；null 表示不限制类型
     * @return 校验通过的模型配置实体
     */
    private ToolModelConfig config(long id, String capability) {
        ToolModelConfig item = configs.selectById(id);
        if (item == null || (capability != null && !capability.equals(item.capability)))
            throw new IllegalArgumentException("多模态模型不存在或类型不匹配");
        if (capability != null && (item.keyCiphertext == null || item.keyCiphertext.isBlank()))
            throw new IllegalArgumentException("请先补充多模态模型密钥");
        return item;
    }

    /**
     * 根据配置的服务商选择多模态适配器；没有匹配实现时拒绝调用。
     *
     * @param item 工具模型配置
     * @return 对应服务商的多模态适配器
     */
    private MultimodalAdapter adapter(ToolModelConfig item) {
        for (MultimodalAdapter adapter : adapters)
            if (adapter.provider().equals(item.provider)) return adapter;
        throw new IllegalArgumentException("该服务商尚未提供多模态适配器");
    }

    /**
     * 构造不暴露密钥的工具模型配置视图。
     *
     * @param item 工具模型配置实体
     * @return 标识、名称、服务商、能力和密钥已配置标记
     */
    private Map<String, Object> view(ToolModelConfig item) {
        return Map.of(
                "id",
                item.id,
                "name",
                item.name,
                "provider",
                item.provider,
                "capability",
                item.capability,
                "keyConfigured", item.keyCiphertext != null && !item.keyCiphertext.isBlank(),
                "ready", item.keyCiphertext != null && !item.keyCiphertext.isBlank());
    }

    /**
     * 读取并校验必填配置文本，去除首尾空白并检查最大长度。
     *
     * @param body 请求 JSON 数据
     * @param name 字段名称
     * @param max 最大字符数
     * @return 非空的规范化文本
     */
    private String required(JsonNode body, String name, int max) {
        String value = body.path(name).asText("").trim();
        if (value.isEmpty() || value.length() > max)
            throw new IllegalArgumentException(name + "不能为空且不能超过 " + max + " 字符");
        return value;
    }
}
