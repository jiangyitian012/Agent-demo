package com.aic4j.model;

import org.springframework.stereotype.Component;

/** 无密钥的教学模式，明确标注为模拟回复。 */
@Component
public class DemoAdapter implements ModelAdapter {
    public String code() {
        return "DEMO";
    }

    public boolean configured() {
        return true;
    }

    public String chat(String model, String system, String message) {
        return "【演示模式】已收到你的问题。当前使用本地模拟回复，请配置真实模型以获得模型生成的回答。\n\n" + message;
    }
}
