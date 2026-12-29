package com.aic4j.model;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** 校验同组或、跨组且，并确保未知过滤条件不会被静默忽略。 */
class KnowledgeTagFilterTest {
    private final ObjectMapper json = new ObjectMapper();

    /**
     * 验证标签组内部按或匹配，不同标签组之间按且匹配。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test void appliesOrWithinGroupsAndAndBetweenGroups() throws Exception {
        List<List<String>> groups = KnowledgeTagFilter.searchFilters(json.readTree(
                "[{\"tags\":[\"产品\",\"技术\"]},{\"tags\":[\"公开\"]}]"));
        assertTrue(KnowledgeTagFilter.matches(List.of("技术", "公开"), groups));
        assertFalse(KnowledgeTagFilter.matches(List.of("技术"), groups));
        assertFalse(KnowledgeTagFilter.matches(List.of("公开"), groups));
        assertFalse(KnowledgeTagFilter.matches(List.of("技术", "公开 "), groups));
    }

    /**
     * 验证未知标签条件和空条件会被拒绝。
     */
    @Test void rejectsUnknownOrEmptyConditions() {
        assertThrows(IllegalArgumentException.class, new Executable()
        {
            /**
             * 执行当前操作并返回处理结果。
             * @throws Exception 数据处理、模型调用或外部依赖执行失败时抛出。
             */
            public void execute() throws Exception {
                KnowledgeTagFilter.searchFilters(json.readTree("[{\"tags\":[\"技术\"],\"other\":1}]"));
            }
        });
        assertThrows(IllegalArgumentException.class, new Executable()
        {
            /**
             * 执行当前操作并返回处理结果。
             * @throws Exception 数据处理、模型调用或外部依赖执行失败时抛出。
             */
            public void execute() throws Exception {
                KnowledgeTagFilter.searchFilters(json.readTree("[{\"tags\":[]}]"));
            }
        });
    }
}
