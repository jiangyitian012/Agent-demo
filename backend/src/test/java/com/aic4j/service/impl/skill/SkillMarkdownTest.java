package com.aic4j.service.impl.skill;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** 技能包输入验证覆盖合法定义、注入和路径穿越。 */
class SkillMarkdownTest {
    /**
     * 验证标准技能 Markdown 元数据可被解析。
     */
    @Test void acceptsStandardMetadata() {
        assertEquals("doc-summary", SkillMarkdown.metadata("---\nname: doc-summary\ndescription: 总结授权文档\n---\n# 步骤\n读取资料").get("name"));
        SkillServiceImpl.safePath("references/guide.md");
    }

    /**
     * 验证不安全元数据和非法资源路径被拒绝。
     */
    @Test void rejectsUnsafeMetadataAndResourcePaths() {
        assertThrows(IllegalArgumentException.class, new Executable()
        {
        /**
         * 执行当前操作并返回处理结果。
         */
        public void execute() { SkillMarkdown.metadata("---\nname: test\ndescription: !!java/object {}\n---\n正文"); } });
        assertThrows(IllegalArgumentException.class, new Executable()
        {
        /**
         * 执行当前操作并返回处理结果。
         */
        public void execute() { SkillMarkdown.metadata("---\nname: Bad_Name\ndescription: 描述\n---\n正文"); } });
        assertThrows(IllegalArgumentException.class, new Executable()
        {
        /**
         * 执行当前操作并返回处理结果。
         */
        public void execute() { SkillServiceImpl.safePath("references/../../secret.txt"); } });
        assertThrows(IllegalArgumentException.class, new Executable()
        {
        /**
         * 执行当前操作并返回处理结果。
         */
        public void execute() { SkillServiceImpl.safePath("scripts\\..\\secret.py"); } });
        assertThrows(IllegalArgumentException.class, new Executable()
        {
        /**
         * 执行当前操作并返回处理结果。
         */
        public void execute() { SkillServiceImpl.safePath("../SKILL.md"); } });
    }
}
