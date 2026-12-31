package com.aic4j.service.impl.knowledge;

import com.aic4j.entity.KnowledgeChunk;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 知识库混合召回辅助类：用 BM25 计算文本相关性，再用 RRF 融合文本和向量的排序名次。
 * 两种模型的原始分数量纲可能不同，因此融合阶段只使用名次，同时保留原始分数供排查。
 */
final class KnowledgeHybridSearch {
    private static final Pattern WORD = Pattern.compile("[\\p{IsHan}]+|[A-Za-z0-9_]+(?:[-.][A-Za-z0-9_]+)*");
    private static final Set<String> STOP = Set.of("什么", "怎么", "如何", "哪些", "多少", "是否", "这个", "那个", "一下", "书中", "the", "and", "what", "how");
    private static final double K1 = 1.2;
    private static final double B = 0.75;
    private static final int RRF_K = 60;

    /**
     * 工具类不需要实例化，所有检索辅助方法均为静态方法。
     */
    private KnowledgeHybridSearch() {}

    /**
     * 一条文本召回结果，保存知识分片标识和该分片的 BM25 分数。
     */
    record TextScore(Long chunkId, double score) {}

    /**
     * 对候选知识分片执行 BM25 文本召回，只返回至少命中一个查询词且分数大于 0 的分片。
     * 分数相同时按分片标识升序排列，以保证结果顺序稳定。
     *
     * @param query 用户查询文本，将经过分词和停用词过滤
     * @param chunks 当前可参与检索的知识分片
     * @param limit 最多返回的候选数
     * @return 按 BM25 分数降序排列的分片标识和分数；查询无有效词项时为空
     */
    static List<TextScore> text(String query, List<KnowledgeChunk> chunks, int limit) {
        Set<String> terms = new LinkedHashSet<String>(tokens(query));
        if (terms.isEmpty() || chunks.isEmpty()) return List.of();
        Map<String, Integer> documentFrequency = new HashMap<String, Integer>();
        List<Map<String, Integer>> frequencies = new ArrayList<Map<String, Integer>>();
        List<Integer> lengths = new ArrayList<Integer>();
        long totalLength = 0;
        // 统计查询词在每个分片中的出现次数和出现过该词的分片数，用于后续计算 BM25。
        for (KnowledgeChunk chunk : chunks) {
            List<String> words = tokens(chunk.chunkText == null ? "" : chunk.chunkText);
            totalLength += words.size();
            lengths.add(words.size());
            Map<String, Integer> found = new HashMap<String, Integer>();
            for (String word : words)
                if (terms.contains(word)) found.put(word, found.getOrDefault(word, 0) + 1);
            for (String word : found.keySet())
                documentFrequency.put(word, documentFrequency.getOrDefault(word, 0) + 1);
            frequencies.add(found);
        }
        // 平均长度下限为 1，避免空分片造成除零；长度归一化降低超长分片的天然优势。
        double averageLength = Math.max(1.0, (double) totalLength / chunks.size());
        List<TextScore> ranked = new ArrayList<TextScore>();
        for (int index = 0; index < chunks.size(); index++) {
            double score = 0;
            for (Map.Entry<String, Integer> entry : frequencies.get(index).entrySet()) {
                double df = documentFrequency.get(entry.getKey());
                double idf = Math.log(1.0 + (chunks.size() - df + 0.5) / (df + 0.5));
                double tf = entry.getValue();
                score += idf * tf * (K1 + 1.0)
                        / (tf + K1 * (1.0 - B + B * lengths.get(index) / averageLength));
            }
            if (score > 0) ranked.add(new TextScore(chunks.get(index).id, score));
        }
        Collections.sort(ranked, new Comparator<TextScore>()
        {
            /**
             * 按文本分数降序比较；分数相同时按分片标识升序比较。
             *
             * @param first 第一个文本候选
             * @param second 第二个文本候选
             * @return 符合 Comparator 约定的比较结果
             */
            public int compare(TextScore first, TextScore second) {
                int order = Double.compare(second.score(), first.score());
                return order != 0 ? order : Long.compare(first.chunkId(), second.chunkId());
            }
        });
        return new ArrayList<TextScore>(ranked.subList(0, Math.min(limit, ranked.size())));
    }

