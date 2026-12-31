package com.aic4j.service.impl.knowledge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aic4j.entity.ModelConfig;
import com.aic4j.entity.RetrievalModel;
import com.aic4j.mapper.ModelConfigMapper;
import com.aic4j.mapper.RetrievalModelMapper;
import com.aic4j.security.TenantContext;
import com.aic4j.service.ModelService;
import com.aic4j.service.RetrievalModelService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 仅对专用隔离库执行真实模型验收：读取合成 Excel，并真实调用百炼向量、
 * 百炼重排序及 DeepSeek 对话模型。测试不使用模型替身，也不操作现有知识库。
 */
@EnabledIfEnvironmentVariable(named = "AIC4J_RAG_REAL_AUDIT", matches = "1")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
    "spring.sql.init.mode=never",
    "spring.datasource.url=${RAG_TEST_DB_URL}",
    "app.security.master-key-file=${RAG_TEST_MASTER_KEY}",
    "app.rag.pdf-sdk-jar=${RAG_TEST_PDF_SDK}",
    "app.redis.database=${AIC4J_RAG_REDIS_DB:15}"
})
class RagRealModelAuditTest {
    @Autowired private DataSource dataSource;
    @Autowired private RagSpreadsheetParser parser;
    @Autowired private RagSpreadsheetChunker spreadsheetChunks;
    @Autowired private RagPdfParser pdfParser;
    @Autowired private RagLocalOcr localOcr;
    @Autowired private RagDocumentParser documentParser;
    @Autowired private com.aic4j.graph.RagTableQueryPlanner tablePlanner;
    @Autowired private com.aic4j.service.GraphService graph;
    @Autowired private com.aic4j.mapper.AgentMapper agentMapper;
    @Autowired private RetrievalModelService retrieval;
    @Autowired private RetrievalModelMapper retrievalModels;
    @Autowired private ModelService models;
    @Autowired private ModelConfigMapper modelConfigs;
    @Autowired private com.aic4j.service.RagTableService tables;
    @Autowired private com.aic4j.service.RagImportService imports;
    @Autowired private KnowledgeManagementServiceImpl knowledgeService;
    @Autowired private com.aic4j.mapper.KnowledgeMapper knowledgeMapper;
    @Autowired private com.aic4j.mapper.KnowledgeSettingsMapper settingsMapper;
    @Autowired private com.aic4j.mapper.DocumentMapper documentMapper;
    @Autowired private com.aic4j.mapper.KnowledgeDocumentMetaMapper documentMetaMapper;
    @Autowired private com.aic4j.mapper.KnowledgeVersionMapper versionMapper;
    @Autowired private com.aic4j.mapper.KnowledgeChunkMapper chunkMapper;
    @Autowired private com.fasterxml.jackson.databind.ObjectMapper json;


    /** 每次测试后清理当前线程的租户上下文，避免复用线程时携带身份。 */
    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    /**
     * 解析合成表格，核对长编号、时间及大于 20 行的行数，再调用三个真实模型。
     *
     * @throws Exception 真实服务、文件解析或断言失败时向测试框架报告
     */
    @Test
    void parsesSpreadsheetAndCallsRealRetrievalAndChatModels() throws Exception {
        try (java.sql.Connection connection = dataSource.getConnection()) {
            String catalog = connection.getCatalog();
            assertNotNull(catalog);
            assertTrue(catalog.matches("aic4j_rag_audit_[0-9]+"), "拒绝在非隔离测试库运行");
        }
        TenantContext.set(1L);

        List<List<RagSpreadsheetParser.CellValue>> parsed = new ArrayList<List<RagSpreadsheetParser.CellValue>>();
        List<RagSpreadsheetParser.Column> columns = new ArrayList<RagSpreadsheetParser.Column>();
        RagSpreadsheetParser.Visitor visitor = new RagSpreadsheetParser.Visitor() {
            public void beginSheet(int index, String name, int headerRow,
                    List<RagSpreadsheetParser.Column> values, boolean complexHeader, boolean hidden) {
                assertEquals("审核样本", name);
                assertEquals(1, headerRow);
                assertFalse(complexHeader);
                columns.addAll(values);
            }
            public void row(int sheetIndex, int sourceRow,
                    List<RagSpreadsheetParser.CellValue> values, boolean hidden) {
                parsed.add(values);
            }
            public void endSheet(int sheetIndex, int rows) { assertEquals(30, rows); }
            public void emptySheet(int sheetIndex, String name) { throw new AssertionError("工作表不应为空"); }
        };
        try (ByteArrayInputStream input = new ByteArrayInputStream(sampleWorkbook())) {
            parser.parse(input, visitor);
        }
        assertEquals(4, columns.size());
        assertEquals(30, parsed.size());
        assertEquals("00123456789012345678", parsed.get(0).get(0).raw());
        assertEquals(LocalDateTime.of(2026, 9, 8, 13, 41, 2), parsed.get(0).get(2).dateTime());
        int cancelled = 0;
        for (List<RagSpreadsheetParser.CellValue> row : parsed) {
            if ("CANCEL".equals(row.get(1).raw())) cancelled++;
        }
        assertEquals(10, cancelled);

        // 模型配置通过隔离库读取；数据库中保存的密文由指定主密钥文件解密，测试不打印密钥。
        RetrievalModel embedding = retrievalModels.selectOne(new QueryWrapper<RetrievalModel>()
                .eq("provider", "BAILIAN").eq("model_type", "EMBEDDING").last("LIMIT 1"));
        RetrievalModel reranker = retrievalModels.selectOne(new QueryWrapper<RetrievalModel>()
                .eq("provider", "BAILIAN").eq("model_type", "RERANK").last("LIMIT 1"));
        ModelConfig chat = modelConfigs.selectOne(new QueryWrapper<ModelConfig>()
                .eq("provider", "DEEPSEEK").last("LIMIT 1"));
        assertNotNull(embedding, "缺少真实向量模型配置");
        assertNotNull(reranker, "缺少真实重排序模型配置");
        assertNotNull(chat, "缺少真实对话模型配置");
        List<List<Double>> vectors = retrieval.embed(embedding.id,
                List.of("表格状态：CANCEL", "表格状态：FINISHED"), false);
        assertEquals(2, vectors.size());
        assertEquals(1024, vectors.get(0).size());
        List<Map<String, Object>> ranked = retrieval.rerank(reranker.id,
                "查询已取消的记录", List.of("状态 CANCEL", "状态 FINISHED"), 2);
        assertEquals(2, ranked.size());
        String answer = models.chat(chat.provider, chat.model, "请根据提供的数据简短回答。",
                "测试表格有30行，其中10行状态为CANCEL。CANCEL有多少行？");
        assertNotNull(answer);
        assertFalse(answer.isBlank());
        verifyWorkbookLimitsAndTypes();
        verifyLocalOcr();
        verifyLocalPdfParsing();
        verifyBorderlessPdf();
        verifyTextAndWordParsing();
        verifyStoredTable(embedding, reranker, chat);
    }


