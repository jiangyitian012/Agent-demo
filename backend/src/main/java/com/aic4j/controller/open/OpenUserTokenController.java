package com.aic4j.controller.open;

import com.aic4j.service.UserTokenService;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 令牌由持有接入密钥的第三方可信服务端签发。 */
@RestController
@RequestMapping("/api/open/v1")
public class OpenUserTokenController {
    private final UserTokenService tokens;

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param tokens 第三方用户令牌管理与认证服务。
     */
    public OpenUserTokenController(UserTokenService tokens) { this.tokens = tokens; }
    /**
     * 请求数据对象，承载接口输入参数。
     */
    public record IssueRequest(Long agentId, String userId, Integer expiresInSeconds) {}

    /**
     * 判断打开用户令牌控制器操作是否满足当前处理条件。
     * 接口映射：POST /api/open/v1/user-tokens。
     *
     * @param authorization 调用方身份凭证。
     * @param body 当前请求 JSON 数据。
     * @return 返回本次操作生成的结果字段映射。
     */
    @PostMapping("/user-tokens")
    public Map<String, Object> issue(@RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody IssueRequest body) {
        if (body.agentId() == null) throw new IllegalArgumentException("请选择智能体");
        return tokens.issue(authorization, body.agentId(), body.userId(), body.expiresInSeconds());
    }

    /**
     * 删除或清理打开用户令牌控制器操作。
     * 接口映射：DELETE /api/open/v1/agents/{agentId}/user-token。该入口将请求参数交给 tokens.revoke() 处理。
     *
     * @param authorization 调用方身份凭证。
     * @param agentId 智能体标识。
     */
    @DeleteMapping("/agents/{agentId}/user-token")
    public void revoke(@RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable long agentId) { tokens.revoke(authorization, agentId); }
}
