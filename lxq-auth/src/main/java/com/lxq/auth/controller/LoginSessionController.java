package com.lxq.auth.controller;

import com.lxq.auth.service.SysRecordLogService;
import com.lxq.common.core.constant.Constants;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.service.TokenService;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.model.LoginUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/** 本人的登录设备：查看，以及让其他设备退出登录。 */
@RestController
@Tag(name = "登录设备")
public class LoginSessionController
{
    private final TokenService tokenService;
    private final SysRecordLogService recordLogService;

    public LoginSessionController(TokenService tokenService, SysRecordLogService recordLogService)
    {
        this.tokenService = tokenService;
        this.recordLogService = recordLogService;
    }

    /**
     * @param id 会话的摘要，仅用于指定要退出的设备，不能用来登录
     * @param current 是否为当前请求所用的会话
     * @param app 是否为手机 App（有效期 30 天）
     * @param signInTime 登录时间，毫秒时间戳
     * @param activeTime 最近一次续期的时间，毫秒时间戳；使用中的 App 每天更新，网页最多滞后约 10 小时
     */
    public record DeviceSession(String id, boolean current, boolean app, String deviceName, String ip,
                                Long signInTime, Long activeTime, Long expireTime)
    {
    }

    @GetMapping("sessions")
    @RequiresLogin
    @Operation(summary = "查询本人的登录设备，当前设备排在最前")
    public R<List<DeviceSession>> sessions()
    {
        String currentKey = SecurityUtils.getUserKey();
        return R.ok(tokenService.listLoginSessions(SecurityUtils.getUserId()).stream()
                .map(session -> view(session, currentKey))
                .sorted(Comparator.comparing(DeviceSession::current).reversed()
                        .thenComparing(DeviceSession::activeTime, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList());
    }

    @DeleteMapping("sessions/{id}")
    @RequiresLogin
    @Operation(summary = "让本人的某台设备退出登录")
    public R<Void> revoke(@PathVariable String id)
    {
        String currentKey = SecurityUtils.getUserKey();
        if (digest(currentKey).equals(id))
        {
            return R.fail("这是当前设备，请使用退出登录");
        }
        if (tokenService.delLoginSessions(SecurityUtils.getUserId(), userKey -> digest(userKey).equals(id)) == 0)
        {
            return R.fail("该设备已退出登录");
        }
        writeLog("退出一台其他设备的登录");
        return R.ok();
    }

    @DeleteMapping("sessions")
    @RequiresLogin
    @Operation(summary = "让除当前设备外的所有设备退出登录，返回退出的数量")
    public R<Integer> revokeOthers()
    {
        String currentKey = SecurityUtils.getUserKey();
        int count = tokenService.delLoginSessions(SecurityUtils.getUserId(), userKey -> !userKey.equals(currentKey));
        if (count > 0)
        {
            writeLog("退出其他 " + count + " 台设备的登录");
        }
        return R.ok(count);
    }

    private void writeLog(String message)
    {
        recordLogService.recordLogininfor(SecurityUtils.getUsername(), Constants.LOGOUT, message);
    }

    private static DeviceSession view(LoginUser session, String currentKey)
    {
        // 上线前已存在的会话没有登录时间和设备名称。
        Long signInTime = Objects.requireNonNullElse(session.getSignInTime(), session.getLoginTime());
        return new DeviceSession(digest(session.getToken()), session.getToken().equals(currentKey), session.isAppSession(),
                Objects.requireNonNullElse(session.getDeviceName(), "未知设备"), session.getIpaddr(),
                signInTime, session.getLoginTime(), session.getExpireTime());
    }

    private static String digest(String userKey)
    {
        try
        {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(userKey.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 16);
        }
        catch (NoSuchAlgorithmException missing)
        {
            throw new IllegalStateException(missing);
        }
    }
}
