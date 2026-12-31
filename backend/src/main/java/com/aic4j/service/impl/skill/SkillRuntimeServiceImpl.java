package com.aic4j.service.impl.skill;

import com.aic4j.entity.*;
import com.aic4j.mapper.*;
import com.aic4j.security.TenantContext;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.service.SkillRuntimeService;
import com.aic4j.service.PermissionService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 技能运行服务：按租户、智能体挂载和第三方凭据筛选已发布的技能版本。
 * 负责创建运行记录、运行前重新授权，以及按版本配置加载技能说明、资源和输入输出约束。
 */
@Service
public class SkillRuntimeServiceImpl implements SkillRuntimeService {
    private final SkillMapper skills;
    private final SkillVersionMapper versions;
    private final SkillAssetMapper assets;
    private final AgentSkillMapper bindings;
    private final AccessSkillScopeMapper scopes;
    private final AccessKeyMapper accessKeys;
    private final SkillRunMapper runs;
    private final PermissionService permissions;
    private final ObjectMapper json;
    private final SchemaRegistry schemas = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

    /**
     * 注入技能版本、资源、挂载、第三方授权、运行记录及权限检查依赖。
     * @param skills 技能库基础信息表，按租户保存可复用技能对应的数据访问接口。
     * @param versions 技能版本表，保存操作说明、触发条件、资源策略和工具授权对应的数据访问接口。
     * @param assets 技能包资源表，保存参考资料、模板和脚本文件对应的数据访问接口。
     * @param bindings 智能体技能挂载表，控制技能版本、触发方式和优先级对应的数据访问接口。
     * @param scopes 第三方凭据与技能的授权关系；没有记录时不得使用该技能对应的数据访问接口。
     * @param accessKeys 第三方接入凭据表，仅保存令牌哈希和展示前缀对应的数据访问接口。
     * @param runs 技能运行审计表，记录命中版本、授权主体摘要和运行结果对应的数据访问接口。
     * @param permissions 计算角色、租户授权与有效权限的服务。
     * @param json 处理 JSON 序列化和解析的工具。
     */
    public SkillRuntimeServiceImpl(SkillMapper skills, SkillVersionMapper versions, SkillAssetMapper assets,
            AgentSkillMapper bindings, AccessSkillScopeMapper scopes, AccessKeyMapper accessKeys,
            SkillRunMapper runs, PermissionService permissions, ObjectMapper json) {
        this.skills = skills; this.versions = versions; this.assets = assets; this.bindings = bindings;
        this.scopes = scopes; this.accessKeys = accessKeys; this.runs = runs; this.permissions = permissions; this.json = json;
    }

    /**
     * 技能候选：同时保存智能体挂载、技能基本信息和该挂载固定的版本。
     *
     * @param binding 智能体与技能版本的挂载关系
     * @param skill 技能基础信息
     * @param version 挂载中指定的技能版本
     */
    private record Candidate(AgentSkill binding, Skill skill, SkillVersion version) {}

    /**
     * 选择调用方显式指定的技能，校验版本和凭据授权，并创建本次技能运行记录。
     *
     * @param agentId 当前智能体标识
     * @param accessKeyId 第三方接入凭据标识；0 表示管理端会话
     * @param subjectId 当前实体标识，用于生成运行记录中的主体摘要
     * @param message 当前用户消息
     * @param requestedCode 显式指定的技能编码
     * @param requestedVersion 可选的技能版本号，必须与智能体挂载版本一致
     * @param provider 当前对话使用的模型服务商
     * @param model 当前对话使用的模型标识
     * @return 技能、版本、资源策略和运行标识；未指定技能时为空映射
     */
    public Map<String, Object> select(long agentId, long accessKeyId, String subjectId, String message,
            String requestedCode, String requestedVersion, String provider, String model) {
        return selectInternal(agentId, accessKeyId, subjectId, message, requestedCode, requestedVersion, provider, model, false);
    }

    /**
     * 选择语义规划器提出的技能，并要求该技能挂载允许 AUTO 自动触发。
     *
     * @param agentId 当前智能体标识
     * @param accessKeyId 第三方接入凭据标识；0 表示管理端会话
     * @param subjectId 当前实体标识
     * @param message 当前用户消息
     * @param code 规划器选中的技能编码
     * @param provider 当前模型服务商
     * @param model 当前模型标识
     * @return 通过授权的技能、版本及运行信息
     */
    public Map<String, Object> selectPlanned(long agentId, long accessKeyId, String subjectId, String message,
            String code, String provider, String model) {
        return selectInternal(agentId, accessKeyId, subjectId, message, code, null, provider, model, true);
    }

