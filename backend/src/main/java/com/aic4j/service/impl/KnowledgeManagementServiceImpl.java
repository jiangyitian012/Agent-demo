package com.aic4j.service.impl;

import com.aic4j.entity.*;
import com.aic4j.mapper.*;
import com.aic4j.model.KnowledgeChunkDraft;
import com.aic4j.model.KnowledgePreparedUpload;
import com.aic4j.model.KnowledgeTagFilter;
import com.aic4j.service.KnowledgeManagementService;
import com.aic4j.service.ModelService;
import com.aic4j.service.RetrievalModelService;
import com.aic4j.service.ToolModelService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.*;
import org.apache.tika.Tika;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/** 管理独立知识库和可追溯的文档版本。 */
@Service
public class KnowledgeManagementServiceImpl implements KnowledgeManagementService {
    @Value("${app.knowledge.min-vector-score:0.25}")
    private double minVectorScore = 0.25;
    @Value("${app.knowledge.min-rerank-score:0.40}")
    private double minRerankScore = 0.40;
    @Value("${app.knowledge.rerank-relative-gap:0.25}")
    private double rerankRelativeGap = 0.25;
    private final KnowledgeMapper knowledge;
    private final KnowledgeSettingsMapper settings;
    private final DocumentMapper documents;
    private final KnowledgeDocumentMetaMapper metadata;
    private final KnowledgeVersionMapper versions;
    private final KnowledgeChunkMapper chunks;
    private final KnowledgeChunkMetaMapper chunkMetadata;
    private final KnowledgeRecallMapper recalls;
    private final KnowledgeTaskMapper tasks;
    private final KnowledgeResourceMapper resources;
    private final AgentMapper agents;
    private final ObjectMapper json;
    private final ModelService models;
    private final RetrievalModelService retrieval;
    private final ToolModelService toolModels;
    private final TransactionTemplate transactions;

