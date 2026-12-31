package com.aic4j.model;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 保存当前线程中一次对外模型调用的临时上下文：流式输出、思考过程、模型用量与附件。
 * 这些数据不写入图检查点；调用结束时必须关闭上下文，避免线程复用时残留请求数据。
 */
public final class ModelCallContext implements AutoCloseable {
    private static final ThreadLocal<ModelCallContext> CURRENT = new ThreadLocal<ModelCallContext>();
    private final List<String> nodeRequests = new ArrayList<>();

    /** 已由百炼兼容入口或技能评测建立上下文时，图执行器必须复用它的输出流和统计。 */
    public static boolean active() { return CURRENT.get() != null; }

    /** 节点开始时仅清空本节点的请求列表，整轮累计的厂商用量仍保留。 */
    public static void beginNode() {
        if (CURRENT.get() != null) CURRENT.get().nodeRequests.clear();
    }

    /** 给每次发往真实适配器的请求分配内部关联编号。重试会产生新的编号。 */
    public static void markRequest(String provider) {
        if (CURRENT.get() != null && !"DEMO".equals(provider))
            CURRENT.get().nodeRequests.add(java.util.UUID.randomUUID().toString());
    }

    /** @return 本节点真实对话请求的内部编号，不含向量化、排序与本地演示 */
    public static List<String> nodeRequests() {
        return CURRENT.get() == null ? List.of() : List.copyOf(CURRENT.get().nodeRequests);
    }

    /**
     * 兼容流的独立进度通道。普通文本消费者不需要实现此接口，进度永远不进入回答、语音或历史。
     */
    public interface ProgressOutput extends Consumer<String> {
        /** @param stage 服务端固定的处理阶段，禁止拼接查询词和命中内容 */
        void progress(String stage);
    }

    /** 图节点开始执行时通知支持进度事件的客户端，无需在检查点里保存连接。 */
    public static void progress(String stage) {
        ModelCallContext context = CURRENT.get();
        if (context != null && context.consumer instanceof ProgressOutput stream) stream.progress(stage);
    }

    private final Consumer<String> consumer;
    private final Consumer<String> thoughtConsumer;
    private final Boolean thinking;
    private final boolean hasThoughts;
    private final Map<String, long[]> usage = new LinkedHashMap<String, long[]>();
    private final StringBuilder thoughts = new StringBuilder();
    /** 由已通过租户校验的智能体写入，缺省 0 表示无智能体的连通性测试或后台任务。 */
    private long agentId;
    /** 按轮次冻结的模型设置摘要，防止配置变化后将既有上下文改发到新的上游。 */
    private String modelVersion = "";

    /** 在对话和断点恢复入口写入本轮读取的版本，不接受调用者提交的版本值。 */
    public static void bindModelVersion(String version) {
        ModelCallContext context = CURRENT.get();
        if (context != null) context.modelVersion = version == null ? "" : version;
    }

    /** 仅返回版本摘要。并发检索分支可复制此值，无需复制连接信息或密钥。 */
    public static String modelVersion() {
        ModelCallContext context = CURRENT.get();
        return context == null ? "" : context.modelVersion;
    }


    /** 绑定本轮可信身份，禁止从模型消息或工具参数中推导智能体。 */
    public static void bindAgent(long id) {
        ModelCallContext context = CURRENT.get();
        if (context != null) context.agentId = id;
    }

    /** 外部网关按智能体归集调用量，线程退出时随模型上下文清理。 */
    public static long agentId() {
        ModelCallContext context = CURRENT.get();
        return context == null ? 0 : context.agentId;
    }

    private boolean answerPhase;
    private long emitted;
    private long answerChunks;

    /** 思考片段不能代表正文已经发出，结构化结果在提交后仍须单独发送。 */
    public static boolean answerSent() {
        return CURRENT.get() != null && CURRENT.get().answerChunks > 0;
    }
    private String finishReason;
    private Map<Long, List<List<String>>> knowledgeTagGroups = Map.of();
    private List<String> documents = List.of();
    private List<String> images = List.of();
    private boolean generationPhase;
    private Map<String, JsonNode> pluginParameters = Map.of();

    /**
     * 保存本次调用的输出接收器和思考配置。
     *
     * @param consumer 最终回答的流式文本接收器，可为空
     * @param thoughtConsumer 思考过程的流式接收器，可为空
     * @param thinking 最终回答可选的思考开关；null 表示不覆盖模型默认设置
     * @param hasThoughts 是否收集思考过程
     */
    private ModelCallContext(Consumer<String> consumer, Consumer<String> thoughtConsumer,
            Boolean thinking, boolean hasThoughts) {
        this.consumer = consumer; this.thoughtConsumer = thoughtConsumer;
        this.thinking = thinking; this.hasThoughts = hasThoughts;
    }