    /**
     * 在隔离库中写入工作簿，调用真实向量服务建立测试集合，并核对全量精确统计和租户隔离。
     * 测试集合名称使用独立的大编号，创建前确认不存在，结束后只清理本次创建的集合。
     *
     * @param embedding 已配置的真实向量模型
     * @param reranker 已配置的真实重排序模型
     * @throws Exception 数据库、模型或向量服务处理失败时抛出
     */
    private void verifyStoredTable(RetrievalModel embedding, RetrievalModel reranker, ModelConfig chat) throws Exception {
        long proposedId = 3_000_000_000L + (System.currentTimeMillis() % 1_000_000_000L);
        com.aic4j.entity.Knowledge knowledge = new com.aic4j.entity.Knowledge();
        knowledge.id = proposedId;
        knowledge.name = "RAG 隔离验收知识库";
        knowledge.description = "仅包含合成测试数据";
        knowledgeMapper.insert(knowledge);
        assertEquals(proposedId, knowledge.id.longValue(), "测试知识库编号必须使用隔离命名范围");
        String collection = "aic4j_kb_" + knowledge.id + "_m_" + embedding.id;
        assertTrue(collection.matches("aic4j_kb_3[0-9]{9}_m_[0-9]+"));
        assertFalse(retrieval.vectorRequest("/v2/vectordb/collections/has",
                Map.of("collectionName", collection)).path("has").asBoolean(), "测试集合已存在，拒绝覆盖");
        boolean mayHaveCreated = false;
        try {
            com.aic4j.entity.KnowledgeSettings settings = new com.aic4j.entity.KnowledgeSettings();
            settings.id = knowledge.id;
            settings.knowledgeCode = "rag-audit-" + proposedId;
            settings.businessScope = "AGENT";
            settings.chunkStrategy = "AUTO";
            settings.status = "ACTIVE";
            settings.embeddingModelId = embedding.id;
            settings.rerankModelId = reranker.id;
            settings.vectorInstanceId = 1L;
            settings.createdAt = LocalDateTime.now();
            settings.updatedAt = settings.createdAt;
            settingsMapper.insert(settings);

            com.aic4j.entity.Document document = new com.aic4j.entity.Document();
            document.knowledgeId = knowledge.id;
            document.name = "合成订单样本";
            document.content = "合成数据：表格共30行，其中10行状态为CANCEL。";
            documentMapper.insert(document);

            com.aic4j.entity.KnowledgeDocumentMeta meta = new com.aic4j.entity.KnowledgeDocumentMeta();
            meta.id = document.id;
            meta.documentCode = "rag-audit-doc-" + proposedId;
            meta.sourceType = "FILE";
            meta.status = "DRAFT";
            meta.createdAt = LocalDateTime.now();
            meta.updatedAt = meta.createdAt;
            documentMetaMapper.insert(meta);

            com.aic4j.entity.KnowledgeVersion version = new com.aic4j.entity.KnowledgeVersion();
            version.knowledgeId = knowledge.id;
            version.documentId = document.id;
            version.versionNo = "v1";
            version.chunkStrategy = "AUTO";
            version.chunkCount = 1;
            version.publishStatus = "DRAFT";
            version.vectorStatus = "ABSENT";
            version.createdAt = LocalDateTime.now();
            version.updatedAt = version.createdAt;
            versionMapper.insert(version);

            com.aic4j.entity.KnowledgeChunk chunk = new com.aic4j.entity.KnowledgeChunk();
            chunk.knowledgeId = knowledge.id;
            chunk.documentId = document.id;
            chunk.versionId = version.id;
            chunk.chunkNo = 1;
            chunk.chunkText = document.content;
            chunk.vectorStatus = "PENDING";
            chunk.createdAt = LocalDateTime.now();
            chunk.updatedAt = chunk.createdAt;
            chunkMapper.insert(chunk);

            assertEquals(1, tables.importSpreadsheet(version.id, new ByteArrayInputStream(sampleWorkbook())));
            List<Map<String, Object>> snapshots = tables.listTables(version.id);
            assertEquals(1, snapshots.size());
            Map<String, Object> snapshot = snapshots.get(0);
            long tableId = ((Number) snapshot.get("tableId")).longValue();
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> columns = (List<Map<String, Object>>) snapshot.get("columns");
            long statusColumnId = ((Number) columns.get(1).get("columnId")).longValue();
            assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
                public void execute() { tables.countExact(tableId, statusColumnId, "CANCEL"); }
            });

