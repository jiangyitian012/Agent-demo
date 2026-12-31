package com.aic4j.model;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alibaba.dashscope.common.Status;
import com.alibaba.dashscope.exception.ApiException;
import org.junit.jupiter.api.Test;

/** 校验 SDK 错误码的中文提示和脱敏，不代替任何真实模型连通性测试。 */
class BailianStatusTest {
    /** 嵌套异常要能区分账户状态，但未知错误不能被解释为欠费。 */
    @Test
    void surfacesOnlyRecognizedStatus() {
        Status status = Status.builder().statusCode(400).code("Arrearage").message("示例原始报文").build();
        Exception wrapped = new RuntimeException(new ApiException(status));
        String message = BailianRetrievalAdapter.unavailable("向量", wrapped).getMessage();
        assertTrue(message.contains("账户欠费"));
        assertFalse(message.contains("示例原始报文"));

        String other = BailianRetrievalAdapter.unavailable("重排序", new Exception("示例原始报文")).getMessage();
        assertFalse(other.contains("欠费"));
        assertFalse(other.contains("示例原始报文"));
    }
}
