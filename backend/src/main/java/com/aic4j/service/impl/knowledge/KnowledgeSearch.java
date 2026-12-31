package com.aic4j.service.impl.knowledge;

import com.aic4j.entity.Document;
import com.aic4j.entity.KnowledgeChunk;
import com.aic4j.entity.KnowledgeChunkMeta;
import com.aic4j.entity.KnowledgeDocumentMeta;
import com.aic4j.entity.KnowledgeSettings;
import com.aic4j.entity.KnowledgeVersion;
import com.aic4j.mapper.DocumentMapper;
import com.aic4j.mapper.KnowledgeChunkMapper;
import com.aic4j.mapper.KnowledgeChunkMetaMapper;
import com.aic4j.mapper.KnowledgeDocumentMetaMapper;
import com.aic4j.mapper.KnowledgeVersionMapper;
import com.aic4j.service.RetrievalModelService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 按当前授权搜索已发布的知识分片，统一文本与向量命中的引用结构。
 * <p>
 * 调用方控制召回策略和降级条件。本类只处理一次查询的数据，向量库返回的主键必须回查关系库，
 * 确认知识库、文档、版本和分片一致后才能作为模型证据。
 */
final class KnowledgeSearch {
    private final DocumentMapper documents;
    private final KnowledgeDocumentMetaMapper metadata;
    private final KnowledgeVersionMapper versions;
    private final KnowledgeChunkMapper chunks;
    private final KnowledgeChunkMetaMapper chunkMetadata;
    private final RetrievalModelService retrieval;
    private final ObjectMapper json;

    /**
     * @param documents 读取文档标题和归属
     * @param metadata 读取文档生效版本及来源
     * @param versions 读取发布和索引状态
     * @param chunks 按版本或向量命中主键读取分片
     * @param chunkMetadata 读取分片的位置及结构信息
     * @param retrieval 已配置的向量与重排模型
     * @param json 提取重排所需的结构化内容
     */
    KnowledgeSearch(DocumentMapper documents, KnowledgeDocumentMetaMapper metadata, KnowledgeVersionMapper versions,
            KnowledgeChunkMapper chunks, KnowledgeChunkMetaMapper chunkMetadata,
            RetrievalModelService retrieval, ObjectMapper json) {
        this.documents = documents;
        this.metadata = metadata;
        this.versions = versions;
        this.chunks = chunks;
        this.chunkMetadata = chunkMetadata;
        this.retrieval = retrieval;
        this.json = json;
    }

