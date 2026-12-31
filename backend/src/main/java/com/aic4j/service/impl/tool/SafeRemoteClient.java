package com.aic4j.service.impl.tool;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.UnknownHostException;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.Dns;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.MediaType;
import okhttp3.Response;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 安全访问外部附件和插件：每次解析并检查目标地址，连接时使用本次校验过的 DNS 结果。
 * 附件下载逐次检查重定向，插件请求不自动跟随重定向；平台可为特定主机和端口配置内网例外。
 */
@Component
public class SafeRemoteClient {
    @Value("${app.attachments.trusted-private-hosts:}")
    private String trustedPrivateHosts = "";
    @Value("${app.plugins.trusted-private-hosts:}")
    private String trustedPluginHosts = "";
    private final ObjectMapper json;

    /**
     * 注入用于解析插件 JSON-RPC 和 SSE 数据的 JSON 工具。
     *
     * @param json JSON 序列化和解析工具
     */
    public SafeRemoteClient(ObjectMapper json) { this.json = json; }

    /**
     * 附件下载结果。
     *
     * @param bytes 文件字节
     * @param mimeType 响应声明的媒体类型
     * @param filename 最终地址路径中的文件名
     */
    public record Download(byte[] bytes, String mimeType, String filename) {}
    /**
     * 远程插件响应及可选的 MCP 会话标识。
     *
     * @param body 响应正文或从 SSE 中读取的结果 JSON
     * @param sessionId 服务端返回的 MCP 会话标识，可为空
     */
    public record PluginResponse(String body, String sessionId) {}

    /**
     * 下载外部文件：检查 URL、解析地址并固定 DNS，最多跟随三次经过重新检查的重定向。
     * 同时限制声明大小和实际读取字节数，不允许 HTTPS 重定向到 HTTP。
     *
     * @param address 外部文件的 HTTP(S) 地址
     * @param maxBytes 允许读取的最大文件字节数
     * @return 文件内容、媒体类型和最终文件名
     */
    public Download get(String address, int maxBytes) {
        if (address == null || address.length() > 8192) throw new IllegalArgumentException("文件地址无效");
        HttpUrl url;
        try { url = HttpUrl.get(address); }
        catch (IllegalArgumentException error) { throw new IllegalArgumentException("文件地址格式无效"); }
        for (int redirects = 0; redirects <= 3; redirects++) {
            validateUrl(url);
            List<InetAddress> addresses;
            try { addresses = Dns.SYSTEM.lookup(url.host()); }
            catch (UnknownHostException error) { throw new IllegalArgumentException("文件地址无法解析"); }
            boolean trusted = trustedHost(url.host(), url.port());
            if (addresses.isEmpty()) throw new IllegalArgumentException("文件地址无法解析");
            for (InetAddress value : addresses) if (!trusted && !publicAddress(value))
                throw new IllegalArgumentException("文件地址不允许访问内网或保留地址");
            OkHttpClient client = new OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
                    .dns(new FixedDns(url.host(), addresses)).followRedirects(false).followSslRedirects(false)
                    .connectTimeout(Duration.ofSeconds(10)).readTimeout(Duration.ofSeconds(20))
                    .callTimeout(Duration.ofSeconds(35)).build();
            Request request = new Request.Builder().url(url).header("Accept-Encoding", "identity").get().build();
            try (Response response = client.newCall(request).execute()) {
                if (response.isRedirect()) {
                    String location = response.header("Location");
                    HttpUrl next = location == null ? null : url.resolve(location);
                    if (next == null || redirects == 3) throw new IllegalArgumentException("文件重定向无效或过多");
                    if ("https".equals(url.scheme()) && !"https".equals(next.scheme()))
                        throw new IllegalArgumentException("不允许文件地址从 HTTPS 降级");
                    url = next;
                    continue;
                }
                if (!response.isSuccessful() || response.body() == null)
                    throw new IllegalArgumentException("文件下载失败，HTTP " + response.code());
                long declared = response.body().contentLength();
                if (declared > maxBytes) throw new IllegalArgumentException("文件超过大小限制");
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                try (InputStream input = response.body().byteStream()) {
                    byte[] buffer = new byte[8192]; int count;
                    while ((count = input.read(buffer)) != -1) {
                        if (output.size() + count > maxBytes) throw new IllegalArgumentException("文件超过大小限制");
                        output.write(buffer, 0, count);
                    }
                }
                if (output.size() == 0) throw new IllegalArgumentException("文件内容为空");
                String filename = url.pathSegments().isEmpty() ? "file" : url.pathSegments().get(url.pathSize() - 1);
                return new Download(output.toByteArray(), response.header("Content-Type", ""), filename);
            } catch (IllegalArgumentException error) { throw error; }
            catch (Exception error) { throw new IllegalStateException("文件下载失败，请检查地址和网络"); }
            finally { client.connectionPool().evictAll(); client.dispatcher().executorService().shutdown(); }
        }
        throw new IllegalArgumentException("文件重定向过多");
    }

