package com.aic4j.model;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.function.BiConsumer;
import java.util.function.Function;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SynchronousSink;

/**
 * 给 Spring AI 的普通请求与流式请求设置相同的上游响应上限。
 * <p>
 * 非成功状态只返回 HTTP 状态码，拦截器不解析厂商的错误页，避免上游回显敏感数据。
 * 同步请求先做有限读取，异步响应逐个缓冲区计数，不会等整段 SSE 汇总后才返回首字。
 */
final class SpringModelGuard implements ClientHttpRequestInterceptor, ExchangeFilterFunction {
    /**
     * 同步请求在反序列化前检查大小，既处理固定长度，也处理分块传输。
     * @param request Spring AI 已构造的 HTTP 请求
     * @param body 即将发送的 JSON 字节
     * @param execution 原始请求执行器
     * @return 最大 8 MiB 的独立响应，原网络连接已归还
     */
    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        if (body.length > ModelHttp.MAX_INPUT_BYTES) throw new IOException("模型输入超过大小限制");
        try (ClientHttpResponse response = execution.execute(request, body)) {
            HttpStatusCode status = response.getStatusCode();
            if (!status.is2xxSuccessful()) throw ModelUnavailableException.status(status.value());
            if (response.getHeaders().getContentLength() > ModelHttp.MAX_BYTES) throw new IOException("模型响应过大");
            byte[] bytes = response.getBody().readNBytes(ModelHttp.MAX_BYTES + 1);
            if (bytes.length > ModelHttp.MAX_BYTES) throw new IOException("模型响应过大");
            return new BoundedResponse(status, response.getHeaders(), bytes);
        }
    }

    /** 只暴露状态、响应头和已限长的响应体，丢弃远端自定义状态文本。 */
    private record BoundedResponse(HttpStatusCode status, HttpHeaders headers, byte[] bytes) implements ClientHttpResponse {
        @Override public HttpStatusCode getStatusCode() { return status; }
        @Override public String getStatusText() { return String.valueOf(status.value()); }
        @Override public HttpHeaders getHeaders() { return headers; }
        @Override public InputStream getBody() { return new ByteArrayInputStream(bytes); }
        @Override public void close() { /* 网络连接已关闭，内存字节由本次请求管理。 */ }
    }

    /**
     * 每个响应使用自己的计数器。错误状态在交给 SDK 之前终止，限制异常页和无限事件流。
     * @param request WebClient 的模型请求，不在此处读取或记录认证头
     * @param next 下游网络客户端
     * @return 可逐段读取且总长度受控的响应
     */
    @Override
    public Mono<ClientResponse> filter(ClientRequest request, ExchangeFunction next) {
        return next.exchange(request).flatMap(new Function<ClientResponse, Mono<ClientResponse>>() {
            @Override public Mono<ClientResponse> apply(ClientResponse response) {
                if (!response.statusCode().is2xxSuccessful()
                        || response.headers().contentLength().orElse(0) > ModelHttp.MAX_BYTES) {
                    IllegalStateException failure = response.statusCode().is2xxSuccessful()
                            ? new IllegalStateException("模型响应过大")
                            : ModelUnavailableException.status(response.statusCode().value());
                    // 取消异常流，避免反序列化错误正文或在日志中打印厂商回包。
                    return response.bodyToFlux(DataBuffer.class).take(1)
                            .doOnNext(new java.util.function.Consumer<DataBuffer>() {
                                @Override public void accept(DataBuffer value) { DataBufferUtils.release(value); }
                            }).then(Mono.<ClientResponse>error(failure));
                }
                return Mono.just(response.mutate().body(new Function<Flux<DataBuffer>, Flux<DataBuffer>>() {
                    @Override public Flux<DataBuffer> apply(Flux<DataBuffer> body) {
                        return body.handle(new ByteLimit());
                    }
                }).build());
            }
        });
    }

    /** 单次订阅串行处理缓冲区。拦截超限的缓冲区时自行释放，正常数据交给 SDK 释放。 */
    private static final class ByteLimit implements BiConsumer<DataBuffer, SynchronousSink<DataBuffer>> {
        private long total;
        @Override public void accept(DataBuffer buffer, SynchronousSink<DataBuffer> sink) {
            total += buffer.readableByteCount();
            if (total > ModelHttp.MAX_BYTES) {
                DataBufferUtils.release(buffer);
                sink.error(new IOException("模型流式响应超过 8 MiB"));
            } else sink.next(buffer);
        }
    }
}
