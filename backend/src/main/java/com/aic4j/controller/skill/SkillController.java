package com.aic4j.controller.skill;

import com.aic4j.service.SkillService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** 技能库管理接口，租户和成员权限由统一鉴权过滤器校验。 */
@RestController
@RequestMapping("/api/skills")
public class SkillController {
    private final SkillService service;
    public SkillController(SkillService service) { this.service = service; }
    @GetMapping public List<Map<String, Object>> list() { return service.list(); }
    @PostMapping public Map<String, Object> create(@RequestBody JsonNode body) { return service.create(body); }
    @PutMapping("/{id}") public Map<String, Object> update(@PathVariable long id, @RequestBody JsonNode body) { return service.update(id, body); }
    @DeleteMapping("/{id}") public void disable(@PathVariable long id) { service.disable(id); }
    @GetMapping("/{id}/versions") public List<Map<String, Object>> versions(@PathVariable long id) { return service.versions(id); }
    @PostMapping("/{id}/versions") public Map<String, Object> createVersion(@PathVariable long id, @RequestBody JsonNode body) { return service.createVersion(id, body); }
    @PutMapping("/{id}/versions/{versionId}") public Map<String, Object> updateVersion(@PathVariable long id, @PathVariable long versionId, @RequestBody JsonNode body) { return service.updateVersion(id, versionId, body); }
    @PostMapping("/{id}/versions/{versionId}/submit") public Map<String, Object> submit(@PathVariable long id, @PathVariable long versionId) { return service.submit(id, versionId); }
    @PostMapping("/{id}/versions/{versionId}/publish") public Map<String, Object> publish(@PathVariable long id, @PathVariable long versionId) { return service.publish(id, versionId); }
    @PostMapping("/{id}/versions/{versionId}/reject") public Map<String, Object> reject(@PathVariable long id, @PathVariable long versionId, @RequestBody JsonNode body) { return service.reject(id, versionId, body); }
    @GetMapping("/{id}/versions/{versionId}/reviews") public List<Map<String, Object>> reviews(@PathVariable long id, @PathVariable long versionId) { return service.reviews(id, versionId); }
    @GetMapping("/{id}/versions/{versionId}/scan") public Map<String, Object> scan(@PathVariable long id, @PathVariable long versionId) { return service.scan(id, versionId); }
    @PostMapping("/{id}/versions/{versionId}/offline") public Map<String, Object> offline(@PathVariable long id, @PathVariable long versionId) { return service.offline(id, versionId); }
    @GetMapping("/{id}/versions/{versionId}/assets") public List<Map<String, Object>> assets(@PathVariable long id, @PathVariable long versionId) { return service.assets(id, versionId); }
    @PostMapping(value="/{id}/versions/{versionId}/assets", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public void asset(@PathVariable long id, @PathVariable long versionId, @RequestParam String path, @RequestParam MultipartFile file) { service.uploadAsset(id, versionId, path, file); }
    @DeleteMapping("/{id}/versions/{versionId}/assets/{assetId}") public void deleteAsset(@PathVariable long id, @PathVariable long versionId, @PathVariable long assetId) { service.deleteAsset(id, versionId, assetId); }
    @PostMapping(value="/import", consumes=MediaType.MULTIPART_FORM_DATA_VALUE) public Map<String, Object> importPackage(@RequestParam MultipartFile file) { return service.importPackage(file); }
    @GetMapping("/{id}/versions/{versionId}/export") public ResponseEntity<byte[]> exportPackage(@PathVariable long id, @PathVariable long versionId) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=skill.zip")
                .contentType(MediaType.APPLICATION_OCTET_STREAM).body(service.exportPackage(id, versionId));
    }
    @GetMapping("/{id}/cases") public List<Map<String, Object>> cases(@PathVariable long id) { return service.cases(id); }
    @PostMapping("/{id}/cases") public Map<String, Object> createCase(@PathVariable long id, @RequestBody JsonNode body) { return service.saveCase(id, null, body); }
    @PutMapping("/{id}/cases/{caseId}") public Map<String, Object> updateCase(@PathVariable long id, @PathVariable long caseId, @RequestBody JsonNode body) { return service.saveCase(id, caseId, body); }
    @DeleteMapping("/{id}/cases/{caseId}") public void deleteCase(@PathVariable long id, @PathVariable long caseId) { service.deleteCase(id, caseId); }
    @GetMapping("/runs") public List<Map<String, Object>> runs(@RequestParam(required=false) Long skillId) { return service.runs(skillId); }
}