            com.fasterxml.jackson.databind.node.ObjectNode request = json.createObjectNode();
            request.put("reason", "隔离验收测试");
            knowledgeService.prepareDraftIndex(version.id);
            assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
                public void execute() { knowledgeService.versionAction(version.id, "PUBLISHED", request); }
            });
            mayHaveCreated = true;
            com.aic4j.entity.KnowledgeVersion indexed = null;
            // 后台调度器也可能同时领取任务；等待实际索引状态，不依赖单次手动触发的时序。
            for (int attempt = 0; attempt < 40; attempt++) {
                knowledgeService.processIndexTasks();
                indexed = versionMapper.selectById(version.id);
                if ("INDEXED".equals(indexed.vectorStatus) || "FAILED".equals(indexed.vectorStatus)) break;
                Thread.sleep(500);
            }
            assertEquals("INDEXED", indexed.vectorStatus, "真实向量索引未完成");
            assertEquals("DRAFT", indexed.publishStatus, "索引完成前不能自动发布");
            assertEquals(null, documentMetaMapper.selectById(document.id).currentVersionId);
            knowledgeService.versionAction(version.id, "PUBLISHED", request);
            Map<String, Object> counted = tables.countExact(tableId, statusColumnId, "CANCEL");
            assertEquals(10L, ((Number) counted.get("count")).longValue());
            assertEquals(30L, ((Number) counted.get("scannedRows")).longValue());
            assertEquals(0L, ((Number) tables.countExact(tableId, statusColumnId, "cancel").get("count")).longValue());
            assertEquals(0L, ((Number) tables.countExact(tableId, statusColumnId, "CANCEL ").get("count")).longValue());
            long amountColumnId = ((Number) columns.get(3).get("columnId")).longValue();
            Map<String, Object> sum = tables.aggregateNumeric(tableId, amountColumnId, "SUM");
            assertEquals(0, new java.math.BigDecimal("406.1").compareTo(new java.math.BigDecimal(String.valueOf(sum.get("value")))));
            assertEquals(29L, ((Number) sum.get("numericRows")).longValue());
            assertEquals(1L, ((Number) sum.get("emptyRows")).longValue());
            Map<String, Object> average = tables.aggregateNumeric(tableId, amountColumnId, "AVG");
            assertEquals("14.003448275862", average.get("value"));
            assertEquals(false, average.get("exact"));
            assertEquals("HALF_UP_12_DECIMALS", average.get("rounding"));
            Map<String, Object> maximum = tables.aggregateNumeric(tableId, amountColumnId, "MAX");
            assertEquals(0, new java.math.BigDecimal("28").compareTo(new java.math.BigDecimal(String.valueOf(maximum.get("value")))));
            // 文本列求和属于请求参数不匹配，接口应返回 400，不能误报上游不可用。
            assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
                public void execute() { tables.aggregateNumeric(tableId, statusColumnId, "SUM"); }
            });
            Map<String, Object> pageOne = tables.rowsExact(tableId, statusColumnId, "CANCEL", 1, 4);
            assertEquals(10L, ((Number) pageOne.get("count")).longValue());
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> firstRows = (List<Map<String, Object>>) pageOne.get("rows");
            assertEquals(4, firstRows.size());
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> firstCells = (List<Map<String, Object>>) firstRows.get(0).get("cells");
            assertEquals("00123456789012345678", firstCells.get(0).get("rawValue"), "长文本 ID 必须保留前导零");
            Map<String, Object> pageTwo = tables.rowsExact(tableId, statusColumnId, "CANCEL", 2, 4);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> secondRows = (List<Map<String, Object>>) pageTwo.get("rows");
            assertEquals(4, secondRows.size());
            assertEquals(14, ((Number) secondRows.get(0).get("sourceRow")).intValue());
            assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
                public void execute() { tables.rowsExact(tableId, statusColumnId, "CANCEL", 0, 4); }
            });
            // 表格统计基于整个快照，区间端点包含在内，组合条件取交集。
            var filters = json.createArrayNode();
            filters.addObject().put("columnId", statusColumnId).put("op", "IN").putArray("values").add("CANCEL");
            filters.addObject().put("columnId", amountColumnId).put("op", "NUMBER_RANGE").put("min", "3").put("max", "12");
            var plan = json.createObjectNode().put("operation", "SUM").put("columnId", amountColumnId)
                    .put("groupBy", statusColumnId);
            plan.set("filters", filters);
            Map<String, Object> filtered = tables.query(tableId, plan);
            assertEquals(4, filtered.get("count"));
            assertEquals(0, new java.math.BigDecimal("30").compareTo(new java.math.BigDecimal(filtered.get("value").toString())));
            assertEquals(1, ((List<?>) filtered.get("groups")).size());
            assertEquals("2", tables.query(tableId, json.createObjectNode().put("operation", "COUNT_DISTINCT")
                    .put("columnId", statusColumnId)).get("value"));
            assertEquals("29", tables.query(tableId, json.createObjectNode().put("operation", "COUNT_VALUES")
                    .put("columnId", amountColumnId)).get("value"));
            assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
                public void execute() { tables.query(tableId, plan.deepCopy().put("sql", "不允许的字段")); }
            });
            long dateId = ((Number) columns.get(2).get("columnId")).longValue();
            var byTime = json.createObjectNode().put("operation", "ROWS").put("columnId", dateId)
                    .put("order", "DESC").put("pageSize", 2);
            byTime.putArray("filters").addObject().put("columnId", dateId).put("op", "DATE_RANGE")
                    .put("min", "2026-09-08 13:41:02").put("max", "2026-09-08 13:45:00");
            Map<String, Object> dated = tables.query(tableId, byTime);
            assertEquals(30, dated.get("count"));
            assertEquals(31, ((Map<?, ?>) ((List<?>) dated.get("rows")).get(0)).get("sourceRow"));
            Map<String, Object> planned = tablePlanner.countIfUnambiguous(knowledge.id, "状态为CANCEL的行数");
            assertEquals("COMPLETE", planned.get("status"));
            assertTrue(String.valueOf(planned.get("evidence")).contains("10"));
            try (com.aic4j.model.ModelCallContext context =
                    com.aic4j.model.ModelCallContext.open(null, null, null, false)) {
                context.setKnowledgeTagGroups(Map.of(knowledge.id, List.of(List.of("不可访问标签"))));
                assertEquals("NOT_APPLICABLE", tablePlanner.countIfUnambiguous(knowledge.id, "状态为CANCEL的行数").get("status"));
                assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
                    public void execute() { tables.countExact(tableId, statusColumnId, "CANCEL"); }
                });
                assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
                    public void execute() { tables.rowsExact(tableId, statusColumnId, "CANCEL", 1, 4); }
                });
                assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
                    public void execute() { tables.aggregateNumeric(tableId, amountColumnId, "SUM"); }
                });
            }
            verifyGraphTableCount(knowledge.id, chat);
            verifyVersionReplacement(knowledge.id, document.id, version.id, tableId, statusColumnId);
            verifyAutomaticImport(knowledge.id);
            verifyAutomaticPdfImport(knowledge.id);
            verifyAutomaticWordImport(knowledge.id);
            verifyAutomaticImageImport(knowledge.id);
            verifyAutomaticMarkdownImport(knowledge.id);
            verifyFailedImportRetry(knowledge.id);
            TenantContext.set(2L);
            assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
                public void execute() { tables.countExact(tableId, statusColumnId, "CANCEL"); }
            });
            assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
                public void execute() { tables.rowsExact(tableId, statusColumnId, "CANCEL", 1, 4); }
            });
            assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
                public void execute() { tables.aggregateNumeric(tableId, amountColumnId, "SUM"); }
            });
        } finally {
            TenantContext.set(1L);
            if (mayHaveCreated) retrieval.vectorRequest("/v2/vectordb/collections/drop",
                    Map.of("collectionName", collection));
        }
    }

    /**
     * 验证已有文档的草稿索引不覆盖旧版本，并拒绝基于过期版本创建的第二个草稿发布。
     *
     * @param knowledgeId 隔离测试知识库标识
     * @param documentId 已发布的合成文档标识
     * @param oldVersionId 初始已发布版本标识
     * @param oldTableId 旧版本表格标识
     * @param oldStatusId 旧版本状态列标识
     * @throws Exception 上传、真实索引或数据库操作失败时抛出
     */
    private void verifyVersionReplacement(long knowledgeId, long documentId, long oldVersionId,
            long oldTableId, long oldStatusId) throws Exception {
        byte[] revised = revisedWorkbook();
        org.springframework.mock.web.MockMultipartFile file = new org.springframework.mock.web.MockMultipartFile(
                "file", "revised.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", revised);
        String oldContent = documentMapper.selectById(documentId).content;
        String firstKey = java.util.UUID.randomUUID().toString().replace("-", "");
        Map<String, Object> first = imports.create(knowledgeId, documentId, firstKey, file);
        Map<String, Object> repeated = imports.create(knowledgeId, documentId, firstKey, file);
        assertEquals(first.get("jobId"), repeated.get("jobId"));
        assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
            public void execute() { imports.create(knowledgeId, null, firstKey, file); }
        });
        Map<String, Object> second = imports.create(knowledgeId, documentId,
                java.util.UUID.randomUUID().toString().replace("-", ""), file);
        long firstJob = ((Number) first.get("jobId")).longValue();
        long secondJob = ((Number) second.get("jobId")).longValue();
        Map<String, Object> firstState = first;
        Map<String, Object> secondState = second;
        for (int attempt = 0; attempt < 60; attempt++) {
            imports.processTasks();
            knowledgeService.processIndexTasks();
            imports.processTasks();
            firstState = imports.status(firstJob);
            secondState = imports.status(secondJob);
            if (("READY".equals(firstState.get("status")) && "READY".equals(secondState.get("status")))
                    || "FAILED".equals(firstState.get("status")) || "FAILED".equals(secondState.get("status"))) break;
            Thread.sleep(500);
        }
        assertEquals("READY", firstState.get("status"), "第一个新版本处理失败：" + firstState.get("lastError"));
        assertEquals("READY", secondState.get("status"), "第二个新版本处理失败：" + secondState.get("lastError"));
        long firstVersion = ((Number) firstState.get("versionId")).longValue();
        long secondVersion = ((Number) secondState.get("versionId")).longValue();
        assertEquals(documentId, versionMapper.selectById(firstVersion).documentId.longValue());
        assertEquals(documentId, versionMapper.selectById(secondVersion).documentId.longValue());
        assertEquals(oldVersionId, documentMetaMapper.selectById(documentId).currentVersionId.longValue());
        assertEquals(oldContent, documentMapper.selectById(documentId).content);
        assertEquals(10L, ((Number) tables.countExact(oldTableId, oldStatusId, "CANCEL").get("count")).longValue());
        assertEquals(2, imports.list(knowledgeId, documentId).size());
        com.fasterxml.jackson.databind.node.ObjectNode reason = json.createObjectNode();
        reason.put("reason", "隔离验收测试");
        knowledgeService.versionAction(firstVersion, "PUBLISHED", reason);
        assertEquals(firstVersion, documentMetaMapper.selectById(documentId).currentVersionId.longValue());
        assertEquals(oldContent, documentMapper.selectById(documentId).content);
        assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
            public void execute() { knowledgeService.versionAction(secondVersion, "PUBLISHED", reason); }
        });
        assertEquals(firstVersion, documentMetaMapper.selectById(documentId).currentVersionId.longValue());
        assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
            public void execute() { tables.countExact(oldTableId, oldStatusId, "CANCEL"); }
        });
        List<Map<String, Object>> snapshots = tables.listTables(firstVersion);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> fields = (List<Map<String, Object>>) snapshots.get(0).get("columns");
        Map<String, Object> count = tables.countExact(((Number) snapshots.get(0).get("tableId")).longValue(),
                ((Number) fields.get(1).get("columnId")).longValue(), "CANCEL");
        assertEquals(9L, ((Number) count.get("count")).longValue());
        assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
            public void execute() { knowledgeService.prepareRechunk(documentId, json.createObjectNode()); }
        });
        TenantContext.set(2L);
        try {
            assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
                public void execute() { imports.list(knowledgeId, documentId); }
            });
            assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
                public void execute() { imports.create(knowledgeId, documentId,
                        java.util.UUID.randomUUID().toString().replace("-", ""), file); }
            });
        } finally {
            TenantContext.set(1L);
        }
    }

    /**
     * 将合成工作簿中的一条状态改为 PENDING，用于区分新旧版本的真实统计。
     *
     * @return 更新后的合成工作簿字节
     * @throws Exception 工作簿读写失败时抛出
     */
    private byte[] revisedWorkbook() throws Exception {
        try (XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(sampleWorkbook()));
                ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            book.getSheetAt(0).getRow(1).getCell(1).setCellValue("PENDING");
            book.write(output);
            return output.toByteArray();
        }
    }


    /**
     * 验证真实 Excel 自动导入、草稿索引、发布与全表统计。
     *
     * @param knowledgeId 本次隔离测试的知识库标识
     * @throws Exception 上传、索引或查询失败时抛出
     */
    private void verifyAutomaticImport(long knowledgeId) throws Exception {
        org.springframework.mock.web.MockMultipartFile file = new org.springframework.mock.web.MockMultipartFile(
                "file", "audit.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", sampleWorkbook());
        String requestKey = java.util.UUID.randomUUID().toString().replace("-", "");
        Map<String, Object> accepted = imports.create(knowledgeId, requestKey, file);
        long jobId = ((Number) accepted.get("jobId")).longValue();
        Map<String, Object> repeated = imports.create(knowledgeId, requestKey, file);
        assertEquals(jobId, ((Number) repeated.get("jobId")).longValue(), "重复请求应返回同一任务");
        Map<String, Object> state = accepted;
        for (int attempt = 0; attempt < 40; attempt++) {
            imports.processTasks();
            knowledgeService.processIndexTasks();
            imports.processTasks();
            state = imports.status(jobId);
            if ("READY".equals(state.get("status")) || "FAILED".equals(state.get("status"))) break;
            Thread.sleep(500);
        }
        assertEquals("READY", state.get("status"), "自动导入任务未完成：" + state.get("lastError"));
        long versionId = ((Number) state.get("versionId")).longValue();
        com.aic4j.entity.KnowledgeVersion version = versionMapper.selectById(versionId);
        assertEquals("DRAFT", version.publishStatus);
        assertEquals("INDEXED", version.vectorStatus);
        assertEquals(null, documentMetaMapper.selectById(version.documentId).currentVersionId);
        com.fasterxml.jackson.databind.node.ObjectNode reason = json.createObjectNode();
        reason.put("reason", "隔离验收测试");
        knowledgeService.versionAction(versionId, "PUBLISHED", reason);
        List<Map<String, Object>> snapshots = tables.listTables(versionId);
        assertEquals(1, snapshots.size());
        Map<String, Object> table = snapshots.get(0);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> fields = (List<Map<String, Object>>) table.get("columns");
        Map<String, Object> count = tables.countExact(((Number) table.get("tableId")).longValue(),
                ((Number) fields.get(1).get("columnId")).longValue(), "CANCEL");
        assertEquals(10L, ((Number) count.get("count")).longValue());
        assertEquals(30L, ((Number) count.get("scannedRows")).longValue());
    }


    /**
     * 使用真实 POI 流式工作簿覆盖隐藏行、缺列、公式及长数值。
     * <p>5000 行只累计数量，验证大文件解析不会要求运营逐条处理。
     *
     * @throws Exception 生成文件或读取实际工作簿失败
     */
    private void verifyWorkbookLimitsAndTypes() throws Exception {
        var output = new ByteArrayOutputStream();
        try (var book = new org.apache.poi.xssf.streaming.SXSSFWorkbook(64)) {
            var sheet = book.createSheet("样本");
            var title = sheet.createRow(0);
            for (int index = 0; index < 6; index++) title.createCell(index).setCellValue("列" + index);
            for (int index = 1; index <= 5000; index++) {
                var line = sheet.createRow(index);
                line.createCell(0).setCellValue("000" + index);
                if (index == 1) {
                    line.setZeroHeight(true);
                    line.createCell(1).setCellFormula("1+1");
                    line.createCell(2).setCellValue(1234567890123456D);
                    line.createCell(3).setBlank();
                    line.createCell(5).setCellValue("007 / CANCEL / 2026-09-08 13:41:02");
                }
            }
            book.write(output);
        }
        final int[] count = {0};
        var consumer = new RagSpreadsheetParser.Visitor() {
            /** 保留表头坐标与空白列。 */
            public void beginSheet(int index, String name, int headerRow, List<RagSpreadsheetParser.Column> columns,
                    boolean complex, boolean hidden) {
                assertEquals(6, columns.size());
            }
            /** 首行包含五类边界值，后续行只保留一个编号。 */
            public void row(int sheet, int row, List<RagSpreadsheetParser.CellValue> values, boolean hidden) {
                count[0]++;
                if (row != 2) return;
                assertTrue(hidden);
                assertEquals("0001", values.get(0).raw());
                assertFalse(values.get(1).reliable());
                assertEquals("1+1", values.get(1).formula());
                assertFalse(values.get(2).reliable());
                assertEquals("EMPTY", values.get(3).type());
                assertEquals("MISSING", values.get(4).type());
                assertEquals("007 / CANCEL / 2026-09-08 13:41:02", values.get(5).raw());
            }
            /** 最后一批也要完整读取。 */
            public void endSheet(int index, int rows) { assertEquals(5000, rows); }
            /** 非空表不得错误识别为空。 */
            public void emptySheet(int index, String name) { throw new AssertionError("样本非空"); }
        };
        parser.parse(new ByteArrayInputStream(output.toByteArray()), consumer);
        assertEquals(5000, count[0]);
        verifyAmbiguousHeaders();
        try (var oversized = new XSSFWorkbook()) {
            oversized.createSheet("列数超限").createRow(0).createCell(256).setCellValue("过宽");
            output.reset();
            oversized.write(output);
            assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
                public void execute() throws Exception {
                    parser.parse(new ByteArrayInputStream(output.toByteArray()), consumer);
                }
            });
        }
    }

    /**
     * 分别生成合并标题表和中途重复表头的表，验证复杂报表不丢列，也不冒充可靠统计。
     *
     * @throws Exception 工作簿生成或读取失败时抛出
     */
    private void verifyAmbiguousHeaders() throws Exception {
        var output = new ByteArrayOutputStream();
        try (var book = new XSSFWorkbook()) {
            var report = book.createSheet("带标题");
            report.createRow(0).createCell(0).setCellValue("本月汇总");
            report.addMergedRegion(new org.apache.poi.ss.util.CellRangeAddress(0, 0, 0, 2));
            report.createRow(1).createCell(2).setCellValue("第三列原文");
            var repeated = book.createSheet("分页");
            for (int i = 0; i < 3; i++) {
                var line = repeated.createRow(i);
                line.createCell(0).setCellValue(i == 1 ? "0001" : "编号");
                line.createCell(1).setCellValue(i == 1 ? "OK" : "状态");
            }
            book.write(output);
        }
        var parts = spreadsheetChunks.split(new ByteArrayInputStream(output.toByteArray()));
        assertEquals(3, parts.size());
        assertTrue(parts.get(0).text().contains("第三列原文"));
        assertTrue(parts.get(0).needsReview());
        assertFalse(parts.get(1).needsReview());
        assertTrue(parts.get(2).needsReview(), "重复表头必须标记不可靠");
    }

    /**
     * 验证本地 SDK 的双栏顺序和页码，确保混排图片进入真实 OCR。
     *
     * @throws Exception PDF 生成或解析失败时抛出
     */
    private void verifyLocalPdfParsing() throws Exception {
        List<com.aic4j.model.KnowledgeChunkDraft> chunks = pdfParser.split(samplePdf(false));
        assertEquals(2, chunks.size());
        assertTrue(chunks.get(0).text().contains("Left column"));
        assertTrue(chunks.get(1).text().contains("Right column"));
        assertEquals(List.of(1), chunks.get(0).sourcePages());
        RagPdfParser.PdfResult mixed = pdfParser.parse(samplePdf(true));
        assertFalse(mixed.warnings().isEmpty(), "OCR 页面需要质量提示");
        boolean imageRecognized = false;
        for (com.aic4j.model.KnowledgeChunkDraft chunk : mixed.chunks()) {
            if (chunk.needsReview() && chunk.text().contains("123")) imageRecognized = true;
        }
        assertTrue(imageRecognized, "混排页面中的图片文字未被本地 OCR 识别");
        // 同一份文件分别走原生文字、双栏、纯扫描、截图表格分支，每页都要留下真实引用。
        var pages = pdfParser.parse(mixedPages());
        var found = new java.util.HashSet<Integer>();
        for (var part : pages.chunks()) {
            assertEquals(1, part.sourcePages().size());
            int page = part.sourcePages().get(0);
            String text = part.text().replace(" ", "");
            if (page == 1 && text.contains("Native")) found.add(page);
            if (page == 2 && text.contains("Rightcolumn")) found.add(page);
            if (page == 3 && part.needsReview() && text.contains("12345")) found.add(page);
            if (page == 4 && part.needsReview() && text.contains("67890")) found.add(page);
        }
        assertEquals(java.util.Set.of(1, 2, 3, 4), found, "混排 PDF 缺页、来源错误或 OCR 内容不符");
        assertTrue(pages.tables().isEmpty(), "截图表格不能直接当作精确数据源");
        verifyCellImage();
    }

    /**
     * 构造带网格线的原生表格，其中一格只有图片且没有文字层。
     * <p>读取文字子节点时不能在 OCR 路由前抛异常，识别结果只作定位依据。
     *
     * @throws Exception 表格绘制、SDK 解析或真实 OCR 失败时抛出
     */
    private void verifyCellImage() throws Exception {
        var output = new ByteArrayOutputStream();
        try (var pdf = new org.apache.pdfbox.pdmodel.PDDocument()) {
            var page = new org.apache.pdfbox.pdmodel.PDPage();
            pdf.addPage(page);
            try (var grid = new org.apache.pdfbox.pdmodel.PDPageContentStream(pdf, page)) {
                for (int r = 0; r <= 6; r++) {
                    grid.moveTo(70, 700 - r * 40);
                    grid.lineTo(520, 700 - r * 40);
                    grid.stroke();
                }
                for (int c = 0; c <= 3; c++) {
                    grid.moveTo(70 + c * 150, 700);
                    grid.lineTo(70 + c * 150, 460);
                    grid.stroke();
                }
                String[] labels = {"Code", "State", "Value"};
                for (int r = 0; r < 6; r++) {
                    for (int c = 0; c < 3; c++) {
                        if (r == 2 && c == 1) continue;
                        grid.beginText();
                        grid.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 12);
                        grid.newLineAtOffset(75 + c * 150, 675 - r * 40);
                        grid.showText(r == 0 ? labels[c] : "R" + r + "C" + c);
                        grid.endText();
                    }
                }
                var image = new java.awt.image.BufferedImage(320, 84, java.awt.image.BufferedImage.TYPE_INT_RGB);
                var g = image.createGraphics();
                g.setColor(java.awt.Color.WHITE);
                g.fillRect(0, 0, 320, 84);
                g.setColor(java.awt.Color.BLACK);
                g.setFont(new java.awt.Font("Arial", java.awt.Font.BOLD, 65));
                g.drawString("54321", 30, 65);
                g.dispose();
                var picture = org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(pdf, image);
                grid.drawImage(picture, 232, 586, 116, 30);
            }
            pdf.save(output);
        }
        var parsed = pdfParser.parse(output.toByteArray());
        boolean found = false;
        for (var part : parsed.chunks()) {
            if (part.needsReview() && part.text().replace(" ", "").contains("54321")) found = true;
        }
        assertTrue(found, "表格中只有图片的一格应由真实 OCR 识别并标记风险");
        for (var table : parsed.tables()) assertFalse(table.reliable(), "含图片的表格不得提供可靠统计");
    }

    /**
     * 用 PDFBox 将四种页面打包成同一份验收文件。末两页没有文字层，
     * 必须经本地 OCR 才能得到测试数字，截图中的横竖线仅属于像素。
     *
     * @return 四页混排文件
     * @throws Exception PDF 或图片编码失败时抛出
     */
    private byte[] mixedPages() throws Exception {
        try (var pdf = new org.apache.pdfbox.pdmodel.PDDocument();
                var columns = org.apache.pdfbox.pdmodel.PDDocument.load(samplePdf(false));
                var output = new ByteArrayOutputStream()) {
            var first = new org.apache.pdfbox.pdmodel.PDPage();
            pdf.addPage(first);
            try (var content = new org.apache.pdfbox.pdmodel.PDPageContentStream(pdf, first)) {
                content.beginText();
                content.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 16);
                content.newLineAtOffset(60, 600);
                content.showText("Native document page for routing verification.");
                content.endText();
            }
            pdf.importPage(columns.getPage(0));
            for (int index = 3; index <= 4; index++) {
                var page = new org.apache.pdfbox.pdmodel.PDPage();
                pdf.addPage(page);
                var image = new java.awt.image.BufferedImage(840, 300, java.awt.image.BufferedImage.TYPE_INT_RGB);
                var g = image.createGraphics();
                g.setColor(java.awt.Color.WHITE);
                g.fillRect(0, 0, 840, 300);
                g.setColor(java.awt.Color.BLACK);
                g.setFont(new java.awt.Font("Arial", java.awt.Font.BOLD, 58));
                if (index == 3) g.drawString("Scan 12345", 60, 160);
                else {
                    g.drawRect(8, 8, 820, 280);
                    g.drawLine(420, 8, 420, 288);
                    g.drawLine(8, 140, 828, 140);
                    g.drawString("Code", 64, 95);
                    g.drawString("State", 490, 95);
                    g.drawString("67890", 64, 235);
                    g.drawString("OK", 490, 235);
                }
                g.dispose();
                try (var content = new org.apache.pdfbox.pdmodel.PDPageContentStream(pdf, page)) {
                    var picture = org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(pdf, image);
                    content.drawImage(picture, 44, 380, 504, 180);
                }
            }
            pdf.save(output);
            return output.toByteArray();
        }
    }

    /**
     * 使用项目现有 PDFBox 生成隔离测试文档，不读取用户资料。
     *
     * @param withImage 是否在页面中增加图片区域
     * @return 合成 PDF 文件字节
     * @throws Exception PDF 文件生成失败时抛出
     */
    private byte[] samplePdf(boolean withImage) throws Exception {
        try (org.apache.pdfbox.pdmodel.PDDocument pdf = new org.apache.pdfbox.pdmodel.PDDocument();
                ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            org.apache.pdfbox.pdmodel.PDPage page = new org.apache.pdfbox.pdmodel.PDPage();
            pdf.addPage(page);
            try (org.apache.pdfbox.pdmodel.PDPageContentStream content =
                    new org.apache.pdfbox.pdmodel.PDPageContentStream(pdf, page)) {
                content.beginText();
                content.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 12);
                content.newLineAtOffset(45, 720);
                content.showText("Left column: alpha introduction.");
                content.newLineAtOffset(0, -20);
                content.showText("Left column: alpha details.");
                content.endText();
                content.beginText();
                content.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 12);
                content.newLineAtOffset(320, 720);
                content.showText("Right column: beta introduction.");
                content.newLineAtOffset(0, -20);
                content.showText("Right column: beta details.");
                content.endText();
                if (withImage) {
                    java.awt.image.BufferedImage image =
                            new java.awt.image.BufferedImage(360, 100, java.awt.image.BufferedImage.TYPE_INT_RGB);
                    java.awt.Graphics2D graphics = image.createGraphics();
                    graphics.setColor(java.awt.Color.WHITE);
                    graphics.fillRect(0, 0, 360, 100);
                    graphics.setColor(java.awt.Color.BLACK);
                    graphics.setFont(new java.awt.Font("Arial", java.awt.Font.BOLD, 36));
                    graphics.drawString("IMAGE TEXT 123", 5, 65);
                    graphics.dispose();
                    org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject picture =
                            org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(pdf, image);
                    content.drawImage(picture, 50, 500, 300, 150);
                }
            }
            pdf.save(output);
            return output.toByteArray();
        }
    }


    /**
     * 使用真实本地 OCR 模型识别合成图片，测试在专用临时目录运行和结果返回。
     *
     * @throws Exception 图片生成或 OCR 推理失败时抛出
     */
    private void verifyLocalOcr() throws Exception {
        java.nio.file.Path folder = java.nio.file.Files.createTempDirectory("aic4j-rag-ocr-test-");
        try {
            java.nio.file.Path imagePath = folder.resolve("sample.png");
            java.awt.image.BufferedImage image =
                    new java.awt.image.BufferedImage(720, 150, java.awt.image.BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D graphics = image.createGraphics();
            graphics.setColor(java.awt.Color.WHITE);
            graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
            graphics.setColor(java.awt.Color.BLACK);
            graphics.setFont(new java.awt.Font("Arial", java.awt.Font.BOLD, 56));
            graphics.drawString("ORDER 12345", 25, 100);
            graphics.dispose();
            javax.imageio.ImageIO.write(image, "png", imagePath.toFile());
            List<String> text;
            try {
                text = localOcr.recognize(List.of(imagePath), folder);
            } catch (java.io.IOException error) {
                java.nio.file.Path log = folder.resolve("ocr-0").resolve("stderr.txt");
                String detail = java.nio.file.Files.isRegularFile(log)
                        ? java.nio.file.Files.readString(log) : "无进程日志";
                throw new AssertionError("合成图片 OCR 执行失败：" + detail, error);
            }
            assertEquals(1, text.size());
            assertTrue(text.get(0).replace(" ", "").contains("12345"), "本地 OCR 未识别合成数字");
            RagDocumentParser.Result imageResult = documentParser.parse(java.nio.file.Files.readAllBytes(imagePath), "audit.png");
            assertTrue(imageResult.chunks().get(0).text().replace(" ", "").contains("12345"));
            assertFalse(imageResult.warnings().isEmpty(), "独立图片的 OCR 结果应保留质量提示");
        } finally {
            List<java.nio.file.Path> paths = new ArrayList<java.nio.file.Path>();
            try (java.util.stream.Stream<java.nio.file.Path> entries = java.nio.file.Files.walk(folder)) {
                java.util.Iterator<java.nio.file.Path> iterator = entries.iterator();
                while (iterator.hasNext()) paths.add(iterator.next());
            }
            java.util.Collections.reverse(paths);
            for (java.nio.file.Path path : paths) java.nio.file.Files.deleteIfExists(path);
        }
    }


    /**
     * 验证四页混排 PDF 从上传、自动分片、真实向量索引到发布与知识召回的完整链路。
     *
     * @param knowledgeId 本次隔离验收使用的知识库标识
     * @throws Exception 文件处理或真实模型调用失败时抛出
     */
    private void verifyAutomaticPdfImport(long knowledgeId) throws Exception {
        org.springframework.mock.web.MockMultipartFile file = new org.springframework.mock.web.MockMultipartFile(
                "file", "audit.pdf", "application/pdf", mixedPages());
        String requestKey = java.util.UUID.randomUUID().toString().replace("-", "");
        Map<String, Object> accepted = imports.create(knowledgeId, requestKey, file);
        long jobId = ((Number) accepted.get("jobId")).longValue();
        Map<String, Object> state = accepted;
        for (int attempt = 0; attempt < 40; attempt++) {
            imports.processTasks();
            knowledgeService.processIndexTasks();
            imports.processTasks();
            state = imports.status(jobId);
            if ("READY_WITH_WARNING".equals(state.get("status")) || "FAILED".equals(state.get("status"))) break;
            Thread.sleep(500);
        }
        assertEquals("READY_WITH_WARNING", state.get("status"), "PDF 自动导入失败：" + state.get("lastError"));
        long versionId = ((Number) state.get("versionId")).longValue();
        com.fasterxml.jackson.databind.node.ObjectNode reason = json.createObjectNode();
        reason.put("reason", "隔离验收测试");
        knowledgeService.versionAction(versionId, "PUBLISHED", reason);
        com.fasterxml.jackson.databind.node.ObjectNode request = json.createObjectNode();
        request.put("knowledgeId", knowledgeId);
        request.put("queryText", "Left column alpha details");
        request.put("candidateK", 20);
        request.put("topK", 5);
        Map<String, Object> recalled = knowledgeService.recall(request);
        assertEquals("HIT", recalled.get("resultStatus"), "PDF 发布后未命中真实知识召回");
        Object hits = recalled.get("hits");
        assertTrue(hits instanceof List<?> && !((List<?>) hits).isEmpty());
    }

    /**
     * 验证 Word 表格快照的自动入库、真实向量索引和发布后的全量等值统计。
     *
     * @param knowledgeId 隔离测试知识库标识
     * @throws Exception 文档、索引或真实模型调用失败时抛出
     */
    private void verifyAutomaticWordImport(long knowledgeId) throws Exception {
        org.springframework.mock.web.MockMultipartFile file = new org.springframework.mock.web.MockMultipartFile(
                "file", "audit.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                sampleWord());
        Map<String, Object> accepted = imports.create(knowledgeId,
                java.util.UUID.randomUUID().toString().replace("-", ""), file);
        long jobId = ((Number) accepted.get("jobId")).longValue();
        Map<String, Object> state = accepted;
        for (int attempt = 0; attempt < 40; attempt++) {
            imports.processTasks();
            knowledgeService.processIndexTasks();
            imports.processTasks();
            state = imports.status(jobId);
            if ("READY_WITH_WARNING".equals(state.get("status")) || "FAILED".equals(state.get("status"))) break;
            Thread.sleep(500);
        }
        assertEquals("READY_WITH_WARNING", state.get("status"), "Word 导入失败：" + state.get("lastError"));
        long versionId = ((Number) state.get("versionId")).longValue();
        com.fasterxml.jackson.databind.node.ObjectNode reason = json.createObjectNode();
        reason.put("reason", "隔离验收测试");
        knowledgeService.versionAction(versionId, "PUBLISHED", reason);
        List<Map<String, Object>> snapshots = tables.listTables(versionId);
        assertEquals(1, snapshots.size());
        Map<String, Object> table = snapshots.get(0);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> fields = (List<Map<String, Object>>) table.get("columns");
        Map<String, Object> count = tables.countExact(((Number) table.get("tableId")).longValue(),
                ((Number) fields.get(1).get("columnId")).longValue(), "CANCEL");
        assertEquals(1L, ((Number) count.get("count")).longValue());
        assertEquals(1L, ((Number) count.get("scannedRows")).longValue());
    }

    /**
     * 验证图片自动 OCR、真实向量索引、发布及真实知识召回。
     *
     * @param knowledgeId 本次隔离测试知识库标识
     * @throws Exception 图片生成、OCR 或真实模型调用失败时抛出
     */
    private void verifyAutomaticImageImport(long knowledgeId) throws Exception {
        java.awt.image.BufferedImage image =
                new java.awt.image.BufferedImage(720, 150, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D graphics = image.createGraphics();
        graphics.setColor(java.awt.Color.WHITE);
        graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
        graphics.setColor(java.awt.Color.BLACK);
        graphics.setFont(new java.awt.Font("Arial", java.awt.Font.BOLD, 56));
        graphics.drawString("ORDER 12345", 25, 100);
        graphics.dispose();
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image, "png", encoded);
        org.springframework.mock.web.MockMultipartFile file = new org.springframework.mock.web.MockMultipartFile(
                "file", "audit.png", "image/png", encoded.toByteArray());
        Map<String, Object> accepted = imports.create(knowledgeId,
                java.util.UUID.randomUUID().toString().replace("-", ""), file);
        long jobId = ((Number) accepted.get("jobId")).longValue();
        Map<String, Object> state = accepted;
        for (int attempt = 0; attempt < 40; attempt++) {
            imports.processTasks();
            knowledgeService.processIndexTasks();
            imports.processTasks();
            state = imports.status(jobId);
            if ("READY_WITH_WARNING".equals(state.get("status")) || "FAILED".equals(state.get("status"))) break;
            Thread.sleep(500);
        }
        assertEquals("READY_WITH_WARNING", state.get("status"), "图片自动导入失败：" + state.get("lastError"));
        long versionId = ((Number) state.get("versionId")).longValue();
        com.fasterxml.jackson.databind.node.ObjectNode reason = json.createObjectNode();
        reason.put("reason", "隔离验收测试");
        knowledgeService.versionAction(versionId, "PUBLISHED", reason);
        com.fasterxml.jackson.databind.node.ObjectNode request = json.createObjectNode();
        request.put("knowledgeId", knowledgeId);
        request.put("queryText", "ORDER 12345");
        request.put("candidateK", 20);
        request.put("topK", 5);
        assertEquals("HIT", knowledgeService.recall(request).get("resultStatus"), "图片发布后未命中知识召回");
    }

    /**
     * 验证 Markdown 标题和长段落自动分片后，真实向量索引及召回链路仍然可用。
     *
     * @param knowledgeId 隔离测试知识库标识
     * @throws Exception 文档处理或真实模型调用失败时抛出
     */
    private void verifyAutomaticMarkdownImport(long knowledgeId) throws Exception {
        String text = "# Audit Manual\n## Retrieval\n\n"
                + "The crystal library uses blue markers for retrieval. ".repeat(18)
                + "\n\n```text\n# keep this as code\n```\n";
        org.springframework.mock.web.MockMultipartFile file = new org.springframework.mock.web.MockMultipartFile(
                "file", "audit.md", "text/markdown", text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Map<String, Object> accepted = imports.create(knowledgeId,
                java.util.UUID.randomUUID().toString().replace("-", ""), file);
        long jobId = ((Number) accepted.get("jobId")).longValue();
        Map<String, Object> state = accepted;
        for (int attempt = 0; attempt < 40; attempt++) {
            imports.processTasks();
            knowledgeService.processIndexTasks();
            imports.processTasks();
            state = imports.status(jobId);
            if ("READY".equals(state.get("status")) || "FAILED".equals(state.get("status"))) break;
            Thread.sleep(500);
        }
        assertEquals("READY", state.get("status"), "Markdown 自动导入失败：" + state.get("lastError"));
        long versionId = ((Number) state.get("versionId")).longValue();
        assertTrue(versionMapper.selectById(versionId).chunkCount >= 4, "标题、正文及代码应分别形成内容块");
        com.fasterxml.jackson.databind.node.ObjectNode reason = json.createObjectNode();
        reason.put("reason", "隔离验收测试");
        knowledgeService.versionAction(versionId, "PUBLISHED", reason);
        com.fasterxml.jackson.databind.node.ObjectNode request = json.createObjectNode();
        request.put("knowledgeId", knowledgeId);
        request.put("queryText", "What markers does the crystal library use for retrieval?");
        request.put("candidateK", 20);
        request.put("topK", 5);
        assertEquals("HIT", knowledgeService.recall(request).get("resultStatus"), "Markdown 发布后未命中知识召回");
    }

    /**
     * 验证无法解析的文件进入失败状态后可以重新排队，且其他租户无法重试。
     *
     * @param knowledgeId 本次隔离测试的知识库标识
     * @throws Exception 等待后台任务时线程中断则抛出
     */
    private void verifyFailedImportRetry(long knowledgeId) throws Exception {
        byte[] invalidPdf = "%PDF-invalid-test".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        org.springframework.mock.web.MockMultipartFile file = new org.springframework.mock.web.MockMultipartFile(
                "file", "invalid.pdf", "application/pdf", invalidPdf);
        Map<String, Object> accepted = imports.create(knowledgeId,
                java.util.UUID.randomUUID().toString().replace("-", ""), file);
        long jobId = ((Number) accepted.get("jobId")).longValue();
        Map<String, Object> state = accepted;
        for (int attempt = 0; attempt < 40; attempt++) {
            imports.processTasks();
            state = imports.status(jobId);
            if ("FAILED".equals(state.get("status"))) break;
            Thread.sleep(250);
        }
        assertEquals("FAILED", state.get("status"), "无效 PDF 不应显示处理成功");
        TenantContext.set(2L);
        try {
            assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
                public void execute() { imports.retry(jobId); }
            });
        } finally {
            TenantContext.set(1L);
        }
        Map<String, Object> retried = imports.retry(jobId);
        assertEquals("QUEUED", retried.get("status"));
        for (int attempt = 0; attempt < 40; attempt++) {
            imports.processTasks();
            state = imports.status(jobId);
            if ("FAILED".equals(state.get("status"))) break;
            Thread.sleep(250);
        }
        assertEquals("FAILED", state.get("status"), "重试不能将无效 PDF 标记为成功");
    }


    /**
     * 使用真实 LangGraph4j 图和对话模型验证精确统计证据进入 NLU、DST、DPL、NLG 链路。
     *
     * @param knowledgeId 当前隔离测试的知识库标识
     * @param chat 当前租户的真实对话模型配置
     * @throws Exception 图执行或清理失败时抛出
     */
    private void verifyGraphTableCount(long knowledgeId, ModelConfig chat) throws Exception {
        com.aic4j.entity.Agent agent = new com.aic4j.entity.Agent();
        agent.name = "RAG 隔离验收智能体";
        agent.provider = chat.provider;
        agent.model = chat.model;
        agent.promptId = 1L;
        agent.knowledgeId = knowledgeId;
        agentMapper.insert(agent);
        String user = "rag-audit-user";
        String session = "rag-" + java.util.UUID.randomUUID().toString();
        try {
            Map<String, Object> result = graph.chat(agent.id, user, session, "请统计状态为CANCEL的行数");
            assertNotNull(result.get("response"));
            assertTrue(String.valueOf(result.get("response")).contains("10"), "图回答没有使用完整统计结果");
            assertTrue(String.valueOf(result.get("evidence")).contains("结构化全量统计"),
                    "图证据没有包含结构化统计来源");
            Map<String, Object> sum = graph.chat(agent.id, user, session, "请计算数量的总和");
            assertTrue(String.valueOf(sum.get("evidence")).contains("406.1"), "全表求和未进入图证据");
            assertTrue(String.valueOf(sum.get("response")).contains("406.1"), "对话模型没有依据全表求和作答");
        } finally {
            graph.clearHistory(agent.id, user, session);
        }
    }


    /**
     * 验证 GB18030 文本、Word 段落、表格和图片的自动解析。
     *
     * @throws Exception 合成文档构建、解析或本地 OCR 失败时抛出
     */
    private void verifyTextAndWordParsing() throws Exception {
        var csv = documentParser.parse(("编号,备注\r\n001,\"含有,逗号\"\r\n002,\"第一行\r\n第二行\"\r\n003,\"含\"\"引号\"\"\"")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8), "audit.csv");
        var csvRows = csv.tables().get(0).rows();
        assertEquals(3, csvRows.size());
        assertEquals("001", csvRows.get(0).cells().get(0).value());
        assertEquals("含有,逗号", csvRows.get(0).cells().get(1).value());
        assertEquals(5, csvRows.get(2).sourceRow());
        assertEquals("含\"引号\"", csvRows.get(2).cells().get(1).value());
        var qa = documentParser.parse("第一章 服务说明\n\n问：如何核对？\n\n答：按版本和来源核对。"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8), "audit.txt");
        assertEquals("QA", qa.chunks().get(1).chunkType());
        assertTrue(qa.chunks().get(1).headingPath().contains("第一章 服务说明"));
        String longText = "甲".repeat(280) + "。" + "乙".repeat(300) + "！" + "丙".repeat(80);
        List<String> natural = RagTextSplitter.split(longText, 500);
        assertEquals(longText, String.join("", natural), "自然边界切分不能丢失或改写原文");
        assertTrue(natural.get(0).endsWith("。"), "长段落应优先在句末切分");
        String emojiText = "甲".repeat(499) + "😀" + "乙".repeat(30);
        List<String> emojiParts = RagTextSplitter.split(emojiText, 500);
        assertEquals(emojiText, String.join("", emojiParts));
        for (String part : emojiParts) {
            assertFalse(Character.isHighSurrogate(part.charAt(part.length() - 1)), "不能切断 Unicode 代理对");
            assertFalse(Character.isLowSurrogate(part.charAt(0)), "不能切断 Unicode 代理对");
        }
        byte[] encoded = "第一段测试内容。\n\n第二段测试内容。".getBytes(java.nio.charset.Charset.forName("GB18030"));
        RagDocumentParser.Result text = documentParser.parse(encoded, "audit.txt");
        assertEquals(2, text.chunks().size());
        assertFalse(text.warnings().isEmpty(), "自动推断编码需要提示");
        String markdown = "# 架构\n## C#\n普通段落。\n\n```java\n# 不是标题\n\nvalue = 1;\n```\n\n- 第一项\n- 第二项";
        RagDocumentParser.Result marked = documentParser.parse(markdown.getBytes(java.nio.charset.StandardCharsets.UTF_8), "audit.md");
        boolean code = false;
        int listItems = 0;
        for (com.aic4j.model.KnowledgeChunkDraft part : marked.chunks()) {
            if ("MARKDOWN_CODE".equals(part.chunkType())) {
                code = true;
                assertTrue(part.text().contains("# 不是标题"));
                assertEquals(List.of("架构", "C#"), part.headingPath());
            }
            if ("MARKDOWN_LIST_ITEM".equals(part.chunkType())) listItems++;
        }
        assertTrue(code, "Markdown 代码围栏应作为一个独立内容块");
        assertEquals(2, listItems);
        RagDocumentParser.Result word = documentParser.parse(sampleWord(), "audit.docx");
        assertTrue(word.chunks().get(2).headingPath().containsAll(List.of("测试一章", "测试一节")));
        boolean foundTable = false;
        boolean foundImage = false;
        for (com.aic4j.model.KnowledgeChunkDraft part : word.chunks()) {
            if ("WORD_TABLE_ROW".equals(part.chunkType())) foundTable = true;
            if ("OCR".equals(part.chunkType()) && part.text().contains("12345")) foundImage = true;
        }
        assertTrue(foundTable, "Word 表格未生成检索内容");
        assertTrue(foundImage, "Word 图片未通过本地 OCR 识别");
        assertFalse(word.warnings().isEmpty());
        assertEquals(1, word.tables().size());
        assertTrue(word.tables().get(0).reliable());
        RagDocumentParser.Result merged = documentParser.parse(sampleMergedWord(), "merged.docx");
        assertEquals(1, merged.tables().size());
        assertFalse(merged.tables().get(0).reliable(), "合并单元格必须禁止精确统计");
    }

    /**
     * 构造含合并单元格的 Word 表格，用于验证不确定结构不会被视为可靠数据。
     *
     * @return 合成 DOCX 文件字节
     * @throws Exception 文档构建失败时抛出
     */
    private byte[] sampleMergedWord() throws Exception {
        try (org.apache.poi.xwpf.usermodel.XWPFDocument document =
                new org.apache.poi.xwpf.usermodel.XWPFDocument();
                ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            org.apache.poi.xwpf.usermodel.XWPFTable table = document.createTable(2, 2);
            table.getRow(0).getCell(0).setText("项目");
            table.getRow(0).getCell(1).setText("结果");
            table.getRow(1).getCell(0).setText("合并项");
            table.getRow(1).getCell(1).setText("CANCEL");
            table.getRow(1).getCell(0).getCTTc().addNewTcPr().addNewVMerge();
            document.write(output);
            return output.toByteArray();
        }
    }

    /**
     * 构造包含普通段落、表格和图片的合成 DOCX，不包含真实用户资料。
     *
     * @return DOCX 文件字节
     * @throws Exception 文档构建失败时抛出
     */
    private byte[] sampleWord() throws Exception {
        try (org.apache.poi.xwpf.usermodel.XWPFDocument document =
                new org.apache.poi.xwpf.usermodel.XWPFDocument();
                ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            var section = document.createParagraph();
            section.setStyle("Heading1");
            section.createRun().setText("测试一章");
            var subsection = document.createParagraph();
            subsection.setStyle("Heading2");
            subsection.createRun().setText("测试一节");
            document.createParagraph().createRun().setText("合成测试文档的正文段落");
            org.apache.poi.xwpf.usermodel.XWPFTable table = document.createTable(2, 2);
            table.getRow(0).getCell(0).setText("字段");
            table.getRow(0).getCell(1).setText("数值");
            table.getRow(1).getCell(0).setText("状态");
            table.getRow(1).getCell(1).setText("CANCEL");
            java.awt.image.BufferedImage image =
                    new java.awt.image.BufferedImage(720, 150, java.awt.image.BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D graphics = image.createGraphics();
            graphics.setColor(java.awt.Color.WHITE);
            graphics.fillRect(0, 0, 720, 150);
            graphics.setColor(java.awt.Color.BLACK);
            graphics.setFont(new java.awt.Font("Arial", java.awt.Font.BOLD, 56));
            graphics.drawString("ORDER 12345", 25, 100);
            graphics.dispose();
            ByteArrayOutputStream picture = new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(image, "png", picture);
            document.createParagraph().createRun().addPicture(new ByteArrayInputStream(picture.toByteArray()),
                    org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_PNG, "sample.png",
                    org.apache.poi.util.Units.toEMU(360), org.apache.poi.util.Units.toEMU(75));
            document.write(output);
            return output.toByteArray();
        }
    }

    /**
     * 构造仅用于验收的合成工作簿，不包含用户的个人数据。
     *
     * @return Excel 文件字节
     * @throws Exception 工作簿生成失败时抛出
     */
    private byte[] sampleWorkbook() throws Exception {
        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            org.apache.poi.ss.usermodel.Sheet sheet = book.createSheet("审核样本");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("编号");
            header.createCell(1).setCellValue("状态");
            header.createCell(2).setCellValue("时间");
            header.createCell(3).setCellValue("数量");
            CellStyle style = book.createCellStyle();
            style.setDataFormat(book.createDataFormat().getFormat("yyyy-mm-dd hh:mm:ss"));
            for (int index = 0; index < 30; index++) {
                Row row = sheet.createRow(index + 1);
                row.createCell(0).setCellValue(index == 0 ? "00123456789012345678" : "TEST-" + index);
                row.createCell(1).setCellValue(index % 3 == 0 ? "CANCEL" : "FINISHED");
                org.apache.poi.ss.usermodel.Cell date = row.createCell(2);
                date.setCellValue(LocalDateTime.of(2026, 9, 8, 13, 41, 2));
                date.setCellStyle(style);
                if (index != 29) row.createCell(3).setCellValue(index == 0 ? 0.1 : index);
            }
            book.write(output);
            return output.toByteArray();
        }
    }
    /**
     * 同一文件验证跨页同名表、空单元格、折行和双栏反例。按合成源的确定坐标核验，
     * 不让对话模型自行判断识别是否准确。
     */
    private void verifyBorderlessPdf() throws Exception {
        java.nio.file.Path folder = java.nio.file.Files.createTempDirectory("rag-table-audit-");
        var file = folder.resolve("layout.pdf");
        try {
            RagLoadSamples.borderless(file);
            var parsed = pdfParser.parse(java.nio.file.Files.readAllBytes(file));
            assertEquals(3, parsed.tables().size(), "双栏正文不能被识别为无边框表");
            // 另取第一页构造无跨页歧义的单独原表，只有完整对齐且表头唯一的样本可用于原文等值查询。
            try (var src = org.apache.pdfbox.pdmodel.PDDocument.load(file.toFile());
                    var single = new org.apache.pdfbox.pdmodel.PDDocument();
                    var output = new ByteArrayOutputStream()) {
                single.importPage(src.getPage(0));
                single.save(output);
                var one = pdfParser.parse(output.toByteArray());
                assertEquals(1, one.tables().size());
                assertTrue(one.tables().get(0).reliable(), "清晰单页原表缺少可靠行列关系");
            }
            int[] pages = {1, 2, 4};
            for (int i = 0; i < pages.length; i++) {
                var table = parsed.tables().get(i);
                assertEquals(8, table.rows().size());
                assertEquals(4, table.columns().size());
                assertFalse(table.reliable(), "重复表头应禁止单页冒充全表");
                for (int line = 1; line <= 8; line++) {
                    var cells = table.rows().get(line - 1).cells();
                    assertEquals("REF-" + pages[i] + "0" + line, cells.get(0).value());
                    assertEquals(i == 1 && line == 3 ? "" : line % 2 == 0 ? "WEST" : "EAST", cells.get(1).value());
                    assertEquals("Item name " + line + (i == 1 && line == 4 ? "\nsecond line" : ""), cells.get(2).value());
                    assertEquals(String.valueOf(line * 17), cells.get(3).value());
                }
            }
        } finally {
            java.nio.file.Files.deleteIfExists(file);
            java.nio.file.Files.deleteIfExists(folder);
        }
    }

}
