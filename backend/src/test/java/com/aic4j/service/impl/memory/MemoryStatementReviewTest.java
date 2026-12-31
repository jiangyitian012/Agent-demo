package com.aic4j.service.impl.memory;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.aic4j.entity.Agent;
import com.aic4j.entity.MemoryRule;
import com.aic4j.service.ModelService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** 语义复核异常不能放行候选，事件候选仍走原有流程。 */
class MemoryStatementReviewTest {
    private final ObjectMapper json = new ObjectMapper();
    private final ModelService models = mock(ModelService.class);
    private final MemoryEvidenceExtractor extractor = new MemoryEvidenceExtractor(models, json);

    /** 连续两次模型调用分别产生候选和布尔结果，最终只保留通过复核的用户原话。 */
    @Test
    void extractsOnlyReviewedFacts() throws Exception {
        String items = "[{\"type\":\"FACT\",\"content\":\"原话\"}]";
        when(models.chat(anyString(), anyString(), anyString(), anyString()))
                .thenReturn("候选 " + items, "[true]", items, "[false]");
        assertEquals(json.readTree(items), extractor.extract(agent(), rule(), "原话"));
        assertTrue(extractor.extract(agent(), rule(), "原话").isEmpty());
    }

    /** 审核拒绝事实时不丢失同批次事件，合法事实按原顺序保留。 */
    @Test
    void reviewFiltersOnlyRejectedStatements() throws Exception {
        when(models.chat(anyString(), anyString(), anyString(), anyString())).thenReturn("[false,true]");
        JsonNode items = json.readTree("[{\"type\":\"FACT\",\"content\":\"别人的描述\"},"
                + "{\"type\":\"EVENT\",\"content\":\"日程\"},"
                + "{\"type\":\"PROFILE\",\"content\":\"本人的描述\"}]");
        JsonNode result = extractor.reviewStatements(agent(), rule(), "测试原话", json.createArrayNode(), items);
        assertEquals(2, result.size());
        assertEquals("EVENT", result.get(0).path("type").asText());
        assertEquals("本人的描述", result.get(1).path("content").asText());
    }

    /** 复核模型返回错误数量或错误类型时抛错，由上层重试而非默认放行。 */
    @Test
    void malformedReviewFailsClosed() throws Exception {
        final JsonNode items = json.readTree("[{\"type\":\"FACT\",\"content\":\"原话\"}]");
        when(models.chat(anyString(), anyString(), anyString(), anyString()))
                .thenReturn("[true,false]", "[1]");
        for (int index = 0; index < 2; index++) {
            assertThrows(IllegalStateException.class, new Executable() {
                public void execute() throws Throwable {
                    extractor.reviewStatements(agent(), rule(), "原话", json.createArrayNode(), items);
                }
            });
        }
    }

    /** 不含普通事实和画像时不新增模型调用。 */
    @Test
    void eventOnlyDoesNotRunStatementReview() throws Exception {
        JsonNode events = json.readTree("[{\"type\":\"EVENT\",\"content\":\"明天出差\"}]");
        assertEquals(events, extractor.reviewStatements(agent(), rule(), "明天出差", json.createArrayNode(), events));
        verifyNoInteractions(models);
    }

    /** 创建测试用智能体。 */
    private Agent agent() {
        Agent item = new Agent();
        item.provider = "DEEPSEEK";
        item.model = "test";
        return item;
    }

    /** 创建测试用事实规则。 */
    private MemoryRule rule() {
        MemoryRule item = new MemoryRule();
        item.type = "FACT";
        item.instruction = "用户事实";
        return item;
    }
}
