package com.aic4j.controller.open;

import com.aic4j.service.RagGrantService;
import com.aic4j.service.UserTokenService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** 第三方表格查询必须使用绑定终端用户、智能体和凭据的短期令牌。 */
@RestController
public class OpenRagController {
    private final UserTokenService tokens;
    private final RagGrantService grants;

    /** 复用对话接口的令牌验证，查询自身还会核对版本的可见性。 */
    public OpenRagController(UserTokenService tokens, RagGrantService grants) {
        this.tokens = tokens;
        this.grants = grants;
    }

    /**
     * 查询一个明确授权的发布快照。用户、凭据和租户均由令牌决定。
     *
     * @param authorization 服务端签发的短期令牌
     * @param agentId 令牌绑定的智能体
     * @param tableId 控制台授权时显示的表格编号
     * @param body 仅含筛选、分页、分组和操作，不允许提交权限
     * @return 授权后的明细页或聚合结果
     */
    @PostMapping("/api/open/v1/agents/{agentId}/rag/tables/{tableId}/query")
    public Map<String, Object> query(@RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable long agentId, @PathVariable long tableId, @RequestBody JsonNode body) {
        var identity = tokens.authenticate(authorization, agentId);
        return grants.query(identity.accessKeyId(), tableId, body);
    }
}
