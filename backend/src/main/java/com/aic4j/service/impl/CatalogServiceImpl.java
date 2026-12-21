package com.aic4j.service.impl;

import com.aic4j.entity.*;
import com.aic4j.mapper.*;
import com.aic4j.service.CatalogService;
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
    private final MemoryMountMapper mounts;
    private final AccessKeyMapper accessKeys;
    private final AgentPluginMapper agentPlugins;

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
            MemoryManagementService memoryService,
            MemoryMountMapper mounts,
            AccessKeyMapper accessKeys,
            AgentPluginMapper agentPlugins) {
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
        this.mounts = mounts;
        this.accessKeys = accessKeys;
        this.agentPlugins = agentPlugins;
    }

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

    @Transactional
    public Object save(String type, Long id, JsonNode input) {
        if (input == null || !input.isObject()) throw new IllegalArgumentException("请求内容必须是对象");
        if ("agents".equals(type)) {
            Agent item = json.convertValue(input, Agent.class);
            require(item.name, "智能体名称");
            require(item.provider, "模型服务商");
            require(item.model, "模型名称");
            if (!List.of("DEMO", "DEEPSEEK", "GLM", "BAILIAN").contains(item.provider))
                throw new IllegalArgumentException("不支持的模型服务商");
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
            item.id = id;
            return persist(documents, item, id);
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
            item.id = id;
            return persist(memories, item, id);
        }
        throw new IllegalArgumentException("资源类型不存在");
    }

    @Transactional
    public void delete(String type, Long id) {
        if ("agents".equals(type)) {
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

    private <T> T persist(BaseMapper<T> mapper, T item, Long id) {
        if (id == null) mapper.insert(item);
        else {
            if (mapper.selectById(id) == null) throw new IllegalArgumentException("资源不存在");
            mapper.updateById(item);
        }
        return item;
    }

    private void require(String value, String name) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(name + "不能为空");
    }
}