    /**
     * 为语义规划器构建技能目录，只暴露已发布、允许自动触发且在当前授权范围内的候选。
     * 目录包含名称、用途和触发示例，不包含技能正文。
     *
     * @param agentId 当前智能体标识
     * @param accessKeyId 第三方凭据标识；0 使用管理端成员权限，负数表示当前入口未授权技能
     * @return 可自动触发的技能简介列表
     * @throws SecurityException 第三方凭据无效、已停用或不属于当前智能体时抛出
     */
    public List<Map<String, String>> planningDirectory(long agentId, long accessKeyId) {
        if (accessKeyId < 0) return List.of();
        ConsoleIdentity actor = ConsoleContext.optional();
        if (accessKeyId == 0) {
            if (actor == null) return List.of();
            java.util.Set<String> granted = permissions.effective(actor);
            if (!granted.contains("tenant.skills.run") || !granted.contains("tenant.skills.read")) return List.of();
        } else {
            AccessKey key = accessKeys.selectById(accessKeyId);
            if (key == null || !Boolean.TRUE.equals(key.enabled) || !key.agentId.equals(agentId))
                throw new SecurityException("第三方凭据未授权当前智能体");
        }
        List<Map<String, String>> result = new ArrayList<Map<String, String>>();
        for (Candidate item : candidates(agentId, accessKeyId)) {
            if (!"AUTO".equals(item.binding().triggerMode)) continue;
            Object metadata = SkillMarkdown.metadata(item.version().markdown).get("description");
            String description = metadata == null ? item.skill().description : String.valueOf(metadata);
            result.add(Map.of("code", item.skill().code, "name", bounded(item.skill().name, 120),
                    "description", bounded(description, 500),
                    "examples", bounded(String.join("、", strings(item.version().triggersJson)), 500)));
        }
        return result;
    }

    /**
     * 对规划目录中的名称、描述或示例文本限长；null 转为空字符串。
     *
     * @param value 可为空的原始文本
     * @param length 最大字符数
     * @return 截取后的文本或空字符串
     */
    private String bounded(String value, int length) {
        if (value == null) return "";
        return value.length() <= length ? value : value.substring(0, length);
    }

