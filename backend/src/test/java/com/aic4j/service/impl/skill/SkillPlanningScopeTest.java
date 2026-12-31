package com.aic4j.service.impl.skill;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aic4j.entity.AccessKey;
import com.aic4j.entity.AgentSkill;
import com.aic4j.entity.Skill;
import com.aic4j.entity.SkillVersion;
import com.aic4j.mapper.AccessKeyMapper;
import com.aic4j.mapper.AccessSkillScopeMapper;
import com.aic4j.mapper.AgentSkillMapper;
import com.aic4j.mapper.SkillAssetMapper;
import com.aic4j.mapper.SkillMapper;
import com.aic4j.mapper.SkillRunMapper;
import com.aic4j.mapper.SkillVersionMapper;
import com.aic4j.security.ConsoleContext;
import com.aic4j.service.PermissionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** 语义规划目录不能泄露第三方凭据尚未获授权的技能。 */
class SkillPlanningScopeTest {
    /**
     * 删除或清理技能Planning范围测试操作。
     */
    @AfterEach void clear() { ConsoleContext.clear(); }

    /**
     * 验证规划目录只包含当前接入凭据获授权使用的技能。
     */
    @Test void directoryContainsOnlySkillsAuthorizedForTheCallingKey() {
        SkillMapper skills = mock(SkillMapper.class); SkillVersionMapper versions = mock(SkillVersionMapper.class);
        AgentSkillMapper bindings = mock(AgentSkillMapper.class); AccessSkillScopeMapper scopes = mock(AccessSkillScopeMapper.class);
        AccessKeyMapper keys = mock(AccessKeyMapper.class);
        AccessKey key = new AccessKey(); key.id = 9L; key.agentId = 7L; key.enabled = true;
        when(keys.selectById(9L)).thenReturn(key);
        AgentSkill binding = new AgentSkill(); binding.agentId = 7L; binding.skillId = 11L; binding.versionId = 12L;
        binding.triggerMode = "AUTO"; binding.enabled = true;
        when(bindings.selectList(any())).thenReturn(List.of(binding));
        Skill skill = new Skill(); skill.id = 11L; skill.code = "summary"; skill.name = "摘要"; skill.enabled = true;
        when(skills.selectById(11L)).thenReturn(skill);
        SkillVersion version = new SkillVersion(); version.id = 12L; version.skillId = 11L; version.status = "PUBLISHED";
        version.markdown = "---\nname: summary\ndescription: 整理资料\n---\n# 操作\n阅读资料";
        version.triggersJson = "[\"整理报告\"]";
        when(versions.selectById(12L)).thenReturn(version);
        when(scopes.selectCount(any())).thenReturn(0L, 1L);
        SkillRuntimeServiceImpl service = new SkillRuntimeServiceImpl(skills, versions, mock(SkillAssetMapper.class),
                bindings, scopes, keys, mock(SkillRunMapper.class), mock(PermissionService.class), new ObjectMapper());
        assertTrue(service.planningDirectory(7L, 9L).isEmpty());
        List<Map<String, String>> allowed = service.planningDirectory(7L, 9L);
        assertEquals(1, allowed.size()); assertEquals("summary", allowed.get(0).get("code"));
        assertEquals("整理报告", allowed.get(0).get("examples"));
    }
}
