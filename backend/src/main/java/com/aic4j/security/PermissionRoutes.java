package com.aic4j.security;

/** 控制台接口权限白名单。新增接口必须先登记，未知接口默认拒绝。 */
public final class PermissionRoutes {
    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     */
    private PermissionRoutes() {}

    /**
     * 判断权限Routes操作是否满足当前处理条件。
     * @param method HTTP 请求方法。
     * @param path 请求路径。
     * @param platform 平台开关值。
     * @return 返回处理后的权限Routes操作文本或标识。
     */
    public static String required(String method, String path, boolean platform) {
        String plane = platform ? "platform" : "tenant";
        if ("GET".equals(method) && path.equals("/api/roles/catalog")) return plane + ".roles.read";
        if (path.matches("/api/roles(/[0-9]+)?(/permissions)?")) {
            if ("GET".equals(method)) return plane + ".roles.read";
            if ("POST".equals(method) || "PUT".equals(method) || "DELETE".equals(method)) return plane + ".roles.write";
        }
        if (path.matches("/api/members(/[0-9]+(/(status|password|roles))?)?")) {
            if ("GET".equals(method)) return plane + ".members.read";
            if ("POST".equals(method) || "PUT".equals(method)) return plane + ".members.write";
        }
        if (platform) return platform(method, path);
        if (path.startsWith("/api/platform/")) return null;
        if (path.matches("/api/catalog/(agents|prompts|knowledge|memory-libraries|documents|memory-entries)(/[0-9]+)?")) {
            String type = path.split("/")[3];
            String group = "agents".equals(type) ? "agents" : "prompts".equals(type) ? "prompts"
                    : ("knowledge".equals(type) || "documents".equals(type)) ? "knowledge" : "memory";
            if ("GET".equals(method)) return "tenant." + group + ".read";
            if ("POST".equals(method) || "PUT".equals(method) || "DELETE".equals(method)) return "tenant." + group + ".write";
        }
        if (path.matches("/api/agents/[0-9]+/options(/workspace)?")) {
            if ("GET".equals(method)) return "tenant.agents.read";
            if ("PUT".equals(method)) return "tenant.agents.write";
        }
        // 配置服务、挂载工具和向第三方授权是不同权限，平台账号不可进入租户接口。
        if (path.matches("/api/tool-servers(/[0-9]+(/(probe|selection))?)?")) {
            if ("GET".equals(method)) return "tenant.tools.read";
            if ("POST".equals(method) || "PUT".equals(method) || "DELETE".equals(method)) return "tenant.tools.write";
        }
        if ("POST".equals(method) && path.matches("/api/agents/[0-9]+/tool-bindings")) return "tenant.tools.bind";
        if (path.matches("/api/access-keys/[0-9]+/tools")) {
            if ("GET".equals(method)) return "tenant.access.read";
            if ("PUT".equals(method)) return "tenant.tools.grant";
        }
        if (path.matches("/api/agents/[0-9]+/plugins(/[0-9]+)?")) {
            if ("GET".equals(method)) return "tenant.agents.read";
            if ("POST".equals(method) || "PUT".equals(method) || "DELETE".equals(method)) return "tenant.agents.write";
        }
        if (path.matches("/api/agents/[0-9]+/skills(/[0-9]+)?")) {
            if ("GET".equals(method)) return "tenant.agents.read";
            if ("POST".equals(method) || "PUT".equals(method) || "DELETE".equals(method)) return "tenant.agents.write";
        }
        if (path.matches("/api/access-keys/[0-9]+/rag") && "GET".equals(method)) return "tenant.access.read";
        if (path.matches("/api/access-keys/[0-9]+/rag/[0-9]+") && "PUT".equals(method)) return "tenant.access.write";
        if (path.matches("/api/access-keys/[0-9]+/skills")) {
            if ("GET".equals(method)) return "tenant.access.read";
            if ("PUT".equals(method)) return "tenant.access.write";
        }
        if (path.matches("/api/skills(|/import|/runs|/[0-9]+(/evaluations|/cases(/[0-9]+(/run)?)?|/versions(/[0-9]+(/(submit|publish|reject|reviews|scan|offline|export|assets(/[0-9]+)?))?)?)?)")) {
            if ("GET".equals(method)) return "tenant.skills.read";
            if ("POST".equals(method) && path.matches("/api/skills/[0-9]+/cases/[0-9]+/run")) return "tenant.skills.run";
            if ("POST".equals(method) && path.matches("/api/skills/[0-9]+/versions/[0-9]+/(publish|reject|offline)")) return "tenant.skills.publish";
            if ("POST".equals(method) || "PUT".equals(method) || "DELETE".equals(method)) return "tenant.skills.write";
        }
        if ("GET".equals(method) && path.equals("/api/models/providers")) return "tenant.models.read";
        if (path.matches("/api/(model-configs|tool-models|retrieval-models)(/[0-9]+(/test)?|/vector-store(/test)?)?")) {
            if ("GET".equals(method)) return "tenant.models.read";
            if ("POST".equals(method) || "PUT".equals(method) || "DELETE".equals(method)) return "tenant.models.write";
        }
        if (path.matches("/api/access-keys(/[0-9]+(/rotate)?)?")) {
            if ("GET".equals(method)) return "tenant.access.read";
            if ("POST".equals(method) || "DELETE".equals(method)) return "tenant.access.write";
        }
        if (("POST".equals(method) && path.matches("/api/graph/(chat|confirm|pending|debug(/[0-9a-f]{32}/step)?)"))
                || (("GET".equals(method) || "DELETE".equals(method)) && path.matches("/api/graph/(history|debug/[0-9a-f]{32})"))
                || ("POST".equals(method) && path.matches("/api/voice/(asr|tts)"))) return "tenant.graph.run";
        if (path.startsWith("/api/knowledge")) return knowledge(method, path);
        if (path.startsWith("/api/memory-libraries")) return memory(method, path);
        return null;
    }

