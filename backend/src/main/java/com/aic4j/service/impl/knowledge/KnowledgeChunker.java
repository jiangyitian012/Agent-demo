package com.aic4j.service.impl.knowledge;

import com.aic4j.model.KnowledgeChunkDraft;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 知识文档分片入口：先清洗文本，再按配置选择结构化分片或固定长度分片。
 * 结构化策略保留章节层级、问答和表格等来源信息；长文本使用句子边界与重叠区减少语义断裂。
 */
final class KnowledgeChunker {
    private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.+?)\\s*$");
    private static final Pattern PAGE = Pattern.compile("^第\\s*(\\d{1,6})\\s*页$");
    private static final Pattern SECTION =
            Pattern.compile("^(\\d+(?:\\.\\d+){1,4})\\s+\\S.{0,100}$");
    private static final Pattern CHAPTER =
            Pattern.compile("^第\\s*[0-9一二三四五六七八九十百]+\\s*章\\s*\\S.{0,100}$");
    private static final Pattern CONTENTS_ENTRY = Pattern.compile("^.{2,}\\s+\\d{1,4}\\s*$");
    private static final Pattern LIST = Pattern.compile("^(?:[-*+]\\s+|\\d+[.)、]\\s*).+");
    private static final Pattern SEPARATOR = Pattern.compile("^\\|?[\\s|:-]+\\|?$");
    private static final Pattern QUESTION =
            Pattern.compile("^(怎么|怎样|如何|为什么|为何|是否|能否|哪些|哪个|什么|Q\\d*[.、:：]).*|.*[？?]$");
    private static final String BOUNDARIES = "\n。！？.!?；;";

    /**
     * 分片器只提供静态方法，不需要创建实例。
     */
    private KnowledgeChunker() {}

    /**
     * 校验长度、重叠量和策略，预处理文档后分派到相应的分片实现。
     * SMART、ENTRY、SECTION、QUESTION、TEXT 由文档分段器处理；CUSTOM 使用固定长度；
     * GENERAL、PARAGRAPH 按内容块切分；其余策略按章节、问答等结构组织片段。
     *
     * @param source 原始文档文本，可为空
     * @param params 分片配置；maxChunkLength 默认为 500，overlapLength 默认为 20
     * @return 包含文本、标题路径、类型和来源位置的分片草稿列表
     * @throws IllegalArgumentException 长度、重叠量或策略不在允许范围时抛出
     */
    static List<KnowledgeChunkDraft> split(String source, Map<String, ?> params) {
        // 分片长度限制为 100～4000；重叠量必须非负且小于分片长度，保证切分能向前推进。
        int max = integer(params.get("maxChunkLength"), 500);
        int overlap = integer(params.get("overlapLength"), 20);
        if (max < 100 || max > 4000 || overlap < 0 || overlap >= max)
            throw new IllegalArgumentException("分片长度或重叠长度无效");
        Object requested = params.get("chunkStrategy");
        String strategy =
                requested == null ? "AUTO" : String.valueOf(requested).toUpperCase(Locale.ROOT);
        if (!List.of("AUTO", "CUSTOM", "GENERAL", "PARAGRAPH", "QA", "SMART", "ENTRY", "SECTION", "QUESTION", "TEXT").contains(strategy))
            throw new IllegalArgumentException("分片策略无效");
        // 在任何分片策略之前统一换行，并按用户配置决定是否清洗空白、网址和邮箱。
        String text = preprocess(source, params);
        if (List.of("SMART", "ENTRY", "SECTION", "QUESTION", "TEXT").contains(strategy))
            return KnowledgeDocumentSegmenter.split(text, strategy, max, overlap);
        if ("CUSTOM".equals(strategy)) return KnowledgeDocumentSegmenter.independent(fixed(text, max, overlap, List.of(), "", 0));
        List<Block> blocks = blocks(text);
        if ("GENERAL".equals(strategy) || "PARAGRAPH".equals(strategy)) {
            List<KnowledgeChunkDraft> result = new ArrayList<KnowledgeChunkDraft>();
            for (Block block : blocks)
                if (!"HEADING".equals(block.type))
                    result.addAll(fixed(block.text, max, overlap, List.of(), "", block.position));
            return KnowledgeDocumentSegmenter.independent(result);
        }
        return KnowledgeDocumentSegmenter.independent(structured(blocks, max, overlap, "QA".equals(strategy)));
    }

    /**
     * 统一换行格式，并根据配置选择压缩多余空白或移除网址和邮箱。
     *
     * @param source 原始文档文本，null 按空字符串处理
     * @param params 可包含 normalizeWhitespace 和 removeUrlAndEmail 开关
     * @return 供分片使用的预处理文本
     */
    static String preprocess(String source, Map<String, ?> params) {
        String value = source == null ? "" : source.replace("\r\n", "\n").replace('\r', '\n');
        if ("true".equalsIgnoreCase(String.valueOf(params.get("normalizeWhitespace"))))
            value = value.replaceAll("[\\t\\x0B\\f ]+", " ").replaceAll("\\n{3,}", "\n\n");
        if ("true".equalsIgnoreCase(String.valueOf(params.get("removeUrlAndEmail"))))
            value = value.replaceAll("https?://[^\\s<>\"，。；！？、,;]+|[\\w.+-]+@[\\w.-]+\\.[A-Za-z]{2,}", "");
        return value;
    }

    /**
     * 将文本拆成标题、页码、代码、表格行、列表和普通段落等结构块。
     * 识别为目录页时跳过该页内容，表格数据行在有表头时会携带表头。
     *
     * @param source 已统一换行的文档内容
     * @return 按原文顺序排列并带有位置序号的结构块
     */
    private static List<Block> blocks(String source) {
        String[] lines = source.split("\\n", -1);
        List<Block> result = new ArrayList<Block>();
        int index = 0;
        int position = 0;
        boolean skipContents = false;
        while (index < lines.length) {
            String line = lines[index].trim();
            if (line.isEmpty()) {
                index++;
                continue;
            }
            // 页标记既是来源信息，也用于识别并跳过明确的目录页。
            Matcher heading = HEADING.matcher(line);
            if (heading.matches()) {
                String title = heading.group(2).trim();
                if (PAGE.matcher(title).matches()) {
                    skipContents = contentsPage(lines, index + 1);
                    if (!skipContents) result.add(new Block("PAGE", title, 0, ++position));
                    index++;
                    continue;
                }
                if (skipContents) {
                    index++;
                    continue;
                }
                result.add(
                        new Block(
                                "HEADING",
                                title,
                                heading.group(1).length(),
                                ++position));
                index++;
                continue;
            }
            if (skipContents) {
                index++;
                continue;
            }
            int sectionLevel = sectionLevel(line);
            if (sectionLevel > 0) {
                result.add(new Block("HEADING", line, sectionLevel, ++position));
                index++;
                continue;
            }
            // 把围栏内代码保留为一个结构块，避免与普通段落混合。
            if (line.startsWith("```")) {
                StringBuilder code = new StringBuilder(line);
                index++;
                while (index < lines.length) {
                    String next = lines[index++];
                    code.append('\n').append(next);
                    if (next.trim().startsWith("```")) break;
                }
                result.add(new Block("CODE", code.toString(), 0, ++position));
                continue;
            }
            // 表格按行保留；存在 Markdown 表头时，每一行都带上表头，便于单片阅读。
            if (line.startsWith("|")) {
                String header = line;
                boolean hasHeader =
                        index + 1 < lines.length
                                && SEPARATOR.matcher(lines[index + 1].trim()).matches()
                                && lines[index + 1].contains("-");
                if (hasHeader) index += 2;
                while (index < lines.length && lines[index].trim().startsWith("|")) {
                    String row = lines[index++].trim();
                    result.add(
                            new Block(
                                    "TABLE", hasHeader ? header + "\n" + row : row, 0, ++position));
                }
                if (hasHeader
                        && (result.isEmpty()
                                || !"TABLE".equals(result.get(result.size() - 1).type)))
                    result.add(new Block("TABLE", header, 0, ++position));
                continue;
            }
            if (LIST.matcher(line).matches()) {
                result.add(new Block("LIST", line, 0, ++position));
                index++;
                continue;
            }
            StringBuilder paragraph = new StringBuilder(line);
            index++;
            while (index < lines.length) {
                String next = lines[index].trim();
                if (next.isEmpty()
                        || HEADING.matcher(next).matches()
                        || sectionLevel(next) > 0
                        || next.startsWith("|")
                        || next.startsWith("```")
                        || LIST.matcher(next).matches()) break;
                paragraph.append('\n').append(next);
                index++;
            }
            result.add(new Block("PARAGRAPH", paragraph.toString(), 0, ++position));
        }
        return result;
    }

    /**
     * 判断页标记后的内容是否为目录：首个非空行必须为“目录”，且该页至少有三条带页码的目录项。
     *
     * @param lines 文档按换行拆分后的全部行
     * @param start 页标记之后的起始行下标
     * @return 满足目录判断条件时为 true
     */
    private static boolean contentsPage(String[] lines, int start) {
        int first = start;
        while (first < lines.length && lines[first].isBlank()) first++;
        if (first >= lines.length || !"目录".equals(lines[first].trim())) return false;
        int entries = 0;
        for (int index = first + 1; index < lines.length; index++) {
            String line = lines[index].trim();
            Matcher heading = HEADING.matcher(line);
            if (heading.matches() && PAGE.matcher(heading.group(2).trim()).matches()) break;
            if (CONTENTS_ENTRY.matcher(line).matches() && ++entries >= 3) return true;
        }
        return false;
    }

    /**
     * 识别“第 X 章”或“1.2 标题”等章节标题，避免与普通编号列表混淆。
     *
     * @param line 待判断的文档文本行
     * @return 章节层级 1～6；不是章节标题时返回 0
     */
    private static int sectionLevel(String line) {
        if (CHAPTER.matcher(line).matches()) return 1;
        Matcher section = SECTION.matcher(line);
        if (!section.matches()) return 0;
        return Math.min(6, section.group(1).split("\\.").length);
    }

    /**
     * 依据页码和标题层级合并结构块，并在类型改变、内容超长或问答边界时输出分片。
     * 单个结构块仍超预算时交给 fixed 切分，并为每个子片段保留标题路径。
     *
     * @param blocks 原文顺序的结构块
     * @param max 单个分片允许的最大字符数
     * @param overlap 超长结构块切分时相邻片段的重叠字符数
     * @param allQuestions 是否把标题下的普通段落按问答片段处理
     * @return 保留章节路径、内容类型和原始块位置的分片草稿
     */
    private static List<KnowledgeChunkDraft> structured(
            List<Block> blocks, int max, int overlap, boolean allQuestions) {
        List<KnowledgeChunkDraft> result = new ArrayList<KnowledgeChunkDraft>();
        String[] headings = new String[6];
        StringBuilder buffer = new StringBuilder();
        List<String> path = List.of();
        String kind = "";
        int from = 0;
        int to = 0;
        String page = "";
        for (Block block : blocks) {
            if ("PAGE".equals(block.type)) {
                flush(result, buffer, path, kind, from, to);
                page = block.text;
                // OCR 页标记是来源信息，不能继承上一页示例中的普通 Markdown 标题。
                for (int index = 0; index < headings.length; index++)
                    if (headings[index] != null && sectionLevel(headings[index]) == 0)
                        headings[index] = null;
                path = headingPath(page, headings);
                kind = "";
                from = 0;
                to = 0;
                continue;
            }
            // 新标题到来时先输出旧内容，再更新当前层级并清除更深层的旧标题。
            if ("HEADING".equals(block.type)) {
                flush(result, buffer, path, kind, from, to);
                if (!block.text.equals(headings[block.level - 1])) {
                    headings[block.level - 1] = block.text;
                    for (int i = block.level; i < headings.length; i++) headings[i] = null;
                }
                path = headingPath(page, headings);
                kind = "";
                from = 0;
                to = 0;
                continue;
            }
            String prefix = prefix(path, max);
            int budget = Math.max(1, max - prefix.length());
            boolean question =
                    !path.isEmpty()
                            && (allQuestions
                                    || QUESTION.matcher(path.get(path.size() - 1)).matches())
                            && "PARAGRAPH".equals(block.type);
            String type = question ? "QA" : block.type;
            // 问答、类型切换或超长时先结束当前缓冲区，避免不同内容意外合并。
            if (question
                    || block.text.length() > budget
                    || (!kind.isEmpty() && !kind.equals(type))
                    || (buffer.length() > 0 && buffer.length() + 1 + block.text.length() > max)) {
                flush(result, buffer, path, kind, from, to);
                kind = "";
                from = 0;
                to = 0;
            }
            if (block.text.length() > budget) {
                result.addAll(
                        fixed(
                                block.text,
                                budget,
                                Math.min(overlap, Math.max(0, budget - 1)),
                                path,
                                type,
                                block.position,
                                prefix));
                continue;
            }
            if (buffer.length() == 0) {
                buffer.append(prefix);
                kind = type;
                from = block.position;
            } else if (buffer.length() > prefix.length()) buffer.append('\n');
            buffer.append(block.text);
            to = block.position;
            if (question) {
                flush(result, buffer, path, kind, from, to);
                kind = "";
                from = 0;
                to = 0;
            }
        }
        flush(result, buffer, path, kind, from, to);
        if (result.isEmpty() && !path.isEmpty())
            result.add(new KnowledgeChunkDraft(String.join(" › ", path), path, "PARAGRAPH", 0, 0));
        return result;
    }

    /**
     * 组合当前页标记和各级非空标题，作为分片的来源路径。
     *
     * @param page 当前页标记，可为空字符串
     * @param headings 按层级保存的标题数组
     * @return 不可变的页码与标题路径列表
     */
    private static List<String> headingPath(String page, String[] headings) {
        List<String> path = new ArrayList<String>();
        if (!page.isBlank()) path.add(page);
        for (String heading : headings)
            if (heading != null && !heading.isBlank()) path.add(heading);
        return List.copyOf(path);
    }

    /**
     * 把标题路径拼成分片前缀，并为正文至少预留约 40 个字符的空间。
     *
     * @param path 章节与页码组成的路径
     * @param max 分片允许的最大长度
     * @return 以换行结束的标题前缀；路径为空时返回空字符串
     */
    private static String prefix(List<String> path, int max) {
        if (path.isEmpty()) return "";
        String title = String.join(" › ", path);
        int limit = Math.max(1, max - 40);
        if (title.length() > limit) title = title.substring(0, limit);
        return title + "\n";
    }

    /**
     * 将非空缓冲区输出为分片草稿，然后清空缓冲区。
     *
     * @param result 接收分片草稿的列表
     * @param buffer 当前待输出的文本缓冲区
     * @param path 当前页码与标题路径
     * @param type 当前内容块类型
     * @param from 首个来源块的位置序号
     * @param to 最后一个来源块的位置序号
     */
    private static void flush(
            List<KnowledgeChunkDraft> result,
            StringBuilder buffer,
            List<String> path,
            String type,
            int from,
            int to) {
        if (buffer.length() > 0)
            result.add(
                    new KnowledgeChunkDraft(
                            buffer.toString().trim(), List.copyOf(path), type, from, to));
        buffer.setLength(0);
    }

    /**
     * 使用固定长度与重叠量切分文本，不附加标题前缀。
     *
     * @param text 待切分的正文
     * @param max 单片正文最大字符数
     * @param overlap 相邻片段的重叠字符数
     * @param path 需要保留的标题路径
     * @param type 内容块类型
     * @param position 原文块位置序号
     * @return 按文本顺序排列的分片草稿
     */
    private static List<KnowledgeChunkDraft> fixed(
            String text, int max, int overlap, List<String> path, String type, int position) {
        return fixed(text, max, overlap, path, type, position, "");
    }

    /**
     * 将文本切成带重叠的片段，优先在片段后半段寻找换行或句末标点作为边界。
     * 每个片段附加前缀；截断与重叠起点会避开低位代理字符，并确保起点向前推进。
     *
     * @param text 待切分的正文
     * @param max 单片正文最大字符数，不包含前缀
     * @param overlap 相邻片段的目标重叠字符数
     * @param path 需要保留的标题路径
     * @param type 内容块类型
     * @param position 原文块位置序号
     * @param prefix 每个子片段前附加的标题前缀
     * @return 按原文顺序排列的分片草稿
     */
    private static List<KnowledgeChunkDraft> fixed(
            String text,
            int max,
            int overlap,
            List<String> path,
            String type,
            int position,
            String prefix) {
        List<KnowledgeChunkDraft> result = new ArrayList<KnowledgeChunkDraft>();
        for (int start = 0; start < text.length(); ) {
            int end = Math.min(text.length(), start + max);
            // 优先选择自然边界；若切口落在代理对内部则向前调整一位。
            if (end < text.length()) {
                for (int i = end - 1; i >= start + max / 2; i--)
                    if (BOUNDARIES.indexOf(text.charAt(i)) >= 0) {
                        end = i + 1;
                        break;
                    }
                if (end < text.length()
                        && end > start
                        && Character.isLowSurrogate(text.charAt(end))) end--;
            }
            if (end <= start) end = Math.min(text.length(), start + max);
            String part = text.substring(start, end).trim();
            if (!part.isEmpty())
                result.add(
                        new KnowledgeChunkDraft(
                                (prefix + part).trim(),
                                List.copyOf(path),
                                type,
                                position,
                                position));
            if (end >= text.length()) break;
            // 下片从重叠区开始，但至少前进一个字符，防止重叠量导致死循环。
            int next = Math.max(start + 1, end - overlap);
            if (next < text.length() && Character.isLowSurrogate(text.charAt(next))) next--;
            start = Math.max(start + 1, next);
        }
        return result;
    }

    /**
     * 将配置项转换为整数，缺失时使用默认值。
     *
     * @param value 配置原值，可以是数值或数字字符串
     * @param fallback 配置缺失时使用的默认值
     * @return 解析出的整数或默认值
     * @throws IllegalArgumentException 配置值不能解析为整数时抛出
     */
    private static int integer(Object value, int fallback) {
        if (value == null) return fallback;
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("分片参数无效");
        }
    }

    /**
     * 文档结构块：保存内容类型、文本、标题层级和在原文中的块序号。
     */
    private record Block(String type, String text, int level, int position) {}
}
