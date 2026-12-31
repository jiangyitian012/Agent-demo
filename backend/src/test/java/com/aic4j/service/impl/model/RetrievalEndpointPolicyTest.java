package com.aic4j.service.impl.model;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.aic4j.mapper.*;
import com.aic4j.model.BailianRetrievalAdapter;
import com.aic4j.security.SecretCipher;
import com.aic4j.security.TenantContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** 租户不能把服务端模型调用指向未授权的内部地址。 */
class RetrievalEndpointPolicyTest {
    private final ObjectMapper json = new ObjectMapper();
    private final RetrievalModelServiceImpl service = new RetrievalModelServiceImpl(
            mock(RetrievalModelMapper.class), mock(VectorConfigMapper.class), mock(KnowledgeSettingsMapper.class),
            mock(MemorySemanticConfigMapper.class), mock(SecretCipher.class), json, List.of(new BailianRetrievalAdapter()));

    /**
     * 删除或清理检索服务地址Policy测试操作。
     */
    @AfterEach void clear() { TenantContext.clear(); }

    /**
     * 验证向量库和检索服务地址不在允许范围时被拒绝。
     */
    @Test void rejectsUnapprovedVectorAndRetrievalHosts() {
        TenantContext.set(2);
        ObjectNode vector = json.createObjectNode(); vector.put("name", "测试");
        vector.put("baseUrl", "http://127.0.0.1:28092"); vector.put("token", "test");
        assertThrows(IllegalArgumentException.class, new Executable()
        {
            /**
             * 执行当前操作并返回处理结果。
             */
            public void execute() { service.saveVectorConfig(vector); }
        });
        ObjectNode model = json.createObjectNode(); model.put("name", "测试"); model.put("modelType", "EMBEDDING");
        model.put("provider", "BAILIAN"); model.put("model", "text-embedding-v4"); model.put("dimension", 1024);
        model.put("baseUrl", "https://internal.example.test/api/v1"); model.put("apiKey", "test");
        assertThrows(IllegalArgumentException.class, new Executable()
        {
            /**
             * 执行当前操作并返回处理结果。
             */
            public void execute() { service.save(null, model); }
        });
    }
}
