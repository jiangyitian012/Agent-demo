package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.web.multipart.MultipartFile;

/** 管理短期、限量的异步解析与预览确认。 */
public interface KnowledgeUploadPreviewService {
    Map<String, Object> submit(MultipartFile file, Map<String, String> params);

    Map<String, Object> poll(String token);

    Map<String, Object> resource(JsonNode input);

    Map<String, Object> commit(String token);

    void cancel(String token);
}
