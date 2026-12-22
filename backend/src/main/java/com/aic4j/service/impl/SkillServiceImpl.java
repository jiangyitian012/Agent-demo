package com.aic4j.service.impl;

import com.aic4j.entity.*;
import com.aic4j.mapper.*;
import com.aic4j.security.ConsoleContext;
import com.aic4j.security.ConsoleIdentity;
import com.aic4j.service.SkillService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** 管理技能版本及其资源；所有 Mapper 查询均由租户插件追加租户条件。 */
@Service
public class SkillServiceImpl implements SkillService {
    private static final int FILE_LIMIT = 2 * 1024 * 1024;
    private static final int PACKAGE_LIMIT = 10 * 1024 * 1024;
    private final SkillMapper skills;
    private final SkillVersionMapper versions;
    private final SkillAssetMapper assets;
    private final AgentSkillMapper bindings;
    private final AgentMapper agents;
    private final AgentPluginMapper plugins;
    private final AccessKeyMapper accessKeys;
    private final AccessSkillScopeMapper accessScopes;
    private final SkillRunMapper runs;
    private final SkillTestCaseMapper cases;
    private final SkillReviewMapper reviews;
    private final ObjectMapper json;
    private final SchemaRegistry schemas = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

    public SkillServiceImpl(SkillMapper skills, SkillVersionMapper versions, SkillAssetMapper assets,
            AgentSkillMapper bindings, AgentMapper agents, AgentPluginMapper plugins, AccessKeyMapper accessKeys, AccessSkillScopeMapper accessScopes,
            SkillRunMapper runs, SkillTestCaseMapper cases, SkillReviewMapper reviews, ObjectMapper json) {
        this.skills = skills; this.versions = versions; this.assets = assets; this.bindings = bindings;
        this.agents = agents; this.plugins = plugins; this.accessKeys = accessKeys; this.accessScopes = accessScopes;
        this.runs = runs; this.cases = cases; this.reviews = reviews; this.json = json;
    }

    public List<Map<String, Object>> list() {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (Skill item : skills.selectList(new QueryWrapper<Skill>().orderByDesc("updated_at").last("LIMIT 500"))) result.add(skillView(item));
        return result;
    }

    @Transactional
    public Map<String, Object> create(JsonNode body) {
        Skill item = new Skill();
        item.code = required(body, "code", 64);
        if (!item.code.matches("[a-z0-9]+(?:-[a-z0-9]+)*")) throw new IllegalArgumentException("技能编码只能使用小写字母、数字和连字符");
        if (skills.selectCount(new QueryWrapper<Skill>().eq("code", item.code)) > 0) throw new IllegalArgumentException("技能编码已存在");
        item.name = required(body, "name", 120); item.description = required(body, "description", 1024);
        item.category = optional(body, "category", 80, ""); item.enabled = true;
        item.createdAt = LocalDateTime.now(); item.updatedAt = item.createdAt; skills.insert(item);
        return skillView(item);
    }

    @Transactional
    public Map<String, Object> update(long id, JsonNode body) {
        Skill item = skill(id); item.name = required(body, "name", 120); item.description = required(body, "description", 1024);
        item.category = optional(body, "category", 80, "");
        if (body.has("enabled")) item.enabled = body.path("enabled").asBoolean(false);
        item.updatedAt = LocalDateTime.now(); skills.updateById(item); return skillView(item);
    }

    @Transactional
    public void disable(long id) {
        Skill item = skill(id); item.enabled = false; item.updatedAt = LocalDateTime.now(); skills.updateById(item);
    }

    public List<Map<String, Object>> versions(long id) {
        skill(id); List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (SkillVersion version : versions.selectList(new QueryWrapper<SkillVersion>().eq("skill_id", id).orderByDesc("id"))) result.add(versionView(version));
        return result;
    }