    /**
     * 从已发布且符合当前文档状态的版本中收集分片，使用 BM25 文本匹配并补齐来源信息。
     * 向量路可用时可要求仅使用索引已完成的版本，保证两路召回的数据范围一致。
     *
     * @param knowledgeId 当前知识库标识
     * @param query 用户检索问题
     * @param limit 最多返回的文本候选数
     * @param indexedOnly 是否只使用向量索引状态为 INDEXED 的版本
     * @param permittedVersions 三方授权版本集合，空集合不允许任何版本
     * @param eligibleDocuments 标签过滤允许的文档标识；null 表示不额外限制
     * @return 带分片内容、文档来源和 BM25 分数的候选列表
     */
    List<Map<String, Object>> textHits(long knowledgeId, String query, int limit, boolean indexedOnly,
            Set<Long> eligibleDocuments, Set<Long> permittedVersions) {
        List<KnowledgeChunk> corpus = new ArrayList<KnowledgeChunk>();
        Map<Long, KnowledgeChunk> byId = new HashMap<Long, KnowledgeChunk>();
        Map<Long, KnowledgeVersion> versionById = new HashMap<Long, KnowledgeVersion>();
        Map<Long, Document> documentById = new HashMap<Long, Document>();
        Map<Long, KnowledgeDocumentMeta> metaById = new HashMap<Long, KnowledgeDocumentMeta>();
        for (KnowledgeVersion version : versions.selectList(new QueryWrapper<KnowledgeVersion>()
                .eq("knowledge_id", knowledgeId).eq("publish_status", "PUBLISHED"))) {
            if (!"PUBLISHED".equals(version.publishStatus) || !permitted(version, eligibleDocuments, permittedVersions)) {
                continue;
            }
            if (indexedOnly && !"INDEXED".equals(version.vectorStatus)) {
                continue;
            }
            Document document = documents.selectById(version.documentId);
            if (document == null) {
                continue;
            }
            KnowledgeDocumentMeta meta = metadata.selectById(document.id);
            if (!effectiveForText(version, meta)) {
                continue;
            }
            versionById.put(version.id, version);
            documentById.put(document.id, document);
            if (meta != null) {
                metaById.put(document.id, meta);
            }
            for (KnowledgeChunk chunk : chunks.selectList(new QueryWrapper<KnowledgeChunk>().eq("version_id", version.id))) {
                if (!belongsTo(knowledgeId, version, document, chunk)) {
                    continue;
                }
                corpus.add(chunk);
                byId.put(chunk.id, chunk);
            }
        }
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (KnowledgeHybridSearch.TextScore ranked : KnowledgeHybridSearch.text(query, corpus, limit)) {
            KnowledgeChunk chunk = byId.get(ranked.chunkId());
            KnowledgeVersion version = versionById.get(chunk.versionId);
            Document document = documentById.get(chunk.documentId);
            KnowledgeDocumentMeta meta = metaById.get(chunk.documentId);
            result.add(hit(chunk, version, document, meta, ranked.score(), "BM25"));
        }
        return result;
    }

    /**
     * 对问题向量化后，在当前知识库和向量模型对应的集合中检索分片。
     * 只允许检索已发布且索引完成的文档版本，并对返回的分片再次校验版本范围。
     *
     * @param knowledgeId 当前知识库标识
     * @param config 知识库的向量模型及检索配置
     * @param query 用户检索问题
     * @param candidates 最多请求的向量候选数
     * @param trace 非空时接收向量化耗时、维度、集合和检索耗时等明细
     * @param permittedVersions 三方授权版本集合，空集合不允许任何版本
     * @param eligibleDocuments 标签过滤允许的文档标识；null 表示不额外按标签限制
     * @return 附带来源信息、分片文本和向量分数的候选列表
     * @throws IllegalStateException 没有可检索的已发布且完成索引的文档时抛出
     */
    List<Map<String, Object>> vectorHits(
            long knowledgeId,
            KnowledgeSettings config,
            String query,
            int candidates,
            Map<String, Object> trace,
            Set<Long> eligibleDocuments, Set<Long> permittedVersions) {
        Set<Long> published = new LinkedHashSet<>();
        for (KnowledgeVersion version :
                versions.selectList(
                        new QueryWrapper<KnowledgeVersion>()
                                .eq("knowledge_id", knowledgeId)
                                .eq("publish_status", "PUBLISHED")
                                .eq("vector_status", "INDEXED"))) {
            if (Objects.equals(version.knowledgeId, knowledgeId) && "PUBLISHED".equals(version.publishStatus)
                    && "INDEXED".equals(version.vectorStatus) && permitted(version, eligibleDocuments, permittedVersions)) {
                published.add(version.id);
            }
        }
        if (published.isEmpty()) {
            throw new IllegalStateException("没有已发布且索引完成的文档");
        }
        // 只对用户问题向量化；文档分片向量已在索引阶段写入 Milvus。
        long embeddingStart = System.currentTimeMillis();
        List<Double> vector = retrieval.embed(config.embeddingModelId, List.of(query), true).get(0);
        if (trace != null) {
            trace.put("embeddingLatencyMs", System.currentTimeMillis() - embeddingStart);
            trace.put("dimension", vector.size());
        }
        String filter = "versionId in " + published.toString();
        long searchStart = System.currentTimeMillis();
        JsonNode data =
                retrieval.vectorRequest(
                        "/v2/vectordb/entities/search",
                        Map.of(
                                "collectionName",
                                collection(knowledgeId, config.embeddingModelId),
                                "data",
                                List.of(vector),
                                "annsField",
                                "vector",
                                "limit",
                                candidates,
                                "filter",
                                filter));
        if (trace != null) {
            trace.put("searchLatencyMs", System.currentTimeMillis() - searchStart);
            trace.put("collection", collection(knowledgeId, config.embeddingModelId));
            trace.put("publishedVersionIds", new ArrayList<>(published));
        }
        List<Map<String, Object>> hits = new ArrayList<Map<String, Object>>();
        // 以数据库记录重新确认分片和所属版本，丢弃失效或不在当前允许范围内的向量命中。
        for (JsonNode row : data) {
            KnowledgeChunk chunk = chunks.selectById(row.path("id").asLong());
            if (chunk == null || !published.contains(chunk.versionId)) {
                continue;
            }
            KnowledgeVersion version = versions.selectById(chunk.versionId);
            Document doc = documents.selectById(chunk.documentId);
            if (!belongsTo(knowledgeId, version, doc, chunk) || !"INDEXED".equals(version.vectorStatus)
                    || !permitted(version, eligibleDocuments, permittedVersions)) {
                continue;
            }
            KnowledgeDocumentMeta meta = metadata.selectById(doc.id);
            hits.add(hit(chunk, version, doc, meta, row.path("distance").asDouble(), "VECTOR"));
        }
        return hits;
    }