    public KnowledgeManagementServiceImpl(
            KnowledgeMapper knowledge,
            KnowledgeSettingsMapper settings,
            DocumentMapper documents,
            KnowledgeDocumentMetaMapper metadata,
            KnowledgeVersionMapper versions,
            KnowledgeChunkMapper chunks,
            KnowledgeChunkMetaMapper chunkMetadata,
            KnowledgeRecallMapper recalls,
            KnowledgeTaskMapper tasks,
            KnowledgeResourceMapper resources,
            AgentMapper agents,
            ObjectMapper json,
            ModelService models,
            RetrievalModelService retrieval,
            ToolModelService toolModels,
            PlatformTransactionManager transactionManager) {
        this.knowledge = knowledge;
        this.settings = settings;
        this.documents = documents;
        this.metadata = metadata;
        this.versions = versions;
        this.chunks = chunks;
        this.chunkMetadata = chunkMetadata;
        this.recalls = recalls;
        this.tasks = tasks;
        this.resources = resources;
        this.agents = agents;
        this.json = json;
        this.models = models;
        this.retrieval = retrieval;
        this.toolModels = toolModels;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    /** 重启时只回收没有心跳的旧索引任务，不打断其他实例正在处理的任务。 */
    public void recoverInterruptedTasks() {
        tasks.update(
                null,
                new UpdateWrapper<KnowledgeTask>()
                        .eq("status", "CLAIMED")
                        .and(new java.util.function.Consumer<UpdateWrapper<KnowledgeTask>>() {
                            public void accept(UpdateWrapper<KnowledgeTask> query) {
                                query.isNull("available_at").or().lt("available_at", LocalDateTime.now().minusMinutes(10));
                            }
                        })
                        .set("status", "PENDING"));
    }

    public Map<String, Object> list(String keyword, String status, int page, int size) {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        QueryWrapper<Knowledge> query = new QueryWrapper<Knowledge>();
        if (!keyword.isBlank()) query.like("name", keyword.trim());
        for (Knowledge item : knowledge.selectList(query.orderByDesc("id"))) {
            Map<String, Object> view = viewKnowledge(item);
            if (status.isBlank() || status.equals(view.get("status"))) result.add(view);
        }
        return paged(result, page, size);
    }

    @Transactional
    public Map<String, Object> save(Long id, JsonNode body) {
        Knowledge item = id == null ? new Knowledge() : requireKnowledge(id);
        item.name = required(body, "knowledgeName", 120);
        item.description = optional(body, "description", 500);
        KnowledgeSettings config = id == null ? new KnowledgeSettings() : config(item.id);
        String code = optional(body, "knowledgeCode", 120);
        if (code.isBlank())
            code =
                    config.knowledgeCode == null
                            ? "kb_" + UUID.randomUUID().toString().replace("-", "")
                            : config.knowledgeCode;
        KnowledgeSettings duplicate =
                settings.selectOne(
                        new QueryWrapper<KnowledgeSettings>().eq("knowledge_code", code));
        if (duplicate != null && !Objects.equals(duplicate.id, id))
            throw new IllegalArgumentException("知识库编码已存在");
        config.knowledgeCode = code;
        config.businessScope = defaultText(body, "businessScope", "AGENT");
        config.chunkStrategy = defaultText(body, "chunkStrategy", "AUTO");
        config.status = defaultText(body, "status", "ACTIVE");
        config.remark = optional(body, "remark", 500);
        Long embedding =
                body.path("embeddingModelConfigId").isNumber()
                        ? body.path("embeddingModelConfigId").asLong()
                        : null;
        Long rerank =
                body.path("rerankModelConfigId").isNumber()
                        ? body.path("rerankModelConfigId").asLong()
                        : null;
        if (embedding != null) retrieval.require(embedding, "EMBEDDING");
        if (rerank != null) retrieval.require(rerank, "RERANK");
        if (id != null
                && !Objects.equals(config.embeddingModelId, embedding)
                && versions.selectCount(
                                new QueryWrapper<KnowledgeVersion>()
                                        .eq("knowledge_id", id)
                                        .eq("vector_status", "INDEXED"))
                        > 0) throw new IllegalArgumentException("知识库已有向量索引，不能直接更换向量模型");
        config.vectorInstanceId =
                body.path("vectorInstanceId").isNumber()
                        ? body.path("vectorInstanceId").asLong()
                        : null;
        if (config.vectorInstanceId != null) {
            Map<String, Object> vector = retrieval.vectorConfig();
            if (vector == null || !Boolean.TRUE.equals(vector.get("configured"))
                    || !(vector.get("id") instanceof Number)
                    || ((Number) vector.get("id")).longValue() != config.vectorInstanceId)
                throw new IllegalArgumentException("向量实例不存在或不属于当前租户");
        }
        config.embeddingModelId = embedding;
        config.rerankModelId = rerank;
        config.updatedAt = LocalDateTime.now();
        if (id == null) {
            knowledge.insert(item);
            config.id = item.id;
            config.createdAt = config.updatedAt;
            settings.insert(config);
        } else {
            knowledge.updateById(item);
            settings.updateById(config);
        }
        if (config.embeddingModelId != null) {
            for (KnowledgeVersion version :
                    versions.selectList(
                            new QueryWrapper<KnowledgeVersion>()
                                    .eq("knowledge_id", item.id)
                                    .eq("publish_status", "PUBLISHED"))) {
                if (!"INDEXED".equals(version.vectorStatus)
                        && tasks.selectCount(
                                        new QueryWrapper<KnowledgeTask>()
                                                .eq("version_id", version.id)
                                                .in("status", "PENDING", "CLAIMED"))
                                == 0) enqueueIndex(version);
            }
        }
        return viewKnowledge(item);
    }

    @Transactional
    public void delete(long id) {
        requireKnowledge(id);
        if (documents.selectCount(new QueryWrapper<Document>().eq("knowledge_id", id)) > 0
                || agents.selectCount(new QueryWrapper<Agent>().eq("knowledge_id", id)) > 0)
            throw new IllegalArgumentException("知识库仍包含文档或被智能体使用");
        knowledge.deleteById(id);
        settings.deleteById(id);
    }

    public Map<String, Object> status(long id, String status) {
        if (!List.of("ACTIVE", "INACTIVE").contains(status))
            throw new IllegalArgumentException("状态无效");
        Knowledge item = requireKnowledge(id);
        KnowledgeSettings config = config(id);
        config.status = status;
        config.updatedAt = LocalDateTime.now();
        settings.updateById(config);
        return viewKnowledge(item);
    }

    @Transactional
    public Map<String, Object> documents(long id, int page, int size) {
        requireKnowledge(id);
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (Document item :
                documents.selectList(
                        new QueryWrapper<Document>().eq("knowledge_id", id).orderByDesc("id"))) {
            KnowledgeDocumentMeta meta = documentMeta(item);
            result.add(viewDocument(item, meta));
        }
        return paged(result, page, size);
    }

    @Transactional
    public Map<String, Object> saveDocument(Long id, JsonNode body) {
        Document item = id == null ? new Document() : requireDocument(id);
        if (id == null) {
            item.knowledgeId = body.path("knowledgeId").asLong();
            requireKnowledge(item.knowledgeId);
            item.content = "";
        }
        item.name = required(body, "title", 200);
        KnowledgeDocumentMeta meta = id == null ? new KnowledgeDocumentMeta() : documentMeta(item);
        meta.documentCode =
                defaultText(
                        body,
                        "documentCode",
                        "doc_" + UUID.randomUUID().toString().replace("-", ""));
        meta.sourceType = defaultText(body, "sourceType", "TEXT");
        meta.sourceUri = optional(body, "sourceUri", 500);
        meta.language = defaultText(body, "language", "zh-CN");
        meta.remark = optional(body, "remark", 500);
        if (body.has("tags")) {
            try { meta.tagsJson = json.writeValueAsString(KnowledgeTagFilter.tags(body.path("tags"))); }
            catch (com.fasterxml.jackson.core.JsonProcessingException error) { throw new IllegalStateException("无法保存文档标签", error); }
        }
        meta.updatedAt = LocalDateTime.now();
        if (id == null) {
            documents.insert(item);
            meta.id = item.id;
            meta.status = "DRAFT";
            meta.createdAt = meta.updatedAt;
            metadata.insert(meta);
        } else {
            documents.updateById(item);
            metadata.updateById(meta);
        }
        return viewDocument(item, meta);
    }

    /** 基于保存的解析文本预览，不覆盖正文或已发布版本。 */
    public Map<String, Object> previewRechunk(long documentId, JsonNode body) {
        Document document = requireDocument(documentId);
        Map<String, Object> params = rechunkParameters(body);
        List<KnowledgeChunkDraft> parts = rechunkParts(document, params);
        List<Map<String, Object>> samples = new ArrayList<Map<String, Object>>();
        int start = Math.max(0, Math.min(parts.size(), body.path("sampleStart").asInt(1) - 1));
        for (int index = start; index < Math.min(parts.size(), start + 50); index++)
            samples.add(draftView(parts.get(index), index + 1));
        return Map.of("documentId", documentId, "chunkCount", parts.size(), "chunkSamples", samples,
                "previewHash", rechunkFingerprint(document.content, params));
    }

    /** 仅创建草稿版本；预览后原文变化时要求重新预览。 */
    @Transactional
    public Map<String, Object> createRechunkVersion(long documentId, JsonNode body) {
        Document document = documents.selectOne(new QueryWrapper<Document>().eq("id", documentId).last("FOR UPDATE"));
        if (document == null) throw new IllegalArgumentException("文档不存在");
        Map<String, Object> params = rechunkParameters(body);
        String previewHash = body.path("previewHash").asText("");
        if (previewHash.isBlank() || !previewHash.equals(rechunkFingerprint(document.content, params)))
            throw new IllegalArgumentException("原文或分片参数已变化，请重新预览");
        List<KnowledgeChunkDraft> parts = rechunkParts(document, params);
        KnowledgeVersion version = createVersion(document, parts, String.valueOf(params.get("chunkStrategy")), "DRAFT");
        return Map.of("document", viewDocument(document, documentMeta(document)),
                "version", viewVersion(version), "chunkCount", parts.size());
    }

    private Map<String, Object> rechunkParameters(JsonNode body) {
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put("chunkStrategy", body.path("chunkStrategy").asText("AUTO"));
        params.put("maxChunkLength", body.path("maxChunkLength").asInt(500));
        params.put("overlapLength", body.path("overlapLength").asInt(20));
        params.put("normalizeWhitespace", body.path("normalizeWhitespace").asBoolean(false));
        params.put("removeUrlAndEmail", body.path("removeUrlAndEmail").asBoolean(false));
        return params;
    }

    private List<KnowledgeChunkDraft> rechunkParts(Document document, Map<String, Object> params) {
        if (document.content == null || document.content.isBlank())
            throw new IllegalArgumentException("文档没有已保存的解析文本，请重新上传");
        List<KnowledgeChunkDraft> result = KnowledgeChunker.split(document.content, params);
        if (result.isEmpty()) throw new IllegalArgumentException("没有可用的正文分片");
        return result;
    }

    private String rechunkFingerprint(String content, Map<String, Object> params) {
        try {
            byte[] value = (String.valueOf(content) + "\\n" + json.writeValueAsString(params))
                    .getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (Exception error) {
            throw new IllegalStateException("无法确认分片预览", error);
        }
    }

    @Transactional
    public void deleteDocument(long id) {
        Document item = requireDocument(id);
        KnowledgeDocumentMeta meta = documentMeta(item);
        if ("PUBLISHED".equals(meta.status)) throw new IllegalArgumentException("请先下线已发布文档");
        KnowledgeSettings config = config(item.knowledgeId);
        if (config.embeddingModelId != null) {
            List<Long> vectorIds = new ArrayList<Long>();
            for (KnowledgeChunk chunk :
                    chunks.selectList(
                            new QueryWrapper<KnowledgeChunk>()
                                    .eq("document_id", id)
                                    .eq("vector_status", "INDEXED"))) vectorIds.add(chunk.id);
            for (int offset = 0; offset < vectorIds.size(); offset += 500) {
                List<Long> batch =
                        vectorIds.subList(offset, Math.min(offset + 500, vectorIds.size()));
                retrieval.vectorRequest(
                        "/v2/vectordb/entities/delete",
                        Map.of(
                                "collectionName",
                                collection(item.knowledgeId, config.embeddingModelId),
                                "filter",
                                "id in " + batch));
            }
        }
        for (KnowledgeVersion version :
                versions.selectList(new QueryWrapper<KnowledgeVersion>().eq("document_id", id))) {
            for (KnowledgeChunk chunk :
                    chunks.selectList(
                            new QueryWrapper<KnowledgeChunk>().eq("version_id", version.id)))
                chunkMetadata.deleteById(chunk.id);
            chunks.delete(new QueryWrapper<KnowledgeChunk>().eq("version_id", version.id));
        }
        versions.delete(new QueryWrapper<KnowledgeVersion>().eq("document_id", id));
        metadata.deleteById(id);
        documents.deleteById(id);
    }

    public Map<String, Object> preview(MultipartFile file, Map<String, String> params) {
        try {
            return previewBytes(file.getBytes(), file.getOriginalFilename(), params);
        } catch (java.io.IOException error) {
            throw new IllegalArgumentException("读取上传文件失败");
        }
    }

    public Map<String, Object> previewResource(JsonNode body) {
        KnowledgeResource resource = resources.selectById(body.path("resourceId").asLong());
        if (resource == null) throw new IllegalArgumentException("文件资源不存在");
        return previewBytes(
                resource.content, resource.originalName, json.convertValue(body, Map.class));
    }

    private Map<String, Object> previewBytes(byte[] bytes, String filename, Map<String, ?> params) {
        List<KnowledgeChunkDraft> parts =
                KnowledgeChunker.split(extractSelected(bytes, filename, params), params);
        List<Map<String, Object>> samples = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < Math.min(parts.size(), 50); i++)
            samples.add(draftView(parts.get(i), i + 1));
        return Map.of(
                "fileName",
                filename == null ? "文件" : filename,
                "chunkCount",
                parts.size(),
                "chunkSamples",
                samples,
                "contentBuffered",
                false);
    }

    @Transactional
    public Map<String, Object> upload(MultipartFile file, Map<String, String> params) {
        try {
            byte[] bytes;
            String filename;
            String mime;
            if (file != null) {
                bytes = file.getBytes();
                filename = file.getOriginalFilename();
                mime = file.getContentType();
            } else {
                KnowledgeResource resource =
                        resources.selectById(
                                Long.parseLong(params.getOrDefault("resourceId", "0")));
                if (resource == null) throw new IllegalArgumentException("请选择文件或已有资源");
                bytes = resource.content;
                filename = resource.originalName;
                mime = resource.mimeType;
            }
            return commitPrepared(prepareUpload(bytes, filename, mime, file != null, params));
        } catch (java.io.IOException error) {
            throw new IllegalArgumentException("读取文件失败");
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("资源或知识库标识无效");
        }
    }

    /** 在确认前固定文件内容、分片参数和解析结果。 */
    public KnowledgePreparedUpload prepareUpload(
            byte[] bytes,
            String filename,
            String mime,
            boolean newResource,
            Map<String, String> params) {
        try {
            requireKnowledge(Long.parseLong(params.getOrDefault("knowledgeId", "0")));
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("知识库标识无效");
        }
        String title = params.getOrDefault("title", "").trim();
        if (title.isEmpty() || title.length() > 200)
            throw new IllegalArgumentException("文档名称不能为空且不能超过 200 字符");
        String text = extractSelected(bytes, filename, params);
        List<KnowledgeChunkDraft> parts = KnowledgeChunker.split(text, params);
        if (parts.isEmpty()) throw new IllegalArgumentException("文件中没有可解析的文本");
        return new KnowledgePreparedUpload(
                filename,
                mime,
                bytes,
                newResource,
                new LinkedHashMap<String, String>(params),
                text,
                parts);
    }

    public Map<String, Object> previewPrepared(KnowledgePreparedUpload prepared) {
        List<Map<String, Object>> samples = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < Math.min(prepared.chunks().size(), 50); i++)
            samples.add(draftView(prepared.chunks().get(i), i + 1));
        return Map.of(
                "fileName",
                prepared.filename() == null ? "文件" : prepared.filename(),
                "chunkCount",
                prepared.chunks().size(),
                "chunkSamples",
                samples);
    }