    /**
     * 检查 URL 使用 HTTP(S)，且不包含用户名、密码或片段。
     *
     * @param url 待检查的请求地址
     */
    private void validateUrl(HttpUrl url) {
        if (!("http".equals(url.scheme()) || "https".equals(url.scheme()))
                || !url.username().isEmpty() || !url.password().isEmpty() || url.fragment() != null)
            throw new IllegalArgumentException("文件地址只能使用不含凭据和片段的 HTTP(S) URL");
    }

    /**
     * 将 WS 握手映射为同源 HTTP 请求。配置中不允许携带凭据、片段或查询参数，
     * 旧版 SSE 握手产生的临时查询参数由连接类另行校验，不能保存到数据库。
     */
    static HttpUrl pluginUrl(String address, boolean websocket) {
        if (address == null || address.length() > 2000 || address.contains("\\")
                || !address.startsWith(websocket ? "wss://" : "https://")
                && !address.startsWith(websocket ? "ws://" : "http://"))
            throw new IllegalArgumentException("工具地址协议与配置不一致");
        if (websocket) address = "http" + address.substring(2);
        HttpUrl url;
        try { url = HttpUrl.get(address); }
        catch (IllegalArgumentException error) { throw new IllegalArgumentException("工具地址格式无效"); }
        if (!url.username().isEmpty() || !url.password().isEmpty() || url.fragment() != null || url.query() != null)
            throw new IllegalArgumentException("工具地址不能包含账号、密码、查询参数或片段");
        return url;
    }

    /**
     * 每个工具会话只解析一次 DNS，校验全部地址后固定解析结果。
     * 所有传输方式都禁用重定向、系统代理和失败后的自动重试。
     * @param url 已校验的固定地址
     * @param token 临时凭据，仅用于判断是否允许明文通道
     * @return 本次会话独享的客户端，由调用方关闭
     */
    OkHttpClient pluginClient(HttpUrl url, String token) {
        List<InetAddress> addresses;
        try { addresses = Dns.SYSTEM.lookup(url.host()); }
        catch (UnknownHostException error) { throw new IllegalArgumentException("插件地址无法解析"); }
        if (addresses.isEmpty()) throw new IllegalArgumentException("插件地址无法解析");
        boolean trusted = trustedHost(url.host(), url.port(), trustedPluginHosts);
        for (InetAddress value : addresses) if (!trusted && !publicAddress(value))
            throw new IllegalArgumentException("插件地址不允许访问内网或保留地址");
        if (token != null && !token.isBlank() && !trusted && !"https".equals(url.scheme()))
            throw new IllegalArgumentException("携带插件凭据时必须使用 HTTPS");
        return new OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
                .dns(new FixedDns(url.host(), addresses)).followRedirects(false).followSslRedirects(false)
                .retryOnConnectionFailure(false)
                .connectTimeout(Duration.ofSeconds(10)).readTimeout(Duration.ofSeconds(20))
                .callTimeout(Duration.ofSeconds(35)).build();
    }

    /**
     * 向已配置插件地址发送 JSON 请求，校验主机及 DNS 结果，不自动跟随重定向。
     * 非可信私网例外的地址携带凭据时要求 HTTPS；普通响应按字节限制，SSE 按字符计数限制。
     *
     * @param address 已配置的插件 HTTP(S) 地址
     * @param body 已序列化的 JSON 请求体
     * @param token 可选的插件访问凭据
     * @param session 可选的 MCP 会话标识
     * @param protocolVersion 可选的 MCP 协议版本
     * @param expectedId 从 SSE 响应中选择的 JSON-RPC 标识；null 表示接受首个完整事件
     * @return 插件响应正文和服务端返回的会话标识
     */
    public PluginResponse postPlugin(String address, String body, String token, String session,
            String protocolVersion, Long expectedId) {
        return postPlugin(address, body, token, session, protocolVersion, expectedId, null);
    }