    /**
     * 在已授权候选中定位指定技能，验证显式版本或自动触发条件后创建 RUNNING 记录。
     * 无请求编码时返回空映射；指定的技能不在授权候选中时抛出异常。
     *
     * @param agentId 当前智能体标识
     * @param accessKeyId 第三方凭据标识；0 表示管理端，负数表示当前入口未授权技能
     * @param subjectId 当前实体标识，用于记录主体摘要
     * @param message 当前用户消息，保留给统一选择接口
     * @param requestedCode 请求或规划器选择的技能编码
     * @param requestedVersion 可选的显式版本号
     * @param provider 当前模型服务商，保留给统一选择接口
     * @param model 当前模型标识，保留给统一选择接口
     * @param planned 是否由规划器自动选择；为 true 时必须允许 AUTO 触发
     * @return 技能版本、资源策略、资源路径及运行标识；未指定技能时为空映射
     * @throws SecurityException 凭据无效、技能未授权或版本不匹配时抛出
     */
    private Map<String, Object> selectInternal(long agentId, long accessKeyId, String subjectId, String message,
            String requestedCode, String requestedVersion, String provider, String model, boolean planned) {
        if (accessKeyId < 0) {
            if (requestedCode != null && !requestedCode.isBlank()) throw new SecurityException("当前接入方式尚未授权技能");
            return Map.of();
        }
        if (accessKeyId == 0 && ConsoleContext.optional() == null) {
            if (requestedCode != null && !requestedCode.isBlank()) throw new SecurityException("管理端技能调用需要有效会话");
            return Map.of();
        }
        if (accessKeyId > 0) {
            AccessKey key = accessKeys.selectById(accessKeyId);
            if (key == null || !Boolean.TRUE.equals(key.enabled) || !key.agentId.equals(agentId))
                throw new SecurityException("第三方凭据未授权当前智能体");
        }
        // 候选同时满足智能体启用挂载、技能启用、版本已发布和凭据授权。
        List<Candidate> candidates = candidates(agentId, accessKeyId);
        Candidate selected = null; String source = "";
        if (requestedCode != null && !requestedCode.isBlank()) {
            for (Candidate item : candidates) if (requestedCode.equals(item.skill().code)) { selected = item; break; }
            if (selected == null) throw new SecurityException("技能不存在、未发布或未获此凭据授权");
            if (planned && !"AUTO".equals(selected.binding().triggerMode))
                throw new SecurityException("技能未允许自动触发");
            if (requestedVersion != null && !requestedVersion.isBlank() && !requestedVersion.equals(selected.version().versionNo))
                throw new SecurityException("请求的技能版本与智能体授权的版本不一致");
            source = planned ? "MODEL" : "EXPLICIT";
        }
        if (selected == null) return Map.of();
        // 记录本次技能和固定版本；主体只保存摘要，执行期间仍会重新检查授权。
        SkillRun run = new SkillRun(); run.agentId = agentId; run.skillId = selected.skill().id;
        run.versionId = selected.version().id; run.accessKeyId = accessKeyId == 0 ? null : accessKeyId;
        run.subjectHash = hash(TenantContext.require() + ":" + subjectId); run.triggerSource = source;
        run.status = "RUNNING"; run.createdAt = LocalDateTime.now();
        run.detailJson = write(Map.of("skillCode", selected.skill().code, "version", selected.version().versionNo, "source", source));
        runs.insert(run);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("runId", run.id); result.put("skillId", run.skillId); result.put("versionId", run.versionId);
        result.put("code", selected.skill().code); result.put("name", selected.skill().name);
        result.put("version", selected.version().versionNo); result.put("source", source);
        result.put("markdown", selected.version().markdown); result.put("knowledgeMode", selected.version().knowledgeMode);
        result.put("memoryMode", selected.version().memoryMode); result.put("toolIds", strings(selected.version().toolIdsJson));
        List<String> paths = new ArrayList<String>();
        for (SkillAsset asset : assets.selectList(new QueryWrapper<SkillAsset>().select("id", "file_path").eq("version_id", run.versionId).orderByAsc("file_path"))) paths.add(asset.filePath);
        result.put("resourcePaths", paths);
        return result;
    }

    /**
     * 读取智能体启用的技能挂载，筛掉技能已停用、版本未发布或不在第三方凭据范围内的记录。
     *
     * @param agentId 当前智能体标识
     * @param accessKeyId 第三方凭据标识；大于 0 时还需检查技能授权范围
     * @return 按优先级和挂载标识排序的有效候选，最多读取 100 个挂载
     */
    private List<Candidate> candidates(long agentId, long accessKeyId) {
        List<Candidate> result = new ArrayList<Candidate>();
        for (AgentSkill binding : bindings.selectList(new QueryWrapper<AgentSkill>().eq("agent_id", agentId)
                .eq("enabled", true).orderByAsc("priority", "id").last("LIMIT 100"))) {
            Skill skill = skills.selectById(binding.skillId); SkillVersion version = versions.selectById(binding.versionId);
            if (skill == null || !Boolean.TRUE.equals(skill.enabled) || version == null || !skill.id.equals(version.skillId)
                    || !"PUBLISHED".equals(version.status)) continue;
            if (accessKeyId > 0 && scopes.selectCount(new QueryWrapper<AccessSkillScope>().eq("access_key_id", accessKeyId).eq("skill_id", skill.id)) == 0) continue;
            result.add(new Candidate(binding, skill, version));
        }
        return result;
    }

