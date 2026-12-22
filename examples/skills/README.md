# 技能库示例

- `markdown-import-demo/SKILL.md`：单文件 Markdown 技能示例。导入后会创建 `1.0.0` 草稿，需要配置并发布后才能挂载。
- `knowledge-memory-demo/agent-introduction.txt`：用于知识库切片、向量召回及重排序的虚构教学文档。

技能的 `name` 在同一租户内必须唯一。如果已导入该示例，再次导入前请先将 `SKILL.md` 中的 `name` 修改为新的小写编码。

`aiLanggraph` 租户中的现成演示使用 `agent-basics-demo` 技能、独立的演示知识库与记忆库，以及 `skill-demo-zhangsan`、`skill-demo-lisi` 两个虚构实体 ID。操作步骤详见前端“使用文档 → 技能库”。