    /**
     * 按分片标识合并向量和文本候选，并使用 RRF 累加每路排名贡献 1/(60+名次)。
     * 同一分片可同时来自两路，最终按融合分数降序、分片标识升序排列。
     *
     * @param vectors 向量召回结果，每项应包含 chunkId 和 score
     * @param text BM25 文本召回结果，每项应包含 chunkId 和 score
     * @param limit 最多返回的融合候选数
     * @return 带 vectorScore、textScore（对应来源存在时）和 fusionScore 的候选列表
     */
    static List<Map<String, Object>> fuse(
            List<Map<String, Object>> vectors, List<Map<String, Object>> text, int limit) {
        Map<Long, Map<String, Object>> hits = new LinkedHashMap<Long, Map<String, Object>>();
        Map<Long, Double> scores = new HashMap<Long, Double>();
        addRanked(hits, scores, vectors, "vectorScore");
        addRanked(hits, scores, text, "textScore");
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>(hits.values());
        for (Map<String, Object> hit : result) {
            long id = ((Number) hit.get("chunkId")).longValue();
            hit.put("fusionScore", scores.get(id));
            hit.put("score", scores.get(id));
            hit.put("scoreType", "RRF");
        }
        Collections.sort(result, new Comparator<Map<String, Object>>()
        {
            /**
             * 按融合分数降序比较；分数相同时按分片标识升序比较。
             *
             * @param first 第一个融合候选
             * @param second 第二个融合候选
             * @return 符合 Comparator 约定的比较结果
             */
            public int compare(Map<String, Object> first, Map<String, Object> second) {
                int order = Double.compare(((Number) second.get("fusionScore")).doubleValue(),
                        ((Number) first.get("fusionScore")).doubleValue());
                return order != 0 ? order : Long.compare(((Number) first.get("chunkId")).longValue(),
                        ((Number) second.get("chunkId")).longValue());
            }
        });
        return new ArrayList<Map<String, Object>>(result.subList(0, Math.min(limit, result.size())));
    }

    /**
     * 把一路排序结果加入融合候选，并按其原始位置累加 RRF 分数。
     * 同一路中重复的分片只计算第一次出现的位置。
     *
     * @param hits 按分片标识保存的融合候选映射，会写入该路原始分数
     * @param scores 按分片标识累计的 RRF 分数映射
     * @param ranked 当前一路按相关性排列的候选列表
     * @param scoreName 当前路原始分数的字段名，如 vectorScore 或 textScore
     */
    private static void addRanked(Map<Long, Map<String, Object>> hits, Map<Long, Double> scores,
            List<Map<String, Object>> ranked, String scoreName) {
        Set<Long> seen = new HashSet<Long>();
        for (int index = 0; index < ranked.size(); index++) {
            Map<String, Object> candidate = ranked.get(index);
            long id = ((Number) candidate.get("chunkId")).longValue();
            if (!seen.add(id)) continue;
            Map<String, Object> hit = hits.get(id);
            if (hit == null) {
                hit = new LinkedHashMap<String, Object>(candidate);
                hits.put(id, hit);
            }
            hit.put(scoreName, candidate.get("score"));
            scores.put(id, scores.getOrDefault(id, 0.0) + 1.0 / (RRF_K + index + 1.0));
        }
    }

    /**
     * 将文本转成 BM25 词项：英文和数字按单词处理，连续中文按相邻两个字切分。
     * 所有词项转为小写，并过滤 STOP 中定义的常见无意义词。
     *
     * @param value 待分词的查询或分片文本
     * @return 保留出现顺序和重复次数的有效词项列表
     */
    private static List<String> tokens(String value) {
        List<String> result = new ArrayList<String>();
        Matcher matcher = WORD.matcher(value.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            String word = matcher.group();
            if (Character.UnicodeScript.of(word.codePointAt(0)) == Character.UnicodeScript.HAN) {
                int[] codepoints = word.codePoints().toArray();
                if (codepoints.length == 1) add(result, word);
                else for (int index = 0; index + 1 < codepoints.length; index++)
                    add(result, new String(codepoints, index, 2));
            } else add(result, word);
        }
        return result;
    }

    /**
     * 在词项不属于停用词时将其加入列表。
     *
     * @param result 接收有效词项的列表
     * @param value 待检查的词项
     */
    private static void add(List<String> result, String value) {
        if (!STOP.contains(value)) result.add(value);
    }
}