    /**
     * 在技能执行或读取资源前，重新核验运行记录对应的技能、发布版本、智能体挂载和凭据授权。
     *
     * @param runId 技能运行记录标识
     * @param agentId 当前智能体标识
     * @throws SecurityException 技能、版本、挂载或第三方凭据已失效时抛出
     */
    public void authorize(long runId, long agentId) {
        SkillRun run = run(runId, agentId);
        Skill skill = skills.selectById(run.skillId); SkillVersion version = versions.selectById(run.versionId);
        if (skill == null || !Boolean.TRUE.equals(skill.enabled) || version == null || !"PUBLISHED".equals(version.status)
                || !skill.id.equals(version.skillId)) throw new SecurityException("技能或版本已停用");
        AgentSkill binding = bindings.selectOne(new QueryWrapper<AgentSkill>().eq("agent_id", agentId).eq("skill_id", skill.id));
        if (binding == null || !Boolean.TRUE.equals(binding.enabled) || !version.id.equals(binding.versionId))
            throw new SecurityException("智能体技能授权已变更");
        if (run.accessKeyId != null) {
            AccessKey key = accessKeys.selectById(run.accessKeyId);
            if (key == null || !Boolean.TRUE.equals(key.enabled) || !key.agentId.equals(agentId)
                    || scopes.selectCount(new QueryWrapper<AccessSkillScope>().eq("access_key_id", key.id).eq("skill_id", skill.id)) == 0)
                throw new SecurityException("第三方凭据的技能授权已撤销");
        } else {
            ConsoleIdentity actor = ConsoleContext.optional();
            if (actor == null || actor.subjectTenantId() != TenantContext.require())
                throw new SecurityException("管理端技能执行权限已撤销");
            java.util.Set<String> granted = permissions.effective(actor);
            if (!granted.contains("tenant.skills.run") || !granted.contains("tenant.skills.read"))
                throw new SecurityException("管理端技能执行权限已撤销");
        }
    }

    /**
     * 结束仍处于 RUNNING 的技能运行记录，保存最多 500 字符的说明和完成时间。
     * 记录不存在或已经结束时直接返回。
     *
     * @param runId 技能运行记录标识
     * @param success true 标记 SUCCESS，false 标记 FAILED
     * @param detail 可为空的运行结果或错误说明
     */
    public void finish(long runId, boolean success, String detail) {
        SkillRun item = runs.selectById(runId); if (item == null || !"RUNNING".equals(item.status)) return;
        Map<String, Object> result = detail(item);
        result.put("message", detail == null ? "" : detail.substring(0, Math.min(500, detail.length())));
        item.detailJson = write(result); item.status = success ? "SUCCESS" : "FAILED";
        item.completedAt = LocalDateTime.now(); runs.updateById(item);
    }

    /**
     * 重新检查技能授权后，向运行记录追加一个步骤；最多保留 30 个步骤。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @param type 步骤类型
     * @param name 步骤名称
     * @param status 步骤状态
     */
    public void recordStep(long runId, long agentId, String type, String name, String status) {
        authorize(runId, agentId); SkillRun item = run(runId, agentId);
        Map<String, Object> data = detail(item); Object original = data.get("steps");
        List<Object> steps = new ArrayList<Object>(); if (original instanceof List<?>) steps.addAll((List<?>) original);
        if (steps.size() >= 30) throw new IllegalStateException("技能运行步骤超过限制");
        steps.add(Map.of("type", type, "name", name, "status", status)); data.put("steps", steps);
        item.detailJson = write(data); runs.updateById(item);
    }

    /**
     * 重新检查运行授权后读取该次运行对应版本的 SKILL.md 指令。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @return 技能版本的 Markdown 正文
     */
    public String instructions(long runId, long agentId) {
        authorize(runId, agentId); SkillRun run = run(runId, agentId); return versions.selectById(run.versionId).markdown;
    }

