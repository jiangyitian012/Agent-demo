package com.aic4j.model;

import java.net.ConnectException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.util.concurrent.TimeoutException;

/**
 * 标记需要保护上游的可恢复故障。
 * <p>
 * 普通参数错误、凭据错误和模型不支持某项能力均不触发熔断。
 * 避免某个用户构造的无效请求阻止同一租户的其他调用。
 */
public final class ModelUnavailableException extends IllegalStateException {
    /** 使用平台定义的固定消息，避免把厂商的响应正文或请求头返回给下游。 */
    private ModelUnavailableException(String message) { super(message); }

    /** 只将明确的限流或服务端故障列为可触发熔断的响应。 */
    public static IllegalStateException status(int status) {
        if (status == 429 || status >= 500)
            return new ModelUnavailableException("模型服务繁忙或暂不可用，HTTP " + status);
        return new IllegalStateException("模型服务返回 HTTP " + status + "，请检查权限、余额与模型配置");
    }

    /**
     * 对齐两个引擎的异常分类。Spring 客户端可能将网络异常包装在 SDK 异常中。
     * @param error 原始异常，仅检查类别，不保存可能包含敏感信息的异常链
     * @param fallback 未识别异常时使用的固定提示
     * @return 适合控制台显示的异常
     */
    static IllegalStateException classify(Throwable error, String fallback) {
        Throwable cause = error;
        for (int depth = 0; cause != null && depth < 12; depth++) {
            if (cause instanceof ModelUnavailableException busy) return busy;
            if (cause instanceof SocketTimeoutException || cause instanceof HttpTimeoutException
                    || cause instanceof TimeoutException || cause instanceof ConnectException
                    || cause instanceof UnknownHostException || cause instanceof SocketException)
                return new ModelUnavailableException("模型连接中断、超时或服务地址无法解析");
            cause = cause.getCause();
        }
        return new IllegalStateException(fallback);
    }
}
