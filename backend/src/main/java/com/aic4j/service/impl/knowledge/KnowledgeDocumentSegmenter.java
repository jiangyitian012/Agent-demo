package com.aic4j.service.impl.knowledge;

import com.aic4j.model.KnowledgeChunkDraft;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 面向知识条目、章节条款和问答的文档分段器。
 * 先识别完整知识条目，再把条目切成用于检索的子片段；页码用于追溯来源，不直接视作内容边界。
 * 对跨页续文、重复标题和难以识别的结构标记人工复核，避免把不确定切分当作可靠事实。
 */
final class KnowledgeDocumentSegmenter {
    private static final Pattern PAGE = Pattern.compile("^#{1,6}\\s+第\\s*(\\d{1,6})\\s*页\\s*$");
    private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.+?)\\s*$");
    private static final Pattern CLAUSE = Pattern.compile("^(?:第\\s*[0-9一二三四五六七八九十百千]+\\s*[章节条]|\\d+(?:\\.\\d+){1,4}\\s+).*");
    private static final Pattern NUMBERED_HEADING = Pattern.compile("^(\\d+(?:\\.\\d+){1,4})\\s+.*");
    private static final Pattern QUESTION = Pattern.compile("^(?:Q\\d*[.、:：]|问[：:]|问题[：:]).+|^.{2,120}[？?]$");
    // 字段标记采用短字段名、分隔符和后续值的结构，避免依赖某本书的领域词表。
    private static final Pattern LABEL = Pattern.compile("^[\\p{L}_]{1,18}[:：]$");
    private static final Pattern LABEL_LINE = Pattern.compile("^[\\p{L}_]{1,16}(?:\\s*[:：]\\s*|\\s+).+");
    private static final Pattern METADATA = Pattern.compile(
            "^(?:\\p{N}{1,5}\\p{L}{1,5}|\\p{L}{1,9}[:：]?\\p{N}{1,5}\\p{L}{0,5}(?:\\p{N}{1,4}\\p{L}{1,3})?)$");
    private static final Pattern BARE_PAGE = Pattern.compile("^\\d{1,4}$");
    private static final String BOUNDARIES = "\n。！？.!?；;";

    /**
     * 工具类通过静态方法提供分段能力，不需要实例化。
     */
    private KnowledgeDocumentSegmenter() {}

    /**
     * 根据问题、章节编号、标题和字段标签出现的数量，推荐适合的分段策略。
     * 多个问题优先推荐 QUESTION；多个条款推荐 SECTION；标题或标签较多推荐 ENTRY；否则推荐 TEXT。
     *
     * @param text 已提取并统一换行的文档文本
     * @return QUESTION、SECTION、ENTRY 或 TEXT 策略编码
     */
    static String recommend(String text) {
        int questions = 0;
        int clauses = 0;
        int headings = 0;
        int labels = 0;
        for (String raw : text.split("\\n", -1)) {
            String line = raw.trim();
            if (PAGE.matcher(line).matches()) continue;
            Matcher heading = HEADING.matcher(line);
            String value = heading.matches() ? heading.group(2).trim() : line;
            if (QUESTION.matcher(value).matches()) questions++;
            if (CLAUSE.matcher(value).matches()) clauses++;
            if (heading.matches() && !LABEL.matcher(value).matches() && !isMetadata(value)) headings++;
            if (LABEL.matcher(value).matches() || LABEL_LINE.matcher(value).matches()) labels++;
        }
        if (questions >= 2 && questions >= clauses) return "QUESTION";
        if (clauses >= 2) return "SECTION";
        if (headings >= 2 || labels >= 2) return "ENTRY";
        return "TEXT";
    }

    /**
     * 将分段策略编码转换为可在预览界面展示的中文建议。
     *
     * @param strategy 推荐的策略编码
     * @return 包含建议切分方式和人工检查提示的文本
     */
    static String recommendation(String strategy) {
        if ("QUESTION".equals(strategy)) return "检测到多个问题，建议按问答组织；请检查答案边界。";
        if ("SECTION".equals(strategy)) return "检测到章节或条款编号，建议按章节条款组织。";
        if ("TEXT".equals(strategy)) return "未发现足够明确的条目标题，建议按段落处理并核对跨页内容。";
        return "建议按标题组织条目；无法识别的标题和跨页续文需要检查。";
    }

    /**
     * 按策略将文档组织为知识条目，并将每个条目切成可检索的分片。
     * SMART 先执行规则推荐；TEXT 按段落处理；其他策略根据问句、章节或标题识别条目边界。
     * 如果没有识别到任何明确边界，则退回段落切分并把结果标记为需要复核。
     *
     * @param source 已解析并统一换行的文档正文
     * @param requested SMART、TEXT、QUESTION、SECTION 或 ENTRY 等策略编码
     * @param max 检索子片段的最大字符数
     * @param overlap 相邻检索子片段的重叠字符数
     * @return 包含条目标识、来源页码、复核状态和分片文本的草稿列表
     */
    static List<KnowledgeChunkDraft> split(String source, String requested, int max, int overlap) {
        String strategy = "SMART".equals(requested) ? recommend(source) : requested;
        if ("TEXT".equals(strategy)) return paragraphs(source, max, overlap, false);
        String[] lines = source.split("\\n", -1);
        Map<String, Integer> headingCounts = headingCounts(lines);
        List<Unit> units = new ArrayList<Unit>();
        Builder current = null;
        int page = 0;
        boolean crossedPage = false;
        int boundaries = 0;
        for (int index = 0; index < lines.length; index++) {
            String line = lines[index];
            String trimmed = line.trim();
            Matcher pageMatcher = PAGE.matcher(trimmed);
            // 页码只作为来源记录；跨页后不能自动断开条目，但需要检查续文边界。
            if (pageMatcher.matches()) {
                if (current != null && current.hasText()) {
                    crossedPage = true;
                    if (BARE_PAGE.matcher(current.lastNonEmpty).matches()) current.needsReview = true;
                }
                page = Integer.parseInt(pageMatcher.group(1));
                continue;
            }
            if (trimmed.isEmpty()) {
                if (current != null) current.append(line, page);
                continue;
            }
            Matcher markdown = HEADING.matcher(trimmed);
            boolean markdownHeading = markdown.matches();
            String heading = markdownHeading ? markdown.group(2).trim() : trimmed;
            int level = markdownHeading ? markdown.group(1).length() : 0;
            boolean clause = CLAUSE.matcher(heading).matches();
            boolean question = QUESTION.matcher(heading).matches();
            boolean plainEntry = !markdownHeading && "ENTRY".equals(strategy)
                    && plainTitle(lines, index, heading);
            // 字段之后出现的简短操作小节属于当前主体，例如技术手册中的“安装步骤”。
            boolean procedure = current != null && current.sawField
                    && heading.matches("^.{0,8}(?:方法|流程|步骤|说明|参数|条件|注意事项)$");
            boolean subheading = LABEL.matcher(heading).matches() || procedure
                    || (isMetadata(heading) && !markdownTitleWithBody(lines, index));
            // 重复出现的普通标题可能是版式字段或误识别，避免直接把每次出现都当成新条目。
            Integer seen = headingCounts.get(heading.toLowerCase(Locale.ROOT));
            if (seen != null && seen > 1 && !clause && !question
                    && !markdownTitleWithBody(lines, index)) {
                if (!subheading && current != null) current.needsReview = true;
                subheading = true;
            }
            // 不同策略选择不同边界；章节子标题继续归入父条目，问答策略只在识别到问题时切开。
            boolean boundary;
            if ("QUESTION".equals(strategy)) boundary = question;
            else if ("SECTION".equals(strategy)) {
                boolean child = current != null && numberedChild(current.title, heading);
                boundary = !child && (clause || (markdownHeading && !subheading && (current == null || level <= current.level)));
            }
            else boundary = (markdownHeading && !subheading && (current == null || level <= current.level)) || plainEntry;
            if (current != null && heading.equals(current.title) && markdownHeading
                    && !markdownTitleWithBody(lines, index)) boundary = false;
            if (boundary) {
                boundaries++;
                if (current != null && current.hasText()) units.add(current.build(units.size() + 1));
                current = new Builder(heading, level == 0 ? Integer.MAX_VALUE : level, plainEntry);
                current.append(line, page);
                crossedPage = false;
                continue;
            }
            // 前言没有真实标题层级，不能阻止随后出现的二级或更深标题开启独立条目。
            if (current == null) current = new Builder("未识别标题的内容", Integer.MAX_VALUE, true);
            if (isMetadata(heading) && current.sawField) {
                // 已进入正文后又出现版面注记，可能漏识别了下一条标题；不得悄悄标为可靠。
                current.needsReview = true;
            }
            if (crossedPage) {
                // 续页不强行结束条目；边界不确定时必须由运营检查。
                current.needsReview = true;
                crossedPage = false;
            }
            current.append(line, page);
        }
        if (current != null && current.hasText()) units.add(current.build(units.size() + 1));
        // 没有任何可识别的条目边界时退回段落切分，并保留需要人工确认的标志。
        if (boundaries == 0) return paragraphs(source, max, overlap, true);
        return chunks(units, max, overlap);
    }

    /**
     * 按标题、空行和语句结束情况组织普通段落，再切成检索片段。
     * 如果跨页前的句子尚未结束，则保留续文并标记需要复核。
     *
     * @param source 已统一换行的文档正文
     * @param max 检索片段最大字符数
     * @param overlap 相邻片段的重叠字符数
     * @param uncertain 是否将新建段落标为需要人工复核
     * @return 按文档顺序生成的检索分片草稿
     */
    private static List<KnowledgeChunkDraft> paragraphs(String source, int max, int overlap, boolean uncertain) {
        List<Unit> result = new ArrayList<Unit>();
        Builder current = null;
        int page = 0;
        String title = "";
        boolean blank = false;
        boolean pageBreak = false;
        for (String raw : source.split("\\n", -1)) {
            String line = raw.trim();
            Matcher pageMatcher = PAGE.matcher(line);
            if (pageMatcher.matches()) { page = Integer.parseInt(pageMatcher.group(1)); pageBreak = true; continue; }
            if (line.isEmpty()) { blank = true; continue; }
            Matcher heading = HEADING.matcher(line);
            if (heading.matches()) {
                if (current != null && current.hasText()) result.add(current.build(result.size() + 1));
                current = null; title = heading.group(2).trim(); blank = false; pageBreak = false;
                continue;
            }
            if (current != null && (blank || pageBreak)) {
                boolean continuation = pageBreak && !current.lastNonEmpty.matches(".*[。！？.!?；;]$");
                if (continuation) current.needsReview = true;
                else { result.add(current.build(result.size() + 1)); current = null; }
            }
            if (current == null) current = new Builder(title.isBlank() ? "正文 " + (result.size() + 1) : title, 1, uncertain);
            current.append(raw, page);
            blank = false; pageBreak = false;
        }
        if (current != null && current.hasText()) result.add(current.build(result.size() + 1));
        return chunks(result, max, overlap);
    }

    /**
     * 统计各 Markdown 标题的出现次数，排除页码标题，并忽略大小写。
     *
     * @param lines 文档按换行拆分的文本行
     * @return 标题文本到出现次数的映射
     */
    private static Map<String, Integer> headingCounts(String[] lines) {
        Map<String, Integer> result = new LinkedHashMap<String, Integer>();
        for (String raw : lines) {
            String line = raw.trim();
            if (PAGE.matcher(line).matches()) continue;
            Matcher matcher = HEADING.matcher(line);
            if (!matcher.matches()) continue;
            String value = matcher.group(2).trim().toLowerCase(Locale.ROOT);
            result.put(value, result.getOrDefault(value, 0) + 1);
        }
        return result;
    }

    /**
     * 短数字标题后若紧接普通叙述，允许其作为标题。若后面还有数值旁注或字段行，
     * 则依旧按元数据处理，避免把图例、时间和数量拆成独立条目。
     * @param lines 已统一换行的正文
     * @param index 当前行号
     * @return 下一行是否有独立的连续说明
     */
    private static boolean markdownTitleWithBody(String[] lines, int index) {
        for (int next = index + 1; next < lines.length && next <= index + 4; next++) {
            String value = lines[next].strip();
            if (value.isEmpty()) continue;
            return !value.startsWith("#") && !LABEL_LINE.matcher(value).matches()
                    && !value.matches("^[\\p{N}①-⑳].*") && !isMetadata(value);
        }
        return false;
    }

    /**
     * 根据标题长度、标点、元数据特征及后续文本，判断普通文本行是否可能是条目标题。
     *
     * @param lines 文档的全部文本行
     * @param index 候选标题所在行下标
     * @param title 候选标题文本
     * @return 满足普通条目标题规则时为 true
     */
    private static boolean plainTitle(String[] lines, int index, String title) {
        if (title.length() < 2 || title.length() > 40 || LABEL.matcher(title).matches()
                || isMetadata(title) || title.matches(".*[。！？；;，,：:]$") || CLAUSE.matcher(title).matches()) return false;
        for (int next = index + 1; next < lines.length && next <= index + 8; next++) {
            String line = lines[next].trim();
            if (line.isEmpty()) continue;
            if (PAGE.matcher(line).matches()) continue;
            Matcher heading = HEADING.matcher(line);
            if (heading.matches()) line = heading.group(2).trim();
            if (isMetadata(line)) continue;
            return LABEL_LINE.matcher(line).matches();
        }
        return false;
    }

    /** 只识别“字段名 + 值”及常见版面注记，不以这些注记推断新的正文边界。
     * @param value 映射值。
     * @return 返回校验结果；true 表示条件满足，false 表示条件不满足。
     */
    private static boolean isMetadata(String value) {
        return !CLAUSE.matcher(value).matches() && !BARE_PAGE.matcher(value).matches()
                && METADATA.matcher(value.replaceAll("\\s+", "")).matches();
    }

    /**
     * 处理numbered Child相关数据，并返回处理结果。
     * @param parent parent文本值。
     * @param child child文本值。
     * @return 返回校验结果；true 表示条件满足，false 表示条件不满足。
     */
    private static boolean numberedChild(String parent, String child) {
        Matcher a = NUMBERED_HEADING.matcher(parent);
        Matcher b = NUMBERED_HEADING.matcher(child);
        return a.matches() && b.matches() && b.group(1).startsWith(a.group(1) + ".");
    }

    /** 旧策略的每片作为独立条目，避免把历史的相邻片段错误合并。
     * @param drafts drafts数据列表。
     * @return 返回查询得到的independent列表。
     */
    static List<KnowledgeChunkDraft> independent(List<KnowledgeChunkDraft> drafts) {
        List<KnowledgeChunkDraft> result = new ArrayList<KnowledgeChunkDraft>();
        int index = 0;
        int currentPage = 0;
        Pattern pageLine = Pattern.compile("(?m)^#{1,6}\\s+第\\s*(\\d{1,6})\\s*页\\s*$");
        for (KnowledgeChunkDraft item : drafts) {
            index++;
            String title = item.headingPath().isEmpty() ? "条目 " + index
                    : item.headingPath().get(item.headingPath().size() - 1);
            List<Integer> pages = new ArrayList<Integer>();
            for (String heading : item.headingPath()) {
                Matcher matcher = Pattern.compile("^第\\s*(\\d{1,6})\\s*页$").matcher(heading);
                if (matcher.matches()) pages.add(Integer.parseInt(matcher.group(1)));
            }
            Matcher embedded = pageLine.matcher(item.text());
            boolean first = true;
            while (embedded.find()) {
                if (first && embedded.start() > 0 && currentPage > 0 && !pages.contains(currentPage)) pages.add(currentPage);
                currentPage = Integer.parseInt(embedded.group(1));
                if (!pages.contains(currentPage)) pages.add(currentPage);
                first = false;
            }
            if (first && pages.isEmpty() && currentPage > 0) pages.add(currentPage);
            result.add(new KnowledgeChunkDraft(item.text(), item.headingPath(), item.chunkType(),
                    item.blockFrom(), item.blockTo(), "unit-" + index, title, item.text(), pages, false));
        }
        return result;
    }

    /** 从片段恢复条目顺序，预览调整只修改所属预览，不改原文和已发布版本。
     * @param drafts drafts数据列表。
     * @return 返回符合当前查询条件的记录列表。
     */
    static List<Unit> units(List<KnowledgeChunkDraft> drafts) {
        Map<String, Unit> result = new LinkedHashMap<String, Unit>();
        for (KnowledgeChunkDraft item : drafts) {
            if (item.unitKey() == null || item.unitKey().isBlank()) continue;
            if (!result.containsKey(item.unitKey())) result.put(item.unitKey(),
                    new Unit(item.unitKey(), item.unitTitle(), item.unitText(), item.sourcePages(), item.needsReview()));
        }
        return new ArrayList<Unit>(result.values());
    }

    /** 运营确认或修改条目后重新生成子片段，确认动作不修改原始 OCR 文本。
     * @param drafts drafts数据列表。
     * @param input 当前请求输入。
     * @param max max数值。
     * @param overlap overlap数值。
     * @return 返回查询得到的知识文档分片器操作列表。
     */
    static List<KnowledgeChunkDraft> adjust(List<KnowledgeChunkDraft> drafts, JsonNode input, int max, int overlap) {
        List<Unit> items = units(drafts);
        Map<String, Unit> originals = new LinkedHashMap<String, Unit>();
        for (Unit item : items) originals.put(item.key(), item);
        Map<String, List<KnowledgeChunkDraft>> originalChunks = new LinkedHashMap<String, List<KnowledgeChunkDraft>>();
        for (KnowledgeChunkDraft draft : drafts) {
            List<KnowledgeChunkDraft> group = originalChunks.get(draft.unitKey());
            if (group == null) { group = new ArrayList<KnowledgeChunkDraft>(); originalChunks.put(draft.unitKey(), group); }
            group.add(draft);
        }
        String key = input.path("unitKey").asText("");
        int index = -1;
        for (int i = 0; i < items.size(); i++) if (items.get(i).key().equals(key)) { index = i; break; }
        if (index < 0) throw new IllegalArgumentException("预览条目不存在，请刷新后重试");
        Unit old = items.get(index);
        String action = input.path("action").asText("");
        if ("CONFIRM".equals(action)) {
            items.set(index, new Unit(old.key(), old.title(), old.text(), old.pages(), false));
        } else if ("EDIT".equals(action)) {
            String title = input.path("title").asText("").trim();
            String content = input.path("content").asText("").trim();
            if (title.isBlank() || title.length() > 500 || content.isBlank() || content.length() > 200000)
                throw new IllegalArgumentException("条目标题或内容为空，或超过长度限制");
            List<Integer> selectedPages = new ArrayList<Integer>(old.pages());
            if (input.has("sourcePages")) {
                if (!input.path("sourcePages").isArray()) throw new IllegalArgumentException("来源页码格式无效");
                Set<Integer> unique = new LinkedHashSet<Integer>();
                for (JsonNode page : input.path("sourcePages")) {
                    if (!page.isIntegralNumber() || !old.pages().contains(page.asInt()))
                        throw new IllegalArgumentException("来源页码必须来自原条目的来源范围");
                    unique.add(page.asInt());
                }
                selectedPages = new ArrayList<Integer>(unique);
                if (!old.pages().isEmpty() && selectedPages.isEmpty())
                    throw new IllegalArgumentException("请至少选择一个来源页码");
            }
            items.set(index, new Unit(old.key(), title, content, selectedPages, false));
        } else if ("MERGE_NEXT".equals(action)) {
            if (index + 1 >= items.size()) throw new IllegalArgumentException("当前条目后没有可合并的条目");
            Unit next = items.remove(index + 1);
            Set<Integer> pages = new LinkedHashSet<Integer>(old.pages());
            pages.addAll(next.pages());
            String content = old.text() + "\n" + next.text();
            if (content.length() > 200000) throw new IllegalArgumentException("合并后的条目超过长度限制");
            items.set(index, new Unit(old.key(), old.title(), content, new ArrayList<Integer>(pages), true));
        } else if ("SPLIT".equals(action)) {
            int offset = input.path("offset").asInt(-1);
            if (offset <= 0 || offset >= old.text().length()
                    || Character.isLowSurrogate(old.text().charAt(offset)))
                throw new IllegalArgumentException("请选择正文中有效的拆分位置");
            String first = old.text().substring(0, offset).trim();
            String second = old.text().substring(offset).trim();
            if (first.isBlank() || second.isBlank()) throw new IllegalArgumentException("拆分后的正文不能为空");
            items.set(index, new Unit(old.key(), old.title(), first, old.pages(), true));
            items.add(index + 1, new Unit("manual-" + UUID.randomUUID(), old.title() + "（拆分后）", second, old.pages(), true));
        } else {
            throw new IllegalArgumentException("预览调整操作无效");
        }
        long length = 0;
        for (Unit unit : items) length += unit.text().length();
        if (length > 2000000) throw new IllegalArgumentException("调整后的预览内容超过长度限制");
        List<KnowledgeChunkDraft> result = new ArrayList<KnowledgeChunkDraft>();
        for (Unit unit : items) {
            Unit previous = originals.get(unit.key());
            if (previous != null && previous.title().equals(unit.title()) && previous.text().equals(unit.text())
                    && previous.pages().equals(unit.pages())) {
                for (KnowledgeChunkDraft draft : originalChunks.get(unit.key()))
                    result.add(new KnowledgeChunkDraft(draft.text(), draft.headingPath(), draft.chunkType(),
                            draft.blockFrom(), draft.blockTo(), draft.unitKey(), draft.unitTitle(), draft.unitText(),
                            draft.sourcePages(), unit.needsReview()));
            } else result.addAll(chunks(List.of(unit), max, overlap));
        }
        return result;
    }

    /** 每个子片段携带条目标题；仅在条目内部重叠，避免把不同条目拼在一起。
     * @param units 单元数据列表。
     * @param max max数值。
     * @param overlap overlap数值。
     * @return 返回符合当前查询条件的记录列表。
     */
    static List<KnowledgeChunkDraft> chunks(List<Unit> units, int max, int overlap) {
        List<KnowledgeChunkDraft> result = new ArrayList<KnowledgeChunkDraft>();
        int unitNo = 0;
        for (Unit unit : units) {
            unitNo++;
            String title = unit.title() == null ? "" : unit.title().trim();
            String content = unit.text() == null ? "" : unit.text().trim();
            if (content.isEmpty()) continue;
            String prefix = title.isEmpty() ? "" : title + "\n";
            if (prefix.length() > max / 2) prefix = prefix.substring(0, max / 2) + "\n";
            int budget = Math.max(1, max - prefix.length());
            int start = 0;
            while (start < content.length()) {
                int end = Math.min(content.length(), start + budget);
                if (end < content.length()) {
                    for (int i = end - 1; i >= start + budget / 2; i--) {
                        if (BOUNDARIES.indexOf(content.charAt(i)) >= 0) { end = i + 1; break; }
                    }
                    if (end > start && Character.isLowSurrogate(content.charAt(end))) end--;
                }
                if (end <= start) end = Math.min(content.length(), start + budget);
                String piece = content.substring(start, end).trim();
                List<String> path = new ArrayList<String>();
                if (!title.isBlank()) path.add(title);
                result.add(new KnowledgeChunkDraft((piece.startsWith(prefix) ? piece : prefix + piece).trim(), List.copyOf(path), "UNIT",
                        unitNo, unitNo, unit.key(), title, content, unit.pages(), unit.needsReview()));
                if (end >= content.length()) break;
                int next = Math.max(start + 1, end - Math.min(overlap, budget - 1));
                if (next < content.length() && Character.isLowSurrogate(content.charAt(next))) next--;
                start = Math.max(start + 1, next);
            }
        }
        return result;
    }

    /**
     * 不可变数据记录，承载单元相关字段。
     */
    record Unit(String key, String title, String text, List<Integer> pages, boolean needsReview) {
        /**
         * 创建该组件实例并接收运行所需的依赖对象。
         * @param key 映射键。
         * @param title title文本值。
         * @param text 待处理文本。
         * @param pages pages数据列表。
         * @param needsReview needs审核开关值。
         */
        Unit {
            pages = pages == null ? List.of() : List.copyOf(pages);
        }
    }

    /**
     * 后端数据或处理对象，负责承载Builder相关信息。
     */
    private static final class Builder {
        private final String title;
        private final int level;
        private final StringBuilder text = new StringBuilder();
        private final Set<Integer> pages = new LinkedHashSet<Integer>();
        private boolean needsReview;
        private boolean sawField;
        private String lastNonEmpty = "";

        /**
         * 创建该组件实例并接收运行所需的依赖对象。
         * @param title title文本值。
         * @param level level数值。
         * @param needsReview needs审核开关值。
         */
        private Builder(String title, int level, boolean needsReview) {
            this.title = title;
            this.level = level;
            this.needsReview = needsReview;
        }

        /**
         * 处理append相关数据，并返回处理结果。
         * @param line 源码行号。
         * @param page 分页页码。
         */
        private void append(String line, int page) {
            if (text.length() > 0) text.append('\n');
            text.append(line);
            if (!line.isBlank()) {
                lastNonEmpty = line.trim();
                Matcher heading = HEADING.matcher(lastNonEmpty);
                String value = heading.matches() ? heading.group(2).trim() : lastNonEmpty;
                if (LABEL.matcher(value).matches() || LABEL_LINE.matcher(value).matches()) sawField = true;
                if (page > 0) pages.add(page);
            }
        }

        /**
         * 判断文本是否满足当前处理条件。
         * @return 返回校验结果；true 表示条件满足，false 表示条件不满足。
         */
        private boolean hasText() { return !text.toString().isBlank(); }

        /**
         * 处理build相关数据，并返回处理结果。
         * @param index 字段序号。
         * @return 返回本次处理得到的build对象或结果。
         */
        private Unit build(int index) {
            return new Unit("unit-" + index, title, text.toString().trim(), new ArrayList<Integer>(pages), needsReview);
        }
    }
}
