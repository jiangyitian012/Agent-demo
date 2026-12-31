-- 技能库增量补丁：仅新增本项目的表，不修改已有业务数据。
CREATE TABLE IF NOT EXISTS aic4j_skill (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '技能主键 ID，自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID，运行时由服务端身份确定',
 code VARCHAR(64) NOT NULL COMMENT '技能唯一编码，使用小写字母、数字和连字符',
 name VARCHAR(120) NOT NULL COMMENT '技能显示名称',
 description VARCHAR(1024) NOT NULL COMMENT '技能用途及适用场景描述',
 category VARCHAR(80) NOT NULL DEFAULT '' COMMENT '技能分类；空字符串表示未分类',
 enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '技能是否启用：1=启用，0=停用；默认 1',
 created_at DATETIME NOT NULL COMMENT '创建时间',
 updated_at DATETIME NOT NULL COMMENT '最近修改时间',
 UNIQUE KEY uk_skill_tenant_code (tenant_id,code), KEY idx_skill_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技能库基础信息表，按租户保存可复用技能。';

CREATE TABLE IF NOT EXISTS aic4j_skill_version (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '技能版本主键 ID，自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID',
 skill_id BIGINT NOT NULL COMMENT '所属技能 ID',
 version_no VARCHAR(40) NOT NULL COMMENT '版本号，例如 1.0.0',
 status VARCHAR(16) NOT NULL DEFAULT 'DRAFT' COMMENT '版本状态：DRAFT=草稿，PENDING=待审核，PUBLISHED=已发布，OFFLINE=已下线；默认 DRAFT',
 markdown MEDIUMTEXT NOT NULL COMMENT '技能说明正文，采用 SKILL.md 格式',
 triggers_json TEXT NOT NULL COMMENT '自动触发词 JSON 数组；空数组表示不按关键词触发',
 tool_ids_json TEXT NOT NULL COMMENT '允许技能调用的智能体工具编码 JSON 数组；空数组表示不使用工具',
 scripts_enabled TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否允许隔离执行技能脚本：1=允许，0=不允许；默认 0',
 knowledge_mode VARCHAR(12) NOT NULL DEFAULT 'INHERIT' COMMENT '知识策略：INHERIT=继承图流程，REQUIRE=必须检索，OFF=不检索；默认 INHERIT',
 memory_mode VARCHAR(12) NOT NULL DEFAULT 'INHERIT' COMMENT '记忆策略：INHERIT=继承图流程，REQUIRE=必须检索，OFF=不检索；默认 INHERIT',
 input_schema_json TEXT NOT NULL COMMENT '输入参数 JSON Schema；空对象表示未配置',
 output_schema_json TEXT NOT NULL COMMENT '输出参数 JSON Schema；空对象表示未配置',
 created_at DATETIME NOT NULL COMMENT '版本创建时间',
 published_at DATETIME NULL COMMENT '发布时间；NULL=尚未发布',
 UNIQUE KEY uk_skill_version (tenant_id,skill_id,version_no), KEY idx_skill_version_status (tenant_id,skill_id,status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技能版本表，保存操作说明、触发条件、资源策略和工具授权。';

CREATE TABLE IF NOT EXISTS aic4j_skill_asset (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '技能资源主键 ID，自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID',
 version_id BIGINT NOT NULL COMMENT '所属技能版本 ID',
 file_path VARCHAR(500) NOT NULL COMMENT '技能包内相对路径，仅允许 references、assets 或 scripts 目录',
 file_content MEDIUMBLOB NOT NULL COMMENT '技能资源文件内容',
 file_size BIGINT NOT NULL COMMENT '文件大小，单位为字节',
 UNIQUE KEY uk_skill_asset_path (tenant_id,version_id,file_path), KEY idx_skill_asset_version (tenant_id,version_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技能包资源表，保存参考资料、模板和脚本文件。';

CREATE TABLE IF NOT EXISTS aic4j_agent_skill (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '智能体技能挂载主键 ID，自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID',
 agent_id BIGINT NOT NULL COMMENT '所属智能体 ID',
 skill_id BIGINT NOT NULL COMMENT '挂载的技能 ID',
 version_id BIGINT NOT NULL COMMENT '固定使用的已发布技能版本 ID',
 trigger_mode VARCHAR(12) NOT NULL DEFAULT 'AUTO' COMMENT '触发方式：AUTO=自动发现，EXPLICIT=仅显式指定；默认 AUTO',
 priority INT NOT NULL DEFAULT 100 COMMENT '匹配优先级，数字越小越优先；默认 100',
 enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '挂载是否启用：1=启用，0=停用；默认 1',
 created_at DATETIME NOT NULL COMMENT '挂载创建时间',
 updated_at DATETIME NOT NULL COMMENT '最近修改时间',
 UNIQUE KEY uk_agent_skill (tenant_id,agent_id,skill_id), KEY idx_agent_skill_enabled (tenant_id,agent_id,enabled)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能体技能挂载表，控制技能版本、触发方式和优先级。';

CREATE TABLE IF NOT EXISTS aic4j_skill_run (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '技能运行记录主键 ID，自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID',
 agent_id BIGINT NOT NULL COMMENT '执行技能的智能体 ID',
 skill_id BIGINT NOT NULL COMMENT '执行的技能 ID',
 version_id BIGINT NOT NULL COMMENT '本次固定执行的技能版本 ID',
 access_key_id BIGINT NULL COMMENT '第三方接入凭据 ID；NULL=管理端调用',
 subject_hash CHAR(64) NOT NULL COMMENT '用户实体标识摘要，不保存明文用户标识',
 trigger_source VARCHAR(16) NOT NULL COMMENT '触发来源：EXPLICIT=显式指定，RULE=规则匹配，MODEL=模型选择',
 status VARCHAR(16) NOT NULL DEFAULT 'RUNNING' COMMENT '运行状态：RUNNING=执行中，SUCCESS=成功，FAILED=失败；默认 RUNNING',
 detail_json MEDIUMTEXT NOT NULL COMMENT '脱敏的技能选择和步骤信息，JSON 格式',
 created_at DATETIME NOT NULL COMMENT '运行开始时间',
 completed_at DATETIME NULL COMMENT '运行结束时间；NULL=尚未结束',
 KEY idx_skill_run_tenant (tenant_id,created_at), KEY idx_skill_run_agent (tenant_id,agent_id,created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技能运行审计表，记录命中版本、授权主体摘要和运行结果。';

CREATE TABLE IF NOT EXISTS aic4j_skill_test_case (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '技能测试用例主键 ID，自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID',
 skill_id BIGINT NOT NULL COMMENT '所属技能 ID',
 name VARCHAR(120) NOT NULL COMMENT '测试用例名称',
 input_text TEXT NOT NULL COMMENT '测试输入内容',
 expected_text TEXT NOT NULL COMMENT '人工配置的预期结果或检查说明',
 created_at DATETIME NOT NULL COMMENT '测试用例创建时间',
 updated_at DATETIME NOT NULL COMMENT '测试用例最近修改时间',
 KEY idx_skill_case (tenant_id,skill_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技能测试用例表，供调试和回归评估使用。';

CREATE TABLE IF NOT EXISTS aic4j_access_skill_scope (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '凭据技能授权主键 ID，自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID',
 access_key_id BIGINT NOT NULL COMMENT '授权的第三方接入凭据 ID',
 skill_id BIGINT NOT NULL COMMENT '允许该凭据使用的技能 ID',
 created_at DATETIME NOT NULL COMMENT '授权创建时间',
 UNIQUE KEY uk_access_skill_scope (tenant_id,access_key_id,skill_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='第三方凭据与技能的授权关系；没有记录时不得使用该技能。';

CREATE TABLE IF NOT EXISTS aic4j_skill_permission_init (
 id BIGINT PRIMARY KEY COMMENT '完成技能权限初始化的租户 ID',
 completed_at DATETIME NOT NULL COMMENT '技能权限初始化完成时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技能权限迁移标记，防止重启时恢复被撤销的授权。';

CREATE TABLE IF NOT EXISTS aic4j_skill_review (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '技能审核记录主键 ID，自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID',
 skill_id BIGINT NOT NULL COMMENT '所属技能 ID',
 version_id BIGINT NOT NULL COMMENT '审核的技能版本 ID',
 operator_id BIGINT NOT NULL COMMENT '审核操作人 ID；0=系统测试',
 action VARCHAR(16) NOT NULL COMMENT '审核动作：SUBMIT=提交审核，APPROVE=审核通过，REJECT=驳回',
 note VARCHAR(500) NOT NULL DEFAULT '' COMMENT '审核说明；空字符串表示未填写',
 created_at DATETIME NOT NULL COMMENT '审核操作时间',
 KEY idx_skill_review (tenant_id,version_id,created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技能版本审核记录表，保存提交、通过和驳回的操作轨迹。';

CREATE TABLE IF NOT EXISTS aic4j_skill_evaluation (
 id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '技能评估记录主键 ID，自动递增',
 tenant_id BIGINT NOT NULL COMMENT '所属租户 ID',
 skill_id BIGINT NOT NULL COMMENT '被评估技能 ID',
 version_id BIGINT NOT NULL COMMENT '本次使用的技能版本 ID',
 case_id BIGINT NOT NULL COMMENT '测试用例 ID',
 agent_id BIGINT NOT NULL COMMENT '运行测试的智能体 ID',
 status VARCHAR(16) NOT NULL COMMENT '评估状态：RUNNING=运行中，PASS=通过，FAIL=未通过，MANUAL=待人工评估，ERROR=执行出错',
 elapsed_ms BIGINT NULL COMMENT '执行耗时，单位毫秒；NULL=尚未结束',
 input_tokens BIGINT NULL COMMENT '模型输入 Token 数；NULL=模型未提供或尚未统计',
 output_tokens BIGINT NULL COMMENT '模型输出 Token 数；NULL=模型未提供或尚未统计',
 created_at DATETIME NOT NULL COMMENT '评估开始时间',
 completed_at DATETIME NULL COMMENT '评估结束时间；NULL=尚未结束',
 KEY idx_skill_evaluation (tenant_id,skill_id,created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='技能测试评估记录表，保存用例、版本、结果和耗时。';