    @Transactional
    public Map<String, Object> commitPrepared(KnowledgePreparedUpload prepared) {
        Map<String, String> params = prepared.params();
        long knowledgeId = Long.parseLong(params.getOrDefault("knowledgeId", "0"));
        requireKnowledge(knowledgeId);
        byte[] bytes = prepared.bytes();
        String filename = prepared.filename();
        String mime = prepared.mimeType();
        String text = prepared.text();
        List<KnowledgeChunkDraft> parts = prepared.chunks();
        String title = params.getOrDefault("title", "").trim();
        String code = params.getOrDefault("documentCode", "").trim();
        Document item = null;
        KnowledgeDocumentMeta meta = null;
        if (!code.isEmpty()) {
            for (KnowledgeDocumentMeta candidate :
                    metadata.selectList(
                            new QueryWrapper<KnowledgeDocumentMeta>().eq("document_code", code))) {
                Document existing = documents.selectById(candidate.id);
                if (existing != null && Objects.equals(existing.knowledgeId, knowledgeId)) {
                    item = existing;
                    meta = candidate;
                    break;
                }
            }
        }
        if (item == null) {
            item = new Document();
            item.knowledgeId = knowledgeId;
            item.name = title;
            item.content = text;
            documents.insert(item);
            meta = new KnowledgeDocumentMeta();
            meta.id = item.id;
            meta.documentCode =
                    code.isEmpty() ? "doc_" + UUID.randomUUID().toString().replace("-", "") : code;
            meta.sourceType = "FILE";
            meta.language = params.getOrDefault("language", "zh-CN");
            meta.status = "DRAFT";
            meta.createdAt = LocalDateTime.now();
            meta.updatedAt = meta.createdAt;
            metadata.insert(meta);
        } else {
            item.name = title;
            item.content = text;
            documents.updateById(item);
        }
        if (prepared.newResource()) {
            KnowledgeResource resource = new KnowledgeResource();
            resource.originalName = filename;
            resource.mimeType = mime;
            resource.fileSize = (long) bytes.length;
            resource.content = bytes;
            resource.createdAt = LocalDateTime.now();
            resources.insert(resource);
        }
        KnowledgeVersion version =
                createVersion(item, parts, params.getOrDefault("chunkStrategy", "AUTO"), "DRAFT");
        return Map.of(
                "document",
                viewDocument(item, meta),
                "version",
                viewVersion(version),
                "chunkCount",
                parts.size());
    }

    public Map<String, Object> versions(long documentId, int page, int size) {
        requireDocument(documentId);
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (KnowledgeVersion item :
                versions.selectList(
                        new QueryWrapper<KnowledgeVersion>()
                                .eq("document_id", documentId)
                                .orderByDesc("id"))) result.add(viewVersion(item));
        return paged(result, page, size);
    }

    /** 新版本索引完成前保留旧版本的向量检索；生效切换在索引任务中完成。 */
    @Transactional
    public Map<String, Object> versionAction(long id, String action, JsonNode body) {
        if (!List.of("PUBLISHED", "OFFLINE").contains(action)) throw new IllegalArgumentException("版本操作无效");
        KnowledgeVersion item = requireVersion(id);
        Document document = requireDocument(item.documentId);
        documentMeta(document);
        KnowledgeDocumentMeta meta = metadata.selectOne(new QueryWrapper<KnowledgeDocumentMeta>()
                .eq("id", document.id).last("FOR UPDATE"));
        item = requireVersion(id);
        String reason = required(body, "reason", 500);
        if ("PUBLISHED".equals(action) && "PUBLISHED".equals(item.publishStatus)
                && Objects.equals(meta.currentVersionId, id)) return viewVersion(item);
        if ("OFFLINE".equals(action) && "OFFLINE".equals(item.publishStatus)) return viewVersion(item);
        List<KnowledgeVersion> published = versions.selectList(new QueryWrapper<KnowledgeVersion>()
                .eq("document_id", document.id).eq("publish_status", "PUBLISHED").orderByDesc("id"));
        if ("PUBLISHED".equals(action)) {
            boolean alreadyIndexed = "PUBLISHED".equals(item.publishStatus) && "INDEXED".equals(item.vectorStatus);
            Long retained = null;
            if (!alreadyIndexed) {
                for (KnowledgeVersion old : published) {
                    if (!Objects.equals(old.id, id) && "INDEXED".equals(old.vectorStatus)) { retained = old.id; break; }
                }
            }
            for (KnowledgeVersion old : published) {
                if (Objects.equals(old.id, id) || Objects.equals(old.id, retained)) continue;
                old.publishStatus = "OFFLINE"; old.vectorStatus = "OFFLINE";
                old.updatedAt = LocalDateTime.now(); versions.updateById(old);
            }
            item.publishStatus = "PUBLISHED"; item.actionReason = reason; item.updatedAt = LocalDateTime.now();
            meta.currentVersionId = id; meta.status = "PUBLISHED";
            if (!alreadyIndexed) enqueueIndex(item); else versions.updateById(item);
        } else {
            if (!"PUBLISHED".equals(item.publishStatus) || !Objects.equals(meta.currentVersionId, id))
                throw new IllegalArgumentException("只能下线当前版本");
            Long retained = null;
            if (!"INDEXED".equals(item.vectorStatus)) {
                for (KnowledgeVersion old : published) {
                    if (!Objects.equals(old.id, id) && "INDEXED".equals(old.vectorStatus)) { retained = old.id; break; }
                }
            }
            item.publishStatus = "OFFLINE"; item.vectorStatus = "OFFLINE"; item.actionReason = reason;
            item.updatedAt = LocalDateTime.now(); versions.updateById(item);
            meta.currentVersionId = retained; meta.status = retained == null ? "OFFLINE" : "PUBLISHED";
        }
        meta.updatedAt = LocalDateTime.now(); metadata.updateById(meta);
        return viewVersion(item);
    }

