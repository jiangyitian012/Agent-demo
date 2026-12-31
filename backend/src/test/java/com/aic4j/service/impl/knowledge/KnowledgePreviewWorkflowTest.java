package com.aic4j.service.impl.knowledge;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aic4j.entity.*;
import com.aic4j.mapper.*;
import com.aic4j.security.TenantContext;
import com.aic4j.service.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;

/** 使用隔离的模拟数据检查预览确认、租户边界及保存内容。 */
class KnowledgePreviewWorkflowTest {
    private final KnowledgeMapper knowledge = mock(KnowledgeMapper.class);
    private final KnowledgeSettingsMapper settings = mock(KnowledgeSettingsMapper.class);
    private final DocumentMapper documents = mock(DocumentMapper.class);
    private final KnowledgeDocumentMetaMapper metadata = mock(KnowledgeDocumentMetaMapper.class);
    private final KnowledgeVersionMapper versions = mock(KnowledgeVersionMapper.class);
    private final KnowledgeChunkMapper chunks = mock(KnowledgeChunkMapper.class);
    private final KnowledgeChunkMetaMapper chunkMeta = mock(KnowledgeChunkMetaMapper.class);
    private final KnowledgeUnitMapper units = mock(KnowledgeUnitMapper.class);
    private final KnowledgeRecallMapper recalls = mock(KnowledgeRecallMapper.class);
    private final KnowledgeTaskMapper tasks = mock(KnowledgeTaskMapper.class);
    private final KnowledgeResourceMapper resources = mock(KnowledgeResourceMapper.class);
    private final AgentMapper agents = mock(AgentMapper.class);
    private final ModelService models = mock(ModelService.class);
    private final RetrievalModelService retrieval = mock(RetrievalModelService.class);
    private final ToolModelService tools = mock(ToolModelService.class);
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final KnowledgeManagementServiceImpl service = new KnowledgeManagementServiceImpl(
            knowledge, settings, documents, metadata, versions, chunks, chunkMeta, units, recalls,
            tasks, resources, agents, json, models, retrieval, tools, mock(PlatformTransactionManager.class));
    private final KnowledgeUploadPreviewServiceImpl previews = new KnowledgeUploadPreviewServiceImpl(service, resources);

    /**
     * 每个测试后关闭预览后台线程并清除线程中的租户上下文。
     */
    @AfterEach void clean() { previews.stop(); TenantContext.clear(); }

