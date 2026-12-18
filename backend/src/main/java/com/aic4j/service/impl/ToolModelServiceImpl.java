package com.aic4j.service.impl;

import com.aic4j.entity.AgentOptions;
import com.aic4j.entity.ModelConfig;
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

/** 模型配置存入本项目 MySQL，密钥通过主密钥加密。 */
@Service
public class ToolModelServiceImpl implements ToolModelService {
    private final ToolModelConfigMapper configs;
    private final ModelConfigMapper chatModels;
    private final AgentOptionsMapper options;
    private final SecretCipher cipher;
    private final List<MultimodalAdapter> adapters;

    public ToolModelServiceImpl(
            ToolModelConfigMapper configs,
            ModelConfigMapper chatModels,
            AgentOptionsMapper options,
            SecretCipher cipher,
            List<MultimodalAdapter> adapters) {
        this.configs = configs;
        this.chatModels = chatModels;
        this.options = options;
        this.cipher = cipher;
        this.adapters = adapters;
    }

    public List<Map<String, Object>> list() {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (ToolModelConfig item :
                configs.selectList(new QueryWrapper<ToolModelConfig>().orderByAsc("id")))
            result.add(view(item));
        return result;
    }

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
        if (key.length() > 4096) throw new IllegalArgumentException("API Key 过长");
        String ciphertext = existing == null ? null : existing.keyCiphertext;
        if (!key.isEmpty()) ciphertext = cipher.encrypt(key);
        else if (body.path("chatConfigId").isNumber()) {
            ModelConfig source = chatModels.selectById(body.path("chatConfigId").asLong());
            if (source == null || !provider.equals(source.provider))
                throw new IllegalArgumentException("请选择同一服务商的对话模型密钥");
            ciphertext = source.keyCiphertext;
        }
        if (ciphertext == null || ciphertext.isBlank())
            throw new IllegalArgumentException("请输入密钥或选择已有 DeepSeek 对话配置");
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

    @Transactional
    public void delete(long id) {
        config(id, null);
        if (used(id)) throw new IllegalArgumentException("该配置正在被智能体使用，请先解除绑定");
        configs.deleteById(id);
    }

    public void require(long id, String capability) {
        config(id, capability);
    }

    public Map<String, Object> asr(long id, byte[] audio, String filename) {
        ToolModelConfig item = config(id, "ASR");
        return adapter(item).recognizeSpeech(cipher.decrypt(item.keyCiphertext), audio, filename);
    }

    public byte[] tts(long id, String text, String voice) {
        ToolModelConfig item = config(id, "TTS");
        return adapter(item).synthesizeSpeech(cipher.decrypt(item.keyCiphertext), text, voice);
    }

    public String ocr(long id, byte[] file, String filename) {
        ToolModelConfig item = config(id, "OCR");
        return adapter(item).recognizeDocument(cipher.decrypt(item.keyCiphertext), file, filename);
    }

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

    private boolean used(long id) {
        return options.selectCount(
                        new QueryWrapper<AgentOptions>()
                                .eq("asr_config_id", id)
                                .or()
                                .eq("tts_config_id", id))
                > 0;
    }

    private ToolModelConfig config(long id, String capability) {
        ToolModelConfig item = configs.selectById(id);
        if (item == null || (capability != null && !capability.equals(item.capability)))
            throw new IllegalArgumentException("多模态模型不存在或类型不匹配");
        return item;
    }

    private MultimodalAdapter adapter(ToolModelConfig item) {
        for (MultimodalAdapter adapter : adapters)
            if (adapter.provider().equals(item.provider)) return adapter;
        throw new IllegalArgumentException("该服务商尚未提供多模态适配器");
    }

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
                "keyConfigured",
                true);
    }

    private String required(JsonNode body, String name, int max) {
        String value = body.path(name).asText("").trim();
        if (value.isEmpty() || value.length() > max)
            throw new IllegalArgumentException(name + "不能为空且不能超过 " + max + " 字符");
        return value;
    }
}
