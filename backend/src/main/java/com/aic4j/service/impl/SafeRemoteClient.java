package com.aic4j.service.impl;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.BufferedReader;
import java.io.InputStreamReader;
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

/** 外部文件下载：逐次检查地址并固定 DNS，避免访问内网和重定向绕过。 */
@Component
public class SafeRemoteClient {
    @Value("${app.attachments.trusted-private-hosts:}")
    private String trustedPrivateHosts = "";
    @Value("${app.plugins.trusted-private-hosts:}")
    private String trustedPluginHosts = "";
    private final ObjectMapper json;

    public SafeRemoteClient(ObjectMapper json) { this.json = json; }

    public record Download(byte[] bytes, String mimeType, String filename) {}
    public record PluginResponse(String body, String sessionId) {}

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

    private void validateUrl(HttpUrl url) {
        if (!("http".equals(url.scheme()) || "https".equals(url.scheme()))
                || !url.username().isEmpty() || !url.password().isEmpty() || url.fragment() != null)
            throw new IllegalArgumentException("文件地址只能使用不含凭据和片段的 HTTP(S) URL");
    }

    /** 插件地址来自智能体配置；请求中的参数不能修改地址、鉴权或请求头。 */
    public PluginResponse postPlugin(String address, String body, String token, String session,
            String protocolVersion, Long expectedId) {
        HttpUrl url;
        try { url = HttpUrl.get(address); }
        catch (IllegalArgumentException error) { throw new IllegalArgumentException("插件地址格式无效"); }
        validateUrl(url);
        if (url.query() != null) throw new IllegalArgumentException("插件地址不能包含查询参数");
        List<InetAddress> addresses;
        try { addresses = Dns.SYSTEM.lookup(url.host()); }
        catch (UnknownHostException error) { throw new IllegalArgumentException("插件地址无法解析"); }
        if (addresses.isEmpty()) throw new IllegalArgumentException("插件地址无法解析");
        boolean trusted = trustedHost(url.host(), url.port(), trustedPluginHosts);
        for (InetAddress value : addresses) if (!trusted && !publicAddress(value))
            throw new IllegalArgumentException("插件地址不允许访问内网或保留地址");
        if (token != null && !token.isBlank() && !trusted && !"https".equals(url.scheme()))
            throw new IllegalArgumentException("携带插件凭据时必须使用 HTTPS");
        OkHttpClient client = new OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
                .dns(new FixedDns(url.host(), addresses)).followRedirects(false).followSslRedirects(false)
                .connectTimeout(Duration.ofSeconds(10)).readTimeout(Duration.ofSeconds(20))
                .callTimeout(Duration.ofSeconds(35)).build();
        Request.Builder builder = new Request.Builder().url(url)
                .header("Accept", "application/json, text/event-stream")
                .post(RequestBody.create(body, MediaType.get("application/json; charset=utf-8")));
        if (token != null && !token.isBlank()) builder.header("Authorization", "Bearer " + token);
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

    private String readEvent(InputStream input, Long expectedId) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
        StringBuilder data = new StringBuilder(); int total = 0; String line;
        while ((line = reader.readLine()) != null) {
            total += line.length();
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

    private String boundedText(InputStream input, int limit) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream(); byte[] bytes = new byte[8192]; int count;
        while ((count = input.read(bytes)) != -1) {
            if (output.size() + count > limit) throw new IllegalStateException("插件响应超过 1MB");
            output.write(bytes, 0, count);
        }
        return output.toString(StandardCharsets.UTF_8);
    }

    private boolean trustedHost(String host, int port) {
        return trustedHost(host, port, trustedPrivateHosts);
    }

    private boolean trustedHost(String host, int port, String configured) {
        String expected = host + ":" + port;
        for (String value : configured.split(",")) if (expected.equalsIgnoreCase(value.trim())) return true;
        return false;
    }

    /** 仅允许公网单播地址；内网例外只能由平台配置精确主机和端口。 */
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

    private static final class FixedDns implements Dns {
        private final String host;
        private final List<InetAddress> addresses;
        private FixedDns(String host, List<InetAddress> addresses) {
            this.host = host; this.addresses = new ArrayList<InetAddress>(addresses);
        }
        public List<InetAddress> lookup(String hostname) throws UnknownHostException {
            if (!host.equalsIgnoreCase(hostname)) throw new UnknownHostException("地址不一致");
            return addresses;
        }
    }
}
