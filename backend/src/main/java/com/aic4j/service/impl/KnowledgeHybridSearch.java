package com.aic4j.service.impl;

import com.aic4j.entity.KnowledgeChunk;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 计算文本候选的 BM25 分数，并按名次融合文本与向量候选。 */
final class KnowledgeHybridSearch {
    private static final Pattern WORD = Pattern.compile("[\\p{IsHan}]+|[A-Za-z0-9_]+(?:[-.][A-Za-z0-9_]+)*");
    private static final Set<String> STOP = Set.of("什么", "怎么", "如何", "哪些", "多少", "是否", "这个", "那个", "一下", "书中", "the", "and", "what", "how");
    private static final double K1 = 1.2;
    private static final double B = 0.75;
    private static final int RRF_K = 60;

    private KnowledgeHybridSearch() {}

    record TextScore(Long chunkId, double score) {}

    /** 只返回文本有实际词项匹配的分片；匹配分数不与向量分数直接相加。 */
    static List<TextScore> text(String query, List<KnowledgeChunk> chunks, int limit) {
        Set<String> terms = new LinkedHashSet<String>(tokens(query));
        if (terms.isEmpty() || chunks.isEmpty()) return List.of();
        Map<String, Integer> documentFrequency = new HashMap<String, Integer>();
        List<Map<String, Integer>> frequencies = new ArrayList<Map<String, Integer>>();
        List<Integer> lengths = new ArrayList<Integer>();
        long totalLength = 0;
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
        Collections.sort(ranked, new Comparator<TextScore>() {
            public int compare(TextScore first, TextScore second) {
                int order = Double.compare(second.score(), first.score());
                return order != 0 ? order : Long.compare(first.chunkId(), second.chunkId());
            }
        });
        return new ArrayList<TextScore>(ranked.subList(0, Math.min(limit, ranked.size())));
    }

    /** RRF 按每路名次融合，保留原始分数供调试，不假设不同模型分数可比较。 */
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
        Collections.sort(result, new Comparator<Map<String, Object>>() {
            public int compare(Map<String, Object> first, Map<String, Object> second) {
                int order = Double.compare(((Number) second.get("fusionScore")).doubleValue(),
                        ((Number) first.get("fusionScore")).doubleValue());
                return order != 0 ? order : Long.compare(((Number) first.get("chunkId")).longValue(),
                        ((Number) second.get("chunkId")).longValue());
            }
        });
        return new ArrayList<Map<String, Object>>(result.subList(0, Math.min(limit, result.size())));
    }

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

    private static void add(List<String> result, String value) {
        if (!STOP.contains(value)) result.add(value);
    }
}
