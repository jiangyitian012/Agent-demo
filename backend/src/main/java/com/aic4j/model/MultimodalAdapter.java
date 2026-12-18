package com.aic4j.model;

import java.util.Map;

/** 厂商多模态能力的统一适配接口。 */
public interface MultimodalAdapter {
    String provider();

    Map<String, Object> recognizeSpeech(String key, byte[] audio, String filename);

    byte[] synthesizeSpeech(String key, String text, String voice);

    String recognizeDocument(String key, byte[] document, String filename);
}
