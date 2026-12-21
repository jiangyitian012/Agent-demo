package com.aic4j.controller.open;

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

/** 兼容百炼 Agent 2.0 的应用调用地址及响应格式。 */
@RestController
@RequestMapping("/api/v1/apps/{appId}")
public class DashScopeApplicationController {
    private final DashScopeApplicationService applications;
    private final ObjectMapper json;

    public DashScopeApplicationController(DashScopeApplicationService applications, ObjectMapper json) {
        this.applications = applications; this.json = json;
    }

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
                json.writeValue(response.getWriter(), envelope(call, result.text(), result.finishReason(), result.usage(), result.thoughts()));
            }
        } catch (Exception error) {
            if (response.isCommitted()) {
                if (writer != null) writer.error(requestId, error);
                return;
            }
            ErrorView view = errorView(error, requestId);
            response.resetBuffer(); response.setStatus(view.status());
            response.setCharacterEncoding("UTF-8"); response.setContentType("application/json");
            json.writeValue(response.getWriter(), view.body());
        }
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> invalidJson() {
        ErrorView view = errorView(new IllegalArgumentException("请求 JSON 格式无效"), UUID.randomUUID().toString());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(view.body());
    }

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

    private record ErrorView(int status, Map<String, Object> body) {}
    private static ErrorView errorView(Throwable error, String requestId) {
        Throwable cause = error;
        while ((cause instanceof java.util.concurrent.CompletionException
                || cause instanceof java.util.concurrent.ExecutionException) && cause.getCause() != null) cause = cause.getCause();
        int status; String code; String message;
        if (cause instanceof SecurityException) { status = 401; code = "InvalidApiKey"; message = "接入凭据无效或无权访问"; }
        else if (cause instanceof MemoryConflictException) { status = 409; code = "SessionConflict"; message = cause.getMessage(); }
        else if (cause instanceof IllegalArgumentException) { status = 400; code = "InvalidParameter"; message = cause.getMessage(); }
        else if (cause instanceof IllegalStateException) { status = 503; code = "ServiceUnavailable"; message = cause.getMessage(); }
        else { status = 500; code = "InternalError"; message = "应用调用失败，请使用请求 ID 查询服务状态"; }
        return new ErrorView(status, Map.of("code", code, "message", message, "request_id", requestId));
    }

    /** SSE 帧直接来自模型增量；非增量模式返回截至当前的完整文本。 */
    private static final class StreamWriter implements Consumer<String> {
        private final PrintWriter writer;
        private final ObjectMapper json;
        private final DashScopeApplicationService.Invocation call;
        private final StringBuilder accumulated = new StringBuilder();
        private final StringBuilder accumulatedThoughts = new StringBuilder();
        private int sequence;

        private StreamWriter(PrintWriter writer, ObjectMapper json, DashScopeApplicationService.Invocation call) {
            this.writer = writer; this.json = json; this.call = call;
        }
        public void accept(String chunk) {
            accumulated.append(chunk);
            write("result", envelope(call, call.incrementalOutput() ? chunk : accumulated.toString(),
                    null, ModelCallContext.currentUsage(), call.incrementalOutput() ? null : thoughts(accumulatedThoughts.toString())));
        }
        private void thought(String chunk) {
            accumulatedThoughts.append(chunk);
            write("result", envelope(call, call.incrementalOutput() ? "" : accumulated.toString(), null,
                    ModelCallContext.currentUsage(), thoughts(call.incrementalOutput() ? chunk : accumulatedThoughts.toString())));
        }
        private void finish(DashScopeApplicationService.Result result) {
            write("result", envelope(call, call.incrementalOutput() ? "" : result.text(),
                    result.finishReason(), result.usage(), call.incrementalOutput() ? null : result.thoughts()));
        }
        private void error(String requestId, Throwable error) {
            try { write("error", errorView(error, requestId).body()); }
            catch (RuntimeException ignored) { /* 客户端断开时上游调用已结束。 */ }
        }
        private void write(String event, Map<String, Object> value) {
            try {
                writer.write("id:" + ++sequence + "\nevent:" + event + "\n:HTTP_STATUS/200\ndata:");
                writer.write(json.writeValueAsString(value)); writer.write("\n\n"); writer.flush();
                if (writer.checkError()) throw new IOException("客户端已断开连接");
            } catch (IOException error) { throw new UncheckedIOException(error); }
        }
    }

    private static Object thoughts(String text) {
        return text.isEmpty() ? null : java.util.List.of(Map.of("action_type", "reasoning", "action_name", "思考过程", "thought", text));
    }

    /** 接收真正的上游思考增量，与普通回答分开。 */
    private static final class ThoughtWriter implements Consumer<String> {
        private final StreamWriter writer;
        private ThoughtWriter(StreamWriter writer) { this.writer = writer; }
        public void accept(String text) { writer.thought(text); }
    }
}
