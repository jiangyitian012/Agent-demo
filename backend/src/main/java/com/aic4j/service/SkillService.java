package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.web.multipart.MultipartFile;

/** 技能、版本、资源、挂载和用例管理。 */
public interface SkillService {
    List<Map<String, Object>> list();
    Map<String, Object> create(JsonNode body);
    Map<String, Object> update(long id, JsonNode body);
    void disable(long id);
    List<Map<String, Object>> versions(long id);
    Map<String, Object> createVersion(long id, JsonNode body);
    Map<String, Object> updateVersion(long id, long versionId, JsonNode body);
    Map<String, Object> submit(long id, long versionId);
    Map<String, Object> publish(long id, long versionId);
    Map<String, Object> reject(long id, long versionId, JsonNode body);
    List<Map<String, Object>> reviews(long id, long versionId);
    Map<String, Object> scan(long id, long versionId);
    Map<String, Object> offline(long id, long versionId);
    List<Map<String, Object>> assets(long id, long versionId);
    void uploadAsset(long id, long versionId, String path, MultipartFile file);
    void deleteAsset(long id, long versionId, long assetId);
    Map<String, Object> importPackage(MultipartFile file);
    byte[] exportPackage(long id, long versionId);
    List<Map<String, Object>> bindings(long agentId);
    Map<String, Object> saveBinding(long agentId, Long bindingId, JsonNode body);
    void deleteBinding(long agentId, long bindingId);
    List<Map<String, Object>> cases(long skillId);
    Map<String, Object> saveCase(long skillId, Long caseId, JsonNode body);
    void deleteCase(long skillId, long caseId);
    List<Map<String, Object>> runs(Long skillId);
    List<Map<String, Object>> accessSkills(long accessKeyId);
    void setAccessSkills(long accessKeyId, JsonNode body);
}
