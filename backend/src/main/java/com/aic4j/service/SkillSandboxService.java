package com.aic4j.service;

/** 在单独配置的隔离运行环境中执行技能脚本。 */
public interface SkillSandboxService {
    /**
     * 执行Python处理并返回相应结果。
     * @param script 脚本文本值。
     * @param input 当前请求输入。
     * @return 返回处理后的Python文本或标识。
     */
    String executePython(String script, String input);
}
