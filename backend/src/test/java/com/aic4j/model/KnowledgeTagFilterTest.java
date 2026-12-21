package com.aic4j.model;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** 校验同组或、跨组且，并确保未知过滤条件不会被静默忽略。 */
class KnowledgeTagFilterTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test void appliesOrWithinGroupsAndAndBetweenGroups() throws Exception {
        List<List<String>> groups = KnowledgeTagFilter.searchFilters(json.readTree(
                "[{\"tags\":[\"产品\",\"技术\"]},{\"tags\":[\"公开\"]}]"));
        assertTrue(KnowledgeTagFilter.matches(List.of("技术", "公开"), groups));
        assertFalse(KnowledgeTagFilter.matches(List.of("技术"), groups));
        assertFalse(KnowledgeTagFilter.matches(List.of("公开"), groups));
        assertFalse(KnowledgeTagFilter.matches(List.of("技术", "公开 "), groups));
    }

    @Test void rejectsUnknownOrEmptyConditions() {
        assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() throws Exception {
                KnowledgeTagFilter.searchFilters(json.readTree("[{\"tags\":[\"技术\"],\"other\":1}]"));
            }
        });
        assertThrows(IllegalArgumentException.class, new Executable() {
            public void execute() throws Exception {
                KnowledgeTagFilter.searchFilters(json.readTree("[{\"tags\":[]}]"));
            }
        });
    }
}
