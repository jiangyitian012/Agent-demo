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

    public OpenUserTokenController(UserTokenService tokens) { this.tokens = tokens; }
    public record IssueRequest(Long agentId, String userId, Integer expiresInSeconds) {}

    @PostMapping("/user-tokens")
    public Map<String, Object> issue(@RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody IssueRequest body) {
        if (body.agentId() == null) throw new IllegalArgumentException("请选择智能体");
        return tokens.issue(authorization, body.agentId(), body.userId(), body.expiresInSeconds());
    }

    @DeleteMapping("/agents/{agentId}/user-token")
    public void revoke(@RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable long agentId) { tokens.revoke(authorization, agentId); }
}
