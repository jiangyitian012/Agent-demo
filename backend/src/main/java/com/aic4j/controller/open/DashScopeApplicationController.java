package com.aic4j.controller.open;

import com.aic4j.service.AccessRateLimitException;

import com.aic4j.model.ModelCallContext;
import com.aic4j.service.DashScopeApplicationService;
import com.aic4j.service.MemoryConflictException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 提供百炼 Agent 2.0 兼容的应用调用入口，支持普通 JSON 和 SSE 流式响应。
 * 身份和会话归属由应用服务校验；异常按兼容接口的状态码和错误结构返回。
 */
@RestController
@RequestMapping("/api/v1/apps/{appId}")
public class DashScopeApplicationController {
    private final DashScopeApplicationService applications;
    private final ObjectMapper json;

    /**
     * 注入兼容应用调用服务和 JSON 序列化工具。
     * @param applications 百炼兼容应用调用服务。
     * @param json 处理 JSON 序列化和解析的工具。
     */
    public DashScopeApplicationController(DashScopeApplicationService applications, ObjectMapper json) {
        this.applications = applications; this.json = json;
    }

    /**
     * 认证并准备应用调用，根据请求头选择 SSE 或普通 JSON 响应。
     * 响应已开始时通过 SSE 错误事件反馈异常；尚未提交响应时返回 JSON 错误体。
     * 接口映射：POST /api/v1/apps/{appId}/completion。
     *
     * @param appId 兼容应用标识，对应本平台智能体
     * @param authorization 第三方接入凭据或用户令牌
     * @param workspace 可选工作空间标识
     * @param sse enable 表示使用 SSE，缺省时返回 JSON
     * @param body 包含输入和可选模型参数的 JSON 请求
     * @param response 写入兼容协议结果的 HTTP 响应
     * @throws IOException 响应流读写失败时抛出
     */
    @PostMapping("/completion")
    public void completion(@PathVariable String appId,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "X-DashScope-WorkSpace", required = false) String workspace,
            @RequestHeader(value = "X-DashScope-SSE", required = false) String sse,
            @RequestBody(required = false) JsonNode body, HttpServletResponse response) throws IOException {
        String requestId = UUID.randomUUID().toString(); StreamWriter writer = null;
        try {
            if (sse != null && !sse.isBlank() && !"enable".equalsIgnoreCase(sse))
                throw new IllegalArgumentException("X-DashScope-SSE 只支持 enable");
            DashScopeApplicationService.Invocation call = applications.prepare(appId, authorization, workspace, body);
            requestId = call.requestId();
            boolean streaming = "enable".equalsIgnoreCase(sse);
            if (streaming) {
                response.setCharacterEncoding("UTF-8"); response.setContentType("text/event-stream");
                response.setHeader("X-Accel-Buffering", "no");
                writer = new StreamWriter(response.getWriter(), json, call);
                DashScopeApplicationService.Result result = applications.execute(call, writer, new ThoughtWriter(writer));
                writer.finish(result);
            } else {
                DashScopeApplicationService.Result result = applications.execute(call, null, null);
                response.setCharacterEncoding("UTF-8"); response.setContentType("application/json");
                json.writeValue(response.getWriter(), completed(call, result, result.text(), result.thoughts()));
            }
        } catch (Exception error) {
            if (response.isCommitted()) {
                if (writer != null) writer.error(requestId, error);
                return;
            }
            ErrorView view = errorView(error, requestId);
            response.resetBuffer(); response.setStatus(view.status());
            // 限流发生在模型与 SSE 输出之前，普通请求和流式请求都返回可识别的等待秒数。
            if (error instanceof AccessRateLimitException limited)
                response.setHeader("Retry-After", String.valueOf(limited.retryAfter()));
            response.setCharacterEncoding("UTF-8"); response.setContentType("application/json");
            json.writeValue(response.getWriter(), view.body());
        }
    }

    /**
     * 将 Spring 无法读取的请求 JSON 转换为兼容接口的 400 错误响应。
     *
     * @return 包含错误编码、提示和请求标识的 HTTP 响应
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> invalidJson() {
        ErrorView view = errorView(new IllegalArgumentException("请求 JSON 格式无效"), UUID.randomUUID().toString());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(view.body());
    }

    /**
     * 按兼容协议组装回答、会话、结束原因、思考内容、用量及请求标识。
     * 只有模型结束原因为 stop 时对外填充 stop，其他情况返回 null。
     *
     * @param call 已校验的本次应用调用参数
     * @param text 当前完整回答或增量文本
     * @param finishReason 模型结束原因，可为空
     * @param usage 按模型统计的用量
     * @param thoughts 可为空的思考过程
     * @return 包含 output、usage 和 request_id 的响应映射
     */
    private static Map<String, Object> envelope(DashScopeApplicationService.Invocation call, String text,
            String finishReason, Map<String, Object> usage, Object thoughts) {
        Map<String, Object> output = new LinkedHashMap<String, Object>();
        output.put("text", text); output.put("session_id", call.sessionId());
        output.put("finish_reason", "stop".equals(finishReason) ? "stop" : null);
        output.put("thoughts", thoughts); output.put("doc_references", null);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("output", output); result.put("usage", usage); result.put("request_id", call.requestId());
        return result;
    }

    /** 仅在最后一个响应包附带脱敏待办，不把一次性确认凭据插进流式正文。 */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> completed(DashScopeApplicationService.Invocation call,
            DashScopeApplicationService.Result result, String text, Object thoughts) {
        Map<String, Object> envelope = envelope(call, text, result.finishReason(), result.usage(), thoughts);
        if (result.confirmation() != null) {
            Map<String, Object> output = (Map<String, Object>) envelope.get("output");
            output.put("confirmation", result.confirmation());
            output.put("finish_reason", "needs_confirmation");
        }
        return envelope;
    }

    /**
     * 兼容接口错误的 HTTP 状态和响应体。
     *
     * @param status HTTP 状态码
     * @param body 包含错误编码、提示和请求标识的响应体
     */
    private record ErrorView(int status, Map<String, Object> body) {}
    /**
     * 解开异步包装异常，将认证失败、会话冲突、参数错误和服务异常映射为兼容错误结构。
     * 未识别异常使用通用提示，不直接向调用方暴露异常详情。
     *
     * @param error 捕获的异常
     * @param requestId 本次请求标识
     * @return HTTP 状态码和错误响应体
     */
    private static ErrorView errorView(Throwable error, String requestId) {
        Throwable cause = error;
        while ((cause instanceof java.util.concurrent.CompletionException
                || cause instanceof java.util.concurrent.ExecutionException) && cause.getCause() != null) cause = cause.getCause();
        int status; String code; String message;
        if (cause instanceof AccessRateLimitException) {
            status = 429; code = "RateLimitExceeded"; message = cause.getMessage();
        } else if (cause instanceof SecurityException) { status = 401; code = "InvalidApiKey"; message = "接入凭据无效或无权访问"; }
        else if (cause instanceof MemoryConflictException) { status = 409; code = "SessionConflict"; message = cause.getMessage(); }
        else if (cause instanceof IllegalArgumentException) { status = 400; code = "InvalidParameter"; message = cause.getMessage(); }
        else if (cause instanceof IllegalStateException) { status = 503; code = "ServiceUnavailable"; message = cause.getMessage(); }
        else { status = 500; code = "InternalError"; message = "应用调用失败，请使用请求 ID 查询服务状态"; }
        return new ErrorView(status, Map.of("code", code, "message", message, "request_id", requestId));
    }

    /**
     * 将模型回答和思考片段编码为 SSE 事件；增量模式发送本次片段，非增量模式发送累计内容。
     */
    private static final class StreamWriter implements ModelCallContext.ProgressOutput {
        private final PrintWriter writer;
        private final ObjectMapper json;
        private final DashScopeApplicationService.Invocation call;
        /** 与 result 事件分离，增量与非增量模式均不将阶段名合并到模型正文。 */
        @Override
        public void progress(String stage) {
            write("progress", Map.of("request_id", call.requestId(), "stage", stage));
        }

        private final StringBuilder accumulated = new StringBuilder();
        private final StringBuilder accumulatedThoughts = new StringBuilder();
        private int sequence;

        /**
         * 创建 SSE 写入器，保存当前响应流和应用调用信息。
         *
         * @param writer HTTP 响应字符输出流
         * @param json JSON 序列化工具
         * @param call 本次应用调用参数
         */
        private StreamWriter(PrintWriter writer, ObjectMapper json, DashScopeApplicationService.Invocation call) {
            this.writer = writer; this.json = json; this.call = call;
        }
        /**
         * 累计回答片段并写出 result 事件。
         *
         * @param chunk 模型产生的回答增量
         */
        public void accept(String chunk) {
            accumulated.append(chunk);
            write("result", envelope(call, call.incrementalOutput() ? chunk : accumulated.toString(),
                    null, ModelCallContext.currentUsage(), call.incrementalOutput() ? null : thoughts(accumulatedThoughts.toString())));
        }
        /**
         * 累计思考片段并写出包含思考内容的 result 事件。
         *
         * @param chunk 模型产生的思考增量
         */
        private void thought(String chunk) {
            accumulatedThoughts.append(chunk);
            write("result", envelope(call, call.incrementalOutput() ? "" : accumulated.toString(), null,
                    ModelCallContext.currentUsage(), thoughts(call.incrementalOutput() ? chunk : accumulatedThoughts.toString())));
        }
        /**
         * 写出包含结束原因和最终用量的最后一个 result 事件。
         *
         * @param result 应用调用完成后的回答与用量
         */
        private void finish(DashScopeApplicationService.Result result) {
            write("result", completed(call, result,
                    call.incrementalOutput() && accumulated.length() > 0 ? "" : result.text(),
                    call.incrementalOutput() ? null : result.thoughts()));
        }
        /**
         * 向已开始的 SSE 流写入兼容错误事件；客户端断开时忽略写入失败。
         *
         * @param requestId 本次请求标识
         * @param error 应用调用过程中捕获的异常
         */
        private void error(String requestId, Throwable error) {
            try { write("error", errorView(error, requestId).body()); }
            catch (RuntimeException ignored) { /* 客户端断开时上游调用已结束。 */ }
        }
        /**
         * 写入带递增序号、事件名和 JSON 数据的 SSE 帧，并立即刷新输出。
         *
         * @param event SSE 事件名称，如 result 或 error
         * @param value 事件的 JSON 数据
         */
        private void write(String event, Map<String, Object> value) {
            try {
                writer.write("id:" + ++sequence + "\nevent:" + event + "\n:HTTP_STATUS/200\ndata:");
                writer.write(json.writeValueAsString(value)); writer.write("\n\n"); writer.flush();
                if (writer.checkError()) throw new IOException("客户端已断开连接");
            } catch (IOException error) { throw new UncheckedIOException(error); }
        }
    }

    /**
     * 将非空思考文本封装为兼容接口的 reasoning 动作列表。
     *
     * @param text 当前思考片段或累计思考文本
     * @return 思考动作列表；文本为空时为 null
     */
    private static Object thoughts(String text) {
        return text.isEmpty() ? null : java.util.List.of(Map.of("action_type", "reasoning", "action_name", "思考过程", "thought", text));
    }

    /** 接收真正的上游思考增量，与普通回答分开。 */
    private static final class ThoughtWriter implements Consumer<String> {
        private final StreamWriter writer;
        /**
         * 创建思考过程接收器，将增量委托给同一个 SSE 写入器。
         *
         * @param writer 本次响应的 SSE 写入器
         */
        private ThoughtWriter(StreamWriter writer) { this.writer = writer; }
        /**
         * 将模型返回的思考增量交给 SSE 写入器。
         *
         * @param text 思考过程文本片段
         */
        public void accept(String text) { writer.thought(text); }
    }
}