    /**
     * 验证预览编辑结果可保存，其他租户不能访问该预览。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test
    void editedPreviewIsSavedAndCannotBeAccessedFromAnotherTenant() throws Exception {
        TenantContext.set(1);
        Knowledge kb = new Knowledge(); kb.id = 11L;
        when(knowledge.selectById(11L)).thenReturn(kb);
        String ocr = "## 第 20 页\n# 烟熏排骨\n主料：猪肋排。\n# 烹制方法\n①洗净。\n"
                + "## 第 21 页\n②熏制。\n# 夫妻肺片\n主料：牛肉。";
        when(tools.ocr(eq(5L), any(byte[].class), eq("recipes.pdf"))).thenReturn(ocr);
        byte[] original = "%PDF-example".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile file = new MockMultipartFile("file", "recipes.pdf", "application/pdf", original);
        Map<String, String> options = Map.of("knowledgeId", "11", "title", "测试文档", "parseMode", "OCR", "ocrConfigId", "5", "chunkStrategy", "ENTRY");
        String token = String.valueOf(previews.submit(file, options).get("jobId"));
        Map<String, Object> preview = await(token);
        assertArrayEquals(original, previews.source(token));
        assertEquals(1, ((Number) preview.get("reviewCount")).intValue());
        TenantContext.set(2);
        try { previews.page(token, 1); fail("其他租户不得读取预览"); }
        catch (IllegalArgumentException expected) { assertNotNull(expected.getMessage()); }
        TenantContext.set(1);
        ObjectNode strategy = json.createObjectNode(); strategy.put("chunkStrategy", "ENTRY");
        preview = previews.resegment(token, strategy);
        verify(tools, times(1)).ocr(eq(5L), any(byte[].class), eq("recipes.pdf"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> entries = (List<Map<String, Object>>) preview.get("unitSamples");
        String key = String.valueOf(entries.get(0).get("unitKey"));
        assertEquals(1, ((Number) previews.fragments(token, key, 1).get("total")).intValue());
        ObjectNode edit = json.createObjectNode(); edit.put("action", "EDIT"); edit.put("unitKey", key);
        edit.put("title", "烟熏排骨"); edit.put("content", "烟熏排骨\n主料：猪肋排。\n①洗净。\n②熏制。");
        edit.putArray("sourcePages").add(20).add(21);
        preview = previews.adjust(token, edit);
        assertEquals(0, ((Number) preview.get("reviewCount")).intValue());
        verify(documents, never()).insert(any(Document.class));

        when(versions.selectCount(any())).thenReturn(0L);
        when(documents.insert(any(Document.class))).thenAnswer(new Answer<Integer>()
        {
            /**
             * 模拟插入知识文档：为传入对象分配测试标识，并返回插入一行。
             *
             * @param call Mockito 捕获的插入调用，首个参数为待保存实体
             * @return 模拟的数据库影响行数 1
             */
            public Integer answer(InvocationOnMock call) { ((Document) call.getArgument(0)).id = 101L; return 1; }
        });
        when(versions.insert(any(KnowledgeVersion.class))).thenAnswer(new Answer<Integer>()
        {
            /**
             * 模拟插入知识版本：为传入对象分配测试标识，并返回插入一行。
             *
             * @param call Mockito 捕获的插入调用，首个参数为待保存实体
             * @return 模拟的数据库影响行数 1
             */
            public Integer answer(InvocationOnMock call) { ((KnowledgeVersion) call.getArgument(0)).id = 201L; return 1; }
        });
        when(resources.insert(any(KnowledgeResource.class))).thenAnswer(new Answer<Integer>()
        {
            /**
             * 模拟插入原始文件资源：为传入对象分配测试标识，并返回插入一行。
             *
             * @param call Mockito 捕获的插入调用，首个参数为待保存实体
             * @return 模拟的数据库影响行数 1
             */
            public Integer answer(InvocationOnMock call) { ((KnowledgeResource) call.getArgument(0)).id = 401L; return 1; }
        });
        final AtomicLong unitIds = new AtomicLong(300);
        when(units.insert(any(KnowledgeUnit.class))).thenAnswer(new Answer<Integer>()
        {
            /**
             * 模拟插入完整知识条目：为传入对象分配测试标识，并返回插入一行。
             *
             * @param call Mockito 捕获的插入调用，首个参数为待保存实体
             * @return 模拟的数据库影响行数 1
             */
            public Integer answer(InvocationOnMock call) { ((KnowledgeUnit) call.getArgument(0)).id = unitIds.incrementAndGet(); return 1; }
        });
        final AtomicLong chunkIds = new AtomicLong(500);
        when(chunks.insert(any(KnowledgeChunk.class))).thenAnswer(new Answer<Integer>()
        {
            /**
             * 模拟插入检索分片：为传入对象分配测试标识，并返回插入一行。
             *
             * @param call Mockito 捕获的插入调用，首个参数为待保存实体
             * @return 模拟的数据库影响行数 1
             */
            public Integer answer(InvocationOnMock call) { ((KnowledgeChunk) call.getArgument(0)).id = chunkIds.incrementAndGet(); return 1; }
        });
        Map<String, Object> created = previews.commit(token);
        assertNotNull(created.get("version"));
        assertEquals(created, previews.commit(token));
        ArgumentCaptor<KnowledgeUnit> captured = ArgumentCaptor.forClass(KnowledgeUnit.class);
        verify(units, times(2)).insert(captured.capture());
        KnowledgeUnit saved = captured.getAllValues().get(0);
        assertEquals("烟熏排骨", saved.title);
        assertTrue(saved.content.contains("②熏制"));
        assertFalse(saved.content.contains("夫妻肺片"));
        assertEquals(401L, saved.sourceResourceId);
        assertEquals("[20,21]", saved.pagesJson);
    }

    /**
     * 验证命中子分片只展开同一知识库、文档和版本内的完整条目。
     */
    @Test
    void recalledChildExpandsOnlyItsKnowledgeDocumentAndVersion() {
        TenantContext.set(1);
        Knowledge kb = new Knowledge(); kb.id = 11L;
        when(knowledge.selectById(11L)).thenReturn(kb);
        KnowledgeSettings config = new KnowledgeSettings(); config.id = 11L; config.status = "ACTIVE";
        when(settings.selectById(11L)).thenReturn(config);
        KnowledgeVersion version = new KnowledgeVersion(); version.id = 201L; version.documentId = 101L;
        version.knowledgeId = 11L; version.publishStatus = "PUBLISHED"; version.vectorStatus = "INDEXED";
        when(versions.selectList(any())).thenReturn(List.of(version));
        Document doc = new Document(); doc.id = 101L; doc.knowledgeId = 11L; doc.name = "菜谱";
        when(documents.selectById(101L)).thenReturn(doc);
        KnowledgeDocumentMeta documentMeta = new KnowledgeDocumentMeta(); documentMeta.id = 101L;
        when(metadata.selectById(101L)).thenReturn(documentMeta);
        KnowledgeChunk chunk = new KnowledgeChunk(); chunk.id = 501L; chunk.knowledgeId = 11L;
        chunk.documentId = 101L; chunk.versionId = 201L; chunk.chunkText = "烟熏排骨\n主料：猪肋排。";
        when(chunks.selectList(any())).thenReturn(List.of(chunk));
        KnowledgeChunkMeta cm = new KnowledgeChunkMeta(); cm.id = 501L; cm.metadataJson = "{\"unitId\":301}";
        when(chunkMeta.selectById(501L)).thenReturn(cm);
        KnowledgeUnit unit = new KnowledgeUnit(); unit.id = 301L; unit.knowledgeId = 11L;
        unit.documentId = 101L; unit.versionId = 201L; unit.title = "烟熏排骨";
        unit.content = "烟熏排骨\n主料：猪肋排。\n①洗净。\n②熏制。"; unit.pagesJson = "[20,21]";
        when(units.selectOne(any())).thenReturn(unit);
        ObjectNode input = json.createObjectNode(); input.put("knowledgeId", 11); input.put("queryText", "烟熏排骨怎么做");
        input.put("allowSqlFallback", true);
        Map<String, Object> result = service.recallForDebug(input);
        @SuppressWarnings("unchecked") List<Map<String, Object>> hits = (List<Map<String, Object>>) result.get("hits");
        assertEquals(1, hits.size());
        assertTrue(String.valueOf(hits.get(0).get("quoteText")).contains("②熏制"));
        assertEquals("EXPANDED", hits.get(0).get("unitStatus"));
        @SuppressWarnings("rawtypes") ArgumentCaptor<QueryWrapper> query = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(units).selectOne(query.capture());
        String sql = query.getValue().getSqlSegment();
        assertTrue(sql.contains("knowledge_id")); assertTrue(sql.contains("document_id")); assertTrue(sql.contains("version_id"));
        when(units.selectOne(any())).thenReturn(null);
        @SuppressWarnings("unchecked") List<Map<String, Object>> fallback = (List<Map<String, Object>>) service.recallForDebug(input).get("hits");
        assertEquals("UNAVAILABLE", fallback.get(0).get("unitStatus"));
        assertFalse(String.valueOf(fallback.get(0).get("quoteText")).contains("②熏制"));
    }

    /**
     * 验证跨页预览可以分页查看并提交，不要求逐条单独确认。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test
    void crossPagePreviewCanBePagedAndCommittedWithoutIndividualConfirmation() throws Exception {
        TenantContext.set(1);
        Knowledge kb = new Knowledge(); kb.id = 11L;
        when(knowledge.selectById(11L)).thenReturn(kb);
        StringBuilder ocr = new StringBuilder("## 第 20 页\n# 烟熏排骨\n主料：猪肋排。\n# 烹制方法\n");
        for (int index = 0; index < 120; index++) {
            ocr.append("第").append(index + 1).append("步：将食材清理后充分调味并控制温度。\n");
        }
        ocr.append("## 第 21 页\n最后熏制完成。");
        when(tools.ocr(eq(5L), any(byte[].class), eq("recipes.pdf"))).thenReturn(ocr.toString());
        MockMultipartFile file = new MockMultipartFile("file", "recipes.pdf", "application/pdf",
                "%PDF-example".getBytes(StandardCharsets.UTF_8));
        Map<String, String> options = Map.of("knowledgeId", "11", "title", "测试文档", "parseMode", "OCR",
                "ocrConfigId", "5", "chunkStrategy", "ENTRY", "maxChunkLength", "100", "overlapLength", "10");
        String token = String.valueOf(previews.submit(file, options).get("jobId"));
        Map<String, Object> preview = await(token);
        assertTrue(((Number) preview.get("reviewCount")).intValue() > 0);
        int total = ((Number) preview.get("chunkCount")).intValue();
        assertTrue(total > 20);
        Map<String, Object> first = previews.chunks(token, 1);
        Map<String, Object> second = previews.chunks(token, 21);
        assertEquals(total, ((Number) first.get("total")).intValue());
        @SuppressWarnings("unchecked") List<Map<String, Object>> firstPage = (List<Map<String, Object>>) first.get("items");
        @SuppressWarnings("unchecked") List<Map<String, Object>> secondPage = (List<Map<String, Object>>) second.get("items");
        assertEquals(20, firstPage.size());
        assertEquals(1, firstPage.get(0).get("chunkNo"));
        assertEquals(21, secondPage.get(0).get("chunkNo"));
        TenantContext.set(2);
        assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable()
        {
            /**
             * 以其他租户身份读取预览分片，供断言验证跨租户访问被拒绝。
             */
            public void execute() { previews.chunks(token, 1); }
        });
        TenantContext.set(1);

        when(versions.selectCount(any())).thenReturn(0L);
        when(documents.insert(any(Document.class))).thenAnswer(new Answer<Integer>()
        {
            /**
             * 模拟插入知识文档：为传入对象分配测试标识，并返回插入一行。
             *
             * @param call Mockito 捕获的插入调用，首个参数为待保存实体
             * @return 模拟的数据库影响行数 1
             */
            public Integer answer(InvocationOnMock call) { ((Document) call.getArgument(0)).id = 101L; return 1; }
        });
        when(versions.insert(any(KnowledgeVersion.class))).thenAnswer(new Answer<Integer>()
        {
            /**
             * 模拟插入知识版本：为传入对象分配测试标识，并返回插入一行。
             *
             * @param call Mockito 捕获的插入调用，首个参数为待保存实体
             * @return 模拟的数据库影响行数 1
             */
            public Integer answer(InvocationOnMock call) { ((KnowledgeVersion) call.getArgument(0)).id = 201L; return 1; }
        });
        when(resources.insert(any(KnowledgeResource.class))).thenAnswer(new Answer<Integer>()
        {
            /**
             * 模拟插入原始文件资源：为传入对象分配测试标识，并返回插入一行。
             *
             * @param call Mockito 捕获的插入调用，首个参数为待保存实体
             * @return 模拟的数据库影响行数 1
             */
            public Integer answer(InvocationOnMock call) { ((KnowledgeResource) call.getArgument(0)).id = 401L; return 1; }
        });
        when(units.insert(any(KnowledgeUnit.class))).thenAnswer(new Answer<Integer>()
        {
            /**
             * 模拟插入完整知识条目：为传入对象分配测试标识，并返回插入一行。
             *
             * @param call Mockito 捕获的插入调用，首个参数为待保存实体
             * @return 模拟的数据库影响行数 1
             */
            public Integer answer(InvocationOnMock call) { ((KnowledgeUnit) call.getArgument(0)).id = 301L; return 1; }
        });
        final AtomicLong ids = new AtomicLong(500);
        when(chunks.insert(any(KnowledgeChunk.class))).thenAnswer(new Answer<Integer>()
        {
            /**
             * 模拟插入检索分片：为传入对象分配测试标识，并返回插入一行。
             *
             * @param call Mockito 捕获的插入调用，首个参数为待保存实体
             * @return 模拟的数据库影响行数 1
             */
            public Integer answer(InvocationOnMock call) { ((KnowledgeChunk) call.getArgument(0)).id = ids.incrementAndGet(); return 1; }
        });
        Map<String, Object> created = previews.commit(token);
        assertEquals(total, ((Number) created.get("chunkCount")).intValue());
        verify(units).insert(any(KnowledgeUnit.class));
        verify(chunks, times(total)).insert(any(KnowledgeChunk.class));
        verify(tools, times(1)).ocr(eq(5L), any(byte[].class), eq("recipes.pdf"));
    }

    /**
     * 验证原文在预览后发生变化时拒绝提交旧的重新分片结果。
     */
    @Test
    void rechunkRejectsPreviewWhenOriginalDocumentHasChanged() {
        TenantContext.set(1);
        Knowledge kb = new Knowledge(); kb.id = 11L;
        when(knowledge.selectById(11L)).thenReturn(kb);
        Document document = new Document(); document.id = 101L; document.knowledgeId = 11L;
        document.name = "合同.txt"; document.content = "第一条 服务范围\n原始内容。";
        when(documents.selectById(101L)).thenReturn(document);
        when(documents.selectOne(any())).thenReturn(document);
        ObjectNode options = json.createObjectNode(); options.put("chunkStrategy", "SECTION");
        Map<String, Object> preview = previews.rechunk(101L, options);
        verify(documents, never()).updateById(any(Document.class));
        verify(versions, never()).insert(any(KnowledgeVersion.class));
        document.content = "第一条 服务范围\n其他人修改了原文。";
        String token = String.valueOf(preview.get("previewToken"));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable()
        {
            /**
             * 在文档原文变化后提交旧预览，供断言验证服务拒绝创建旧草稿。
             */
            public void execute() { previews.commit(token); }
        });
        assertTrue(error.getMessage().contains("原文已变化"));
        verify(versions, never()).insert(any(KnowledgeVersion.class));
    }

    /**
     * 验证已有文档的跨页条目无需逐条确认也可创建草稿版本。
     */
    @Test
    void existingDocumentCanCreateDraftWithoutConfirmingCrossPageEntries() {
        TenantContext.set(1);
        Knowledge kb = new Knowledge(); kb.id = 11L;
        when(knowledge.selectById(11L)).thenReturn(kb);
        Document document = new Document(); document.id = 101L; document.knowledgeId = 11L;
        document.name = "示例菜谱"; document.content = "## 第 1 页\n# 菜品\n主料：食材。\n"
                + "## 第 2 页\n烹制方法：加工完成。";
        when(documents.selectById(101L)).thenReturn(document);
        when(documents.selectOne(any())).thenReturn(document);
        KnowledgeDocumentMeta documentMeta = new KnowledgeDocumentMeta(); documentMeta.id = 101L;
        documentMeta.documentCode = "example"; documentMeta.status = "PUBLISHED";
        when(metadata.selectById(101L)).thenReturn(documentMeta);
        when(versions.selectCount(any())).thenReturn(1L);
        when(versions.insert(any(KnowledgeVersion.class))).thenAnswer(new Answer<Integer>()
        {
            /**
             * 模拟插入知识版本：为传入对象分配测试标识，并返回插入一行。
             *
             * @param call Mockito 捕获的插入调用，首个参数为待保存实体
             * @return 模拟的数据库影响行数 1
             */
            public Integer answer(InvocationOnMock call) { ((KnowledgeVersion) call.getArgument(0)).id = 202L; return 1; }
        });
        when(units.insert(any(KnowledgeUnit.class))).thenAnswer(new Answer<Integer>()
        {
            /**
             * 模拟插入完整知识条目：为传入对象分配测试标识，并返回插入一行。
             *
             * @param call Mockito 捕获的插入调用，首个参数为待保存实体
             * @return 模拟的数据库影响行数 1
             */
            public Integer answer(InvocationOnMock call) { ((KnowledgeUnit) call.getArgument(0)).id = 302L; return 1; }
        });
        when(chunks.insert(any(KnowledgeChunk.class))).thenAnswer(new Answer<Integer>()
        {
            /**
             * 模拟插入检索分片：为传入对象分配测试标识，并返回插入一行。
             *
             * @param call Mockito 捕获的插入调用，首个参数为待保存实体
             * @return 模拟的数据库影响行数 1
             */
            public Integer answer(InvocationOnMock call) { ((KnowledgeChunk) call.getArgument(0)).id = 502L; return 1; }
        });
        ObjectNode options = json.createObjectNode(); options.put("chunkStrategy", "ENTRY");
        Map<String, Object> preview = previews.rechunk(101L, options);
        assertTrue(((Number) preview.get("reviewCount")).intValue() > 0);
        String token = String.valueOf(preview.get("previewToken"));
        assertNotNull(previews.commit(token).get("version"));
        verify(documents, never()).updateById(any(Document.class));
        verify(versions).insert(any(KnowledgeVersion.class));
        verifyNoInteractions(tools);
    }

    /**
     * 在测试中轮询异步解析结果，最多等待约 5 秒；超过等待次数视为测试失败。
     *
     * @param token 当前租户的预览任务标识
     * @return 解析完成后的预览结果
     * @throws Exception 轮询等待被中断或解析失败时交由测试框架报告
     */
    private Map<String, Object> await(String token) throws Exception {
        for (int attempt = 0; attempt < 200; attempt++) {
            Map<String, Object> result = previews.poll(token);
            if (!Boolean.TRUE.equals(result.get("pending"))) return result;
            Thread.sleep(25);
        }
        throw new AssertionError("预览超时");
    }
}