    @Transactional
    public Map<String, Object> createVersion(long id, JsonNode body) {
        Skill item = skill(id); SkillVersion version = new SkillVersion(); version.skillId = item.id;
        version.versionNo = required(body, "versionNo", 40);
        if (!version.versionNo.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,39}")) throw new IllegalArgumentException("版本号格式无效");
        if (versions.selectCount(new QueryWrapper<SkillVersion>().eq("skill_id", id).eq("version_no", version.versionNo)) > 0)
            throw new IllegalArgumentException("技能版本已存在");
        version.status = "DRAFT"; version.createdAt = LocalDateTime.now(); applyVersion(item, version, body);
        versions.insert(version);
        if (body.hasNonNull("cloneFromVersionId")) {
            long sourceId = positive(body, "cloneFromVersionId"); version(id, sourceId);
            for (SkillAsset asset : assets.selectList(new QueryWrapper<SkillAsset>().eq("version_id", sourceId).orderByAsc("id")))
                storeAsset(version.id, asset.filePath, asset.fileContent);
        }
        return versionView(version);
    }

    @Transactional
    public Map<String, Object> updateVersion(long id, long versionId, JsonNode body) {
        Skill item = skill(id); SkillVersion version = lockedVersion(id, versionId); requireDraft(version);
        applyVersion(item, version, body); versions.updateById(version); return versionView(version);
    }

    @Transactional
    public Map<String, Object> submit(long id, long versionId) {
        Skill item = skill(id); SkillVersion version = lockedVersion(id, versionId); requireDraft(version);
        validateMarkdown(item, version.markdown); parseSchema(version.inputSchemaJson); parseSchema(version.outputSchemaJson);
        version.status = "PENDING"; versions.updateById(version); review(id, versionId, "SUBMIT", ""); return versionView(version);
    }

    @Transactional
    public Map<String, Object> publish(long id, long versionId) {
        Skill item = skill(id); SkillVersion version = lockedVersion(id, versionId);
        if (!"PENDING".equals(version.status)) throw new IllegalArgumentException("请先提交技能版本审核");
        validateMarkdown(item, version.markdown); parseSchema(version.inputSchemaJson); parseSchema(version.outputSchemaJson);
        if (!Boolean.TRUE.equals(item.enabled)) throw new IllegalArgumentException("请先启用技能");
        version.status = "PUBLISHED"; version.publishedAt = LocalDateTime.now(); versions.updateById(version); review(id, versionId, "APPROVE", "");
        return versionView(version);
    }

    @Transactional
    public Map<String, Object> reject(long id, long versionId, JsonNode body) {
        SkillVersion version = lockedVersion(id, versionId);
        if (!"PENDING".equals(version.status)) throw new IllegalArgumentException("只有待审核版本可以驳回");
        String note = required(body, "note", 500); version.status = "DRAFT"; versions.updateById(version);
        review(id, versionId, "REJECT", note); return versionView(version);
    }

    public List<Map<String, Object>> reviews(long id, long versionId) {
        version(id, versionId); List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (SkillReview item : reviews.selectList(new QueryWrapper<SkillReview>().eq("version_id", versionId).orderByAsc("id")))
            result.add(Map.of("id", item.id, "operatorId", item.operatorId, "action", item.action, "note", item.note, "createdAt", item.createdAt));
        return result;
    }

    /** 只提示可疑模式，不把静态规则扫描结果当作安全保证。 */
    public Map<String, Object> scan(long id, long versionId) {
        SkillVersion item = version(id, versionId); List<Map<String, String>> findings = new ArrayList<Map<String, String>>();
        scanText("SKILL.md", item.markdown, findings);
        for (SkillAsset asset : assets.selectList(new QueryWrapper<SkillAsset>().eq("version_id", versionId))) {
            safePath(asset.filePath);
            if (asset.filePath.startsWith("scripts/") && !asset.filePath.endsWith(".py"))
                findings.add(Map.of("path", asset.filePath, "message", "当前沙箱只支持 Python 脚本"));
            if (asset.fileContent.length <= 32000 && (asset.filePath.endsWith(".py") || asset.filePath.endsWith(".md") || asset.filePath.endsWith(".txt")))
                scanText(asset.filePath, new String(asset.fileContent, StandardCharsets.UTF_8), findings);
        }
        return Map.of("findings", findings, "message", "静态扫描仅提供审核线索，不能保证内容安全");
    }

