-- 仅在本地初始化时补齐示例。独立迁移与生产启动均不得重建用户已删除的示例。
INSERT INTO ai_prompt (id,name,content,description)
 SELECT 1,'通用助手','你是一个严谨、友好的 AI 助手。优先使用给定的上下文回答，不确定时如实说明。','内置示例提示词'
 WHERE NOT EXISTS (SELECT id FROM ai_prompt WHERE id=1);
INSERT INTO ai_agent (id,name,description,provider,model,prompt_id)
 SELECT 1,'智能助手','智能对话与 AI 能力配置','DEMO','local-demo',1
 WHERE NOT EXISTS (SELECT id FROM ai_agent WHERE id=1);