    /**
     * 在当前线程建立一次模型调用上下文；线程已有上下文时拒绝重复打开。
     *
     * @param consumer 最终回答的流式文本接收器，可为空
     * @param thoughtConsumer 思考过程的流式接收器，可为空
     * @param thinking 最终回答可选的思考开关
     * @param hasThoughts 是否收集思考过程
     * @return 已绑定到当前线程的上下文，使用后须调用 close
     */
    public static ModelCallContext open(Consumer<String> consumer, Consumer<String> thoughtConsumer,
            Boolean thinking, boolean hasThoughts) {
        if (CURRENT.get() != null) throw new IllegalStateException("模型调用上下文已存在");
        ModelCallContext context = new ModelCallContext(consumer, thoughtConsumer, thinking, hasThoughts);
        CURRENT.set(context);
        return context;
    }

    /**
     * 判断当前线程是否提供了回答文本的流式接收器。
     *
     * @return 存在上下文且回答接收器非空时为 true
     */
    public static boolean streaming() {
        ModelCallContext context = CURRENT.get();
        return context != null && context.consumer != null;
    }

    /**
     * 将非空回答片段发送给当前线程的流式接收器，并增加已发送片段计数。
     *
     * @param text 模型输出的回答文本片段
     */
    public static void emit(String text) {
        ModelCallContext context = CURRENT.get();
        if (context == null || context.consumer == null || text == null || text.isEmpty()) return;
        context.consumer.accept(text);
        context.answerChunks++;
        context.emitted++;
    }

    /**
     * 按模型累计接口实际返回的输入、输出 Token 数；缺少有效用量字段时不计入。
     *
     * @param model 服务商模型名称或标识
     * @param node 包含 prompt_tokens 和 completion_tokens 的模型用量 JSON
     */
    public static void record(String model, JsonNode node) {
        ModelCallContext context = CURRENT.get();
        if (context == null || node == null || !node.isObject()
                || !node.path("prompt_tokens").isNumber() || !node.path("completion_tokens").isNumber()) return;
        long[] totals = context.usage.get(model);
        if (totals == null) { totals = new long[2]; context.usage.put(model, totals); }
        totals[0] += node.path("prompt_tokens").asLong();
        totals[1] += node.path("completion_tokens").asLong();
    }

    /**
     * 保存本次调用中模型返回的非空结束原因。
     *
     * @param reason 模型返回的结束原因
     */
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

    /**
     * 保存当前请求按知识库指定的标签过滤组，不写入会话检查点。
     *
     * @param groups 知识库标识到标签过滤分组的映射；null 表示空映射
     */
    public void setKnowledgeTagGroups(Map<Long, List<List<String>>> groups) {
        knowledgeTagGroups = groups == null ? Map.of() : groups;
    }

    /**
     * 读取当前请求针对指定知识库的标签过滤分组。
     *
     * @param knowledgeId 知识库标识
     * @return 对应标签分组；没有上下文或没有配置时为 null
     */
    public static List<List<String>> knowledgeTagGroups(long knowledgeId) {
        ModelCallContext context = CURRENT.get();
        return context == null ? null : context.knowledgeTagGroups.get(knowledgeId);
    }

    /**
     * 保存本次授权请求的文档和图片附件副本，不写入图状态或调试详情。
     *
     * @param documents 文档内容列表
     * @param images 图片内容列表
     */
    public void setAttachments(List<String> documents, List<String> images) {
        this.documents = List.copyOf(documents); this.images = List.copyOf(images);
    }

    /**
     * 获取当前请求的文档附件；没有上下文时返回空列表。
     *
     * @return 文档附件内容列表
     */
    public static List<String> attachmentDocuments() {
        ModelCallContext context = CURRENT.get();
        return context == null ? List.of() : context.documents;
    }

    /**
     * 在理解阶段只允许判断请求是否携带附件，避免仅根据“你好”跳过图片或文档任务。
     * 图片内容本身仍由 attachmentImages 在生成阶段按需提供。
     *
     * @return 本轮存在任意图片或文档时为 true
     */
    public static boolean hasAttachments() {
        ModelCallContext context = CURRENT.get();
        return context != null && (!context.documents.isEmpty() || !context.images.isEmpty());
    }

