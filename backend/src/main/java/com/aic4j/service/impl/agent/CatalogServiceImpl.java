package com.aic4j.service.impl.agent;

import com.aic4j.service.impl.memory.MemoryEntityId;
import com.aic4j.service.impl.memory.MemoryWriteGuard;
import com.aic4j.service.impl.tool.ToolDirectory;

import com.aic4j.entity.*;
import com.aic4j.mapper.*;
import com.aic4j.service.CatalogService;
import com.aic4j.service.ModelConfigService;
import com.aic4j.service.PermissionService;
import com.aic4j.service.ConsoleAccessDeniedException;
import com.aic4j.security.ConsoleContext;
import java.util.Objects;
import java.util.Set;
import com.aic4j.service.KnowledgeManagementService;
import com.aic4j.service.MemoryManagementService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

/** MyBatis-Plus 管理各类独立资源。 */
@Service
public class CatalogServiceImpl implements CatalogService {
    private final AgentMapper agents;
    private final AgentOptionsMapper agentOptions;
    private final AgentContextOptionsMapper agentContextOptions;
    private final PromptMapper prompts;
    private final KnowledgeMapper knowledge;
    private final DocumentMapper documents;
    private final MemoryLibraryMapper libraries;
    private final MemoryEntryMapper memories;
    private final ObjectMapper json;
    private final KnowledgeManagementService knowledgeService;
    private final MemoryManagementService memoryService;
    private final MemoryWriteGuard writes;
    private final MemoryMountMapper mounts;
    private final AccessKeyMapper accessKeys;
    private final AgentPluginMapper agentPlugins;
    private final ToolDirectory toolDirectory;
    private final ModelConfigService modelConfigs;
    private final PermissionService permissions;

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param agents 智能体配置表，保存模型、提示词、知识库和记忆库绑定对应的数据访问接口。
     * @param agentOptions 智能体运行选项表，保存对话轮数和语音能力配置对应的数据访问接口。
     * @param agentContextOptions 智能体上下文选项表，保存较早对话摘录开关对应的数据访问接口。
     * @param prompts 提示词模板表，保存提示词正文、名称和使用说明对应的数据访问接口。
     * @param knowledge 知识库基础信息表，保存知识库名称和描述对应的数据访问接口。
     * @param documents 知识文档表，保存文档正文及所属知识库对应的数据访问接口。
     * @param libraries 记忆库基础信息表，保存记忆库名称和描述对应的数据访问接口。
     * @param memories 长期记忆。
     * @param json 处理 JSON 序列化和解析的工具。
     * @param knowledgeService 知识处理服务。
     * @param memoryService 记忆处理服务。
     * @param writes 历史记忆兼容入口与记忆库共用实体锁。
     * @param mounts 智能体记忆库挂载表，保存访问权限和实体标识配置对应的数据访问接口。
     * @param accessKeys 第三方接入凭据表，仅保存令牌哈希和展示前缀对应的数据访问接口。
     * @param modelConfigs 校验新增或变更的智能体模型
     * @param permissions 校验成员对目标资源的查看权限
     * @param toolDirectory 同步解除智能体的工具挂载和第三方授权
     * @param agentPlugins 智能体自定义工具挂载配置表对应的数据访问接口。
     */
    public CatalogServiceImpl(
            AgentMapper agents,
            AgentOptionsMapper agentOptions,
            AgentContextOptionsMapper agentContextOptions,
            PromptMapper prompts,
            KnowledgeMapper knowledge,
            DocumentMapper documents,
            MemoryLibraryMapper libraries,
            MemoryEntryMapper memories,
            ObjectMapper json,
            KnowledgeManagementService knowledgeService,
            MemoryManagementService memoryService, MemoryWriteGuard writes,
            MemoryMountMapper mounts,
            AccessKeyMapper accessKeys,
            AgentPluginMapper agentPlugins, ToolDirectory toolDirectory,
            ModelConfigService modelConfigs, PermissionService permissions) {
        this.modelConfigs = modelConfigs;
        this.permissions = permissions;
        this.toolDirectory = toolDirectory;
        this.agents = agents;
        this.agentOptions = agentOptions;
        this.agentContextOptions = agentContextOptions;
        this.prompts = prompts;
        this.knowledge = knowledge;
        this.documents = documents;
        this.libraries = libraries;
        this.memories = memories;
        this.json = json;
        this.knowledgeService = knowledgeService;
        this.memoryService = memoryService;
        this.writes = writes;
        this.mounts = mounts;
        this.accessKeys = accessKeys;
        this.agentPlugins = agentPlugins;
    }