    public Map<String, Object> chunks(long versionId, int page, int size) {
        requireVersion(versionId);
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (KnowledgeChunk item :
                chunks.selectList(
                        new QueryWrapper<KnowledgeChunk>()
                                .eq("version_id", versionId)
                                .orderByAsc("chunk_no"))) result.add(viewChunk(item));
        return paged(result, page, size);
    }

    public Map<String, Object> searchChunks(long knowledgeId, String keyword, int page, int size) {
        requireKnowledge(knowledgeId);
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (KnowledgeChunk item :
                chunks.selectList(
                        new QueryWrapper<KnowledgeChunk>()
                                .eq("knowledge_id", knowledgeId)
                                .like("chunk_text", keyword)
                                .orderByDesc("id"))) result.add(viewChunk(item));
        return paged(result, page, size);
    }

    /** 根据知识库配置执行向量召回、重排序或文本降级召回。 */
    public Map<String, Object> recall(JsonNode body) {
        return recall(body, false);
    }

    /** 调试复用真实召回流程，但不写入知识审计和兼容元数据。 */
    /** 调试模式返回召回阶段明细，但不写入普通会话的审计记录。 */
    public Map<String, Object> recallForDebug(JsonNode body) {
        return recall(body, true);
    }

    private Map<String, Object> recall(JsonNode body, boolean debug) {
        long start = System.currentTimeMillis();
        long knowledgeId = body.path("knowledgeId").asLong();
        Knowledge kb = requireKnowledge(knowledgeId);
        KnowledgeSettings config = config(knowledgeId, !debug);
        if (!debug)
            for (Document legacy :
                    documents.selectList(
                            new QueryWrapper<Document>().eq("knowledge_id", knowledgeId))) {
                if (metadata.selectById(legacy.id) == null) documentMeta(legacy);
            }
        String query = required(body, "queryText", 2000);
        int topK = Math.max(1, Math.min(50, body.path("topK").asInt(5)));
        boolean fallback =
                body.path("allowSqlFallback").asBoolean(false)
                        || "SQL_FALLBACK".equals(body.path("recallMode").asText());
        boolean textOnly = "SQL_FALLBACK".equals(body.path("recallMode").asText());
        int candidates = Math.max(topK, Math.min(100, body.path("candidateK").asInt(20)));
        List<List<String>> tagGroups = KnowledgeTagFilter.groups(body.path("tagGroups"));
        Set<Long> eligibleDocuments = tagGroups.isEmpty() ? null : taggedDocuments(knowledgeId, tagGroups);
        List<Map<String, Object>> hits = new ArrayList<Map<String, Object>>();
        Map<String, Object> vectorTrace = new LinkedHashMap<String, Object>();
        vectorTrace.put("status", "NOT_RUN");
        vectorTrace.put("limit", candidates);
        vectorTrace.put("modelId", config.embeddingModelId);
        Map<String, Object> rerankTrace = new LinkedHashMap<String, Object>();
        rerankTrace.put("status", "NOT_RUN");
        rerankTrace.put("topK", topK);
        rerankTrace.put("modelId", config.rerankModelId);
        Map<String, Object> fallbackTrace = new LinkedHashMap<String, Object>();
        fallbackTrace.put("status", "NOT_RUN");
        Map<String, Long> stageMetrics = new LinkedHashMap<String, Long>();
        String reason = "";
        String mode = "FAILED";
        String status = "";
        Map<String, Object> textTrace = new LinkedHashMap<String, Object>();
        textTrace.put("status", "NOT_RUN");
        List<Map<String, Object>> vectorCandidates = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> textCandidates = new ArrayList<Map<String, Object>>();
        boolean vectorReady = false;
        boolean textReady = false;
        if (!"ACTIVE".equals(config.status)) {
            status = "FAILED";
            reason = "知识库已停用";
        } else if (eligibleDocuments != null && eligibleDocuments.isEmpty()) {
            status = "NO_HIT";
            mode = "FILTERED";
            reason = "没有符合标签条件的文档";
        } else {
            if (!textOnly) {
                long vectorStart = System.nanoTime();
                try {
                    if (config.embeddingModelId == null)
                        throw new IllegalStateException("知识库尚未配置向量模型");
                    List<Map<String, Object>> raw =
                            vectorHits(knowledgeId, config, query, candidates, debug ? vectorTrace : null, eligibleDocuments);
                    double threshold = Math.max(-1.0, Math.min(1.0, minVectorScore));
                    for (Map<String, Object> candidate : raw) {
                        Object score = candidate.get("score");
                        if (score instanceof Number && Double.isFinite(((Number) score).doubleValue())
                                && ((Number) score).doubleValue() >= threshold)
                            vectorCandidates.add(candidate);
                    }
                    vectorTrace.put("status", "SUCCESS");
                    vectorTrace.put("minScore", threshold);
                    vectorTrace.put("filteredCount", raw.size() - vectorCandidates.size());
                    if (debug) vectorTrace.put("candidates", new ArrayList<Map<String, Object>>(vectorCandidates));
                    vectorReady = true;
                } catch (IllegalStateException | IllegalArgumentException error) {
                    vectorTrace.put("status", "FAILED");
                    vectorTrace.put("reason", error.getMessage());
                    if (!fallback) {
                        status = "FAILED";
                        reason = error.getMessage();
                    } else reason = "向量召回不可用，已切换到文本召回：" + error.getMessage();
                } finally {
                    stageMetrics.put("问题向量化与召回", (System.nanoTime() - vectorStart) / 1_000_000);
                }
            }
            if (!"FAILED".equals(status) && (textOnly || vectorReady || fallback)) {
                long textStart = System.nanoTime();
                try {
                    textCandidates = textHits(kb.id, query, candidates, vectorReady, eligibleDocuments);
                    textTrace.put("status", "SUCCESS");
                    textTrace.put("matchedCount", textCandidates.size());
                    if (debug) textTrace.put("candidates", new ArrayList<Map<String, Object>>(textCandidates));
                    textReady = true;
                } catch (RuntimeException error) {
                    textTrace.put("status", "FAILED");
                    if (!vectorReady) {
                        status = "FAILED";
                        reason = "文本召回不可用，请检查知识库状态";
                    } else reason = "文本召回不可用，已保留向量召回结果";
                } finally {
                    stageMetrics.put("文本召回", (System.nanoTime() - textStart) / 1_000_000);
                }
            }
            if (!"FAILED".equals(status)) {
                if (vectorReady && textReady) {
                    hits = KnowledgeHybridSearch.fuse(vectorCandidates, textCandidates, candidates);
                    mode = "HYBRID";
                } else if (vectorReady) {
                    hits = vectorCandidates;
                    mode = "MILVUS";
                } else {
                    hits = textCandidates;
                    mode = "SQL_FALLBACK";
                    fallbackTrace.putAll(textTrace);
                    if (reason.isEmpty()) reason = "当前使用 MySQL 文本召回";
                }
                if (config.rerankModelId != null && !hits.isEmpty()) {
                    rerankTrace.put("status", "RUNNING");
                    long rerankStart = System.currentTimeMillis();
                    try {
                        List<Map<String, Object>> reordered = reorder(config.rerankModelId, query, hits, topK);
                        List<Double> values = new ArrayList<Double>();
                        for (Map<String, Object> candidate : reordered) {
                            Object value = candidate.get("score");
                            if (value instanceof Number && Double.isFinite(((Number) value).doubleValue()))
                                values.add(((Number) value).doubleValue());
                        }
                        double threshold = MemoryRelevance.cutoff(values, minRerankScore, rerankRelativeGap);
                        hits = new ArrayList<Map<String, Object>>();
                        for (Map<String, Object> candidate : reordered) {
                            Object score = candidate.get("score");
                            if (score instanceof Number && Double.isFinite(((Number) score).doubleValue())
                                    && ((Number) score).doubleValue() >= threshold) hits.add(candidate);
                        }
                        rerankTrace.put("status", "SUCCESS");
                        rerankTrace.put("minScore", threshold);
                        rerankTrace.put("relativeGap", rerankRelativeGap);
                        rerankTrace.put("filteredCount", reordered.size() - hits.size());
                        if (debug) rerankTrace.put("results", new ArrayList<Map<String, Object>>(hits));
                    } catch (IllegalStateException | IllegalArgumentException error) {
                        rerankTrace.put("status", "FAILED");
                        rerankTrace.put("reason", error.getMessage());
                        reason = reason.isEmpty() ? "重排序不可用，已保留召回结果" : reason + "；重排序不可用";
                        if (hits.size() > topK) hits = new ArrayList<Map<String, Object>>(hits.subList(0, topK));
                    } finally {
                        long cost = System.currentTimeMillis() - rerankStart;
                        rerankTrace.put("latencyMs", cost);
                        stageMetrics.put("重排序", cost);
                    }
                } else {
                    rerankTrace.put("status", config.rerankModelId == null ? "NOT_CONFIGURED" : "NO_CANDIDATES");
                    if (hits.size() > topK) hits = new ArrayList<Map<String, Object>>(hits.subList(0, topK));
                }
                status = hits.isEmpty() ? "NO_HIT" : "HIT";
            }
        }
        KnowledgeRecall record = new KnowledgeRecall();
        record.knowledgeId = knowledgeId;
        record.requestId = UUID.randomUUID().toString();
        record.queryText = query;
        record.topK = topK;
        record.hitCount = hits.size();
        record.resultStatus = status;
        record.recallMode = mode;
        record.degradeReason = reason;
        record.latencyMs = System.currentTimeMillis() - start;
        record.createdAt = LocalDateTime.now();
        if (!debug) recalls.insert(record);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("requestId", record.requestId);
        result.put("auditId", record.id);
        result.put("hitCount", hits.size());
        result.put("resultStatus", status);
        result.put("recallMode", mode);
        result.put("degradeReason", reason);
        result.put("rerankStatus", rerankTrace.get("status"));
        result.put("latencyMs", record.latencyMs);
        result.put("stageMetrics", stageMetrics);
        result.put("hits", hits);
        if (debug) {
            Map<String, Object> detail = new LinkedHashMap<String, Object>();
            detail.put("knowledgeId", knowledgeId);
            detail.put("query", query);
            detail.put("vector", vectorTrace);
            detail.put("text", textTrace);
            detail.put("rerank", rerankTrace);
            detail.put("textFallback", fallbackTrace);
            detail.put("actualMode", mode);
            detail.put("degradeReason", reason);
            detail.put("finalHits", hits);
            result.put("detail", detail);
        }
        return result;
    }

