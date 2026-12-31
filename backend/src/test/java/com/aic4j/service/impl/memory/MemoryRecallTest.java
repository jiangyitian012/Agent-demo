package com.aic4j.service.impl.memory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aic4j.entity.Agent;
import com.aic4j.entity.MemoryDetail;
import com.aic4j.entity.MemoryEntry;
import com.aic4j.entity.MemoryMount;
import com.aic4j.entity.MemoryRule;
import com.aic4j.mapper.AgentMapper;
import com.aic4j.mapper.MemoryDetailMapper;
import com.aic4j.mapper.MemoryEntryMapper;
import com.aic4j.mapper.MemoryEventMetaMapper;
import com.aic4j.mapper.MemoryMountMapper;
import com.aic4j.mapper.MemoryRuleMapper;
import com.aic4j.service.MemorySemanticService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.AdditionalAnswers;

/** 将排序服务固定为原序，独立核对数据库读取边界、画像历史和跨库选择规则。 */
class MemoryRecallTest {
    private final AgentMapper agents = mock(AgentMapper.class);
    private final MemoryMountMapper mounts = mock(MemoryMountMapper.class);
    private final MemoryEntryMapper entries = mock(MemoryEntryMapper.class);
    private final MemoryDetailMapper details = mock(MemoryDetailMapper.class);
    private final MemoryEventMetaMapper events = mock(MemoryEventMetaMapper.class);
    private final MemoryRuleMapper rules = mock(MemoryRuleMapper.class);
    private final MemorySemanticService semantic = mock(MemorySemanticService.class);
    private final MemoryMount mount = new MemoryMount();
    private final MemoryRecall recall = new MemoryRecall(agents, mounts, entries, details, events, rules,
            semantic, new ObjectMapper());

    /** 只授权一个库，防止默认库或其他挂载影响查询计数。 */
    @BeforeEach
    void configure() {
        mount.libraryId = 7L;
        mount.ruleIdsJson = "[]";
        when(agents.selectById(1L)).thenReturn(new Agent());
        when(mounts.selectList(any())).thenReturn(List.of(mount));
        when(semantic.rankForDebug(eq(7L), anyString(), any(), any(), anyMap()))
                .thenAnswer(AdditionalAnswers.returnsArgAt(2));
    }

    /** 未绑定的自定义实体不允许回退到用户名，连正文查询都不应发生。 */
    @Test
    void skipsUnboundLibrary() {
        mount.entityIdField = "device";
        assertTrue(recall.read(1L, "user", Map.of(), "问题", null, false).isEmpty());
        verifyNoInteractions(entries, details, events, semantic);
    }

    /** 五千条历史事实只发十次详情批查，保留原序前五条且不查事件。 */
    @Test
    void boundsQueriesForLargeLibrary() {
        List<MemoryEntry> found = new ArrayList<>();
        for (long id = 1; id <= 5000; id++) {
            found.add(entry(id));
        }
        when(entries.selectList(any())).thenReturn(found);
        List<String> results = recall.read(1L, "user", Map.of(), "问题", null, false);
        assertEquals(List.of("记录1", "记录2", "记录3", "记录4", "记录5"), results);
        verify(details, times(10)).selectByIds(anyCollection());
        verifyNoInteractions(events, rules);
    }

    /** 无规则详情和不允许的历史画像不能混入结果，历史查询应明确标注。 */
    @Test
    void filtersByRuleAndHistory() {
        mount.ruleIdsJson = "[12]";
        when(entries.selectList(any())).thenReturn(List.of(entry(1), entry(2), entry(3)));
        MemoryDetail current = profile(1, "ACTIVE");
        MemoryDetail older = profile(2, "SUPERSEDED");
        when(details.selectByIds(List.of(1L, 2L, 3L))).thenReturn(List.of(current, older));
        MemoryRule rule = new MemoryRule();
        rule.fieldsJson = "[{\"code\":\"color\"}]";
        when(rules.selectById(12L)).thenReturn(rule);
        List<String> currentOnly = recall.read(1L, "user", Map.of(), "偏好", null, false);
        assertEquals(1, currentOnly.size());
        assertTrue(currentOnly.get(0).startsWith("当前画像"));
        List<String> history = recall.read(1L, "user", Map.of(), "以前的偏好", null, null);
        assertEquals(2, history.size());
        assertTrue(history.get(1).startsWith("历史画像"));
        verify(rules, times(2)).selectById(12L);
    }

    /** 事件批查结果必须同时用于时间筛选和最终不确定证据标注。 */
    @Test
    void keepsDeferredEventLabel() {
        when(entries.selectList(any())).thenReturn(List.of(entry(4)));
        MemoryDetail event = profile(4, "DEFERRED");
        event.type = "EVENT";
        when(details.selectByIds(List.of(4L))).thenReturn(List.of(event));
        Map<String, Object> trace = recall.debug(1L, "user", Map.of(), "行程", false);
        assertTrue(trace.get("memories").toString().contains("尚未关联到具体记录"));
        verify(events).selectByIds(List.of(4L));
    }

    /** 概览问题先保留少数类型的位置，再以事实补足，重复文本只出现一次。 */
    @Test
    void balancesOverviewAcrossTypes() {
        RecallResult result = new RecallResult();
        for (int index = 0; index < 30; index++) {
            result.add("FACT", "事实" + index);
        }
        result.add("DEFERRED", "待确认");
        result.add("SKILL", "历史方法");
        result.add("DEFERRED", "待确认");
        List<String> overview = result.select(true);
        assertEquals(20, overview.size());
        assertEquals(List.of("待确认", "事实0", "事实1", "事实2", "历史方法"), overview.subList(0, 5));
    }

    /**
     * @param id 模拟条目编号
     * @return 能直观看出排序的正文
     */
    private MemoryEntry entry(long id) {
        MemoryEntry row = new MemoryEntry();
        row.id = id;
        row.content = "记录" + id;
        return row;
    }

    /**
     * @param id 对应条目编号
     * @param status 当前或历史状态
     * @return 同一规则下的画像详情
     */
    private MemoryDetail profile(long id, String status) {
        MemoryDetail row = new MemoryDetail();
        row.id = id;
        row.ruleId = 12L;
        row.type = "PROFILE";
        row.status = status;
        row.fieldCode = "color";
        return row;
    }
}
