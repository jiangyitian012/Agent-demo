package com.aic4j.service;

/** 在单独配置的隔离运行环境中执行技能脚本。 */
public interface SkillSandboxService {
    String executePython(String script, String input);
}
