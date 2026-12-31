package com.aic4j.service.impl.knowledge;

import com.aic4j.service.impl.tool.SafeRemoteClient;

import com.aic4j.service.AttachmentService;
import com.aic4j.entity.KnowledgeChunk;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import org.apache.tika.Tika;
import org.springframework.stereotype.Service;

/**
 * 解析对话附件：远程文件先安全下载，再根据实际内容识别为文档或图片。
 * 文档提取文本供上下文检索，图片转换为受大小与类型限制的 Data URL。
 */
@Service
public class AttachmentServiceImpl implements AttachmentService {
    private static final int IMAGE_LIMIT = 8 * 1024 * 1024;
    private static final int FILE_LIMIT = 32 * 1024 * 1024;
    private static final int TEXT_LIMIT = 500000;
    private static final int CONTEXT_LIMIT = 4400;
    private static final int SESSION_IMAGE_LIMIT = 12 * 1024 * 1024;
    private final SafeRemoteClient remote;
    private final Tika detector = new Tika();

    /**
     * 注入带地址校验与大小限制的远程文件下载客户端。
     *
     * @param remote 安全远程下载客户端
     */
    public AttachmentServiceImpl(SafeRemoteClient remote) { this.remote = remote; }

    /**
     * 解析本轮文件地址与图片来源；远程文件按内容检测类型，图片也可使用 Data URL。
     *
     * @param fileUrls 待下载的文件地址列表
     * @param images 图片地址或 Data URL 列表
     * @return 通过会话数量与大小检查的文档文本和图片集合
     */
    public Bundle resolve(List<String> fileUrls, List<String> images) {
        List<String> documents = new ArrayList<String>();
        List<String> pictures = new ArrayList<String>();
        for (String address : fileUrls) {
            SafeRemoteClient.Download download = remote.get(address, FILE_LIMIT);
            String detected = detector.detect(download.bytes(), download.filename());
            if (imageMime(detected)) pictures.add(image(download.bytes(), detected));
            else documents.add(document(download.bytes(), download.filename(), detected));
        }
        for (String source : images) {
            if (source.startsWith("data:")) pictures.add(dataImage(source));
            else {
                SafeRemoteClient.Download download = remote.get(source, IMAGE_LIMIT);
                pictures.add(image(download.bytes(), detector.detect(download.bytes(), download.filename())));
            }
        }
        return merge(new Bundle(List.of(), List.of()), new Bundle(documents, pictures));
    }

    /**
     * 合并同一授权会话的历史附件和当前附件；超过数量或大小上限时拒绝，不静默丢弃。
     *
     * @param previous 已保存的历史文档和图片集合
     * @param current 本轮解析出的文档和图片集合
     * @return 合并后的不可变附件集合
     */
    public Bundle merge(Bundle previous, Bundle current) {
        List<String> documents = new ArrayList<String>(previous.documents());
        documents.addAll(current.documents());
        List<String> images = new ArrayList<String>(previous.images());
        images.addAll(current.images());
        int textSize = 0; int imageSize = 0;
        for (String text : documents) textSize += text.length();
        for (String image : images) imageSize += image.length();
        if (documents.size() > 5 || textSize > TEXT_LIMIT)
            throw new IllegalArgumentException("会话文件文本超过 50 万字或 5 个文件，请拆分后新建会话");
        if (images.size() > 10 || imageSize > SESSION_IMAGE_LIMIT)
            throw new IllegalArgumentException("会话图片超过大小或数量限制，请新建会话");
        return new Bundle(List.copyOf(documents), List.copyOf(images));
    }

    /**
     * 文档总长在上下文预算内时直接返回；超长时按 850 字符切分并保留 80 字符重叠。
     * 总结问题均匀选取最多五段，其他问题按文本相关性选取，并提示结果只是部分摘录。
     *
     * @param documents 已解析的附件文档文本
     * @param query 本轮用户问题
     * @return 在 4400 字符预算内的文档原文或摘录列表
     */
    public List<String> context(List<String> documents, String query) {
        int size = 0;
        for (String document : documents) size += document.length();
        if (size <= CONTEXT_LIMIT) return documents;
        List<KnowledgeChunk> chunks = new ArrayList<KnowledgeChunk>();
        Map<Long, String> labels = new LinkedHashMap<Long, String>();
        long id = 0;
        for (int documentIndex = 0; documentIndex < documents.size(); documentIndex++) {
            String document = documents.get(documentIndex); int start = 0; int piece = 0;
            while (start < document.length()) {
                int end = Math.min(document.length(), start + 850);
                if (end < document.length() && Character.isHighSurrogate(document.charAt(end - 1))) end--;
                KnowledgeChunk chunk = new KnowledgeChunk(); chunk.id = ++id;
                chunk.chunkText = document.substring(start, end); chunks.add(chunk);
                labels.put(chunk.id, "附件 " + (documentIndex + 1) + " · 摘录 " + (++piece));
                if (end == document.length()) break;
                start = Math.max(start + 1, end - 80);
                if (Character.isLowSurrogate(document.charAt(start))) start++;
            }
        }
        Set<Long> selected = new LinkedHashSet<Long>();
        String lower = query.toLowerCase(Locale.ROOT);
        boolean summary = lower.contains("总结") || lower.contains("概括") || lower.contains("摘要") || lower.contains("summar");
        if (summary) {
            int count = Math.min(5, chunks.size());
            for (int index = 0; index < count; index++)
                selected.add(chunks.get(count == 1 ? 0 : index * (chunks.size() - 1) / (count - 1)).id);
        } else {
            for (KnowledgeHybridSearch.TextScore score : KnowledgeHybridSearch.text(query, chunks, 5)) selected.add(score.chunkId());
            if (selected.isEmpty() && !chunks.isEmpty()) selected.add(chunks.get(0).id);
        }
        List<String> result = new ArrayList<String>();
        result.add("文件较长，以下仅为按问题选择的部分摘录，不能代表文件全文。");
        int used = result.get(0).length();
        for (KnowledgeChunk chunk : chunks) {
            if (!selected.contains(chunk.id)) continue;
            String value = labels.get(chunk.id) + "：\n" + chunk.chunkText;
            if (used + value.length() > CONTEXT_LIMIT) continue;
            result.add(value); used += value.length();
        }
        return result;
    }