    /**
     * 把候选正文与问题交给重排序模型，按模型返回的原始下标找回候选元数据。
     * 向量原始分数在存在时保留，最终 score 和 scoreType 改为重排序结果。
     *
     * @param modelId 重排序模型配置标识
     * @param query 当前检索问题
     * @param candidates 已召回的知识分片候选，顺序与提交模型的文本顺序一致
     * @param topK 最多要求重排序模型返回的候选数
     * @return 按重排序模型结果排列的候选及相关性分数
     */
    List<Map<String, Object>> reorder(
            long modelId, String query, List<Map<String, Object>> candidates, int topK) {
        List<String> texts = new ArrayList<String>();
        // 标题便于索引，但不应重复抬高正文无关的分片。
        for (Map<String, Object> hit : candidates) {
            texts.add(KnowledgeEvidence.rerankText(hit, json));
        }
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> ranked :
                retrieval.rerank(modelId, query, texts, Math.min(topK, texts.size()))) {
            Map<String, Object> hit =
                    new LinkedHashMap<String, Object>(
                            candidates.get(((Number) ranked.get("index")).intValue()));
            if (!hit.containsKey("vectorScore") && "VECTOR".equals(hit.get("scoreType"))) {
                hit.put("vectorScore", hit.get("score"));
            }
            hit.put("score", ranked.get("score"));
            hit.put("scoreType", "RERANK");
            result.add(hit);
        }
        return result;
    }


    /**
     * 两条召回路径都需要核实授权。空集合表示明确无权，null 才表示没有额外限制。
     *
     * @param version 关系库中读取的版本
     * @param eligibleDocuments 标签筛选允许的文档
     * @param permittedVersions 第三方凭据允许的版本
     * @return 版本同时满足两种范围时为 true
     */
    private boolean permitted(KnowledgeVersion version, Set<Long> eligibleDocuments, Set<Long> permittedVersions) {
        return (permittedVersions == null || permittedVersions.contains(version.id))
                && (eligibleDocuments == null || eligibleDocuments.contains(version.documentId));
    }

    /**
     * 检索和回表期间版本可能下线，分片也可能对应不同文档。任一归属不一致就舍弃该候选。
     *
     * @param knowledgeId 当前知识库
     * @param version 候选关联的版本
     * @param document 文档主记录
     * @param chunk 待引用的分片
     * @return 当前仍能作为证据时返回 true
     */
    private boolean belongsTo(long knowledgeId, KnowledgeVersion version, Document document, KnowledgeChunk chunk) {
        return version != null && document != null && "PUBLISHED".equals(version.publishStatus)
                && Objects.equals(version.knowledgeId, knowledgeId) && Objects.equals(document.knowledgeId, knowledgeId)
                && Objects.equals(chunk.knowledgeId, knowledgeId) && Objects.equals(version.documentId, document.id)
                && Objects.equals(chunk.documentId, document.id) && Objects.equals(chunk.versionId, version.id);
    }

    /**
     * 构建统一证据，保持原有引用字段、顺序和分数类型，供融合、重排序及前端展示使用。
     *
     * @param chunk 已核验的分片
     * @param version 该分片的已发布版本
     * @param document 文档主记录
     * @param meta 文档元数据，旧版记录可能缺失
     * @param score 召回通道原始分数
     * @param scoreType BM25 为文本得分，VECTOR 为向量得分
     * @return 可参与融合的一条候选证据
     */
    private Map<String, Object> hit(KnowledgeChunk chunk, KnowledgeVersion version, Document document,
            KnowledgeDocumentMeta meta, double score, String scoreType) {
        Map<String, Object> hit = new LinkedHashMap<String, Object>();
        hit.put("knowledgeId", chunk.knowledgeId);
        hit.put("documentId", document.id);
        hit.put("documentCode", meta == null ? "" : meta.documentCode);
        hit.put("versionId", version.id);
        hit.put("versionNo", version.versionNo);
        hit.put("chunkId", chunk.id);
        hit.put("chunkCode", "chunk_" + chunk.id);
        hit.put("title", document.name);
        hit.put("sourceUri", meta == null ? "" : meta.sourceUri);
        hit.put("quoteText", chunk.chunkText);
        hit.put("score", score);
        hit.put("scoreType", scoreType);
        hit.put("metadataJson", chunkMetadata(chunk.id));
        return hit;
    }

    /**
     * 判断文本检索应使用哪个发布版本：当前版本已索引时使用当前版本；
     * 否则优先使用仍发布的已索引旧版本，没有旧版本时才使用当前版本。
     *
     * @param version 待判断的知识版本
     * @param meta 文档的当前版本元数据，可为空
     * @return 该版本可作为文本检索生效版本时为 true
     */
    private boolean effectiveForText(KnowledgeVersion version, KnowledgeDocumentMeta meta) {
        if (meta == null || meta.currentVersionId == null) {
            return true;
        }
        KnowledgeVersion desired = versions.selectById(meta.currentVersionId);
        if (desired != null && "PUBLISHED".equals(desired.publishStatus) && "INDEXED".equals(desired.vectorStatus)) {
            return Objects.equals(version.id, desired.id);
        }
        KnowledgeVersion indexed = versions.selectOne(new QueryWrapper<KnowledgeVersion>()
                .eq("document_id", version.documentId).eq("publish_status", "PUBLISHED")
                .eq("vector_status", "INDEXED").orderByDesc("id").last("LIMIT 1"));
        return indexed == null ? Objects.equals(version.id, meta.currentVersionId) : Objects.equals(version.id, indexed.id);
    }

    /**
     * 生成当前知识库和向量模型使用的 Milvus 集合名称。
     *
     * @param knowledgeId 知识库标识
     * @param modelId 向量模型配置标识
     * @return 格式为 aic4j_kb_{知识库ID}_m_{模型ID} 的集合名
     */
    static String collection(long knowledgeId, long modelId) {
        return "aic4j_kb_" + knowledgeId + "_m_" + modelId;
    }

    /**
     * 读取分片的结构元数据，不存在时返回空字符串。
     *
     * @param id 分片标识
     * @return 保存的 JSON 元数据或空字符串
     */
    String chunkMetadata(long id) {
        KnowledgeChunkMeta meta = chunkMetadata.selectById(id);
        return meta == null ? "" : meta.metadataJson;
    }
}