    /**
     * 处理平台相关数据，并返回处理结果。
     * @param method HTTP 请求方法。
     * @param path 请求路径。
     * @return 返回处理后的平台文本或标识。
     */
    private static String platform(String method, String path) {
        if (path.matches("/api/platform/tenants(/[0-9]+/status)?")) {
            if ("GET".equals(method)) return "platform.tenants.read";
            if ("POST".equals(method) || "PUT".equals(method)) return "platform.tenants.write";
        }
        if (path.matches("/api/platform/tenants/[0-9]+/admins(/[0-9]+/(status|password))?")) return "platform.tenants.admin";
        if (path.matches("/api/platform/tenants/[0-9]+/permissions")) return "platform.tenants.grant";
        if (path.matches("/api/platform/permissions(/[a-z0-9.]+)?")) {
            if ("GET".equals(method)) return "platform.permissions.read";
            if ("PUT".equals(method)) return "platform.permissions.write";
        }
        if (path.matches("/api/platform/memory-migrations(/(legacy|targets|preview))?")) {
            if ("GET".equals(method) || path.endsWith("/preview")) return "platform.migration.read";
            if ("POST".equals(method)) return "platform.migration.write";
        }
        return null;
    }

    /**
     * 处理知识库相关数据，并返回处理结果。
     * @param method HTTP 请求方法。
     * @param path 请求路径。
     * @return 返回处理后的知识库文本或标识。
     */
    private static String knowledge(String method, String path) {
        // 结构化表格与普通知识库共用租户权限，未配置路由时默认拒绝访问。
        if ("POST".equals(method) && path.matches("/api/knowledge/rag/imports/restore/[0-9]+")) return "tenant.knowledge.write";
        if ("POST".equals(method) && path.equals("/api/knowledge/rag/imports")) return "tenant.knowledge.write";
        if ("POST".equals(method) && path.matches("/api/knowledge/rag/imports/[0-9]+/retry")) return "tenant.knowledge.write";
        if ("GET".equals(method) && path.matches("/api/knowledge/rag/imports(/[0-9]+)?")) return "tenant.knowledge.read";
        if ("GET".equals(method) && path.equals("/api/knowledge/rag/tables")) return "tenant.knowledge.read";
        if ("POST".equals(method) && path.matches("/api/knowledge/rag/tables/[0-9]+/count")) return "tenant.knowledge.recall";
        if ("POST".equals(method) && path.matches("/api/knowledge/rag/tables/[0-9]+/rows")) return "tenant.knowledge.recall";
        if ("POST".equals(method) && path.matches("/api/knowledge/rag/tables/[0-9]+/(aggregate|query)")) return "tenant.knowledge.recall";
        if ("POST".equals(method) && path.matches("/api/knowledge/documents/[0-9]+/rechunk/session")) return "tenant.knowledge.write";
        if ("GET".equals(method) && path.matches("/api/knowledge/units/[0-9]+")) return "tenant.knowledge.read";
        if ("GET".equals(method) && path.matches("/api/knowledge/preview/[A-Za-z0-9-]+/(units|source|fragments|chunks)")) return "tenant.knowledge.write";
        if ("POST".equals(method) && path.matches("/api/knowledge/preview/[A-Za-z0-9-]+/(adjust|resegment)")) return "tenant.knowledge.write";
        if ("GET".equals(method) && path.matches("/api/knowledge(|/documents|/upload-policy|/documents/[0-9]+/versions|/versions/[0-9]+/chunks|/chunks/search|/recalls|/[0-9]+/index-tasks|/storage/(instances|resources))")) return "tenant.knowledge.read";
        if ("POST".equals(method) && path.matches("/api/knowledge/(recall|qa)")) return "tenant.knowledge.recall";
        if (("POST".equals(method) || "PUT".equals(method) || "DELETE".equals(method))
                && path.matches("/api/knowledge(|/[0-9]+(/status)?|/documents(/[0-9]+(/rechunk(/preview)?)?|/upload(/preview(/resource)?|/parse(/[A-Za-z0-9-]+)?|/commit)?)?|/preview/[A-Za-z0-9-]+|/versions/[0-9]+/(publish|offline)|/[0-9]+/index-tasks/[0-9]+/replay)")) return "tenant.knowledge.write";
        return null;
    }

    /**
     * 处理记忆相关数据，并返回处理结果。
     * @param method HTTP 请求方法。
     * @param path 请求路径。
     * @return 返回处理后的记忆文本或标识。
     */
    private static String memory(String method, String path) {
        if ("GET".equals(method) && path.matches("/api/memory-libraries(|/[0-9]+/(rules|semantic|subjects|audit|tasks(/[0-9]+)?|entries/[0-9]+/(history|event-candidates))|/agents/[0-9]+/mounts)")) return "tenant.memory.read";
        if ("POST".equals(method) && path.matches("/api/memory-libraries/[0-9]+/entries/search")) return "tenant.memory.read";
        if (("POST".equals(method) || "PUT".equals(method) || "DELETE".equals(method))
                && path.matches("/api/memory-libraries(|/[0-9]+(|/semantic|/rules(/[0-9]+)?|/entries/[0-9]+(/(confirm|resolve-event))?|/subject-memories|/tasks/[0-9]+/retry)|/agents/[0-9]+/mounts/[0-9]+)")) return "tenant.memory.write";
        return null;
    }
}
