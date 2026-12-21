package com.aic4j.service;

import java.util.List;
import java.util.Map;

/** 只在当前租户和智能体授权范围内发现、加载和执行技能。 */
public interface SkillRuntimeService {
    Map<String, Object> select(long agentId, long accessKeyId, String subjectId, String message, String requestedCode, String requestedVersion,
            String provider, String model);
    void authorize(long runId, long agentId);
    void finish(long runId, boolean success, String detail);
    void recordStep(long runId, long agentId, String type, String name, String status);
    String instructions(long runId, long agentId);
    String readResource(long runId, long agentId, String path);
    String script(long runId, long agentId, String path);
    boolean scriptsEnabled(long runId, long agentId);
    void validateInput(long runId, long agentId, Object input);
    void validateOutput(long runId, long agentId, String output);
    String outputSchema(long runId, long agentId);
    List<String> allowedTools(long runId, long agentId);
}