    private void scanText(String path, String text, List<Map<String, String>> findings) {
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        for (String token : List.of("ignore previous instructions", "ignore all previous", "忽略之前的指令", "忽略系统指令"))
            if (lower.contains(token)) { findings.add(Map.of("path", path, "message", "包含可能覆盖上级指令的内容，请人工审核")); break; }
        for (String token : List.of("subprocess", "os.system", "socket", "requests.", "urllib", "base64", "eval(", "exec("))
            if (lower.contains(token)) { findings.add(Map.of("path", path, "message", "包含动态执行、编码或网络相关代码，请人工审核")); break; }
    }

    private void review(long skillId, long versionId, String action, String note) {
        ConsoleIdentity actor = ConsoleContext.optional(); SkillReview item = new SkillReview();
        item.skillId = skillId; item.versionId = versionId; item.operatorId = actor == null ? 0L : actor.userId();
        item.action = action; item.note = note; item.createdAt = LocalDateTime.now(); reviews.insert(item);
    }

    @Transactional
    public Map<String, Object> offline(long id, long versionId) {
        SkillVersion version = lockedVersion(id, versionId);
        if (!"PUBLISHED".equals(version.status)) throw new IllegalArgumentException("只有已发布版本可下线");
        version.status = "OFFLINE"; versions.updateById(version); return versionView(version);
    }

    private void applyVersion(Skill skill, SkillVersion version, JsonNode body) {
        version.markdown = required(body, "markdown", 60000); validateMarkdown(skill, version.markdown);
        version.triggersJson = stringArray(body.path("triggers"), "触发词", 30, 100);
        version.toolIdsJson = stringArray(body.path("toolIds"), "工具编码", 20, 64);
        version.scriptsEnabled = body.path("scriptsEnabled").asBoolean(false);
        version.knowledgeMode = mode(body, "knowledgeMode"); version.memoryMode = mode(body, "memoryMode");
        version.inputSchemaJson = schema(body.path("inputSchema")); version.outputSchemaJson = schema(body.path("outputSchema"));
    }

    private void validateMarkdown(Skill skill, String markdown) {
        Map<?, ?> metadata = SkillMarkdown.metadata(markdown);
        if (!skill.code.equals(metadata.get("name"))) throw new IllegalArgumentException("SKILL.md 的 name 必须与技能编码一致");
    }

    private String mode(JsonNode body, String field) {
        String value = optional(body, field, 12, "INHERIT");
        if (!List.of("INHERIT", "REQUIRE", "OFF").contains(value)) throw new IllegalArgumentException("资源使用策略无效");
        return value;
    }

    private String stringArray(JsonNode node, String label, int maxItems, int maxLength) {
        if (node.isMissingNode() || node.isNull()) return "[]";
        if (!node.isArray() || node.size() > maxItems) throw new IllegalArgumentException(label + "格式无效");
        Set<String> values = new LinkedHashSet<String>();
        for (JsonNode value : node) {
            if (!value.isTextual() || value.asText().isBlank() || value.asText().length() > maxLength)
                throw new IllegalArgumentException(label + "格式无效");
            values.add(value.asText().trim());
        }
        try { return json.writeValueAsString(values); } catch (Exception error) { throw new IllegalArgumentException(label + "格式无效"); }
    }

    private String schema(JsonNode node) {
        if (node.isMissingNode() || node.isNull()) return "{}";
        if (!node.isObject() || node.toString().length() > 20000) throw new IllegalArgumentException("参数 Schema 必须是对象且不能超过 20000 字符");
        checkReferences(node, 0); parseSchema(node.toString()); return node.toString();
    }