    /** 分页读取召回审计记录，排序与 SQL 查询由 KnowledgeRecallMapper 负责。 */
    public Map<String, Object> recalls(long knowledgeId, int page, int size) {
        requireKnowledge(knowledgeId);
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (KnowledgeRecall item : recalls.selectRecentByKnowledgeId(knowledgeId))
            result.add(json.convertValue(item, Map.class));
        return paged(result, page, size);
    }

    public Map<String, Object> qa(JsonNode body) {
        long start = System.currentTimeMillis();
        String question = required(body, "question", 2000);
        com.fasterxml.jackson.databind.node.ObjectNode input = json.createObjectNode();
        input.put("knowledgeId", body.path("knowledgeId").asLong());
        input.put("queryText", question);
        input.put("topK", body.path("topK").asInt(5));
        input.put("candidateK", body.path("candidateK").asInt(20));
        input.put("allowSqlFallback", true);
        Map<String, Object> recall = recall(input);
        List<Map<String, Object>> hits = (List<Map<String, Object>>) recall.get("hits");
        if ("FAILED".equals(recall.get("resultStatus")))
            throw new IllegalStateException(String.valueOf(recall.get("degradeReason")));
        String answer;
        if (hits.isEmpty()) answer = "知识库中没有检索到相关内容。";
        else {
            List<Agent> available = agents.selectList(new QueryWrapper<Agent>().orderByAsc("id").last("LIMIT 1"));
            Agent agent = available.isEmpty() ? null : available.get(0);
            if (agent == null) throw new IllegalStateException("请先配置智能体和模型");
            StringBuilder context = new StringBuilder();
            for (Map<String, Object> hit : hits)
                context.append("\n[")
                        .append(hit.get("title"))
                        .append("] ")
                        .append(hit.get("quoteText"));
            answer =
                    models.chat(
                            agent.provider,
                            agent.model,
                            "根据给定知识回答，无法从知识确定时如实说明。\n" + context,
                            question);
        }
        return Map.of(
                "answer", answer, "hits", hits, "latencyMs", System.currentTimeMillis() - start);
    }

    public List<Map<String, Object>> tasks(long knowledgeId) {
        requireKnowledge(knowledgeId);
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (KnowledgeTask item :
                tasks.selectList(
                        new QueryWrapper<KnowledgeTask>()
                                .eq("knowledge_id", knowledgeId)
                                .orderByDesc("id")
                                .last("LIMIT 50"))) {
            Map<String, Object> view = json.convertValue(item, Map.class);
            view.put("taskId", item.id);
            result.add(view);
        }
        return result;
    }

    public void replay(long knowledgeId, long taskId) {
        KnowledgeTask item = tasks.selectById(taskId);
        if (item == null
                || !Objects.equals(item.knowledgeId, knowledgeId)
                || !"QUARANTINED".equals(item.status))
            throw new IllegalArgumentException("只有已隔离的任务可以重新执行");
        item.status = "PENDING";
        item.lastErrorCode = "";
        tasks.updateById(item);
    }

