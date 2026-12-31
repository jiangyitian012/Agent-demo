package com.aic4j.service.impl.skill;

import java.util.Map;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** 校验 Agent Skills 规范的元数据；禁止自定义 YAML 类型和别名展开。 */
public final class SkillMarkdown {
    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     */
    private SkillMarkdown() {}

    /**
     * 处理元数据相关数据，并返回处理结果。
     * @param markdown markdown文本值。
     * @return 返回本次操作生成的结果字段映射。
     */
    public static Map<?, ?> metadata(String markdown) {
        if (markdown == null || markdown.length() > 60000) throw new IllegalArgumentException("技能正文长度不能超过 60000 字符");
        String normalized = markdown.replace("\r\n", "\n");
        if (!normalized.startsWith("---\n")) throw new IllegalArgumentException("SKILL.md 必须以 YAML 元数据开始");
        int end = normalized.indexOf("\n---\n", 4);
        if (end < 0 || end > 6000) throw new IllegalArgumentException("SKILL.md 元数据结束标记无效");
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(0);
        options.setCodePointLimit(7000);
        Object parsed;
        try { parsed = new Yaml(new SafeConstructor(options)).load(normalized.substring(4, end)); }
        catch (RuntimeException error) { throw new IllegalArgumentException("SKILL.md 的 YAML 元数据无效"); }
        if (!(parsed instanceof Map<?, ?>)) throw new IllegalArgumentException("SKILL.md 元数据必须是对象");
        Map<?, ?> data = (Map<?, ?>) parsed;
        Object name = data.get("name"), description = data.get("description");
        if (!(name instanceof String) || !((String) name).matches("[a-z0-9]+(?:-[a-z0-9]+)*") || ((String) name).length() > 64)
            throw new IllegalArgumentException("技能 name 只能使用小写字母、数字和连字符，长度不超过 64");
        if (!(description instanceof String) || ((String) description).isBlank() || ((String) description).length() > 1024)
            throw new IllegalArgumentException("技能 description 不能为空且不能超过 1024 字符");
        if (normalized.substring(end + 5).isBlank()) throw new IllegalArgumentException("SKILL.md 必须包含技能操作说明");
        return data;
    }
}
