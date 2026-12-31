package com.aic4j.service.impl.tool;

import com.aic4j.entity.AgentPlugin;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.BufferedSource;
import okio.ByteString;

/**
 * 一次工具发现或执行独占一个连接，不能复用其他租户的会话标识和授权头。
 * <p>
 * 可流式 HTTP 使用普通 POST 或事件流响应，传统 SSE 使用同源回传地址，
 * WebSocket 作为扩展传输仅接收文本 JSON-RPC。三种方式共用地址校验和资源上限。
 */
final class ToolConnection implements AutoCloseable {
    private static final int MAX_BYTES = 1024 * 1024;
    private final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(40);
    private final SafeRemoteClient remote;
    private final ObjectMapper json;
    private final OkHttpClient client;
    private final HttpUrl address;
    private final String token;
    private final String header;
    private final String protocol;
    private final ArrayBlockingQueue<String> frames = new ArrayBlockingQueue<String>(8);
    private WebSocket socket;
    private Response events;
    private HttpUrl replyUrl;
    private String session;
    private String version;
    private int eventBytes;

    /** 仅解析已通过目录校验的配置，鉴权头名称不能来自模型的参数。 */
    ToolConnection(SafeRemoteClient remote, ObjectMapper json, AgentPlugin plugin, String token) {
        this.remote = remote;
        this.json = json;
        this.token = token;
        this.header = plugin.authHeader;
        protocol = plugin.protocol;
        address = SafeRemoteClient.pluginUrl(plugin.endpointUrl, "MCP_WS".equals(protocol));
        client = remote.pluginClient(address, token);
    }

    /** 传统 SSE 先建立下行通道，WS 通过握手携带本轮的幂等标识。 */
    void start(String operationId) throws Exception {
        if ("MCP_SSE".equals(protocol)) {
            events = client.newCall(request(address, null).get().header("Accept", "text/event-stream").build()).execute();
            if (!events.isSuccessful() || events.body() == null
                    || !events.header("Content-Type", "").toLowerCase(java.util.Locale.ROOT).startsWith("text/event-stream"))
                throw new IllegalStateException("无法建立 MCP 事件流");
            String target = event("endpoint");
            if (target == null || target.length() > 4096) throw new IllegalStateException("SSE 回传地址无效");
            replyUrl = address.resolve(target);
            if (replyUrl == null || !address.scheme().equals(replyUrl.scheme()) || !address.host().equals(replyUrl.host())
                    || address.port() != replyUrl.port() || !replyUrl.username().isEmpty() || !replyUrl.password().isEmpty()
                    || replyUrl.fragment() != null) throw new IllegalStateException("SSE 回传地址必须与服务同源");
        } else if ("MCP_WS".equals(protocol)) {
            socket = client.newWebSocket(request(address, operationId).build(), new Listener());
        }
    }

    /** 只接受可见 ASCII 会话号，避免畸形值进入后续请求头。 */
    void negotiate(String version) {
        this.version = version;
    }

    /**
     * 串行发送消息。通知没有响应编号，发送后不等待回复。
     * @param payload 由服务端构造的 JSON 消息
     * @param expected 指定要读取的 JSON-RPC 编号；普通 HTTP 接口及通知为空
     * @param operationId 仅正式调用才携带，本轮重试使用同一个值
     * @return 当前请求的结果正文
     */
    String exchange(String payload, Long expected, String operationId) throws Exception {
        if (socket != null) {
            if (!socket.send(payload)) throw new IllegalStateException("MCP WebSocket 发送失败");
            return expected == null ? "" : receive(expected);
        }
        Request request = request(replyUrl == null ? address : replyUrl, operationId)
                .header("Accept", "application/json, text/event-stream")
                .post(RequestBody.create(payload, MediaType.get("application/json; charset=utf-8"))).build();
        okhttp3.Call call = client.newCall(request);
        call.timeout().timeout(remaining(), TimeUnit.NANOSECONDS);
        try (Response response = call.execute()) {
            if (!response.isSuccessful()) throw new IllegalStateException("工具服务返回 HTTP " + response.code());
            if ("MCP_HTTP".equals(protocol) && version == null) {
                session = response.header("Mcp-Session-Id");
                if (session != null && !session.matches("[!-~]{1,200}"))
                    throw new IllegalStateException("MCP 会话标识无效");
            }
            if (events == null) {
                if (expected == null && !"HTTP_JSON".equals(protocol)) return "";
                if (response.body() == null || response.body().contentLength() > MAX_BYTES)
                    throw new IllegalStateException("工具响应为空或超过 1 MB");
                String type = response.header("Content-Type", "").toLowerCase(java.util.Locale.ROOT);
                if (type.startsWith("text/event-stream"))
                    return remote.readEvent(response.body().byteStream(), expected);
                return remote.boundedText(response.body().byteStream(), MAX_BYTES);
            }
        }
        return expected == null ? "" : receive(expected);
    }

