package com.aic4j.security;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

/** 关键接口权限应覆盖知识上传、记忆和管理操作。 */
class PermissionRoutesTest {
    /**
     * 验证图、知识库、记忆库和模型接口均存在业务权限映射。
     */
    @Test void businessMappingsCoverGraphKnowledgeMemoryAndModels() {
        String[][] cases = {
            {"GET", "/api/catalog/agents", "tenant.agents.read"},
            {"GET", "/api/skills", "tenant.skills.read"},
            {"POST", "/api/skills/1/versions/2/publish", "tenant.skills.publish"},
            {"PUT", "/api/agents/3/skills/4", "tenant.agents.write"},
            {"PUT", "/api/access-keys/3/skills", "tenant.access.write"},
            {"PUT", "/api/agents/10/options/workspace", "tenant.agents.write"},
            {"POST", "/api/graph/chat", "tenant.graph.run"},
            {"GET", "/api/graph/history", "tenant.graph.run"},
            {"POST", "/api/voice/asr", "tenant.graph.run"},
            {"GET", "/api/model-configs", "tenant.models.read"},
            {"POST", "/api/retrieval-models/3/test", "tenant.models.write"},
            {"GET", "/api/knowledge/documents/3/versions", "tenant.knowledge.read"},
            {"POST", "/api/knowledge/documents/upload/preview", "tenant.knowledge.write"},
            {"POST", "/api/knowledge/documents/upload/preview/resource", "tenant.knowledge.write"},
            {"POST", "/api/knowledge/documents/upload/parse/abc-123", "tenant.knowledge.write"},
            {"POST", "/api/knowledge/documents/upload/commit", "tenant.knowledge.write"},
            {"POST", "/api/knowledge/documents/3/rechunk/preview", "tenant.knowledge.write"},
            {"POST", "/api/knowledge/documents/3/rechunk/session", "tenant.knowledge.write"},
            {"GET", "/api/knowledge/preview/abc-123/units", "tenant.knowledge.write"},
            {"GET", "/api/knowledge/preview/abc-123/chunks", "tenant.knowledge.write"},
            {"GET", "/api/knowledge/preview/abc-123/fragments", "tenant.knowledge.write"},
            {"GET", "/api/knowledge/preview/abc-123/source", "tenant.knowledge.write"},
            {"POST", "/api/knowledge/preview/abc-123/adjust", "tenant.knowledge.write"},
            {"POST", "/api/knowledge/preview/abc-123/resegment", "tenant.knowledge.write"},
            {"GET", "/api/knowledge/units/12", "tenant.knowledge.read"},
            {"POST", "/api/knowledge/recall", "tenant.knowledge.recall"},
            {"GET", "/api/memory-libraries/1/entries/2/event-candidates", "tenant.memory.read"},
            {"POST", "/api/memory-libraries/1/entries/2/resolve-event", "tenant.memory.write"},
            {"GET", "/api/memory-libraries/agents/2/mounts", "tenant.memory.read"},
            {"PUT", "/api/memory-libraries/agents/2/mounts/3", "tenant.memory.write"},
            {"GET", "/api/members/3/roles", "tenant.members.read"},
            {"PUT", "/api/roles/3/permissions", "tenant.roles.write"}
        };
        for (String[] item : cases) assertEquals(item[2], PermissionRoutes.required(item[0], item[1], false), item[1]);
    }

    /**
     * 验证平台与租户权限平面互相隔离，未知路径默认拒绝。
     */
    @Test void platformAndTenantCannotCrossAndUnknownPathsAreRejected() {
        assertEquals("platform.tenants.admin", PermissionRoutes.required("POST", "/api/platform/tenants/1/admins", true));
        assertEquals("platform.tenants.grant", PermissionRoutes.required("PUT", "/api/platform/tenants/1/permissions", true));
        assertNull(PermissionRoutes.required("GET", "/api/model-configs", true));
        assertNull(PermissionRoutes.required("GET", "/api/platform/tenants", false));
        assertNull(PermissionRoutes.required("GET", "/api/unknown", false));
        assertNull(PermissionRoutes.required("GET", "/api/skills/unknown", false));
    }
}
