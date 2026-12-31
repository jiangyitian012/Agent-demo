package com.aic4j.security;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 服务端注册权限编码与接口归属；未知接口默认拒绝。 */
public final class PermissionRegistry {
    /**
     * 不可变数据记录，承载Item相关字段。
     */
    public record Item(String code, String label, String plane, String kind, String group) {}
    private static final List<Item> ITEMS = create();
    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     */
    private PermissionRegistry() {}

    /**
     * 查询当前组件管理的数据列表。
     * @return 返回符合当前查询条件的记录列表。
     */
    public static List<Item> items() { return ITEMS; }
    /**
     * 查询并返回权限Registry操作。
     * @param code 业务编码。
     * @return 返回本次处理得到的权限Registry操作对象或结果。
     */
    public static Item find(String code) {
        for (Item item : ITEMS) if (item.code().equals(code)) return item;
        return null;
    }
    /**
     * 判断租户管理是否满足当前处理条件。
     * @return 返回查询得到的租户管理列表。
     */
    public static Set<String> requiredTenantAdministration() {
        return Set.of("menu.tenant.members", "menu.tenant.roles", "tenant.members.read", "tenant.members.write",
                "tenant.roles.read", "tenant.roles.write");
    }

    /**
     * 创建或保存权限Registry操作，并返回操作结果。
     * @return 返回查询得到的权限Registry操作列表。
     */
    private static List<Item> create() {
        List<Item> list = new ArrayList<Item>();
        add(list, "PLATFORM", "租户管理", "tenants", "租户管理", "租户查看", "tenants.read", "租户维护", "tenants.write", "租户管理员", "tenants.admin", "租户权限上限", "tenants.grant");
        add(list, "PLATFORM", "平台成员", "members", "成员管理", "查看成员", "members.read", "维护成员", "members.write");
        add(list, "PLATFORM", "平台角色", "roles", "角色管理", "查看角色", "roles.read", "维护角色及授权", "roles.write");
        add(list, "PLATFORM", "权限目录", "permissions", "权限目录", "查看权限目录", "permissions.read", "维护权限目录", "permissions.write");
        add(list, "PLATFORM", "历史迁移", "migration", "历史记忆归属", "查看迁移", "migration.read", "确认迁移", "migration.write");
        add(list, "PLATFORM", "使用文档", "docs", "使用文档");
        add(list, "TENANT", "图流程调试", "graph", "图流程调试", "运行和查看对话", "graph.run");
        add(list, "TENANT", "智能体", "agents", "智能体开发", "查看智能体", "agents.read", "维护智能体", "agents.write");
        add(list, "TENANT", "MCP 与工具", "tools", "MCP 与工具", "查看工具目录", "tools.read",
                "维护服务与密钥", "tools.write", "挂载智能体工具", "tools.bind", "运行智能体工具", "tools.use",
                "向第三方授权工具", "tools.grant");
        add(list, "TENANT", "技能库", "skills", "技能库", "查看技能与运行", "skills.read", "维护技能", "skills.write", "发布和下线技能", "skills.publish", "执行技能", "skills.run");
        add(list, "TENANT", "模型", "models", "模型配置", "查看模型配置", "models.read", "维护及测试模型", "models.write");
        add(list, "TENANT", "提示词", "prompts", "提示词模板", "查看提示词", "prompts.read", "维护提示词", "prompts.write");
        add(list, "TENANT", "知识库", "knowledge", "知识库", "查看知识", "knowledge.read", "维护知识", "knowledge.write", "召回与问答", "knowledge.recall");
        add(list, "TENANT", "记忆库", "memory", "记忆库", "查看记忆", "memory.read", "维护记忆", "memory.write");
        add(list, "TENANT", "接入凭据", "access", "第三方接入", "查看凭据", "access.read", "管理凭据", "access.write");
        add(list, "TENANT", "成员管理", "members", "成员与权限", "查看成员", "members.read", "维护成员", "members.write");
        add(list, "TENANT", "角色管理", "roles", "角色管理", "查看角色", "roles.read", "维护角色及授权", "roles.write");
        add(list, "TENANT", "使用文档", "docs", "使用文档");
        return List.copyOf(list);
    }

    /**
     * 创建或保存权限Registry操作，并返回操作结果。
     * @param list 列表数据列表。
     * @param plane plane文本值。
     * @param group 分组文本值。
     * @param menu 菜单文本值。
     * @param menuLabel 菜单Label文本值。
     * @param pairs pairs文本值。
     */
    private static void add(List<Item> list, String plane, String group, String menu, String menuLabel, String... pairs) {
        String prefix = plane.toLowerCase();
        list.add(new Item("menu." + prefix + "." + menu, menuLabel, plane, "MENU", group));
        for (int index = 0; index + 1 < pairs.length; index += 2)
            list.add(new Item(prefix + "." + pairs[index + 1], pairs[index], plane, "API", group));
    }
}
