package com.aic4j.model;

import java.util.List;

/**
 * 解析器输出的通用结构化表格。
 *
 * @param name 可追溯的表格名称，例如 PDF 页面或 Word 表格序号
 * @param ordinal 文件中的表格序号，从零开始
 * @param headerRow 候选表头的来源行号，从一开始
 * @param columns 按来源列号排列的表头定义
 * @param rows 按来源行号排列的数据行
 * @param reliable 表格结构是否满足当前精确查询的基本条件
 */
public record RagStructuredTable(String name, int ordinal, int headerRow,
        List<Column> columns, List<Row> rows, boolean reliable) {
    /**
     * 表格列的原始位置及标题。
     *
     * @param sourceColumn 原始列号，从一开始
     * @param header 原始表头文本
     * @param reliable 表头及该列是否可安全用于精确查询
     */
    public record Column(int sourceColumn, String header, boolean reliable) {}

    /**
     * 表格中一条原始数据行。
     *
     * @param sourceRow 原始行号，从一开始
     * @param cells 按列号排列的单元格列表
     */
    public record Row(int sourceRow, List<Cell> cells) {}

    /**
     * 单元格原文和解析可靠性。
     *
     * @param sourceColumn 原始列号，从一开始
     * @param value 从源文档提取的原始文字
     * @param reliable 值和行列关系是否可安全用于精确查询
     */
    public record Cell(int sourceColumn, String value, boolean reliable) {}
}
