package com.aic4j.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** 验证模型参与问答前的精确统计路由，避免模型用几个召回片段推算全表。 */
class TableQuestionTest {
    /** 语气和输出格式可以归一化，字段原值仍来自用户原话。 */
    @Test
    void acceptsPresentationOnlySuffixes() {
        String message = "请计算表格中压测金额的总和，不要抽样，直接给出数字。";
        assertTrue(RagTableQueryPlanner.explicitQuestion(message));
        assertEquals("压测金额的总和", RagTableQueryPlanner.statisticalText(message));
        assertTrue(RagTableQueryPlanner.explicitQuestion("请统计表中状态为CANCEL的行数，只给结果"));
        assertTrue(RagTableQueryPlanner.explicitQuestion("金额的平均值是多少？"));
    }

    /** 筛选和分组会影响结果，即使末尾附带输出要求也不能直接走整表聚合。 */
    @Test
    void preservesFiltersAndGrouping() {
        assertFalse(RagTableQueryPlanner.explicitQuestion("请计算表格中金额的总和，仅统计三月，直接给出数字。"));
        assertFalse(RagTableQueryPlanner.explicitQuestion("数量的总和，按部门分组"));
        assertFalse(RagTableQueryPlanner.explicitQuestion("不要抽样，直接给出数字。"));
        assertFalse(RagTableQueryPlanner.explicitQuestion(null));
        assertFalse(RagTableQueryPlanner.explicitQuestion("表".repeat(501) + "金额总和"));
    }
}
