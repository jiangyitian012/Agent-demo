package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;

/** 多模态模型配置与统一调用。 */
public interface ToolModelService {
    /**
     * 查询当前租户的工具模型配置，按标识升序返回；不暴露密钥明文或密文。
     *
     * @return 模型名称、服务商、能力类型和密钥已配置标记
     */
    List<Map<String, Object>> list();

    /**
     * 创建或更新 DeepSeek 的 OCR、ASR 或 TTS 配置。
     * 可输入新密钥，也可复用同服务商的对话模型密钥；更新时均未提供则保留原值。
     * 配置已被智能体使用时不允许更改服务商或能力类型。
     *
     * @param id 待更新的工具模型配置标识；null 表示创建
     * @param body 名称、服务商、能力类型以及可选 apiKey 或 chatConfigId
     * @return 不包含密钥的模型配置视图
     */
    Map<String, Object> save(Long id, JsonNode body);

    /**
     * 删除未被智能体语音配置引用的工具模型配置。
     *
     * @param id 待删除的工具模型配置标识
     * @throws IllegalArgumentException 配置不存在或仍被智能体使用时抛出
     */
    void delete(long id);

    /**
     * 根据能力执行一次实际连通性调用：TTS 合成短句、ASR 提交测试音频、OCR 识别测试图片。
     *
     * @param id 待测试的工具模型配置标识
     * @return 连通状态、提示信息及对应的音频时长或识别字符数等结果
     */
    Map<String, Object> test(long id);

    /**
     * 查找 ASR 配置、解密密钥并调用对应服务商的语音识别适配器。
     *
     * @param id ASR 模型配置标识
     * @param audio 待识别的音频字节
     * @param filename 音频文件名
     * @return 适配器返回的识别文本及相关信息
     */
    Map<String, Object> asr(long id, byte[] audio, String filename);

    /**
     * 查找 TTS 配置、解密密钥并调用对应服务商的语音合成适配器。
     *
     * @param id TTS 模型配置标识
     * @param text 待合成的文本
     * @param voice 请求的语音音色
     * @return 合成的音频字节
     */
    byte[] tts(long id, String text, String voice);

    /**
     * 查找 OCR 配置、解密密钥并调用对应服务商的文档识别适配器。
     *
     * @param id OCR 模型配置标识
     * @param file 待识别的文件字节
     * @param filename 原始文件名
     * @return 适配器识别出的文本
     */
    String ocr(long id, byte[] file, String filename);

    /**
     * 检查工具模型配置存在且能力类型符合要求。
     *
     * @param id 工具模型配置标识
     * @param capability 要求的能力类型；null 表示不限制类型
     */
    void require(long id, String capability);
}