    private void parseSchema(String value) {
        try { JsonNode node = json.readTree(value); checkReferences(node, 0); schemas.getSchema(node).initializeValidators(); }
        catch (IllegalArgumentException error) { throw error; }
        catch (Exception error) { throw new IllegalArgumentException("参数 Schema 无效"); }
    }

    private void checkReferences(JsonNode node, int depth) {
        if (depth > 16) throw new IllegalArgumentException("Schema 嵌套层级过深");
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                if (List.of("$ref", "$dynamicRef", "$recursiveRef", "$id").contains(field.getKey())
                        && (!field.getValue().isTextual() || !field.getValue().asText().startsWith("#")))
                    throw new IllegalArgumentException("Schema 不允许引用外部地址");
                checkReferences(field.getValue(), depth + 1);
            }
        } else if (node.isArray()) for (JsonNode item : node) checkReferences(item, depth + 1);
    }

    public List<Map<String, Object>> assets(long id, long versionId) {
        version(id, versionId); List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (SkillAsset asset : assets.selectList(new QueryWrapper<SkillAsset>()
                .select("id", "version_id", "file_path", "file_size").eq("version_id", versionId).orderByAsc("file_path")))
            result.add(Map.of("id", asset.id, "path", asset.filePath, "size", asset.fileSize));
        return result;
    }

    @Transactional
    public void uploadAsset(long id, long versionId, String path, MultipartFile file) {
        requireDraft(lockedVersion(id, versionId)); safePath(path);
        if (file == null || file.isEmpty() || file.getSize() > FILE_LIMIT) throw new IllegalArgumentException("资源文件大小应为 1 字节至 2 MB");
        try { storeAsset(versionId, path, file.getBytes()); }
        catch (IOException error) { throw new IllegalArgumentException("资源文件读取失败"); }
    }

    private void storeAsset(long versionId, String path, byte[] content) {
        safePath(path);
        List<SkillAsset> old = assets.selectList(new QueryWrapper<SkillAsset>().select("id", "file_path", "file_size").eq("version_id", versionId));
        long total = content.length;
        for (SkillAsset item : old) {
            if (path.equals(item.filePath)) throw new IllegalArgumentException("技能资源路径已存在");
            total += item.fileSize;
        }
        if (old.size() >= 100 || total > PACKAGE_LIMIT) throw new IllegalArgumentException("技能资源总数或大小超过限制");
        SkillAsset item = new SkillAsset(); item.versionId = versionId; item.filePath = path;
        item.fileContent = content; item.fileSize = (long) content.length; assets.insert(item);
    }

    @Transactional
    public void deleteAsset(long id, long versionId, long assetId) {
        requireDraft(lockedVersion(id, versionId)); SkillAsset item = assets.selectById(assetId);
        if (item == null || !item.versionId.equals(versionId)) throw new IllegalArgumentException("技能资源不存在");
        assets.deleteById(assetId);
    }

    /** 支持单独导入 Markdown 或在内存中解包 ZIP，不把上传路径写入服务端文件系统。 */
    @Transactional
    public Map<String, Object> importPackage(MultipartFile file) {
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("请选择非空的 Markdown 或 ZIP 文件");
        String filename = file.getOriginalFilename();
        String lowerName = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        boolean markdownFile = lowerName.endsWith(".md");
        if (!markdownFile && !lowerName.endsWith(".zip")) throw new IllegalArgumentException("仅支持 .md 或 .zip 格式的技能文件");
        if (markdownFile && file.getSize() > FILE_LIMIT) throw new IllegalArgumentException("Markdown 文件大小不能超过 2 MB");
        if (!markdownFile && file.getSize() > PACKAGE_LIMIT) throw new IllegalArgumentException("技能包大小不能超过 10 MB");
        Map<String, byte[]> files = new LinkedHashMap<String, byte[]>();
        if (markdownFile) {
            // 单文件沿用技能包的统一校验与草稿创建流程。
            try { files.put("SKILL.md", file.getBytes()); }
            catch (IOException error) { throw new IllegalArgumentException("读取 Markdown 文件失败"); }
        } else {
            int total = 0;
            try (ZipInputStream zip = new ZipInputStream(file.getInputStream(), StandardCharsets.UTF_8)) {
                ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    if (entry.isDirectory()) continue;
                    if (files.size() >= 101) throw new IllegalArgumentException("技能包文件数量超过限制");
                    String name = entry.getName();
                    if (name.startsWith("/") || name.contains("\\") || name.contains(":")) throw new IllegalArgumentException("技能包路径无效");
                    ByteArrayOutputStream buffer = new ByteArrayOutputStream(); byte[] block = new byte[8192]; int count;
                    while ((count = zip.read(block)) != -1) {
                        total += count;
                        if (buffer.size() + count > FILE_LIMIT || total > PACKAGE_LIMIT) throw new IllegalArgumentException("技能包展开后大小超过限制");
                        buffer.write(block, 0, count);
                    }
                    if (files.put(name, buffer.toByteArray()) != null) throw new IllegalArgumentException("技能包包含重复文件");
                }
            } catch (IOException error) { throw new IllegalArgumentException("技能包不是有效的 ZIP 文件"); }
        }
        String root = "";
        if (!files.containsKey("SKILL.md")) {
            for (String name : files.keySet()) if (name.endsWith("/SKILL.md") && name.indexOf('/') == name.lastIndexOf('/')) {
                if (!root.isEmpty()) throw new IllegalArgumentException("技能包只能包含一个 SKILL.md");
                root = name.substring(0, name.indexOf('/') + 1);
            }
        }
        byte[] source = files.get(root + "SKILL.md");
        if (source == null) throw new IllegalArgumentException("技能包缺少 SKILL.md");
        String markdown = new String(source, StandardCharsets.UTF_8); Map<?, ?> metadata = SkillMarkdown.metadata(markdown);
        String code = (String) metadata.get("name"), description = (String) metadata.get("description");
        if (!root.isEmpty() && !root.equals(code + "/")) throw new IllegalArgumentException("技能目录名须与 name 一致");
        ObjectNode skillBody = json.createObjectNode(); skillBody.put("code", code); skillBody.put("name", code); skillBody.put("description", description);
        Map<String, Object> created = create(skillBody); long id = ((Number) created.get("id")).longValue();
        ObjectNode draft = json.createObjectNode(); draft.put("versionNo", "1.0.0"); draft.put("markdown", markdown);
        Map<String, Object> createdVersion = createVersion(id, draft); long versionId = ((Number) createdVersion.get("id")).longValue();
        for (Map.Entry<String, byte[]> entry : files.entrySet()) {
            if (entry.getKey().equals(root + "SKILL.md")) continue;
            if (!entry.getKey().startsWith(root)) throw new IllegalArgumentException("技能包包含目录外文件");
            storeAsset(versionId, entry.getKey().substring(root.length()), entry.getValue());
        }
        return Map.of("skill", created, "version", createdVersion);
    }

    public byte[] exportPackage(long id, long versionId) {
        SkillVersion version = version(id, versionId); ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry("SKILL.md")); zip.write(version.markdown.getBytes(StandardCharsets.UTF_8)); zip.closeEntry();
            for (SkillAsset asset : assets.selectList(new QueryWrapper<SkillAsset>().eq("version_id", versionId).orderByAsc("file_path"))) {
                safePath(asset.filePath); zip.putNextEntry(new ZipEntry(asset.filePath)); zip.write(asset.fileContent); zip.closeEntry();
            }
        } catch (IOException error) { throw new IllegalStateException("技能包导出失败"); }
        return bytes.toByteArray();
    }

    /** 资源文件不允许绝对路径、路径穿越和非法目录。 */
    public static void safePath(String path) {
        if (path == null || path.length() > 500 || path.startsWith("/") || path.contains("\\") || path.contains(":"))
            throw new IllegalArgumentException("技能资源路径无效");
        String[] parts = path.split("/", -1);
        if (parts.length < 2 || !List.of("references", "assets", "scripts").contains(parts[0]))
            throw new IllegalArgumentException("资源须位于 references、assets 或 scripts 目录");
        for (String part : parts) {
            if (part.isBlank() || ".".equals(part) || "..".equals(part)) throw new IllegalArgumentException("技能资源路径无效");
            for (int index = 0; index < part.length(); index++)
                if (Character.isISOControl(part.charAt(index))) throw new IllegalArgumentException("技能资源路径无效");
        }
    }

    public List<Map<String, Object>> bindings(long agentId) {
        agent(agentId); List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (AgentSkill item : bindings.selectList(new QueryWrapper<AgentSkill>().eq("agent_id", agentId).orderByAsc("priority", "id")))
            result.add(bindingView(item));
        return result;
    }

    public List<Map<String, Object>> accessSkills(long accessKeyId) {
        AccessKey key = accessKey(accessKeyId); Set<Long> granted = new LinkedHashSet<Long>();
        for (AccessSkillScope item : accessScopes.selectList(new QueryWrapper<AccessSkillScope>().eq("access_key_id", accessKeyId))) granted.add(item.skillId);
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> item : bindings(key.agentId)) {
            Map<String, Object> row = new LinkedHashMap<String, Object>(item);
            row.put("granted", granted.contains(((Number) item.get("skillId")).longValue())); result.add(row);
        }
        return result;
    }

    @Transactional
    public void setAccessSkills(long accessKeyId, JsonNode body) {
        AccessKey key = accessKey(accessKeyId); JsonNode requested = body == null ? null : body.path("skillIds");
        if (requested == null || !requested.isArray() || requested.size() > 100) throw new IllegalArgumentException("技能授权列表无效");
        Set<Long> available = new LinkedHashSet<Long>();
        for (AgentSkill item : bindings.selectList(new QueryWrapper<AgentSkill>().eq("agent_id", key.agentId))) available.add(item.skillId);
        Set<Long> unique = new LinkedHashSet<Long>();
        for (JsonNode value : requested) {
            if (!value.canConvertToLong() || !available.contains(value.asLong()) || !unique.add(value.asLong()))
                throw new IllegalArgumentException("授权技能不存在、未挂载或重复");
        }
        accessScopes.delete(new QueryWrapper<AccessSkillScope>().eq("access_key_id", accessKeyId));
        for (Long id : unique) {
            AccessSkillScope scope = new AccessSkillScope(); scope.accessKeyId = accessKeyId;
            scope.skillId = id; scope.createdAt = LocalDateTime.now(); accessScopes.insert(scope);
        }
    }

    @Transactional
    public Map<String, Object> saveBinding(long agentId, Long bindingId, JsonNode body) {
        agent(agentId); long skillId = positive(body, "skillId"), versionId = positive(body, "versionId");
        Skill skill = skill(skillId); SkillVersion version = version(skillId, versionId);
        if (!Boolean.TRUE.equals(skill.enabled) || !"PUBLISHED".equals(version.status))
            throw new IllegalArgumentException("只能挂载已启用技能的已发布版本");
        Set<String> available = new LinkedHashSet<String>();
        for (AgentPlugin plugin : plugins.selectList(new QueryWrapper<AgentPlugin>().eq("agent_id", agentId).eq("enabled", true))) available.add(plugin.toolId);
        for (String tool : parseStrings(version.toolIdsJson)) if (!available.contains(tool))
            throw new IllegalArgumentException("智能体尚未启用技能所需工具：" + tool);
        AgentSkill item = bindingId == null ? new AgentSkill() : binding(agentId, bindingId);
        AgentSkill existing = bindings.selectOne(new QueryWrapper<AgentSkill>().eq("agent_id", agentId).eq("skill_id", skillId));
        if (existing != null && !existing.id.equals(bindingId)) throw new IllegalArgumentException("该技能已经挂载，请修改原挂载");
        item.agentId = agentId; item.skillId = skillId; item.versionId = versionId;
        item.triggerMode = optional(body, "triggerMode", 12, "AUTO");
        if (!List.of("AUTO", "EXPLICIT").contains(item.triggerMode)) throw new IllegalArgumentException("技能触发方式无效");
        item.priority = body.path("priority").asInt(100);
        if (item.priority < 0 || item.priority > 10000) throw new IllegalArgumentException("技能优先级应在 0 到 10000 之间");
        item.enabled = !body.has("enabled") || body.path("enabled").asBoolean(false); item.updatedAt = LocalDateTime.now();
        if (bindingId == null) { item.createdAt = item.updatedAt; bindings.insert(item); } else bindings.updateById(item);
        return bindingView(item);
    }

    @Transactional
    public void deleteBinding(long agentId, long bindingId) { agent(agentId); bindings.deleteById(binding(agentId, bindingId).id); }

    public List<Map<String, Object>> cases(long skillId) {
        skill(skillId); List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (SkillTestCase item : cases.selectList(new QueryWrapper<SkillTestCase>().eq("skill_id", skillId).orderByDesc("id"))) result.add(caseView(item));
        return result;
    }

    @Transactional
    public Map<String, Object> saveCase(long skillId, Long caseId, JsonNode body) {
        skill(skillId); SkillTestCase item = caseId == null ? new SkillTestCase() : skillCase(skillId, caseId);
        item.skillId = skillId; item.name = required(body, "name", 120); item.inputText = required(body, "inputText", 8000);
        item.expectedText = optional(body, "expectedText", 8000, ""); item.updatedAt = LocalDateTime.now();
        if (caseId == null) { item.createdAt = item.updatedAt; cases.insert(item); } else cases.updateById(item);
        return caseView(item);
    }

    @Transactional
    public void deleteCase(long skillId, long caseId) { skill(skillId); cases.deleteById(skillCase(skillId, caseId).id); }

    public List<Map<String, Object>> runs(Long skillId) {
        QueryWrapper<SkillRun> query = new QueryWrapper<SkillRun>();
        if (skillId != null) { skill(skillId); query.eq("skill_id", skillId); }
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (SkillRun item : runs.selectList(query.orderByDesc("id").last("LIMIT 200"))) {
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("id", item.id); row.put("agentId", item.agentId); row.put("skillId", item.skillId);
            row.put("versionId", item.versionId); row.put("triggerSource", item.triggerSource); row.put("status", item.status);
            row.put("detail", readJson(item.detailJson)); row.put("createdAt", item.createdAt); row.put("completedAt", item.completedAt);
            result.add(row);
        }
        return result;
    }

    private Map<String, Object> skillView(Skill item) {
        Map<String, Object> row = new LinkedHashMap<String, Object>(); row.put("id", item.id); row.put("code", item.code);
        row.put("name", item.name); row.put("description", item.description); row.put("category", item.category);
        row.put("enabled", item.enabled); row.put("createdAt", item.createdAt); row.put("updatedAt", item.updatedAt); return row;
    }

    private Map<String, Object> versionView(SkillVersion item) {
        Map<String, Object> row = new LinkedHashMap<String, Object>(); row.put("id", item.id); row.put("skillId", item.skillId);
        row.put("versionNo", item.versionNo); row.put("status", item.status); row.put("markdown", item.markdown);
        row.put("triggers", readJson(item.triggersJson)); row.put("toolIds", readJson(item.toolIdsJson));
        row.put("scriptsEnabled", item.scriptsEnabled);
        row.put("knowledgeMode", item.knowledgeMode); row.put("memoryMode", item.memoryMode);
        row.put("inputSchema", readJson(item.inputSchemaJson)); row.put("outputSchema", readJson(item.outputSchemaJson));
        row.put("createdAt", item.createdAt); row.put("publishedAt", item.publishedAt); return row;
    }

    private Map<String, Object> bindingView(AgentSkill item) {
        Skill skill = skills.selectById(item.skillId); SkillVersion version = versions.selectById(item.versionId);
        Map<String, Object> row = new LinkedHashMap<String, Object>(); row.put("id", item.id); row.put("agentId", item.agentId);
        row.put("skillId", item.skillId); row.put("versionId", item.versionId); row.put("triggerMode", item.triggerMode);
        row.put("priority", item.priority); row.put("enabled", item.enabled);
        row.put("skillName", skill == null ? "技能不存在" : skill.name); row.put("skillCode", skill == null ? "" : skill.code);
        row.put("versionNo", version == null ? "版本不存在" : version.versionNo); row.put("versionStatus", version == null ? "MISSING" : version.status);
        return row;
    }

    private Map<String, Object> caseView(SkillTestCase item) {
        return Map.of("id", item.id, "skillId", item.skillId, "name", item.name, "inputText", item.inputText,
                "expectedText", item.expectedText, "createdAt", item.createdAt, "updatedAt", item.updatedAt);
    }

    private Skill skill(long id) {
        Skill item = skills.selectById(id); if (item == null) throw new IllegalArgumentException("技能不存在"); return item;
    }
    private SkillVersion version(long skillId, long id) {
        skill(skillId); SkillVersion item = versions.selectById(id);
        if (item == null || !item.skillId.equals(skillId)) throw new IllegalArgumentException("技能版本不存在"); return item;
    }
    private SkillVersion lockedVersion(long skillId, long id) {
        skill(skillId); SkillVersion item = versions.selectOne(new QueryWrapper<SkillVersion>().eq("id", id).last("FOR UPDATE"));
        if (item == null || !item.skillId.equals(skillId)) throw new IllegalArgumentException("技能版本不存在"); return item;
    }
    private AgentSkill binding(long agentId, long id) {
        AgentSkill item = bindings.selectById(id);
        if (item == null || !item.agentId.equals(agentId)) throw new IllegalArgumentException("技能挂载不存在"); return item;
    }
    private SkillTestCase skillCase(long skillId, long id) {
        SkillTestCase item = cases.selectById(id);
        if (item == null || !item.skillId.equals(skillId)) throw new IllegalArgumentException("技能测试用例不存在"); return item;
    }
    private void agent(long id) { if (agents.selectById(id) == null) throw new IllegalArgumentException("智能体不存在"); }
    private AccessKey accessKey(long id) {
        AccessKey key = accessKeys.selectById(id);
        if (key == null || !Boolean.TRUE.equals(key.enabled)) throw new IllegalArgumentException("接入凭据不存在或已停用");
        return key;
    }
    private void requireDraft(SkillVersion version) { if (!"DRAFT".equals(version.status)) throw new IllegalArgumentException("已发布或下线版本不可修改，请新建版本"); }
    private String required(JsonNode body, String field, int limit) {
        if (body == null || !body.path(field).isTextual() || body.path(field).asText().isBlank() || body.path(field).asText().length() > limit)
            throw new IllegalArgumentException(field + " 不能为空且不能超过 " + limit + " 字符");
        return body.path(field).asText();
    }
    private String optional(JsonNode body, String field, int limit, String fallback) {
        if (body == null || body.path(field).isMissingNode() || body.path(field).isNull()) return fallback;
        if (!body.path(field).isTextual() || body.path(field).asText().length() > limit) throw new IllegalArgumentException(field + " 格式无效");
        return body.path(field).asText();
    }
    private long positive(JsonNode body, String field) {
        if (body == null || !body.path(field).canConvertToLong() || body.path(field).asLong() <= 0) throw new IllegalArgumentException(field + " 无效");
        return body.path(field).asLong();
    }
    private JsonNode readJson(String value) {
        try { return json.readTree(value); } catch (Exception error) { throw new IllegalStateException("技能配置读取失败"); }
    }
    private List<String> parseStrings(String value) {
        List<String> result = new ArrayList<String>(); JsonNode node = readJson(value);
        for (JsonNode item : node) result.add(item.asText()); return result;
    }
}