    /** 精确指定认证头，禁止使用用户输入覆盖 Session、Host、Cookie 或其他协议头。 */
    private Request.Builder request(HttpUrl target, String operation) {
        Request.Builder request = new Request.Builder().url(target).header("Accept-Encoding", "identity");
        if (!token.isBlank()) {
            if (header == null || header.isBlank()) request.header("Authorization", "Bearer " + token);
            else {
                if (!validHeader(header)) throw new IllegalArgumentException("密钥请求头不在允许范围内");
                request.header(header, token);
            }
        }
        if (session != null) request.header("Mcp-Session-Id", session);
        if (version != null) request.header("MCP-Protocol-Version", version);
        if (operation != null) request.header("Idempotency-Key", operation);
        return request;
    }

    /** 限制常见密钥头，避免伪造转发身份、路由或应用账号。 */
    static boolean validHeader(String value) {
        return value != null && value.matches("(?i)(api-key|x-api-key|x-auth-token|x-access-token|x-mcp-key|x-mcp-token|x-[a-z0-9-]{1,36}-api-key)");
    }

    /** 整个握手、翻页和执行共用截止时间，避免无限翻页耗尽线程。 */
    private long remaining() {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) throw new IllegalStateException("工具连接已超时");
        return remaining;
    }

    /** 过滤无关通知；服务端不能通过反向请求触发本地采样、执行或文件访问。 */
    private String receive(long expected) throws Exception {
        for (int i = 0; i < 32; i++) {
            String value;
            if (events != null) value = event("message");
            else {
                try { value = frames.poll(Math.min(remaining(), TimeUnit.SECONDS.toNanos(20)), TimeUnit.NANOSECONDS); }
                catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("工具连接被取消");
                }
            }
            if (value == null || value.isBlank()) throw new IllegalStateException("工具连接已中断或超时");
            JsonNode data = json.readTree(value);
            if (data != null && data.path("id").isIntegralNumber() && data.path("id").longValue() == expected) return value;
        }
        throw new IllegalStateException("MCP 未返回当前请求的消息");
    }

    /** 按事件边界合并多行 data，同时限制单行与本轮累计字节数。 */
    private String event(String expected) throws IOException {
        BufferedSource source = events.body().source();
        StringBuilder text = new StringBuilder();
        String type = "message";
        while (!source.exhausted()) {
            remaining();
            String line = source.readUtf8LineStrict(MAX_BYTES);
            eventBytes += line.getBytes(StandardCharsets.UTF_8).length + 1;
            if (eventBytes > MAX_BYTES) throw new IllegalStateException("MCP 事件流超过 1 MB");
            if (line.isEmpty()) {
                if (expected.equals(type) && !text.isEmpty()) return text.toString();
                type = "message";
                text.setLength(0);
            } else if (line.startsWith("event:")) type = line.substring(6).trim();
            else if (line.startsWith("data:")) {
                if (!text.isEmpty()) text.append('\n');
                text.append(line.substring(5).stripLeading());
            }
        }
        throw new IllegalStateException("MCP 事件流提前结束");
    }

    /** 监听线程只接收消息，不处理业务数据，也不持有租户线程上下文。 */
    private final class Listener extends WebSocketListener {
        private int bytes;

        /** 超量或队列塞满时中断，避免持续堆积通知。 */
        @Override public void onMessage(WebSocket ws, String text) {
            bytes += text.getBytes(StandardCharsets.UTF_8).length;
            if (bytes > MAX_BYTES || !frames.offer(text)) fail(ws);
        }

        /** MCP 扩展只接受文本 JSON。 */
        @Override public void onMessage(WebSocket ws, ByteString bytes) { fail(ws); }

        /** 通过空消息唤醒等待者，异常详情不进入响应。 */
        @Override public void onFailure(WebSocket ws, Throwable error, Response response) { frames.offer(""); }

        /** 远端关闭后结束等待。 */
        @Override public void onClosing(WebSocket ws, int code, String reason) { frames.offer(""); }

        /** 停止无效数据流并丢弃积压消息。 */
        private void fail(WebSocket ws) { ws.cancel(); frames.clear(); frames.offer(""); }
    }

    /** 销毁临时连接及线程池，禁止复用携带会话和租户凭据的连接。 */
    @Override public void close() {
        if (events != null) events.close();
        if (socket != null) socket.cancel();
        if (session != null && version != null && "MCP_HTTP".equals(protocol)) {
            // 仅对已协商的会话发送结束通知。清理失败不重试已完成的工具动作。
            try {
                OkHttpClient cleanup = client.newBuilder().callTimeout(Duration.ofSeconds(2)).build();
                cleanup.newCall(request(address, null).delete().build()).execute().close();
            } catch (Exception ignored) {
                // 允许无状态服务不提供会话终止接口。
            }
        }
        client.dispatcher().cancelAll();
        client.connectionPool().evictAll();
        client.dispatcher().executorService().shutdown();
    }
}
