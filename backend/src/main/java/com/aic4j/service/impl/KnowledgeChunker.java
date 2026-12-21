package com.aic4j.service.impl;

import com.aic4j.model.KnowledgeChunkDraft;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 自动策略保留章节、问答和表格语义；自定义策略按自然边界及重叠长度分片。 */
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

    private KnowledgeChunker() {}

    static List<KnowledgeChunkDraft> split(String source, Map<String, ?> params) {
        int max = integer(params.get("maxChunkLength"), 500);
        int overlap = integer(params.get("overlapLength"), 20);
        if (max < 100 || max > 4000 || overlap < 0 || overlap >= max)
            throw new IllegalArgumentException("分片长度或重叠长度无效");
        Object requested = params.get("chunkStrategy");
        String strategy =
                requested == null ? "AUTO" : String.valueOf(requested).toUpperCase(Locale.ROOT);
        if (!List.of("AUTO", "CUSTOM", "GENERAL", "PARAGRAPH", "QA").contains(strategy))
            throw new IllegalArgumentException("分片策略无效");
        String text = preprocess(source, params);
        if ("CUSTOM".equals(strategy)) return fixed(text, max, overlap, List.of(), "", 0);
        List<Block> blocks = blocks(text);
        if ("GENERAL".equals(strategy) || "PARAGRAPH".equals(strategy)) {
            List<KnowledgeChunkDraft> result = new ArrayList<KnowledgeChunkDraft>();
            for (Block block : blocks)
                if (!"HEADING".equals(block.type))
                    result.addAll(fixed(block.text, max, overlap, List.of(), "", block.position));
            return result;
        }
        return structured(blocks, max, overlap, "QA".equals(strategy));
    }

    private static String preprocess(String source, Map<String, ?> params) {
        String value = source == null ? "" : source.replace("\r\n", "\n").replace('\r', '\n');
        if ("true".equalsIgnoreCase(String.valueOf(params.get("normalizeWhitespace"))))
            value = value.replaceAll("[\\t\\x0B\\f ]+", " ").replaceAll("\\n{3,}", "\n\n");
        if ("true".equalsIgnoreCase(String.valueOf(params.get("removeUrlAndEmail"))))
            value = value.replaceAll("https?://\\S+|[\\w.+-]+@[\\w.-]+\\.[A-Za-z]{2,}", "");
        return value;
    }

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

    /** 只跳过有明确目录标题和多条页码目录项的页，原始文档仍然保留。 */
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

    /** 数字章节标题与普通编号列表分开处理，避免标题和正文落入不同分片。 */
    private static int sectionLevel(String line) {
        if (CHAPTER.matcher(line).matches()) return 1;
        Matcher section = SECTION.matcher(line);
        if (!section.matches()) return 0;
        return Math.min(6, section.group(1).split("\\.").length);
    }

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

    private static List<String> headingPath(String page, String[] headings) {
        List<String> path = new ArrayList<String>();
        if (!page.isBlank()) path.add(page);
        for (String heading : headings)
            if (heading != null && !heading.isBlank()) path.add(heading);
        return List.copyOf(path);
    }

    private static String prefix(List<String> path, int max) {
        if (path.isEmpty()) return "";
        String title = String.join(" › ", path);
        int limit = Math.max(1, max - 40);
        if (title.length() > limit) title = title.substring(0, limit);
        return title + "\n";
    }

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

    private static List<KnowledgeChunkDraft> fixed(
            String text, int max, int overlap, List<String> path, String type, int position) {
        return fixed(text, max, overlap, path, type, position, "");
    }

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
            int next = Math.max(start + 1, end - overlap);
            if (next < text.length() && Character.isLowSurrogate(text.charAt(next))) next--;
            start = Math.max(start + 1, next);
        }
        return result;
    }

    private static int integer(Object value, int fallback) {
        if (value == null) return fallback;
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("分片参数无效");
        }
    }

    private record Block(String type, String text, int level, int position) {}
}