    /**
     * 查询当前组件管理的数据列表。
     * @param type 业务类型或筛选类型。
     * @param parentId parent标识数值。
     * @return 返回符合当前查询条件的记录列表。
     */
    public List<?> list(String type, Long parentId) {
        if ("agents".equals(type)) return agents.selectList(null);
        if ("prompts".equals(type)) return prompts.selectList(null);
        if ("knowledge".equals(type)) return knowledge.selectList(null);
        if ("memory-libraries".equals(type)) return libraries.selectList(null);
        if ("documents".equals(type)) {
            QueryWrapper<Document> query = new QueryWrapper<Document>();
            if (parentId != null) query.eq("knowledge_id", parentId);
            return documents.selectList(query);
        }
        if ("memory-entries".equals(type)) {
            QueryWrapper<MemoryEntry> query = new QueryWrapper<MemoryEntry>();
            if (parentId != null) query.eq("library_id", parentId);
            return memories.selectList(query);
        }
        throw new IllegalArgumentException("资源类型不存在");
    }

    /**
     * 权限有限的成员可以维护其有权修改的智能体基本信息，不能借助已知编号挂载不可读的资源。
     * 仅对本次发生变更的绑定校验目标权限，避免历史模型暂时停用时阻塞名称等无关修改。
     * @param item 当前请求中的新配置
     * @param id 新建时为空，编辑时指向当前租户的智能体
     */
    private void checkChanges(Agent item, Long id) {
        Agent old = id == null ? new Agent() : agents.selectOne(
                new QueryWrapper<Agent>().eq("id", id).last("FOR UPDATE"));
        if (old == null) throw new IllegalArgumentException("智能体不存在");
        Set<String> granted = permissions.effective(ConsoleContext.require());
        boolean changed = !Objects.equals(old.provider, item.provider) || !Objects.equals(old.model, item.model);
        if (changed && (id != null || !"DEMO".equals(item.provider)) && !granted.contains("tenant.models.read"))
            throw new ConsoleAccessDeniedException("无权变更模型绑定");
        if (changed && !"DEMO".equals(item.provider)) modelConfigs.requireReady(item.provider, item.model);
        if (!Objects.equals(old.promptId, item.promptId) && !granted.contains("tenant.prompts.read"))
            throw new ConsoleAccessDeniedException("无权变更提示词绑定");
        if (!Objects.equals(old.knowledgeId, item.knowledgeId) && !granted.contains("tenant.knowledge.read"))
            throw new ConsoleAccessDeniedException("无权变更知识库绑定");
        if (!Objects.equals(old.memoryLibraryId, item.memoryLibraryId) && !granted.contains("tenant.memory.read"))
            throw new ConsoleAccessDeniedException("无权变更记忆库绑定");
    }

