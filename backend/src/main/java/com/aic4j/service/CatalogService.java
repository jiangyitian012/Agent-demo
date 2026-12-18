package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;

/** 管理智能体、提示词、知识与记忆资源。 */
public interface CatalogService {
    List<?> list(String type, Long parentId);

    Object save(String type, Long id, JsonNode input);

    void delete(String type, Long id);
}
