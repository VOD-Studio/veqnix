package com.lxq.monomer.web;

import com.lxq.common.core.constant.CacheConstants;
import com.lxq.common.redis.service.RedisService;
import com.lxq.common.security.service.DeviceGrants;
import com.lxq.common.security.service.TokenService;
import com.lxq.system.api.model.LoginUser;
import com.lxq.system.service.ISysPermissionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 短令牌可以已经过期。只有设备 Cookie 和未撤销的服务端会话同时存在才允许签发。 */
@RestController
@RequestMapping("/auth/device")
public class DeviceSessionController
{
    private final DeviceGrants grants;
    private final TokenService tokens;
    private final RedisService redis;
    private final ISysPermissionService permissions;

    public DeviceSessionController(DeviceGrants grants, TokenService tokens, RedisService redis,
                                   ISysPermissionService permissions)
    {
        this.grants = grants;
        this.tokens = tokens;
        this.redis = redis;
        this.permissions = permissions;
    }

    @PostMapping("/renew")
    public ResponseEntity<?> renew(@RequestHeader("X-LXQ-Session-Id") String id,
                                   HttpServletRequest request, HttpServletResponse response)
    {
        if (!grants.rotate(request, response, id)) return ResponseEntity.status(401).build();
        LoginUser user = redis.getCacheObject(CacheConstants.LOGIN_TOKEN_KEY + id);
        if (user != null && user.isDeviceSession() && id.equals(user.getToken()) && permissions.loadLoginPermissions(user))
        {
            var result = tokens.renewDevice(user);
            if (result != null) return ResponseEntity.ok(result);
        }
        grants.forget(id, response);
        return ResponseEntity.status(401).build();
    }

    @PostMapping("/revoke")
    public ResponseEntity<Void> revoke(@RequestHeader("X-LXQ-Session-Id") String id,
                                       HttpServletRequest request, HttpServletResponse response)
    {
        if (grants.rotate(request, response, id))
        {
            redis.deleteObject(CacheConstants.LOGIN_TOKEN_KEY + id);
            grants.forget(id, response);
        }
        return ResponseEntity.noContent().build();
    }
}