    /** 定时处理发布索引；每次只操作本项目命名空间内的集合。 */
    public void processIndexTasks() {
        recoverInterruptedTasks();
        for (KnowledgeTask task :
                tasks.selectList(
                        new QueryWrapper<KnowledgeTask>()
                                .eq("status", "PENDING")
                                .orderByAsc("id")
                                .last("LIMIT 2"))) {
            KnowledgeVersion version = versions.selectById(task.versionId);
            if (version == null || !desiredIndex(task, version)) {
                task.status = "SUPERSEDED";
                tasks.updateById(task);
                continue;
            }
            LocalDateTime claimedAt = LocalDateTime.now();
            int claimed = tasks.update(null, new UpdateWrapper<KnowledgeTask>().eq("id", task.id)
                    .eq("status", "PENDING").set("status", "CLAIMED").set("available_at", claimedAt));
            if (claimed != 1) continue;
            task.status = "CLAIMED"; task.availableAt = claimedAt;
            try {
                KnowledgeSettings config = config(task.knowledgeId);
                if (config.embeddingModelId == null) throw new IllegalStateException("未配置向量模型");
                RetrievalModel model = retrieval.require(config.embeddingModelId, "EMBEDDING");
                String collection = collection(task.knowledgeId, model.id);
                JsonNode exists =
                        retrieval.vectorRequest(
                                "/v2/vectordb/collections/has",
                                Map.of("collectionName", collection));
                if (!exists.path("has").asBoolean(false))
                    retrieval.vectorRequest(
                            "/v2/vectordb/collections/create",
                            Map.of(
                                    "collectionName",
                                    collection,
                                    "dimension",
                                    model.dimension,
                                    "metricType",
                                    "COSINE",
                                    "autoID",
                                    false));
                List<KnowledgeChunk> pieces =
                        chunks.selectList(
                                new QueryWrapper<KnowledgeChunk>()
                                        .eq("version_id", version.id)
                                        .orderByAsc("chunk_no"));
                for (int offset = 0; offset < pieces.size(); offset += 10) {
                    KnowledgeVersion latest = versions.selectById(task.versionId);
                    if (latest == null || !desiredIndex(task, latest)) break;
                    List<KnowledgeChunk> batch =
                            pieces.subList(offset, Math.min(offset + 10, pieces.size()));
                    List<String> texts = new ArrayList<String>();
                    for (KnowledgeChunk chunk : batch) texts.add(chunk.chunkText);
                    List<List<Double>> vectors = retrieval.embed(model.id, texts, false);
                    List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
                    for (int i = 0; i < batch.size(); i++)
                        rows.add(
                                Map.of(
                                        "id",
                                        batch.get(i).id,
                                        "vector",
                                        vectors.get(i),
                                        "versionId",
                                        version.id));
                    retrieval.vectorRequest(
                            "/v2/vectordb/entities/upsert",
                            Map.of("collectionName", collection, "data", rows));
                    for (KnowledgeChunk chunk : batch) {
                        chunk.vectorStatus = "INDEXED";
                        chunk.updatedAt = LocalDateTime.now();
                        chunks.updateById(chunk);
                    }
                    task.done = offset + batch.size();
                    task.availableAt = LocalDateTime.now();
                    tasks.updateById(task);
                }
                finishIndex(task.id);
            } catch (Exception error) {
                version = versions.selectById(task.versionId);
                boolean desired = version != null && desiredIndex(task, version);
                task.status = desired ? "QUARANTINED" : "SUPERSEDED";
                task.retryCount = task.retryCount == null ? 1 : task.retryCount + 1;
                task.lastErrorCode = desired ? "INDEX_FAILED" : "";
                tasks.updateById(task);
                if (desired) {
                    version.vectorStatus = "FAILED";
                    version.updatedAt = LocalDateTime.now();
                    versions.updateById(version);
                }
            }
        }
    }

    private boolean desiredIndex(KnowledgeTask task, KnowledgeVersion version) {
        KnowledgeDocumentMeta meta = metadata.selectById(task.documentId);
        return meta != null && Objects.equals(meta.currentVersionId, version.id)
                && "PUBLISHED".equals(version.publishStatus);
    }

    /** 文本降级也优先使用仍在生效的旧版本，首个版本尚未索引时才使用新版本。 */
    private boolean effectiveForText(KnowledgeVersion version, KnowledgeDocumentMeta meta) {
        if (meta == null || meta.currentVersionId == null) return true;
        KnowledgeVersion desired = versions.selectById(meta.currentVersionId);
        if (desired != null && "PUBLISHED".equals(desired.publishStatus) && "INDEXED".equals(desired.vectorStatus))
            return Objects.equals(version.id, desired.id);
        KnowledgeVersion indexed = versions.selectOne(new QueryWrapper<KnowledgeVersion>()
                .eq("document_id", version.documentId).eq("publish_status", "PUBLISHED")
                .eq("vector_status", "INDEXED").orderByDesc("id").last("LIMIT 1"));
        return indexed == null ? Objects.equals(version.id, meta.currentVersionId) : Objects.equals(version.id, indexed.id);
    }

    /** 在同一事务里切换检索生效版本，防止新旧索引之间出现空档。 */
    private void finishIndex(final long taskId) {
        transactions.execute(new TransactionCallback<Void>() {
            public Void doInTransaction(TransactionStatus status) {
                KnowledgeTask task = tasks.selectById(taskId);
                if (task == null) return null;
                KnowledgeDocumentMeta meta = metadata.selectOne(new QueryWrapper<KnowledgeDocumentMeta>()
                        .eq("id", task.documentId).last("FOR UPDATE"));
                KnowledgeVersion version = versions.selectById(task.versionId);
                boolean complete = meta != null && version != null && Objects.equals(meta.currentVersionId, version.id)
                        && "PUBLISHED".equals(version.publishStatus) && Objects.equals(task.done, task.total);
                if (complete) {
                    for (KnowledgeVersion old : versions.selectList(new QueryWrapper<KnowledgeVersion>()
                            .eq("document_id", task.documentId).eq("publish_status", "PUBLISHED"))) {
                        if (Objects.equals(old.id, version.id)) continue;
                        old.publishStatus = "OFFLINE"; old.vectorStatus = "OFFLINE";
                        old.updatedAt = LocalDateTime.now(); versions.updateById(old);
                    }
                    version.vectorStatus = "INDEXED"; version.updatedAt = LocalDateTime.now(); versions.updateById(version);
                    task.status = "SUCCEEDED";
                } else task.status = "SUPERSEDED";
                task.lastErrorCode = ""; task.availableAt = LocalDateTime.now(); tasks.updateById(task);
                return null;
            }
        });
    }

    /** 构建仅包含有效版本的文本候选，按 BM25 排序后再读取来源元数据。 */
    private List<Map<String, Object>> textHits(long knowledgeId, String query, int limit, boolean indexedOnly,
            Set<Long> eligibleDocuments) {
        List<KnowledgeChunk> corpus = new ArrayList<KnowledgeChunk>();
        Map<Long, KnowledgeChunk> byId = new HashMap<Long, KnowledgeChunk>();
        Map<Long, KnowledgeVersion> versionById = new HashMap<Long, KnowledgeVersion>();
        Map<Long, Document> documentById = new HashMap<Long, Document>();
        Map<Long, KnowledgeDocumentMeta> metaById = new HashMap<Long, KnowledgeDocumentMeta>();
        for (KnowledgeVersion version : versions.selectList(new QueryWrapper<KnowledgeVersion>()
                .eq("knowledge_id", knowledgeId).eq("publish_status", "PUBLISHED"))) {
            if (eligibleDocuments != null && !eligibleDocuments.contains(version.documentId)) continue;
            if (indexedOnly && !"INDEXED".equals(version.vectorStatus)) continue;
            Document document = documents.selectById(version.documentId);
            if (document == null) continue;
            KnowledgeDocumentMeta meta = metadata.selectById(document.id);
            if (!effectiveForText(version, meta)) continue;
            versionById.put(version.id, version);
            documentById.put(document.id, document);
            if (meta != null) metaById.put(document.id, meta);
            for (KnowledgeChunk chunk : chunks.selectList(new QueryWrapper<KnowledgeChunk>().eq("version_id", version.id))) {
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
            Map<String, Object> hit = new LinkedHashMap<String, Object>();
            hit.put("knowledgeId", knowledgeId);
            hit.put("documentId", document.id);
            hit.put("documentCode", meta == null ? "" : meta.documentCode);
            hit.put("versionId", version.id);
            hit.put("versionNo", version.versionNo);
            hit.put("chunkId", chunk.id);
            hit.put("chunkCode", "chunk_" + chunk.id);
            hit.put("title", document.name);
            hit.put("sourceUri", meta == null ? "" : meta.sourceUri);
            hit.put("quoteText", chunk.chunkText);
            hit.put("score", ranked.score());
            hit.put("scoreType", "BM25");
            hit.put("metadataJson", chunkMetadata(chunk.id));
            result.add(hit);
        }
        return result;
    }

    private List<Map<String, Object>> vectorHits(
            long knowledgeId,
            KnowledgeSettings config,
            String query,
            int candidates,
            Map<String, Object> trace,
            Set<Long> eligibleDocuments) {
        List<Long> published = new ArrayList<Long>();
        for (KnowledgeVersion version :
                versions.selectList(
                        new QueryWrapper<KnowledgeVersion>()
                                .eq("knowledge_id", knowledgeId)
                                .eq("publish_status", "PUBLISHED")
                                .eq("vector_status", "INDEXED"))) {
            if (eligibleDocuments == null || eligibleDocuments.contains(version.documentId)) published.add(version.id);
        }
        if (published.isEmpty()) throw new IllegalStateException("没有已发布且索引完成的文档");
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
            trace.put("publishedVersionIds", published);
        }
        List<Map<String, Object>> hits = new ArrayList<Map<String, Object>>();
        for (JsonNode row : data) {
            KnowledgeChunk chunk = chunks.selectById(row.path("id").asLong());
            if (chunk == null || !published.contains(chunk.versionId)) continue;
            KnowledgeVersion version = versions.selectById(chunk.versionId);
            Document doc = documents.selectById(chunk.documentId);
            if (version == null || doc == null) continue;
            KnowledgeDocumentMeta meta = metadata.selectById(doc.id);
            Map<String, Object> hit = new LinkedHashMap<String, Object>();
            hit.put("knowledgeId", knowledgeId);
            hit.put("documentId", doc.id);
            hit.put("documentCode", meta == null ? "" : meta.documentCode);
            hit.put("versionId", version.id);
            hit.put("versionNo", version.versionNo);
            hit.put("chunkId", chunk.id);
            hit.put("chunkCode", "chunk_" + chunk.id);
            hit.put("title", doc.name);
            hit.put("sourceUri", meta == null ? "" : meta.sourceUri);
            hit.put("quoteText", chunk.chunkText);
            hit.put("score", row.path("distance").asDouble());
            hit.put("scoreType", "VECTOR");
            hit.put("metadataJson", chunkMetadata(chunk.id));
            hits.add(hit);
        }
        return hits;
    }