    /**
     * 向支持幂等键的服务透传中台动作标识。关闭连接级自动重发，
     * 以免写请求已经抵达下游、回包中断时出现第二次写入。
     *
     * @param address 已授权的工具地址
     * @param body 通过输入校验的 JSON 数据
     * @param token 服务端解密的工具凭据，不来自模型参数
     * @param session MCP 初始化协商出的会话标识
     * @param protocolVersion MCP 协议版本
     * @param expectedId SSE 消息对应的请求编号
     * @param operationId 本轮具体动作标识，非动作类请求可为空
     * @return 校验过的 HTTP 或 MCP 返回内容
     */
    public PluginResponse postPlugin(String address, String body, String token, String session,
            String protocolVersion, Long expectedId, String operationId) {
        HttpUrl url = pluginUrl(address, false);
        OkHttpClient client = pluginClient(url, token);
        Request.Builder builder = new Request.Builder().url(url)
                .header("Accept", "application/json, text/event-stream")
                .post(RequestBody.create(body, MediaType.get("application/json; charset=utf-8")));
        if (token != null && !token.isBlank()) builder.header("Authorization", "Bearer " + token);
        if (operationId != null) builder.header("Idempotency-Key", operationId);
        if (session != null && !session.isBlank()) builder.header("Mcp-Session-Id", session);
        if (protocolVersion != null && !protocolVersion.isBlank()) builder.header("MCP-Protocol-Version", protocolVersion);
        try (Response response = client.newCall(builder.build()).execute()) {
            if (!response.isSuccessful()) throw new IllegalStateException("插件返回 HTTP " + response.code());
            if (response.body() == null) return new PluginResponse("", response.header("Mcp-Session-Id"));
            if (response.body().contentLength() > 1024 * 1024) throw new IllegalStateException("插件响应超过 1MB");
            String type = response.header("Content-Type", "").toLowerCase();
            String value;
            if (type.startsWith("text/event-stream")) value = readEvent(response.body().byteStream(), expectedId);
            else value = boundedText(response.body().byteStream(), 1024 * 1024);
            return new PluginResponse(value, response.header("Mcp-Session-Id"));
        } catch (IllegalArgumentException | IllegalStateException error) { throw error; }
        catch (Exception error) { throw new IllegalStateException("插件连接失败，请检查服务地址"); }
        finally { client.connectionPool().evictAll(); client.dispatcher().executorService().shutdown(); }
    }

    /**
     * 从 SSE 流读取完整 data 事件，并按需匹配 JSON-RPC 标识。
     * 累计文本超过限制或流结束前没有匹配结果时报告错误。
     *
     * @param input 插件 SSE 响应输入流
     * @param expectedId 期望的 JSON-RPC 标识；null 表示接受首个完整事件
     * @return 匹配事件的 JSON 文本
     * @throws Exception 流读取或 JSON 解析失败时抛出
     */
    String readEvent(InputStream input, Long expectedId) throws Exception {
        // 先限制单行字节数，再解析事件，避免超长无换行响应占满堆内存。
        okio.BufferedSource reader = okio.Okio.buffer(okio.Okio.source(input));
        StringBuilder data = new StringBuilder(); int total = 0; String line;
        while (!reader.exhausted()) {
            line = reader.readUtf8LineStrict(1024 * 1024);
            total += line.getBytes(StandardCharsets.UTF_8).length + 1;
            if (total > 1024 * 1024) throw new IllegalStateException("插件响应超过 1MB");
            if (line.isEmpty()) {
                if (!data.isEmpty()) {
                    String candidate = data.toString(); data.setLength(0);
                    JsonNode event = json.readTree(candidate);
                    if (expectedId == null || event.path("id").asLong(Long.MIN_VALUE) == expectedId.longValue()) return candidate;
                }
            } else if (line.startsWith("data:")) {
                if (!data.isEmpty()) data.append('\n');
                data.append(line.substring(5).stripLeading());
            }
        }
        throw new IllegalStateException("插件流未返回完整结果");
    }