    /**
     * 将已经结束的检索子线程用量逐模型合并回当前请求。
     * 调用方只传一次分支快照，工作线程不会与主线程共享统计对象或写入输出流。
     *
     * @param branch 子线程通过 usage() 导出的模型统计，未上报用量时列表为空
     */
    public static void mergeBranchUsage(Map<String, Object> branch) {
        ModelCallContext context = CURRENT.get();
        if (context == null || !(branch.get("models") instanceof List<?> rows)) return;
        for (Object raw : rows) {
            if (!(raw instanceof Map<?, ?> row) || !(row.get("model_id") instanceof String name)
                    || !(row.get("input_tokens") instanceof Number input)
                    || !(row.get("output_tokens") instanceof Number output)) continue;
            long[] total = context.usage.get(name);
            if (total == null) {
                total = new long[2];
                context.usage.put(name, total);
            }
            total[0] += input.longValue();
            total[1] += output.longValue();
        }
    }

    /**
     * 标记进入最终生成阶段，使后续模型调用可以读取图片附件。
     */
    public static void beginGeneration() {
        ModelCallContext context = CURRENT.get();
        if (context != null) context.generationPhase = true;
    }

    /**
     * 获取当前请求的图片附件；只有进入最终生成阶段后才返回。
     *
     * @return 图片附件列表；无上下文或尚未进入生成阶段时为空
     */
    public static List<String> attachmentImages() {
        ModelCallContext context = CURRENT.get();
        return context != null && context.generationPhase ? context.images : List.of();
    }

    /**
     * 保存调用方本轮提供的工具参数，不写入图检查点。
     *
     * @param parameters 工具标识到 JSON 参数的映射；null 表示空映射
     */
    public void setPluginParameters(Map<String, JsonNode> parameters) {
        pluginParameters = parameters == null ? Map.of() : parameters;
    }

    /**
     * 获取本次调用提供的工具参数。
     *
     * @return 工具参数映射；没有上下文时返回空映射
     */
    public static Map<String, JsonNode> pluginParameters() {
        ModelCallContext context = CURRENT.get();
        return context == null ? Map.of() : context.pluginParameters;
    }

    /**
     * 读取调用方指定的最终回答思考开关；理解和其他前置阶段不使用此覆盖值。
     *
     * @return 最终回答阶段的可选开关；没有覆盖值时为 null
     */
    public static Boolean thinkingOverride() {
        ModelCallContext context = CURRENT.get();
        return context != null && context.answerPhase ? context.thinking : null;
    }

    /**
     * 在最终回答阶段收集非空思考片段；提供思考接收器时同时流式发送并计数。
     *
     * @param text 模型返回的思考过程片段
     */
    public static void recordThought(String text) {
        ModelCallContext context = CURRENT.get();
        if (context == null || !context.answerPhase || !context.hasThoughts || text == null || text.isEmpty()) return;
        context.thoughts.append(text);
        if (context.thoughtConsumer != null) {
            context.thoughtConsumer.accept(text);
            context.emitted++;
        }
    }

    /**
     * 将已收集的思考过程整理成对外接口使用的动作列表。
     *
     * @return 思考过程列表；未启用或没有内容时为 null
     */
    public Object thoughts() {
        if (!hasThoughts || thoughts.length() == 0) return null;
        return List.of(Map.of("action_type", "reasoning", "action_name", "思考过程", "thought", thoughts.toString()));
    }

    /**
     * 获取本上下文已发送的回答和思考片段数量。
     *
     * @return 成功交给流式接收器的片段数
     */
    public long emitted() { return emitted; }
    /**
     * 获取当前线程上下文已发送的片段数。
     *
     * @return 已发送片段数；没有上下文时为 0
     */
    public static long emittedCount() {
        ModelCallContext context = CURRENT.get();
        return context == null ? 0 : context.emitted;
    }
    /**
     * 获取当前线程按模型累计的输入和输出 Token 用量。
     *
     * @return 包含 models 列表的用量映射；无上下文时列表为空
     */
    public static Map<String, Object> currentUsage() {
        ModelCallContext context = CURRENT.get();
        return context == null ? Map.of("models", List.of()) : context.usage();
    }
    /**
     * 获取最终模型调用保存的结束原因。
     *
     * @return 结束原因；尚未收到时可为 null
     */
    public String finishReason() { return finishReason; }

    /**
     * 将累计用量转换成按模型分组的接口字段，不推算缺失的 Token 数。
     *
     * @return 包含 model_id、input_tokens 和 output_tokens 的 models 列表
     */
    public Map<String, Object> usage() {
        List<Map<String, Object>> models = new ArrayList<Map<String, Object>>();
        for (Map.Entry<String, long[]> entry : usage.entrySet()) {
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("model_id", entry.getKey()); row.put("input_tokens", entry.getValue()[0]);
            row.put("output_tokens", entry.getValue()[1]); models.add(row);
        }
        return Map.of("models", models);
    }

    /**
     * 清除当前线程绑定的调用上下文，防止线程复用时泄漏请求数据。
     */
    public void close() { CURRENT.remove(); }
}
