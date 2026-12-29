package com.aic4j.model;

import java.util.Map;

/** 厂商多模态能力的统一适配接口。 */
public interface MultimodalAdapter {
    /**
     * 处理厂商相关数据，并返回处理结果。
     * @return 返回处理后的厂商文本或标识。
     */
    String provider();

    /**
     * 执行Speech处理并返回相应结果。
     * @param key 映射键。
     * @param audio 音频数据。
     * @param filename filename文本值。
     * @return 返回本次操作生成的结果字段映射。
     */
    Map<String, Object> recognizeSpeech(String key, byte[] audio, String filename);

    /**
     * 执行Speech处理并返回相应结果。
     * @param key 映射键。
     * @param text 待处理文本。
     * @param voice 语音音色。
     * @return 返回本次处理得到的Speech对象或结果。
     */
    byte[] synthesizeSpeech(String key, String text, String voice);

    /**
     * 执行文档处理并返回相应结果。
     * @param key 映射键。
     * @param document 文档内容。
     * @param filename filename文本值。
     * @return 返回处理后的文档文本或标识。
     */
    String recognizeDocument(String key, byte[] document, String filename);
}
