package com.aic4j.model;

import org.springframework.stereotype.Component;

/** 无密钥的教学模式，明确标注为模拟回复。 */
@Component
public class DemoAdapter implements ModelAdapter {
    /**
     * 处理编码相关数据，并返回处理结果。
     * @return 返回处理后的编码文本或标识。
     */
    public String code() {
        return "DEMO";
    }

    /**
     * 判断Demo适配器操作是否满足当前处理条件。
     * @return 返回校验结果；true 表示条件满足，false 表示条件不满足。
     */
    public boolean configured() {
        return true;
    }

    /**
     * 处理一次对话请求并返回对话结果。
     * @param model 服务商模型名称或标识。
     * @param system system文本值。
     * @param message 当前用户输入。
     * @return 返回处理后的Demo适配器操作文本或标识。
     */
    public String chat(String model, String system, String message) {
        return "【演示模式】已收到你的问题。当前使用本地模拟回复，请配置真实模型以获得模型生成的回答。\n\n" + message;
    }
}