    private List<Map<String, Object>> reorder(
            long modelId, String query, List<Map<String, Object>> candidates, int topK) {
        List<String> texts = new ArrayList<String>();
        // 标题便于索引，但不应重复抬高正文无关的分片。
        for (Map<String, Object> hit : candidates) texts.add(KnowledgeEvidence.rerankText(hit, json));
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> ranked :
                retrieval.rerank(modelId, query, texts, Math.min(topK, texts.size()))) {
            Map<String, Object> hit =
                    new LinkedHashMap<String, Object>(
                            candidates.get(((Number) ranked.get("index")).intValue()));
            if (!hit.containsKey("vectorScore") && "VECTOR".equals(hit.get("scoreType")))
                hit.put("vectorScore", hit.get("score"));
            hit.put("score", ranked.get("score"));
            hit.put("scoreType", "RERANK");
            result.add(hit);
        }
        return result;
    }

    private String collection(long knowledgeId, long modelId) {
        return "aic4j_kb_" + knowledgeId + "_m_" + modelId;
    }

    public Map<String, Object> resources(int page, int size) {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        QueryWrapper<KnowledgeResource> query =
                new QueryWrapper<KnowledgeResource>()
                        .select("id", "original_name", "mime_type", "file_size", "created_at")
                        .orderByDesc("id");
        for (KnowledgeResource item : resources.selectList(query)) {
            Map<String, Object> view = new LinkedHashMap<String, Object>();
            view.put("resourceId", item.id);
            view.put("originalName", item.originalName);
            view.put("mimeType", item.mimeType);
            view.put("fileSize", item.fileSize);
            result.add(view);
        }
        return paged(result, page, size);
    }

    private KnowledgeVersion createVersion(
            Document doc, List<KnowledgeChunkDraft> parts, String strategy, String status) {
        KnowledgeVersion version = new KnowledgeVersion();
        version.knowledgeId = doc.knowledgeId;
        version.documentId = doc.id;
        version.versionNo =
                "v"
                        + (versions.selectCount(
                                        new QueryWrapper<KnowledgeVersion>()
                                                .eq("document_id", doc.id))
                                + 1);
        version.chunkStrategy = strategy;
        version.chunkCount = parts.size();
        version.publishStatus = status;
        version.vectorStatus = "ABSENT";
        version.createdAt = LocalDateTime.now();
        version.updatedAt = version.createdAt;
        versions.insert(version);
        for (int i = 0; i < parts.size(); i++) {
            KnowledgeChunk chunk = new KnowledgeChunk();
            chunk.knowledgeId = doc.knowledgeId;
            chunk.documentId = doc.id;
            chunk.versionId = version.id;
            KnowledgeChunkDraft draft = parts.get(i);
            chunk.chunkNo = i + 1;
            chunk.chunkText = draft.text();
            chunk.vectorStatus = "PENDING";
            chunk.createdAt = version.createdAt;
            chunk.updatedAt = version.createdAt;
            chunks.insert(chunk);
            String metadataJson = draftMetadata(draft);
            if (!metadataJson.isBlank()) {
                KnowledgeChunkMeta meta = new KnowledgeChunkMeta();
                meta.id = chunk.id;
                meta.metadataJson = metadataJson;
                chunkMetadata.insert(meta);
            }
        }
        return version;
    }

    private void enqueueIndex(KnowledgeVersion version) {
        version.vectorStatus = "PENDING";
        version.updatedAt = LocalDateTime.now();
        versions.updateById(version);
        KnowledgeTask task = new KnowledgeTask();
        task.knowledgeId = version.knowledgeId;
        task.documentId = version.documentId;
        task.versionId = version.id;
        task.taskType = "UPSERT_VECTOR";
        task.status = "PENDING";
        task.retryCount = 0;
        task.done = 0;
        task.total = version.chunkCount;
        task.createdAt = version.updatedAt;
        tasks.insert(task);
    }

    /** 旧版文档首次访问时追加元信息，原文及主键保持不变。 */
    private KnowledgeDocumentMeta documentMeta(Document doc) {
        KnowledgeDocumentMeta meta = metadata.selectById(doc.id);
        if (meta != null) return meta;
        meta = new KnowledgeDocumentMeta();
        meta.id = doc.id;
        meta.documentCode = "legacy_" + doc.id;
        meta.sourceType = "TEXT";
        meta.language = "zh-CN";
        meta.createdAt = LocalDateTime.now();
        meta.updatedAt = meta.createdAt;
        meta.status = "DRAFT";
        metadata.insert(meta);
        if (doc.content != null && !doc.content.isBlank()) {
            KnowledgeVersion version =
                    createVersion(
                            doc,
                            KnowledgeChunker.split(doc.content, Collections.emptyMap()),
                            "AUTO",
                            "PUBLISHED");
            meta.status = "PUBLISHED";
            meta.currentVersionId = version.id;
            metadata.updateById(meta);
        }
        return meta;
    }

    private String extract(byte[] bytes, String filename) {
        if (bytes == null || bytes.length == 0 || bytes.length > 32 * 1024 * 1024)
            throw new IllegalArgumentException("文件为空或超过 32MB");
        String lower = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        if (!lower.matches(".*\\.(txt|md|doc|docx|pdf|xls|xlsx)$"))
            throw new IllegalArgumentException("仅支持 DOC、DOCX、PDF、MD、TXT、XLS、XLSX 文件");
        try {
            Tika tika = new Tika();
            tika.setMaxStringLength(2_000_000);
            String result = tika.parseToString(new ByteArrayInputStream(bytes));
            if (result == null || result.isBlank())
                throw new IllegalArgumentException("文件中没有可解析的文本");
            if (result.length() >= 2_000_000)
                throw new IllegalArgumentException("解析后的文本超过 200 万字符，请拆分文件后再上传");
            return result;
        } catch (IllegalArgumentException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalArgumentException("文件解析失败，请检查格式或文件是否损坏");
        }
    }

    /** 根据上传配置选择本地文本解析或 DeepSeek OCR；不会静默降级。 */
    private String extractSelected(byte[] bytes, String filename, Map<String, ?> params) {
        Object mode = params.get("parseMode");
        if (mode == null || "LOCAL".equals(String.valueOf(mode))) return extract(bytes, filename);
        if (!"OCR".equals(String.valueOf(mode))) throw new IllegalArgumentException("文档解析方式无效");
        Object value = params.get("ocrConfigId");
        try {
            long id = Long.parseLong(String.valueOf(value));
            return toolModels.ocr(id, bytes, filename);
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("请选择 OCR 模型配置");
        }
    }

    private Map<String, Object> draftView(KnowledgeChunkDraft draft, int index) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("chunkNo", index);
        result.put("chunkText", draft.text());
        result.put("metadataJson", draftMetadata(draft));
        return result;
    }

    private String draftMetadata(KnowledgeChunkDraft draft) {
        if (draft.chunkType().isBlank()) return "";
        try {
            Map<String, Object> metadata = new LinkedHashMap<String, Object>();
            metadata.put("headingPath", draft.headingPath());
            metadata.put("chunkType", draft.chunkType());
            metadata.put("blockRange", Map.of("from", draft.blockFrom(), "to", draft.blockTo()));
            for (String heading : draft.headingPath()) {
                if (heading.matches("第\\s*\\d{1,6}\\s*页")) {
                    metadata.put("pdfPage", Integer.parseInt(heading.replaceAll("\\D", "")));
                    break;
                }
            }
            return json.writeValueAsString(metadata);
        } catch (Exception error) {
            throw new IllegalStateException("分片结构信息无法保存", error);
        }
    }

    private String chunkMetadata(long id) {
        KnowledgeChunkMeta meta = chunkMetadata.selectById(id);
        return meta == null ? "" : meta.metadataJson;
    }

    private int score(String query, String value) {
        String a = query.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        String b = value.toLowerCase(Locale.ROOT);
        if (a.isEmpty()) return 0;
        if (b.contains(a)) return Math.max(2, a.length());
        int score = 0;
        if (a.length() == 1) return b.contains(a) ? 1 : 0;
        for (int i = 0; i < a.length() - 1; i++) if (b.contains(a.substring(i, i + 2))) score++;
        return score;
    }

    private Map<String, Object> viewKnowledge(Knowledge item) {
        KnowledgeSettings config = config(item.id);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("knowledgeId", item.id);
        result.put("knowledgeCode", config.knowledgeCode);
        result.put("knowledgeName", item.name);
        result.put("description", item.description);
        result.put("businessScope", config.businessScope);
        result.put("chunkStrategy", config.chunkStrategy);
        result.put("status", config.status);
        result.put("remark", config.remark);
        result.put("vectorInstanceId", config.vectorInstanceId);
        result.put("embeddingModelConfigId", config.embeddingModelId);
        result.put("rerankModelConfigId", config.rerankModelId);
        result.put("createdAt", config.createdAt);
        result.put("updatedAt", config.updatedAt);
        result.put(
                "documentCount",
                documents.selectCount(new QueryWrapper<Document>().eq("knowledge_id", item.id)));
        result.put(
                "activeAgentCount",
                agents.selectCount(new QueryWrapper<Agent>().eq("knowledge_id", item.id)));
        return result;
    }

    private Map<String, Object> viewDocument(Document item, KnowledgeDocumentMeta meta) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("documentId", item.id);
        result.put("knowledgeId", item.knowledgeId);
        result.put("documentCode", meta.documentCode);
        result.put("title", item.name);
        result.put("sourceType", meta.sourceType);
        result.put("sourceUri", meta.sourceUri);
        result.put("language", meta.language);
        result.put("status", meta.status);
        result.put("currentVersionId", meta.currentVersionId);
        result.put("remark", meta.remark);
        result.put("tags", documentTags(meta));
        result.put("createdAt", meta.createdAt);
        result.put("updatedAt", meta.updatedAt);
        KnowledgeVersion version =
                meta.currentVersionId == null ? null : versions.selectById(meta.currentVersionId);
        result.put("chunkCount", version == null ? 0 : version.chunkCount);
        return result;
    }

    /** 标签在向量和文本候选生成之前过滤，避免排名截断漏掉符合条件的文档。 */
    private Set<Long> taggedDocuments(long knowledgeId, List<List<String>> groups) {
        Set<Long> allowed = new LinkedHashSet<Long>();
        for (Document document : documents.selectList(new QueryWrapper<Document>().eq("knowledge_id", knowledgeId))) {
            KnowledgeDocumentMeta meta = metadata.selectById(document.id);
            if (KnowledgeTagFilter.matches(documentTags(meta), groups)) allowed.add(document.id);
        }
        return allowed;
    }

    private List<String> documentTags(KnowledgeDocumentMeta meta) {
        if (meta == null || meta.tagsJson == null || meta.tagsJson.isBlank()) return List.of();
        try { return KnowledgeTagFilter.tags(json.readTree(meta.tagsJson)); }
        catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException("文档标签格式异常，已停止过滤检索", error);
        }
    }

    private Map<String, Object> viewVersion(KnowledgeVersion item) {
        Map<String, Object> result = json.convertValue(item, Map.class);
        result.put("versionId", item.id);
        result.put("desiredStatus", item.publishStatus);
        result.put("effectiveVectorStatus", item.vectorStatus);
        result.put("auditStatus", "无需审核");
        return result;
    }

    private Map<String, Object> viewChunk(KnowledgeChunk item) {
        Map<String, Object> result = json.convertValue(item, Map.class);
        result.put("chunkId", item.id);
        result.put("documentVersionId", item.versionId);
        result.put("chunkCode", "chunk_" + item.id);
        // Java 字符长度不是模型 Token 数；保留字段并明确标记未统计。
        result.put("characterCount", item.chunkText.length());
        result.put("tokenCount", null);
        result.put("metadataJson", chunkMetadata(item.id));
        return result;
    }

    private KnowledgeSettings config(long id) {
        return config(id, true);
    }

    private KnowledgeSettings config(long id, boolean create) {
        KnowledgeSettings item = settings.selectById(id);
        if (item != null) return item;
        item = new KnowledgeSettings();
        item.id = id;
        item.knowledgeCode = "legacy_" + id;
        item.businessScope = "AGENT";
        item.chunkStrategy = "AUTO";
        item.status = "ACTIVE";
        item.createdAt = LocalDateTime.now();
        item.updatedAt = item.createdAt;
        if (create) settings.insert(item);
        return item;
    }

    private Knowledge requireKnowledge(long id) {
        Knowledge item = knowledge.selectById(id);
        if (item == null) throw new IllegalArgumentException("知识库不存在");
        return item;
    }

    private Document requireDocument(long id) {
        Document item = documents.selectById(id);
        if (item == null) throw new IllegalArgumentException("文档不存在");
        return item;
    }

    private KnowledgeVersion requireVersion(long id) {
        KnowledgeVersion item = versions.selectById(id);
        if (item == null) throw new IllegalArgumentException("文档版本不存在");
        return item;
    }

    private String required(JsonNode body, String key, int max) {
        String value = optional(body, key, max);
        if (value.isBlank()) throw new IllegalArgumentException(key + "不能为空");
        return value;
    }

    private String optional(JsonNode body, String key, int max) {
        String value = body.path(key).asText("").trim();
        if (value.length() > max) throw new IllegalArgumentException(key + "长度超出限制");
        return value;
    }

    private String defaultText(JsonNode body, String key, String fallback) {
        String value = body.path(key).asText("").trim();
        return value.isEmpty() ? fallback : value;
    }

    private Map<String, Object> paged(List<?> items, int page, int size) {
        int pageSize = Math.max(1, Math.min(1000, size));
        int offset = (int) Math.min(items.size(), (Math.max(1, (long) page) - 1) * pageSize);
        return Map.of(
                "list",
                items.subList(offset, Math.min(items.size(), offset + pageSize)),
                "total",
                items.size(),
                "pageNo",
                Math.max(1, page),
                "pageSize",
                pageSize);
    }
}
