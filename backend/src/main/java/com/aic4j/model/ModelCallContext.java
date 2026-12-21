package com.aic4j.model;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** 当前线程的对外调用上下文；只统计真实模型返回的用量，不写入检查点。 */
public final class ModelCallContext implements AutoCloseable {
    private static final ThreadLocal<ModelCallContext> CURRENT = new ThreadLocal<ModelCallContext>();
    private final Consumer<String> consumer;
    private final Consumer<String> thoughtConsumer;
    private final Boolean thinking;
    private final boolean hasThoughts;
    private final Map<String, long[]> usage = new LinkedHashMap<String, long[]>();
    private final StringBuilder thoughts = new StringBuilder();
    private boolean answerPhase;
    private long emitted;
    private String finishReason;
    private Map<Long, List<List<String>>> knowledgeTagGroups = Map.of();
    private List<String> documents = List.of();
    private List<String> images = List.of();
    private boolean generationPhase;
    private Map<String, JsonNode> pluginParameters = Map.of();

    private ModelCallContext(Consumer<String> consumer, Consumer<String> thoughtConsumer,
            Boolean thinking, boolean hasThoughts) {
        this.consumer = consumer; this.thoughtConsumer = thoughtConsumer;
        this.thinking = thinking; this.hasThoughts = hasThoughts;
    }

    public static ModelCallContext open(Consumer<String> consumer, Consumer<String> thoughtConsumer,
            Boolean thinking, boolean hasThoughts) {
        if (CURRENT.get() != null) throw new IllegalStateException("模型调用上下文已存在");
        ModelCallContext context = new ModelCallContext(consumer, thoughtConsumer, thinking, hasThoughts);
        CURRENT.set(context);
        return context;
    }

    public static boolean streaming() {
        ModelCallContext context = CURRENT.get();
        return context != null && context.consumer != null;
    }

    public static void emit(String text) {
        ModelCallContext context = CURRENT.get();
        if (context == null || context.consumer == null || text == null || text.isEmpty()) return;
        context.consumer.accept(text);
        context.emitted++;
    }

    public static void record(String model, JsonNode node) {
        ModelCallContext context = CURRENT.get();
        if (context == null || node == null || !node.isObject()
                || !node.path("prompt_tokens").isNumber() || !node.path("completion_tokens").isNumber()) return;
        long[] totals = context.usage.get(model);
        if (totals == null) { totals = new long[2]; context.usage.put(model, totals); }
        totals[0] += node.path("prompt_tokens").asLong();
        totals[1] += node.path("completion_tokens").asLong();
    }

    public static void finish(String reason) {
        ModelCallContext context = CURRENT.get();
        if (context != null && reason != null && !reason.isBlank()) context.finishReason = reason;
    }

    /** 最终答案使用本次调用的结束状态，不沿用理解节点或草稿的状态。 */
    public static void resetFinish() {
        ModelCallContext context = CURRENT.get();
        if (context != null) context.finishReason = null;
    }

    /** 仅最终回答使用用户指定的思考开关；理解节点与知识草稿保持原有配置。 */
    public static void beginAnswer() {
        ModelCallContext context = CURRENT.get();
        if (context != null) context.answerPhase = true;
    }

    /** 检索过滤只属于当前请求，不进入会话检查点。 */
    public void setKnowledgeTagGroups(Map<Long, List<List<String>>> groups) {
        knowledgeTagGroups = groups == null ? Map.of() : groups;
    }

    public static List<List<String>> knowledgeTagGroups(long knowledgeId) {
        ModelCallContext context = CURRENT.get();
        return context == null ? null : context.knowledgeTagGroups.get(knowledgeId);
    }

    /** 附件只在授权会话内使用，不写入图状态或调试详情。 */
    public void setAttachments(List<String> documents, List<String> images) {
        this.documents = List.copyOf(documents); this.images = List.copyOf(images);
    }

    public static List<String> attachmentDocuments() {
        ModelCallContext context = CURRENT.get();
        return context == null ? List.of() : context.documents;
    }

    public static void beginGeneration() {
        ModelCallContext context = CURRENT.get();
        if (context != null) context.generationPhase = true;
    }

    public static List<String> attachmentImages() {
        ModelCallContext context = CURRENT.get();
        return context != null && context.generationPhase ? context.images : List.of();
    }

    /** 调用方提供的工具参数仅用于本次工具执行，不进入图检查点。 */
    public void setPluginParameters(Map<String, JsonNode> parameters) {
        pluginParameters = parameters == null ? Map.of() : parameters;
    }

    public static Map<String, JsonNode> pluginParameters() {
        ModelCallContext context = CURRENT.get();
        return context == null ? Map.of() : context.pluginParameters;
    }

    public static Boolean thinkingOverride() {
        ModelCallContext context = CURRENT.get();
        return context != null && context.answerPhase ? context.thinking : null;
    }

    public static void recordThought(String text) {
        ModelCallContext context = CURRENT.get();
        if (context == null || !context.answerPhase || !context.hasThoughts || text == null || text.isEmpty()) return;
        context.thoughts.append(text);
        if (context.thoughtConsumer != null) {
            context.thoughtConsumer.accept(text);
            context.emitted++;
        }
    }

    public Object thoughts() {
        if (!hasThoughts || thoughts.length() == 0) return null;
        return List.of(Map.of("action_type", "reasoning", "action_name", "思考过程", "thought", thoughts.toString()));
    }

    public long emitted() { return emitted; }
    public static long emittedCount() {
        ModelCallContext context = CURRENT.get();
        return context == null ? 0 : context.emitted;
    }
    public static Map<String, Object> currentUsage() {
        ModelCallContext context = CURRENT.get();
        return context == null ? Map.of("models", List.of()) : context.usage();
    }
    public String finishReason() { return finishReason; }

    public Map<String, Object> usage() {
        List<Map<String, Object>> models = new ArrayList<Map<String, Object>>();
        for (Map.Entry<String, long[]> entry : usage.entrySet()) {
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("model_id", entry.getKey()); row.put("input_tokens", entry.getValue()[0]);
            row.put("output_tokens", entry.getValue()[1]); models.add(row);
        }
        return Map.of("models", models);
    }

    public void close() { CURRENT.remove(); }
}
