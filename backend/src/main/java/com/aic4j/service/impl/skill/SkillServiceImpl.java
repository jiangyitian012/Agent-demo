package com.aic4j.service.impl.skill;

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

/**
 * 技能库管理服务：维护技能、版本、审核、资源文件、智能体挂载及第三方授权。
 * 版本按草稿、待审核、已发布和下线状态管理；数据访问通过租户插件限定当前租户。
 */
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

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param skills 技能库基础信息表，按租户保存可复用技能对应的数据访问接口。
     * @param versions 技能版本表，保存操作说明、触发条件、资源策略和工具授权对应的数据访问接口。
     * @param assets 技能包资源表，保存参考资料、模板和脚本文件对应的数据访问接口。
     * @param bindings 智能体技能挂载表，控制技能版本、触发方式和优先级对应的数据访问接口。
     * @param agents 智能体配置表，保存模型、提示词、知识库和记忆库绑定对应的数据访问接口。
     * @param plugins 智能体自定义工具挂载配置表对应的数据访问接口。
     * @param accessKeys 第三方接入凭据表，仅保存令牌哈希和展示前缀对应的数据访问接口。
     * @param accessScopes 第三方凭据与技能的授权关系；没有记录时不得使用该技能对应的数据访问接口。
     * @param runs 技能运行审计表，记录命中版本、授权主体摘要和运行结果对应的数据访问接口。
     * @param cases 技能测试用例表，供调试和回归评估使用对应的数据访问接口。
     * @param reviews 技能版本审核记录表，保存提交、通过和驳回的操作轨迹对应的数据访问接口。
     * @param json 处理 JSON 序列化和解析的工具。
     */
    public SkillServiceImpl(SkillMapper skills, SkillVersionMapper versions, SkillAssetMapper assets,
            AgentSkillMapper bindings, AgentMapper agents, AgentPluginMapper plugins, AccessKeyMapper accessKeys, AccessSkillScopeMapper accessScopes,
            SkillRunMapper runs, SkillTestCaseMapper cases, SkillReviewMapper reviews, ObjectMapper json) {
        this.skills = skills; this.versions = versions; this.assets = assets; this.bindings = bindings;
        this.agents = agents; this.plugins = plugins; this.accessKeys = accessKeys; this.accessScopes = accessScopes;
        this.runs = runs; this.cases = cases; this.reviews = reviews; this.json = json;
    }

    /**
     * 查询当前租户的技能，按更新时间倒序读取最多 500 条。
     *
     * @return 技能基础信息视图列表
     */
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (Skill item : skills.selectList(new QueryWrapper<Skill>().orderByDesc("updated_at").last("LIMIT 500"))) result.add(skillView(item));
        return result;
    }

    /**
     * 创建技能基础信息，校验编码格式及当前租户内编码唯一性。
     *
     * @param body 包含 code、name、description 和可选 category 的请求数据
     * @return 创建后的技能视图
     * @throws IllegalArgumentException 必填字段、编码格式或唯一性检查不通过时抛出
     */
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

    /**
     * 更新技能名称、描述、分类及可选启用状态；技能编码在此方法中不修改。
     *
     * @param id 技能标识
     * @param body 包含新名称、描述和可选分类、启用状态的请求数据
     * @return 更新后的技能视图
     */
    @Transactional
    public Map<String, Object> update(long id, JsonNode body) {
        Skill item = skill(id); item.name = required(body, "name", 120); item.description = required(body, "description", 1024);
        item.category = optional(body, "category", 80, "");
        if (body.has("enabled")) item.enabled = body.path("enabled").asBoolean(false);
        item.updatedAt = LocalDateTime.now(); skills.updateById(item); return skillView(item);
    }

    /**
     * 停用技能并更新时间；已有版本和运行记录保留。
     *
     * @param id 要停用的技能标识
     */
    @Transactional
    public void disable(long id) {
        Skill item = skill(id); item.enabled = false; item.updatedAt = LocalDateTime.now(); skills.updateById(item);
    }

    /**
     * 查询指定技能的版本，按版本记录标识倒序返回。
     *
     * @param id 技能标识
     * @return 技能版本视图列表
     */
    public List<Map<String, Object>> versions(long id) {
        skill(id); List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (SkillVersion version : versions.selectList(new QueryWrapper<SkillVersion>().eq("skill_id", id).orderByDesc("id"))) result.add(versionView(version));
        return result;
    }

    /**
     * 创建 DRAFT 技能版本，校验版本号，并按请求可选复制同一技能已有版本的资源文件。
     *
     * @param id 所属技能标识
     * @param body 包含版本号、正文、资源策略及可选 cloneFromVersionId 的请求
     * @return 新建的技能版本视图
     * @throws IllegalArgumentException 版本号无效或在该技能内重复时抛出
     */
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

    /**
     * 更新草稿状态的技能版本；版本行先加锁，再校验正文和配置。
     *
     * @param id 所属技能标识
     * @param versionId 要更新的草稿版本标识
     * @param body 版本正文、触发示例、资源策略与输入输出结构等配置
     * @return 更新后的版本视图
     * @throws IllegalArgumentException 版本不属于技能或不是草稿时抛出
     */
    @Transactional
    public Map<String, Object> updateVersion(long id, long versionId, JsonNode body) {
        Skill item = skill(id); SkillVersion version = lockedVersion(id, versionId); requireDraft(version);
        applyVersion(item, version, body); versions.updateById(version); return versionView(version);
    }

    /**
     * 将草稿技能版本提交审核：校验 SKILL.md 正文和输入输出 Schema，状态改为 PENDING。
     *
     * @param id 所属技能标识
     * @param versionId 待提交的草稿版本标识
     * @return 提交后的版本视图
     */
    @Transactional
    public Map<String, Object> submit(long id, long versionId) {
        Skill item = skill(id); SkillVersion version = lockedVersion(id, versionId); requireDraft(version);
        validateMarkdown(item, version.markdown); parseSchema(version.inputSchemaJson); parseSchema(version.outputSchemaJson);
        version.status = "PENDING"; versions.updateById(version); review(id, versionId, "SUBMIT", ""); return versionView(version);
    }

    /**
     * 审核并发布待审核的技能版本，校验正文、Schema 和技能启用状态后记录 APPROVE 审核。
     *
     * @param id 所属技能标识
     * @param versionId 待审核版本标识
     * @return 状态为 PUBLISHED 的版本视图
     * @throws IllegalArgumentException 版本未提交审核或技能已停用时抛出
     */
    @Transactional
    public Map<String, Object> publish(long id, long versionId) {
        Skill item = skill(id); SkillVersion version = lockedVersion(id, versionId);
        if (!"PENDING".equals(version.status)) throw new IllegalArgumentException("请先提交技能版本审核");
        validateMarkdown(item, version.markdown); parseSchema(version.inputSchemaJson); parseSchema(version.outputSchemaJson);
        if (!Boolean.TRUE.equals(item.enabled)) throw new IllegalArgumentException("请先启用技能");
        version.status = "PUBLISHED"; version.publishedAt = LocalDateTime.now(); versions.updateById(version); review(id, versionId, "APPROVE", "");
        return versionView(version);
    }

    /**
     * 驳回待审核版本并退回 DRAFT，记录审核人和必填驳回原因。
     *
     * @param id 所属技能标识
     * @param versionId 待审核版本标识
     * @param body 包含驳回原因 note 的请求数据
     * @return 退回草稿后的版本视图
     * @throws IllegalArgumentException 版本不是待审核状态或缺少驳回原因时抛出
     */
    @Transactional
    public Map<String, Object> reject(long id, long versionId, JsonNode body) {
        SkillVersion version = lockedVersion(id, versionId);
        if (!"PENDING".equals(version.status)) throw new IllegalArgumentException("只有待审核版本可以驳回");
        String note = required(body, "note", 500); version.status = "DRAFT"; versions.updateById(version);
        review(id, versionId, "REJECT", note); return versionView(version);
    }

    /**
     * 校验版本归属后按记录顺序查询其提交、通过或驳回等审核历史。
     *
     * @param id 所属技能标识
     * @param versionId 技能版本标识
     * @return 包含操作人、动作、说明和时间的审核记录
     */
    public List<Map<String, Object>> reviews(long id, long versionId) {
        version(id, versionId); List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (SkillReview item : reviews.selectList(new QueryWrapper<SkillReview>().eq("version_id", versionId).orderByAsc("id")))
            result.add(Map.of("id", item.id, "operatorId", item.operatorId, "action", item.action, "note", item.note, "createdAt", item.createdAt));
        return result;
    }

    /**
     * 检查技能正文和部分文本资源中的可疑关键词，并提示不支持的脚本扩展名。
     * 静态扫描只提供人工审核线索，不能保证技能内容安全。
     *
     * @param id 所属技能标识
     * @param versionId 待扫描的技能版本标识
     * @return findings 提示列表及扫描用途说明
     */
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

    /**
     * 扫描文本中的部分指令覆盖、动态执行和网络相关关键词，向审核列表追加提示。
     * 这些固定关键词仅作为审核线索，不能证明文件安全。
     *
     * @param path 在技能包中展示的相对文件路径
     * @param text 待扫描的技能正文或资源文件内容
     * @param findings 接收路径和中文提示的结果列表
     */
    private void scanText(String path, String text, List<Map<String, String>> findings) {
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        for (String token : List.of("ignore previous instructions", "ignore all previous", "忽略之前的指令", "忽略系统指令"))
            if (lower.contains(token)) { findings.add(Map.of("path", path, "message", "包含可能覆盖上级指令的内容，请人工审核")); break; }
        for (String token : List.of("subprocess", "os.system", "socket", "requests.", "urllib", "base64", "eval(", "exec("))
            if (lower.contains(token)) { findings.add(Map.of("path", path, "message", "包含动态执行、编码或网络相关代码，请人工审核")); break; }
    }

    /**
     * 记录技能版本审核动作；没有控制台身份时操作人标识记为 0。
     *
     * @param skillId 所属技能标识
     * @param versionId 发生审核动作的版本标识
     * @param action SUBMIT、APPROVE 或 REJECT 等审核动作
     * @param note 审核说明，驳回时保存原因
     */
    private void review(long skillId, long versionId, String action, String note) {
        ConsoleIdentity actor = ConsoleContext.optional(); SkillReview item = new SkillReview();
        item.skillId = skillId; item.versionId = versionId; item.operatorId = actor == null ? 0L : actor.userId();
        item.action = action; item.note = note; item.createdAt = LocalDateTime.now(); reviews.insert(item);
    }

    /**
     * 锁定技能版本，仅允许将 PUBLISHED 状态改为 OFFLINE，版本内容保留。
     *
     * @param id 所属技能标识
     * @param versionId 待下线的已发布版本标识
     * @return 下线后的版本视图
     * @throws IllegalArgumentException 版本不属于该技能或不是已发布状态时抛出
     */
    @Transactional
    public Map<String, Object> offline(long id, long versionId) {
        SkillVersion version = lockedVersion(id, versionId);
        if (!"PUBLISHED".equals(version.status)) throw new IllegalArgumentException("只有已发布版本可下线");
        version.status = "OFFLINE"; versions.updateById(version); return versionView(version);
    }

    /**
     * 把请求中的正文、触发示例、工具、脚本开关、资源策略和输入输出结构写入版本对象。
     * 字符串数组、资源策略和 Schema 分别由专用方法校验。
     *
     * @param skill 所属技能，用于核验 SKILL.md 中的名称
     * @param version 待更新的技能版本对象
     * @param body 版本配置的 JSON 请求数据
     */
    private void applyVersion(Skill skill, SkillVersion version, JsonNode body) {
        version.markdown = required(body, "markdown", 60000); validateMarkdown(skill, version.markdown);
        version.triggersJson = stringArray(body.path("triggers"), "触发词", 30, 100);
        version.toolIdsJson = stringArray(body.path("toolIds"), "工具编码", 20, 64);
        version.scriptsEnabled = body.path("scriptsEnabled").asBoolean(false);
        version.knowledgeMode = mode(body, "knowledgeMode"); version.memoryMode = mode(body, "memoryMode");
        version.inputSchemaJson = schema(body.path("inputSchema")); version.outputSchemaJson = schema(body.path("outputSchema"));
    }

    /**
     * 读取 SKILL.md 元数据，要求其中的 name 与所属技能编码一致。
     *
     * @param skill 所属技能基础信息
     * @param markdown 待校验的 SKILL.md 正文
     * @throws IllegalArgumentException 元数据无效或名称与技能编码不一致时抛出
     */
    private void validateMarkdown(Skill skill, String markdown) {
        Map<?, ?> metadata = SkillMarkdown.metadata(markdown);
        if (!skill.code.equals(metadata.get("name"))) throw new IllegalArgumentException("SKILL.md 的 name 必须与技能编码一致");
    }

    /**
     * 读取知识库或记忆库的技能资源使用策略。
     *
     * @param body 版本配置的 JSON 请求
     * @param field 策略字段名，例如 knowledgeMode 或 memoryMode
     * @return INHERIT 继承、REQUIRE 必须使用或 OFF 不使用；缺省时为 INHERIT
     * @throws IllegalArgumentException 策略值不在允许范围时抛出
     */
    private String mode(JsonNode body, String field) {
        String value = optional(body, field, 12, "INHERIT");
        if (!List.of("INHERIT", "REQUIRE", "OFF").contains(value)) throw new IllegalArgumentException("资源使用策略无效");
        return value;
    }

    /**
     * 校验字符串数组的条数和每项长度，去除重复项后序列化为 JSON。
     *
     * @param node 待处理的 JSON 数组，缺失时按空数组处理
     * @param label 出错时使用的字段中文名称
     * @param maxItems 允许的最大条数
     * @param maxLength 每项允许的最大长度
     * @return 保留首次出现顺序的去重 JSON 数组文本
     * @throws IllegalArgumentException 输入类型、条数或内容无效时抛出
     */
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

    /**
     * 校验技能输入或输出的 JSON Schema，并拒绝外部引用。
     *
     * @param node 请求中的 Schema 对象；缺失时使用空对象
     * @return 可保存的 Schema JSON 文本
     * @throws IllegalArgumentException 结构不是对象、过长或校验失败时抛出
     */
    private String schema(JsonNode node) {
        if (node.isMissingNode() || node.isNull()) return "{}";
        if (!node.isObject() || node.toString().length() > 20000) throw new IllegalArgumentException("参数 Schema 必须是对象且不能超过 20000 字符");
        checkReferences(node, 0); parseSchema(node.toString()); return node.toString();
    }

    /**
     * 解析并初始化 Schema 校验器，提前发现无效的约束配置。
     *
     * @param value 待解析的 Schema JSON 文本
     * @throws IllegalArgumentException JSON 或 Schema 配置无效时抛出
     */
    private void parseSchema(String value) {
        try { JsonNode node = json.readTree(value); checkReferences(node, 0); schemas.getSchema(node).initializeValidators(); }
        catch (IllegalArgumentException error) { throw error; }
        catch (Exception error) { throw new IllegalArgumentException("参数 Schema 无效"); }
    }

    /**
     * 递归检查 Schema 的引用和嵌套深度，不允许引用外部地址。
     *
     * @param node 当前检查的 Schema 节点
     * @param depth 当前递归层数，超过 16 时拒绝
     * @throws IllegalArgumentException 嵌套过深或引用不以 # 开头时抛出
     */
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

    /**
     * 查询技能版本的资源清单，按文件路径排序；查询不返回文件字节。
     *
     * @param id 所属技能标识
     * @param versionId 技能版本标识
     * @return 资源标识、路径和文件大小列表
     */
    public List<Map<String, Object>> assets(long id, long versionId) {
        version(id, versionId); List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (SkillAsset asset : assets.selectList(new QueryWrapper<SkillAsset>()
                .select("id", "version_id", "file_path", "file_size").eq("version_id", versionId).orderByAsc("file_path")))
            result.add(Map.of("id", asset.id, "path", asset.filePath, "size", asset.fileSize));
        return result;
    }

    /**
     * 向技能草稿版本上传资源文件，校验包内相对路径和单文件大小后存储。
     *
     * @param id 所属技能标识
     * @param versionId 草稿版本标识
     * @param path 文件在 references、assets 或 scripts 下的相对路径
     * @param file 非空且不超过 2 MB 的上传文件
     * @throws IllegalArgumentException 版本不是草稿、路径无效或文件大小不符合要求时抛出
     */
    @Transactional
    public void uploadAsset(long id, long versionId, String path, MultipartFile file) {
        requireDraft(lockedVersion(id, versionId)); safePath(path);
        if (file == null || file.isEmpty() || file.getSize() > FILE_LIMIT) throw new IllegalArgumentException("资源文件大小应为 1 字节至 2 MB");
        try { storeAsset(versionId, path, file.getBytes()); }
        catch (IOException error) { throw new IllegalArgumentException("资源文件读取失败"); }
    }

    /**
     * 保存技能资源字节，检查版本内路径不重复、总文件数和总字节数不超限。
     *
     * @param versionId 目标技能版本标识
     * @param path 包内相对路径
     * @param content 要保存的文件字节
     * @throws IllegalArgumentException 路径重复或资源总数、总大小超限时抛出
     */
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

    /**
     * 删除属于指定技能草稿版本的资源文件；版本加锁后检查资源归属。
     *
     * @param id 所属技能标识
     * @param versionId 草稿版本标识
     * @param assetId 待删除的资源标识
     * @throws IllegalArgumentException 版本不是草稿或资源不属于该版本时抛出
     */
    @Transactional
    public void deleteAsset(long id, long versionId, long assetId) {
        requireDraft(lockedVersion(id, versionId)); SkillAsset item = assets.selectById(assetId);
        if (item == null || !item.versionId.equals(versionId)) throw new IllegalArgumentException("技能资源不存在");
        assets.deleteById(assetId);
    }

    /**
     * 导入单个 Markdown 技能文件或 ZIP 技能包，解析 SKILL.md 后创建技能和 1.0.0 草稿版本。
     * ZIP 在内存中展开，校验文件数量、展开大小、重复路径和技能目录，再逐个保存资源。
     *
     * @param file 非空的 .md 或 .zip 上传文件
     * @return 新建技能及草稿版本视图
     * @throws IllegalArgumentException 文件格式、大小、路径或 SKILL.md 元数据无效时抛出
     */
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
        // 支持根目录的 SKILL.md 或与技能编码同名的单层目录，避免导入多个技能。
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

    /**
     * 将技能版本正文及附带资源组装成可导入的 ZIP 字节流。
     *
     * @param id 所属技能标识
     * @param versionId 要导出的版本标识
     * @return 包含 SKILL.md 和资源文件的 ZIP 字节
     * @throws IllegalStateException 写入 ZIP 内容失败时抛出
     */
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

    /**
     * 校验资源路径只能位于 references、assets 或 scripts 目录，且不能包含绝对路径、上级目录和控制字符。
     *
     * @param path 待校验的技能包内相对路径
     * @throws IllegalArgumentException 路径为空、超长或不符合目录限制时抛出
     */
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

    /**
     * 查询指定智能体的技能挂载，按优先级和挂载标识升序返回。
     *
     * @param agentId 所属智能体标识
     * @return 附带技能名称及版本状态的挂载视图列表
     */
    public List<Map<String, Object>> bindings(long agentId) {
        agent(agentId); List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (AgentSkill item : bindings.selectList(new QueryWrapper<AgentSkill>().eq("agent_id", agentId).orderByAsc("priority", "id")))
            result.add(bindingView(item));
        return result;
    }

    /**
     * 查询接入凭据所属智能体的技能挂载，并标出该凭据是否被授权使用每个技能。
     *
     * @param accessKeyId 第三方接入凭据标识
     * @return 智能体技能挂载列表，每项附带 granted 授权状态
     */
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

    /**
     * 替换第三方接入凭据的技能授权范围。
     * 请求中的技能必须已挂载到凭据所属智能体，且不能重复；在事务内先清除旧范围再写入新范围。
     *
     * @param accessKeyId 第三方接入凭据标识
     * @param body 包含 skillIds 数组的授权请求，最多 100 项
     * @throws IllegalArgumentException 技能未挂载、重复或数组格式无效时抛出
     */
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

    /**
     * 为智能体创建或更新技能版本挂载。
     * 只允许挂载已启用技能的已发布版本，并检查技能要求的工具已在该智能体启用。
     *
     * @param agentId 智能体标识
     * @param bindingId 更新时的挂载标识；null 表示创建
     * @param body 包含 skillId、versionId、触发方式、优先级和启用状态的请求
     * @return 保存后的智能体技能挂载视图
     * @throws IllegalArgumentException 技能版本、工具、优先级或挂载关系不符合要求时抛出
     */
    @Transactional
    public Map<String, Object> saveBinding(long agentId, Long bindingId, JsonNode body) {
        agent(agentId); long skillId = positive(body, "skillId"), versionId = positive(body, "versionId");
        Skill skill = skill(skillId); SkillVersion version = version(skillId, versionId);
        if (!Boolean.TRUE.equals(skill.enabled) || !"PUBLISHED".equals(version.status))
            throw new IllegalArgumentException("只能挂载已启用技能的已发布版本");
        // 挂载之前检查技能版本要求的工具，避免运行时才发现智能体缺少工具。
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

    /**
     * 删除属于指定智能体的技能挂载。
     *
     * @param agentId 智能体标识
     * @param bindingId 要删除的挂载标识
     */
    @Transactional
    public void deleteBinding(long agentId, long bindingId) { agent(agentId); bindings.deleteById(binding(agentId, bindingId).id); }

    /**
     * 查询指定技能的调试用例，按用例标识倒序返回。
     *
     * @param skillId 所属技能标识
     * @return 用例名称、输入、期望文本及时间列表
     */
    public List<Map<String, Object>> cases(long skillId) {
        skill(skillId); List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (SkillTestCase item : cases.selectList(new QueryWrapper<SkillTestCase>().eq("skill_id", skillId).orderByDesc("id"))) result.add(caseView(item));
        return result;
    }

    /**
     * 创建或更新技能调试用例，校验名称、输入和期望文本长度。
     *
     * @param skillId 所属技能标识
     * @param caseId 要修改的用例标识；为 null 时创建
     * @param body 包含 name、inputText 和可选 expectedText 的请求
     * @return 保存后的用例视图
     */
    @Transactional
    public Map<String, Object> saveCase(long skillId, Long caseId, JsonNode body) {
        skill(skillId); SkillTestCase item = caseId == null ? new SkillTestCase() : skillCase(skillId, caseId);
        item.skillId = skillId; item.name = required(body, "name", 120); item.inputText = required(body, "inputText", 8000);
        item.expectedText = optional(body, "expectedText", 8000, ""); item.updatedAt = LocalDateTime.now();
        if (caseId == null) { item.createdAt = item.updatedAt; cases.insert(item); } else cases.updateById(item);
        return caseView(item);
    }

    /**
     * 校验用例属于指定技能后删除。
     *
     * @param skillId 所属技能标识
     * @param caseId 待删除的用例标识
     */
    @Transactional
    public void deleteCase(long skillId, long caseId) { skill(skillId); cases.deleteById(skillCase(skillId, caseId).id); }

    /**
     * 查询技能运行记录，可按技能筛选，按标识倒序最多返回 200 条。
     *
     * @param skillId 可选的技能标识；为 null 时查询当前租户的所有技能
     * @return 包含触发来源、状态、详情及时间的运行记录
     */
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

    /**
     * 将技能实体转换为接口返回的基础信息视图。
     *
     * @param item 技能实体
     * @return 包含编码、名称、分类、启用状态及时间的字段映射
     */
    private Map<String, Object> skillView(Skill item) {
        Map<String, Object> row = new LinkedHashMap<String, Object>(); row.put("id", item.id); row.put("code", item.code);
        row.put("name", item.name); row.put("description", item.description); row.put("category", item.category);
        row.put("enabled", item.enabled); row.put("createdAt", item.createdAt); row.put("updatedAt", item.updatedAt); return row;
    }

    /**
     * 将版本实体转换为接口视图，并解析触发示例、工具列表和输入输出 Schema。
     *
     * @param item 技能版本实体
     * @return 包含正文、资源策略、状态及发布时间的字段映射
     */
    private Map<String, Object> versionView(SkillVersion item) {
        Map<String, Object> row = new LinkedHashMap<String, Object>(); row.put("id", item.id); row.put("skillId", item.skillId);
        row.put("versionNo", item.versionNo); row.put("status", item.status); row.put("markdown", item.markdown);
        row.put("triggers", readJson(item.triggersJson)); row.put("toolIds", readJson(item.toolIdsJson));
        row.put("scriptsEnabled", item.scriptsEnabled);
        row.put("knowledgeMode", item.knowledgeMode); row.put("memoryMode", item.memoryMode);
        row.put("inputSchema", readJson(item.inputSchemaJson)); row.put("outputSchema", readJson(item.outputSchemaJson));
        row.put("createdAt", item.createdAt); row.put("publishedAt", item.publishedAt); return row;
    }

    /**
     * 组装挂载视图并补充技能名称和版本状态；关联记录不存在时返回缺失提示。
     *
     * @param item 智能体技能挂载实体
     * @return 挂载信息及技能、版本展示字段
     */
    private Map<String, Object> bindingView(AgentSkill item) {
        Skill skill = skills.selectById(item.skillId); SkillVersion version = versions.selectById(item.versionId);
        Map<String, Object> row = new LinkedHashMap<String, Object>(); row.put("id", item.id); row.put("agentId", item.agentId);
        row.put("skillId", item.skillId); row.put("versionId", item.versionId); row.put("triggerMode", item.triggerMode);
        row.put("priority", item.priority); row.put("enabled", item.enabled);
        row.put("skillName", skill == null ? "技能不存在" : skill.name); row.put("skillCode", skill == null ? "" : skill.code);
        row.put("versionNo", version == null ? "版本不存在" : version.versionNo); row.put("versionStatus", version == null ? "MISSING" : version.status);
        return row;
    }

    /**
     * 将技能调试用例转换为可返回的字段映射。
     *
     * @param item 用例实体
     * @return 用例名称、输入、期望文本和时间等字段
     */
    private Map<String, Object> caseView(SkillTestCase item) {
        return Map.of("id", item.id, "skillId", item.skillId, "name", item.name, "inputText", item.inputText,
                "expectedText", item.expectedText, "createdAt", item.createdAt, "updatedAt", item.updatedAt);
    }

    /**
     * 按标识读取当前租户内的技能，不存在时拒绝操作。
     *
     * @param id 技能标识
     * @return 对应的技能实体
     * @throws IllegalArgumentException 技能不存在或当前租户不可见时抛出
     */
    private Skill skill(long id) {
        Skill item = skills.selectById(id); if (item == null) throw new IllegalArgumentException("技能不存在"); return item;
    }
    /**
     * 读取技能版本并检查该版本属于指定技能。
     *
     * @param skillId 所属技能标识
     * @param id 技能版本标识
     * @return 校验归属后的版本实体
     */
    private SkillVersion version(long skillId, long id) {
        skill(skillId); SkillVersion item = versions.selectById(id);
        if (item == null || !item.skillId.equals(skillId)) throw new IllegalArgumentException("技能版本不存在"); return item;
    }
    /**
     * 使用行锁读取技能版本，检查归属后供事务内修改状态或内容。
     *
     * @param skillId 所属技能标识
     * @param id 技能版本标识
     * @return 已校验归属的版本实体
     */
    private SkillVersion lockedVersion(long skillId, long id) {
        skill(skillId); SkillVersion item = versions.selectOne(new QueryWrapper<SkillVersion>().eq("id", id).last("FOR UPDATE"));
        if (item == null || !item.skillId.equals(skillId)) throw new IllegalArgumentException("技能版本不存在"); return item;
    }
    /**
     * 查找技能挂载并验证它属于指定智能体。
     *
     * @param agentId 所属智能体标识
     * @param id 挂载标识
     * @return 校验归属后的挂载实体
     */
    private AgentSkill binding(long agentId, long id) {
        AgentSkill item = bindings.selectById(id);
        if (item == null || !item.agentId.equals(agentId)) throw new IllegalArgumentException("技能挂载不存在"); return item;
    }
    /**
     * 查找调试用例并验证它属于指定技能。
     *
     * @param skillId 所属技能标识
     * @param id 调试用例标识
     * @return 校验归属后的用例实体
     */
    private SkillTestCase skillCase(long skillId, long id) {
        SkillTestCase item = cases.selectById(id);
        if (item == null || !item.skillId.equals(skillId)) throw new IllegalArgumentException("技能测试用例不存在"); return item;
    }
    /**
     * 检查当前租户是否存在指定智能体，不存在时拒绝后续挂载操作。
     *
     * @param id 智能体标识
     */
    private void agent(long id) { if (agents.selectById(id) == null) throw new IllegalArgumentException("智能体不存在"); }
    /**
     * 读取第三方接入凭据，并要求凭据存在且已启用。
     *
     * @param id 接入凭据标识
     * @return 可用的接入凭据实体
     */
    private AccessKey accessKey(long id) {
        AccessKey key = accessKeys.selectById(id);
        if (key == null || !Boolean.TRUE.equals(key.enabled)) throw new IllegalArgumentException("接入凭据不存在或已停用");
        return key;
    }
    /**
     * 检查版本处于 DRAFT 状态；非草稿版本不能修改正文或资源。
     *
     * @param version 待检查的技能版本
     * @throws IllegalArgumentException 版本状态不是 DRAFT 时抛出
     */
    private void requireDraft(SkillVersion version) { if (!"DRAFT".equals(version.status)) throw new IllegalArgumentException("已发布或下线版本不可修改，请新建版本"); }
    /**
     * 读取必填文本字段，拒绝缺失、空白、非文本或超出长度限制的值。
     *
     * @param body 请求 JSON 对象
     * @param field 字段名称
     * @param limit 最大字符数
     * @return 原始文本值
     */
    private String required(JsonNode body, String field, int limit) {
        if (body == null || !body.path(field).isTextual() || body.path(field).asText().isBlank() || body.path(field).asText().length() > limit)
            throw new IllegalArgumentException(field + " 不能为空且不能超过 " + limit + " 字符");
        return body.path(field).asText();
    }
    /**
     * 读取可选文本字段；缺失或 null 时使用默认值，其他值仍检查类型和长度。
     *
     * @param body 请求 JSON 对象
     * @param field 字段名称
     * @param limit 最大字符数
     * @param fallback 字段缺失或为空值时使用的默认文本
     * @return 请求中的文本或默认值
     */
    private String optional(JsonNode body, String field, int limit, String fallback) {
        if (body == null || body.path(field).isMissingNode() || body.path(field).isNull()) return fallback;
        if (!body.path(field).isTextual() || body.path(field).asText().length() > limit) throw new IllegalArgumentException(field + " 格式无效");
        return body.path(field).asText();
    }
    /**
     * 从请求读取可转换为 long 的正整数，用于校验记录标识。
     *
     * @param body 请求 JSON 对象
     * @param field 字段名称
     * @return 大于 0 的整数
     * @throws IllegalArgumentException 字段缺失、不能转换或不为正数时抛出
     */
    private long positive(JsonNode body, String field) {
        if (body == null || !body.path(field).canConvertToLong() || body.path(field).asLong() <= 0) throw new IllegalArgumentException(field + " 无效");
        return body.path(field).asLong();
    }
    /**
     * 将持久化的技能配置文本解析为 JSON；解析失败时报告配置读取错误。
     *
     * @param value 存储的 JSON 文本
     * @return 解析后的 JSON 节点
     */
    private JsonNode readJson(String value) {
        try { return json.readTree(value); } catch (Exception error) { throw new IllegalStateException("技能配置读取失败"); }
    }
    /**
     * 将存储的 JSON 数组逐项转换为字符串列表，供检查技能所需工具使用。
     *
     * @param value JSON 数组文本
     * @return 按原顺序排列的字符串列表
     */
    private List<String> parseStrings(String value) {
        List<String> result = new ArrayList<String>(); JsonNode node = readJson(value);
        for (JsonNode item : node) result.add(item.asText()); return result;
    }
}
