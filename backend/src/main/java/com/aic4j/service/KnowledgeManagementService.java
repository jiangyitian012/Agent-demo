package com.aic4j.service;

import com.aic4j.model.KnowledgePreparedUpload;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.web.multipart.MultipartFile;

/** 知识库、文档、分片和召回的服务接口。 */
public interface KnowledgeManagementService {
    Map<String, Object> list(String keyword, String status, int page, int size);

    Map<String, Object> save(Long id, JsonNode body);

    void delete(long id);

    Map<String, Object> status(long id, String status);

    Map<String, Object> documents(long id, int page, int size);

    Map<String, Object> saveDocument(Long id, JsonNode body);

    Map<String, Object> previewRechunk(long documentId, JsonNode body);

    Map<String, Object> createRechunkVersion(long documentId, JsonNode body);

    void deleteDocument(long id);

    Map<String, Object> preview(MultipartFile file, Map<String, String> params);

    Map<String, Object> upload(MultipartFile file, Map<String, String> params);

    Map<String, Object> previewResource(JsonNode body);

    KnowledgePreparedUpload prepareUpload(
            byte[] bytes,
            String filename,
            String mimeType,
            boolean newResource,
            Map<String, String> params);

    Map<String, Object> previewPrepared(KnowledgePreparedUpload prepared);

    Map<String, Object> commitPrepared(KnowledgePreparedUpload prepared);

    Map<String, Object> versions(long documentId, int page, int size);

    Map<String, Object> versionAction(long versionId, String action, JsonNode body);

    Map<String, Object> chunks(long versionId, int page, int size);

    Map<String, Object> searchChunks(long knowledgeId, String keyword, int page, int size);

    Map<String, Object> recall(JsonNode body);

    Map<String, Object> recallForDebug(JsonNode body);

    Map<String, Object> recalls(long knowledgeId, int page, int size);

    Map<String, Object> qa(JsonNode body);

    List<Map<String, Object>> tasks(long knowledgeId);

    void replay(long knowledgeId, long taskId);

    Map<String, Object> resources(int page, int size);
}