    /**
     * 解析运行记录中的详情 JSON，供追加步骤或结束状态使用。
     *
     * @param item 技能运行记录
     * @return 运行详情字段映射
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> detail(SkillRun item) {
        try { return json.readValue(item.detailJson, LinkedHashMap.class); }
        catch (Exception error) { throw new IllegalStateException("技能运行记录格式无效"); }
    }

    /**
     * 重新检查运行授权和安全路径后，读取该版本不超过 32000 字节的 UTF-8 文本资源。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @param path 技能包内资源相对路径
     * @return 解码后的资源文本
     */
    public String readResource(long runId, long agentId, String path) {
        authorize(runId, agentId); SkillServiceImpl.safePath(path);
        SkillRun run = run(runId, agentId);
        SkillAsset asset = assets.selectOne(new QueryWrapper<SkillAsset>().eq("version_id", run.versionId).eq("file_path", path));
        if (asset == null || asset.fileContent.length > 32000) throw new IllegalArgumentException("技能资源不存在或超过 32000 字节");
        try { return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(asset.fileContent)).toString(); }
        catch (Exception error) { throw new IllegalArgumentException("技能资源不是 UTF-8 文本"); }
    }

    /**
     * 重新检查运行授权后，读取技能版本声明可用的工具标识列表。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @return 版本配置中的工具标识列表
     */
    public List<String> allowedTools(long runId, long agentId) {
        authorize(runId, agentId); SkillRun run = run(runId, agentId);
        return strings(versions.selectById(run.versionId).toolIdsJson);
    }

    /**
     * 重新检查运行授权后，读取版本是否启用了脚本能力。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @return 该版本允许使用脚本时为 true
     */
    public boolean scriptsEnabled(long runId, long agentId) {
        authorize(runId, agentId); return Boolean.TRUE.equals(versions.selectById(run(runId, agentId).versionId).scriptsEnabled);
    }

    /**
     * 检查脚本能力和路径后读取 scripts 目录下的 Python 文本资源。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @param path scripts 目录下以 .py 结尾的相对路径
     * @return UTF-8 脚本内容
     */
    public String script(long runId, long agentId, String path) {
        if (!scriptsEnabled(runId, agentId)) throw new SecurityException("当前技能版本未授权执行脚本");
        if (path == null || !path.startsWith("scripts/") || !path.endsWith(".py")) throw new IllegalArgumentException("只支持 scripts 目录下的 Python 脚本");
        return readResource(runId, agentId, path);
    }

    /**
     * 重新检查授权，并依据版本输入 Schema 校验不超过 32000 字符的 JSON 对象。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @param input 技能输入；null 按空对象处理
     */
    public void validateInput(long runId, long agentId, Object input) {
        authorize(runId, agentId); SkillVersion version = versions.selectById(run(runId, agentId).versionId);
        try {
            JsonNode value = json.valueToTree(input == null ? Map.of() : input);
            if (!value.isObject() || value.toString().length() > 32000) throw new IllegalArgumentException("技能输入参数须为不超过 32000 字符的对象");
            if (!schemas.getSchema(json.readTree(version.inputSchemaJson)).validate(value).isEmpty()) throw new IllegalArgumentException("技能输入参数不符合 Schema");
        } catch (IllegalArgumentException error) { throw error; }
        catch (Exception error) { throw new IllegalStateException("技能输入 Schema 校验失败"); }
    }

    /**
     * 重新检查授权，并在输出 Schema 非空对象时解析和校验技能输出 JSON。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @param output 待校验的模型输出文本
     */
    public void validateOutput(long runId, long agentId, String output) {
        authorize(runId, agentId); String schema = outputSchema(runId, agentId);
        if ("{}".equals(schema.trim())) return;
        try {
            JsonNode value = json.readTree(output);
            if (!schemas.getSchema(json.readTree(schema)).validate(value).isEmpty()) throw new IllegalArgumentException("技能输出不符合 Schema");
        } catch (IllegalArgumentException error) { throw error; }
        catch (Exception error) { throw new IllegalArgumentException("技能输出不是有效 JSON 或不符合 Schema"); }
    }

    /**
     * 重新检查运行授权后读取技能版本的输出 Schema。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @return 输出 Schema 的 JSON 文本
     */
    public String outputSchema(long runId, long agentId) {
        authorize(runId, agentId); return versions.selectById(run(runId, agentId).versionId).outputSchemaJson;
    }

    /**
     * 读取技能运行记录并检查它属于指定智能体。
     *
     * @param runId 技能运行记录标识
     * @param agentId 所属智能体标识
     * @return 归属校验通过的运行记录
     */
    private SkillRun run(long runId, long agentId) {
        SkillRun item = runs.selectById(runId);
        if (item == null || !item.agentId.equals(agentId)) throw new SecurityException("技能运行记录不存在"); return item;
    }
    /**
     * 将技能配置中的 JSON 数组读取为字符串列表。
     *
     * @param value 存储的 JSON 数组文本
     * @return 按原顺序排列的字符串列表
     */
    private List<String> strings(String value) {
        try { List<String> result = new ArrayList<String>(); for (JsonNode item : json.readTree(value)) result.add(item.asText()); return result; }
        catch (Exception error) { throw new IllegalStateException("技能配置格式无效"); }
    }
    /**
     * 将技能运行详情序列化为 JSON，用于保存步骤和结果。
     *
     * @param value 可序列化的运行详情对象
     * @return JSON 文本
     */
    private String write(Object value) {
        try { return json.writeValueAsString(value); } catch (Exception error) { throw new IllegalStateException("技能数据序列化失败"); }
    }
    /**
     * 为技能运行记录中的主体标识计算稳定摘要。
     *
     * @param value 待摘要的主体标识
     * @return SHA-256 十六进制摘要
     */
    private String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception error) { throw new IllegalStateException("技能审计初始化失败"); }
    }
}
