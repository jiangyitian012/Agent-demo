package com.aic4j;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.TaskScheduler;

/**
 * 核对 MySQL 实际表结构、中文注释补丁和字段字典。
 * <p>
 * 仅在隔离测试库启动完成后读取元数据，不查询业务记录。
 * 按真实字段逐项检查，新增表或列时无需手工修改预期数量。
 */
@EnabledIfEnvironmentVariable(
        named = "AIC4J_IT_DB", matches = "jdbc:mysql://127\\.0\\.0\\.1:3307/aic4j_it_[a-f0-9]{16}(?:\\?.*)?")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.datasource.url=${AIC4J_IT_DB}", "app.security.master-key-file=${AIC4J_IT_KEY}"})
class SchemaCommentsIntegrationTest {
    private static final Pattern CHINESE = Pattern.compile("\\p{IsHan}");

    @Autowired private JdbcTemplate jdbc;
    // 测试上下文会被缓存，禁止它在其他用例断言前领取记忆或索引任务。
    @MockBean private TaskScheduler scheduler;

    /**
     * 校验建库及启动升级后的中文说明，防止仅更新初始化脚本而漏掉老库补丁或字典。
     *
     * @throws IOException 仓库中的注释补丁或字典无法读取时抛出。
     */
    @Test
    void commentsMatchUpgradeScriptsAndDictionary() throws IOException {
        // 兼容从项目根目录及 backend 模块运行测试。
        Path mysql = Path.of("database", "mysql");
        if (!Files.isDirectory(mysql)) mysql = Path.of("..").resolve(mysql);
        String tables = Files.readString(mysql.resolve("upgrade_table_comments.sql"));
        String columns = Files.readString(mysql.resolve("upgrade_column_comments.sql"));
        String dictionary = Files.readString(mysql.resolve("field_dictionary.md"));

        // 隔离库的所有权标记仅供测试清理使用，不属于应用的表结构。
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT t.TABLE_NAME, t.TABLE_COMMENT, c.COLUMN_NAME, c.COLUMN_COMMENT,
                       c.COLUMN_DEFAULT, c.DATA_TYPE
                FROM information_schema.TABLES t
                JOIN information_schema.COLUMNS c
                  ON c.TABLE_SCHEMA = t.TABLE_SCHEMA AND c.TABLE_NAME = t.TABLE_NAME
                WHERE t.TABLE_SCHEMA = DATABASE() AND t.TABLE_TYPE = 'BASE TABLE'
                  AND t.TABLE_NAME <> 'aic4j_test_owner'
                ORDER BY t.TABLE_NAME, c.ORDINAL_POSITION
                """);
        assertFalse(rows.isEmpty(), "未读取到应用表结构");
        String previous = "";
        String section = "";
        for (Map<String, Object> row : rows) {
            String table = (String) row.get("TABLE_NAME");
            if (!table.equals(previous)) {
                // 按表取出字典段落，避免同名字段在其他表出现而被误判为已记录。
                String note = (String) row.get("TABLE_COMMENT");
                assertTrue(CHINESE.matcher(note).find(), table + " 缺中文表注释");
                assertTrue(tables.contains("ALTER TABLE `" + table + "` COMMENT='" + note.replace("'", "''") + "'"), table);
                int start = dictionary.indexOf("## `" + table + "`");
                assertTrue(start >= 0, table + " 缺字段字典");
                int end = dictionary.indexOf("\n## ", start);
                section = dictionary.substring(start, end < 0 ? dictionary.length() : end);
                assertTrue(section.contains(note), table + " 字典中的表用途不一致");
                previous = table;
            }
            String field = (String) row.get("COLUMN_NAME");
            String label = table + "." + field;
            String note = (String) row.get("COLUMN_COMMENT");
            assertTrue(CHINESE.matcher(note).find(), label + " 缺中文字段注释");
            String tuple = "('" + table + "','" + field + "','" + note.replace("'", "''") + "')";
            assertTrue(columns.contains(tuple), label + " 字段补丁不一致");
            assertTrue(section.contains("| `" + field + "` | " + note + " |"), label + " 字段字典不一致");
            // 开关要解释两种取值，历史租户默认值还要说明数据归属。
            if ("tinyint".equals(row.get("DATA_TYPE"))) {
                assertTrue(note.contains("0=") && note.contains("1="), label + " 缺开关取值说明");
            }
            if ("tenant_id".equals(field) && "1".equals(row.get("COLUMN_DEFAULT"))) {
                assertTrue(note.contains("1=aiLanggraph"), label + " 缺历史租户说明");
            }
        }
    }
}