    /**
     * 根据检测出的 MIME 类型检查文档格式，再用 Tika 提取文本并附加文件名。
     * 结果为空或超过 50 万字符时拒绝，避免生成不可用或过大的上下文。
     *
     * @param bytes 文件原始字节
     * @param filename 原始文件名，用于展示
     * @param detected 根据文件内容检测出的 MIME 类型
     * @return 带文件名称的解析文本
     */
    private String document(byte[] bytes, String filename, String detected) {
        String type = detected.toLowerCase(Locale.ROOT);
        if (!(type.startsWith("text/") || type.equals("application/pdf") || type.equals("application/json")
                || type.equals("application/msword") || type.equals("application/vnd.ms-excel")
                || type.equals("application/vnd.ms-powerpoint")
                || type.startsWith("application/vnd.openxmlformats-officedocument.")
                || type.equals("application/epub+zip")))
            throw new IllegalArgumentException("当前文件格式不支持文本解析");
        try {
            Tika parser = new Tika(); parser.setMaxStringLength(TEXT_LIMIT + 1);
            String text = parser.parseToString(new ByteArrayInputStream(bytes));
            if (text == null || text.isBlank()) throw new IllegalArgumentException("文件没有可解析文本，请使用 OCR 后重试");
            if (text.length() > TEXT_LIMIT) throw new IllegalArgumentException("文件文本超过 50 万字，请拆分文件或导入知识库");
            String label = filename == null ? "文件" : filename.replaceAll("[\\r\\n]", " ");
            if (label.length() > 150) label = label.substring(0, 150);
            return "文件：" + label + "\n" + text;
        } catch (IllegalArgumentException error) { throw error; }
        catch (Exception error) { throw new IllegalArgumentException("文件解析失败，请检查格式或文件是否损坏"); }
    }

    /**
     * 校验并解码图片 Data URL，确认声明类型与实际内容一致，再生成规范化结果。
     *
     * @param source Base64 编码的图片 Data URL
     * @return 校验后的图片 Data URL
     */
    private String dataImage(String source) {
        int comma = source.indexOf(',');
        if (comma < 0 || comma > 40) throw new IllegalArgumentException("图片 Data URL 格式无效");
        String header = source.substring(0, comma).toLowerCase(Locale.ROOT);
        if (!header.matches("data:image/(png|jpeg|webp|gif);base64"))
            throw new IllegalArgumentException("图片格式须为 PNG、JPEG、WebP 或 GIF");
        if (source.length() - comma > (IMAGE_LIMIT * 4L / 3L + 8)) throw new IllegalArgumentException("图片超过 8MB");
        byte[] bytes;
        try { bytes = Base64.getDecoder().decode(source.substring(comma + 1)); }
        catch (IllegalArgumentException error) { throw new IllegalArgumentException("图片 Base64 格式无效"); }
        String actual = detector.detect(bytes);
        if (!header.equals("data:" + actual + ";base64")) throw new IllegalArgumentException("图片格式与内容不一致");
        return image(bytes, actual);
    }

    /**
     * 检查图片大小和支持的 MIME 类型，将字节编码为 Data URL。
     *
     * @param bytes 非空且不超过 8 MB 的图片字节
     * @param type 实际检测出的图片 MIME 类型
     * @return Base64 编码的图片 Data URL
     */
    private String image(byte[] bytes, String type) {
        if (bytes.length == 0 || bytes.length > IMAGE_LIMIT || !imageMime(type))
            throw new IllegalArgumentException("图片为空、超过 8MB 或格式不支持");
        return "data:" + type + ";base64," + Base64.getEncoder().encodeToString(bytes);
    }

    /**
     * 判断 MIME 类型是否为本服务支持的 PNG、JPEG、WebP 或 GIF。
     *
     * @param type 待检查的 MIME 类型
     * @return 类型受支持时为 true
     */
    private boolean imageMime(String type) {
        return List.of("image/png", "image/jpeg", "image/webp", "image/gif").contains(type);
    }
}