    /**
     * 按字节上限读取插件响应并解码为 UTF-8 文本。
     *
     * @param input 插件响应输入流
     * @param limit 最多允许读取的字节数
     * @return 响应文本
     * @throws Exception 输入流读取失败时抛出
     */
    String boundedText(InputStream input, int limit) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream(); byte[] bytes = new byte[8192]; int count;
        while ((count = input.read(bytes)) != -1) {
            if (output.size() + count > limit) throw new IllegalStateException("插件响应超过 1MB");
            output.write(bytes, 0, count);
        }
        return output.toString(StandardCharsets.UTF_8);
    }

    /**
     * 检查附件下载地址是否属于平台配置的可信私网主机和端口。
     *
     * @param host 地址主机名
     * @param port 地址端口
     * @return 命中附件可信列表时为 true
     */
    private boolean trustedHost(String host, int port) {
        return trustedHost(host, port, trustedPrivateHosts);
    }

    /**
     * 按主机名和端口精确匹配逗号分隔的可信列表。
     *
     * @param host 地址主机名
     * @param port 地址端口
     * @param configured 平台配置的可信主机与端口列表
     * @return 存在匹配项时为 true
     */
    private boolean trustedHost(String host, int port, String configured) {
        String expected = host + ":" + port;
        for (String value : configured.split(",")) if (expected.equalsIgnoreCase(value.trim())) return true;
        return false;
    }

    /**
     * 根据当前地址规则排除环回、链路本地、私网、组播和部分保留或隧道地址。
     *
     * @param address DNS 解析出的 IP 地址
     * @return 地址通过当前公网地址规则时为 true
     */
    static boolean publicAddress(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) return false;
        byte[] bytes = address.getAddress();
        if (address instanceof Inet4Address) {
            int a = bytes[0] & 255; int b = bytes[1] & 255; int c = bytes[2] & 255;
            if (a == 0 || a == 10 || a == 127 || a >= 224) return false;
            if (a == 100 && b >= 64 && b <= 127) return false;
            if (a == 169 && b == 254 || a == 172 && b >= 16 && b <= 31 || a == 192 && b == 168) return false;
            if (a == 192 && b == 0 && (c == 0 || c == 2) || a == 192 && b == 88 && c == 99) return false;
            if (a == 198 && (b == 18 || b == 19 || b == 51 && c == 100) || a == 203 && b == 0 && c == 113) return false;
            return true;
        }
        int first = bytes[0] & 255;
        if ((first & 0xe0) != 0x20) return false;
        // 拒绝 6to4 和 Teredo 隧道地址，避免嵌入的私网 IPv4 绕过判断。
        if (first == 0x20 && (bytes[1] & 255) == 0x02) return false;
        if (first == 0x20 && (bytes[1] & 255) == 0x01 && bytes[2] == 0 && bytes[3] == 0) return false;
        return !(first == 0x20 && (bytes[1] & 255) == 0x01 && (bytes[2] & 255) == 0x0d && (bytes[3] & 255) == 0xb8);
    }

    /**
     * 将连接主机固定到预先检查过的 DNS 地址列表，避免检查和连接使用不同解析结果。
     */
    private static final class FixedDns implements Dns {
        private final String host;
        private final List<InetAddress> addresses;
        /**
         * 保存本次已检查的主机及解析地址副本。
         *
         * @param host 已检查的主机名
         * @param addresses 已检查的 IP 地址列表
         */
        private FixedDns(String host, List<InetAddress> addresses) {
            this.host = host; this.addresses = new ArrayList<InetAddress>(addresses);
        }
        /**
         * 只为预先检查的主机返回固定地址列表。
         *
         * @param hostname HTTP 客户端请求解析的主机名
         * @return 预先检查过的 IP 地址列表
         * @throws UnknownHostException 请求主机与检查主机不一致时抛出
         */
        public List<InetAddress> lookup(String hostname) throws UnknownHostException {
            if (!host.equalsIgnoreCase(hostname)) throw new UnknownHostException("地址不一致");
            return addresses;
        }
    }
}
