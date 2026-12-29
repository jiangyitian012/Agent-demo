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
    /**
     * 注入技能管理服务，各接口将请求委托给该服务处理。
     * @param service 技能、版本、资源和授权管理服务。
     */
    public SkillController(SkillService service) { this.service = service; }
    /**
     * 查询当前租户可见的技能列表。
     * 接口映射：GET /api/skills。该入口将请求参数交给 service.list() 处理。
     *
     * @return 当前租户的技能基础信息列表
     */
    @GetMapping public List<Map<String, Object>> list() { return service.list(); }
    /**
     * 创建技能基础信息，具体字段由技能服务校验。
     * 接口映射：POST /api/skills。该入口将请求参数交给 service.create() 处理。
     *
     * @param body 技能编码、名称、描述和可选分类
     * @return 新建的技能视图
     */
    @PostMapping public Map<String, Object> create(@RequestBody JsonNode body) { return service.create(body); }
    /**
     * 更新指定技能的基础信息。
     * 接口映射：PUT /api/skills/{id}。该入口将请求参数交给 service.update() 处理。
     *
     * @param id 技能标识
     * @param body 技能名称、描述、分类及可选启用状态
     * @return 更新后的技能视图
     */
    @PutMapping("/{id}") public Map<String, Object> update(@PathVariable long id, @RequestBody JsonNode body) { return service.update(id, body); }
    /**
     * 停用指定技能，由技能服务更新启用状态和更新时间。
     * 接口映射：DELETE /api/skills/{id}。该入口将请求参数交给 service.disable() 处理。
     *
     * @param id 技能标识
     */
    @DeleteMapping("/{id}") public void disable(@PathVariable long id) { service.disable(id); }
    /**
     * 查询技能的版本列表，包括各版本状态。
     * 接口映射：GET /api/skills/{id}/versions。该入口将请求参数交给 service.versions() 处理。
     *
     * @param id 技能标识
     * @return 技能版本及状态列表
     */
    @GetMapping("/{id}/versions") public List<Map<String, Object>> versions(@PathVariable long id) { return service.versions(id); }
    /**
     * 为技能创建新版本，提交正文和版本配置。
     * 接口映射：POST /api/skills/{id}/versions。该入口将请求参数交给 service.createVersion() 处理。
     *
     * @param id 技能标识
     * @param body 版本号、SKILL.md 正文和版本配置
     * @return 新建的 DRAFT 版本视图
     */
    @PostMapping("/{id}/versions") public Map<String, Object> createVersion(@PathVariable long id, @RequestBody JsonNode body) { return service.createVersion(id, body); }
    /**
     * 更新指定技能版本的配置与正文。
     * 接口映射：PUT /api/skills/{id}/versions/{versionId}。该入口将请求参数交给 service.updateVersion() 处理。
     *
     * @param id 技能标识
     * @param versionId 所属技能的版本标识
     * @param body 草稿正文、资源策略和输入输出结构等配置
     * @return 更新后的草稿版本视图
     */
    @PutMapping("/{id}/versions/{versionId}") public Map<String, Object> updateVersion(@PathVariable long id, @PathVariable long versionId, @RequestBody JsonNode body) { return service.updateVersion(id, versionId, body); }
    /**
     * 提交指定技能版本进入审核流程。
     * 接口映射：POST /api/skills/{id}/versions/{versionId}/submit。该入口将请求参数交给 service.submit() 处理。
     *
     * @param id 技能标识
     * @param versionId 所属技能的版本标识
     * @return 状态为 PENDING 的技能版本视图
     */
    @PostMapping("/{id}/versions/{versionId}/submit") public Map<String, Object> submit(@PathVariable long id, @PathVariable long versionId) { return service.submit(id, versionId); }
    /**
     * 发布技能版本，由服务校验发布条件。
     * 接口映射：POST /api/skills/{id}/versions/{versionId}/publish。该入口将请求参数交给 service.publish() 处理。
     *
     * @param id 技能标识
     * @param versionId 所属技能的版本标识
     * @return 状态为 PUBLISHED 的技能版本视图
     */
    @PostMapping("/{id}/versions/{versionId}/publish") public Map<String, Object> publish(@PathVariable long id, @PathVariable long versionId) { return service.publish(id, versionId); }
    /**
     * 驳回指定技能版本的审核，处理原因由请求体提供。
     * 接口映射：POST /api/skills/{id}/versions/{versionId}/reject。该入口将请求参数交给 service.reject() 处理。
     *
     * @param id 技能标识
     * @param versionId 所属技能的版本标识
     * @param body 包含驳回原因 note 的审核请求
     * @return 退回 DRAFT 的技能版本视图
     */
    @PostMapping("/{id}/versions/{versionId}/reject") public Map<String, Object> reject(@PathVariable long id, @PathVariable long versionId, @RequestBody JsonNode body) { return service.reject(id, versionId, body); }
    /**
     * 查询技能版本的审核记录。
     * 接口映射：GET /api/skills/{id}/versions/{versionId}/reviews。该入口将请求参数交给 service.reviews() 处理。
     *
     * @param id 技能标识
     * @param versionId 所属技能的版本标识
     * @return 版本审核动作、操作人和原因记录
     */
    @GetMapping("/{id}/versions/{versionId}/reviews") public List<Map<String, Object>> reviews(@PathVariable long id, @PathVariable long versionId) { return service.reviews(id, versionId); }
    /**
     * 获取技能版本的静态检查结果。
     * 接口映射：GET /api/skills/{id}/versions/{versionId}/scan。该入口将请求参数交给 service.scan() 处理。
     *
     * @param id 技能标识
     * @param versionId 所属技能的版本标识
     * @return 静态扫描提示；结果仅供人工审核参考
     */
    @GetMapping("/{id}/versions/{versionId}/scan") public Map<String, Object> scan(@PathVariable long id, @PathVariable long versionId) { return service.scan(id, versionId); }
    /**
     * 将指定技能版本下线。
     * 接口映射：POST /api/skills/{id}/versions/{versionId}/offline。该入口将请求参数交给 service.offline() 处理。
     *
     * @param id 技能标识
     * @param versionId 所属技能的版本标识
     * @return 状态为 OFFLINE 的技能版本视图
     */
    @PostMapping("/{id}/versions/{versionId}/offline") public Map<String, Object> offline(@PathVariable long id, @PathVariable long versionId) { return service.offline(id, versionId); }
    /**
     * 查询技能版本附带的资源文件。
     * 接口映射：GET /api/skills/{id}/versions/{versionId}/assets。该入口将请求参数交给 service.assets() 处理。
     *
     * @param id 技能标识
     * @param versionId 所属技能的版本标识
     * @return 资源标识、路径和大小列表
     */
    @GetMapping("/{id}/versions/{versionId}/assets") public List<Map<String, Object>> assets(@PathVariable long id, @PathVariable long versionId) { return service.assets(id, versionId); }
    /**
     * 向技能版本上传资源文件并指定技能包内路径。
     * 接口映射：POST /api/skills/{id}/versions/{versionId}/assets。该入口将请求参数交给 service.uploadAsset() 处理。
     *
     * @param id 技能标识
     * @param versionId 所属技能的版本标识
     * @param path 资源在 references、assets 或 scripts 下的相对路径
     * @param file 不超过 2 MB 的资源文件
     */
    @PostMapping(value="/{id}/versions/{versionId}/assets", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public void asset(@PathVariable long id, @PathVariable long versionId, @RequestParam String path, @RequestParam MultipartFile file) { service.uploadAsset(id, versionId, path, file); }
    /**
     * 删除技能版本中指定的资源文件。
     * 接口映射：DELETE /api/skills/{id}/versions/{versionId}/assets/{assetId}。该入口将请求参数交给 service.deleteAsset() 处理。
     *
     * @param id 技能标识
     * @param versionId 所属技能的版本标识
     * @param assetId 技能版本中的资源文件标识
     */
    @DeleteMapping("/{id}/versions/{versionId}/assets/{assetId}") public void deleteAsset(@PathVariable long id, @PathVariable long versionId, @PathVariable long assetId) { service.deleteAsset(id, versionId, assetId); }
    /**
     * 导入技能文件或技能包，解析与格式校验由技能服务处理。
     * 接口映射：POST /api/skills/import。该入口将请求参数交给 service.importPackage() 处理。
     *
     * @param file 待导入的 .md 或 .zip 技能文件
     * @return 导入后新建的技能和 1.0.0 草稿版本
     */
    @PostMapping(value="/import", consumes=MediaType.MULTIPART_FORM_DATA_VALUE) public Map<String, Object> importPackage(@RequestParam MultipartFile file) { return service.importPackage(file); }
    /**
     * 导出指定技能版本及其资源，响应以 skill.zip 文件下载。
     * 接口映射：GET /api/skills/{id}/versions/{versionId}/export。
     *
     * @param id 技能标识
     * @param versionId 所属技能的版本标识
     * @return 以 skill.zip 下载的版本正文和资源字节
     */
    @GetMapping("/{id}/versions/{versionId}/export") public ResponseEntity<byte[]> exportPackage(@PathVariable long id, @PathVariable long versionId) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=skill.zip")
                .contentType(MediaType.APPLICATION_OCTET_STREAM).body(service.exportPackage(id, versionId));
    }
    /**
     * 查询技能配置的评估用例。
     * 接口映射：GET /api/skills/{id}/cases。该入口将请求参数交给 service.cases() 处理。
     *
     * @param id 技能标识
     * @return 技能调试用例视图列表
     */
    @GetMapping("/{id}/cases") public List<Map<String, Object>> cases(@PathVariable long id) { return service.cases(id); }
    /**
     * 为技能创建评估用例。
     * 接口映射：POST /api/skills/{id}/cases。该入口将请求参数交给 service.saveCase() 处理。
     *
     * @param id 技能标识
     * @param body 用例名称、输入和可选期望文本
     * @return 新建的调试用例视图
     */
    @PostMapping("/{id}/cases") public Map<String, Object> createCase(@PathVariable long id, @RequestBody JsonNode body) { return service.saveCase(id, null, body); }
    /**
     * 更新指定技能评估用例。
     * 接口映射：PUT /api/skills/{id}/cases/{caseId}。该入口将请求参数交给 service.saveCase() 处理。
     *
     * @param id 技能标识
     * @param caseId 所属技能的调试用例标识
     * @param body 要修改的用例名称、输入和期望文本
     * @return 更新后的调试用例视图
     */
    @PutMapping("/{id}/cases/{caseId}") public Map<String, Object> updateCase(@PathVariable long id, @PathVariable long caseId, @RequestBody JsonNode body) { return service.saveCase(id, caseId, body); }
    /**
     * 删除指定技能评估用例。
     * 接口映射：DELETE /api/skills/{id}/cases/{caseId}。该入口将请求参数交给 service.deleteCase() 处理。
     *
     * @param id 技能标识
     * @param caseId 所属技能的调试用例标识
     */
    @DeleteMapping("/{id}/cases/{caseId}") public void deleteCase(@PathVariable long id, @PathVariable long caseId) { service.deleteCase(id, caseId); }
    /**
     * 查询技能运行记录，可按技能标识筛选。
     * 接口映射：GET /api/skills/runs。该入口将请求参数交给 service.runs() 处理。
     *
     * @param skillId 可选技能标识；为空时查询当前租户可见的运行记录
     * @return 最近的技能运行记录，可按技能筛选
     */
    @GetMapping("/runs") public List<Map<String, Object>> runs(@RequestParam(required=false) Long skillId) { return service.runs(skillId); }
}