    /**
     * 创建或保存目录服务Impl操作，并返回操作结果。
     * @param type 业务类型或筛选类型。
     * @param id 记录标识。
     * @param input 当前请求输入。
     * @return 返回本次处理得到的目录服务Impl操作对象或结果。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Object save(String type, Long id, JsonNode input) {
        if (input == null || !input.isObject()) throw new IllegalArgumentException("请求内容必须是对象");
        if ("agents".equals(type)) {
            Agent item = json.convertValue(input, Agent.class);
            require(item.name, "智能体名称");
            require(item.provider, "模型服务商");
            require(item.model, "模型名称");
            // 与模型配置共用厂商目录，兼容历史 GLM 编码和导入配置中的别名。
            if (!"DEMO".equals(item.provider))
                item.provider = com.aic4j.model.ProviderCatalog.require(item.provider).code();
            checkChanges(item, id);
            if (item.promptId != null && prompts.selectById(item.promptId) == null)
                throw new IllegalArgumentException("提示词不存在");
            if (item.knowledgeId != null && knowledge.selectById(item.knowledgeId) == null)
                throw new IllegalArgumentException("知识库不存在");
            if (item.memoryLibraryId != null && libraries.selectById(item.memoryLibraryId) == null)
                throw new IllegalArgumentException("记忆库不存在");
            item.id = id;
            return persist(agents, item, id);
        }
        if ("prompts".equals(type)) {
            Prompt item = json.convertValue(input, Prompt.class);
            require(item.name, "提示词名称");
            require(item.content, "提示词内容");
            item.id = id;
            return persist(prompts, item, id);
        }
        if ("knowledge".equals(type)) {
            Knowledge item = json.convertValue(input, Knowledge.class);
            require(item.name, "知识库名称");
            item.id = id;
            return persist(knowledge, item, id);
        }
        if ("documents".equals(type)) {
            Document item = json.convertValue(input, Document.class);
            require(item.name, "文档名称");
            require(item.content, "文档内容");
            if (item.knowledgeId == null || knowledge.selectById(item.knowledgeId) == null)
                throw new IllegalArgumentException("知识库不存在");
            // 所有新正文从草稿开始，不能借旧目录 API 绕过知识版本发布。
            return knowledgeService.saveTextDraft(id, item);
        }
        if ("memory-libraries".equals(type)) {
            MemoryLibrary item = json.convertValue(input, MemoryLibrary.class);
            require(item.name, "记忆库名称");
            item.id = id;
            return persist(libraries, item, id);
        }
        if ("memory-entries".equals(type)) {
            MemoryEntry item = json.convertValue(input, MemoryEntry.class);
            MemoryEntityId.require(item.userKey);
            require(item.content, "记忆内容");
            if (item.libraryId == null || libraries.selectById(item.libraryId) == null)
                throw new IllegalArgumentException("记忆库不存在");
            // 兼容入口仅允许修改原实体下的内容。跨库或跨实体迁移必须另行审核。
            writes.acquire(item.libraryId, item.userKey);
            if (id != null) {
                MemoryEntry old = memories.selectById(id);
                if (old == null || !item.libraryId.equals(old.libraryId) || !item.userKey.equals(old.userKey))
                    throw new IllegalArgumentException("不能通过编辑变更记忆的库或实体归属");
                memoryService.updateEntry(item.libraryId, id, input);
                return memories.selectById(id);
            }
            item.id = null;
            return persist(memories, item, null);
        }
        throw new IllegalArgumentException("资源类型不存在");
    }

    /**
     * 删除或清理目录服务Impl操作。
     * @param type 业务类型或筛选类型。
     * @param id 记录标识。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(String type, Long id) {
        if ("agents".equals(type)) {
            for (AgentPlugin plugin : agentPlugins.selectList(new QueryWrapper<AgentPlugin>().eq("agent_id", id)))
                toolDirectory.detach(plugin.id);
            agentPlugins.delete(new QueryWrapper<AgentPlugin>().eq("agent_id", id));
            mounts.delete(new QueryWrapper<MemoryMount>().eq("agent_id", id));
            agentOptions.deleteById(id);
            agentContextOptions.deleteById(id);
            accessKeys.update(
                    null, new UpdateWrapper<AccessKey>().eq("agent_id", id).set("enabled", false));
            agents.deleteById(id);
            return;
        }
        if ("prompts".equals(type)) {
            if (agents.selectCount(new QueryWrapper<Agent>().eq("prompt_id", id)) > 0)
                throw new IllegalArgumentException("提示词正在被智能体使用");
            prompts.deleteById(id);
            return;
        }
        if ("knowledge".equals(type)) {
            knowledgeService.delete(id);
            return;
        }
        if ("documents".equals(type)) {
            knowledgeService.deleteDocument(id);
            return;
        }
        if ("memory-libraries".equals(type)) {
            memoryService.deleteLibrary(id);
            return;
        }
        if ("memory-entries".equals(type)) {
            MemoryEntry item = memories.selectById(id);
            if (item != null) memoryService.deleteEntry(item.libraryId, id);
            return;
        }
        throw new IllegalArgumentException("资源类型不存在");
    }

    /**
     * 处理persist相关数据，并返回处理结果。
     * @param mapper 数据访问映射器。
     * @param item 检索结果项。
     * @param id 记录标识。
     * @return 返回本次处理得到的persist对象或结果。
     */
    private <T> T persist(BaseMapper<T> mapper, T item, Long id) {
        if (id == null) mapper.insert(item);
        else {
            if (mapper.selectById(id) == null) throw new IllegalArgumentException("资源不存在");
            mapper.updateById(item);
        }
        return item;
    }

    /**
     * 校验目录服务Impl操作并确认是否满足约束。
     * @param value 映射值。
     * @param name 对象名称。
     */
    private void require(String value, String name) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(name + "不能为空");
    }
}
