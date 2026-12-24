package com.lxq.auth.controller;

import java.util.Map;
import java.util.Objects;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import com.lxq.auth.form.BindEmailBody;
import com.lxq.auth.form.LoginBody;
import com.lxq.auth.form.RegisterBody;
import com.lxq.auth.form.EmailCodeBody;
import com.lxq.auth.form.ResetPasswordBody;
import com.lxq.auth.form.SetPasswordBody;
import com.lxq.auth.form.UnLockBody;
import com.lxq.auth.service.AccountCredentialService;
import com.lxq.auth.service.EmailVerificationService;
import com.lxq.auth.service.SysLoginService;
import com.lxq.auth.service.SysRecordLogService;
import com.lxq.common.core.constant.Constants;
import com.lxq.common.core.constant.EmailVerificationConstants;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.utils.JwtUtils;
import com.lxq.common.core.utils.StringUtils;
import com.lxq.common.security.auth.AuthUtil;
import com.lxq.common.security.service.TokenService;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.RemoteUserService;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.model.LoginUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * token 控制
 * 
 * @author lxq
 */
@RestController
@Tag(name = "门户认证与账户恢复")
public class TokenController
{
    @Autowired
    private TokenService tokenService;

    @Autowired
    private SysLoginService sysLoginService;

    @Autowired
    private EmailVerificationService emailVerificationService;

    @Autowired
    private RemoteUserService remoteUserService;

    @Autowired
    private SysRecordLogService recordLogService;

    @Autowired
    private AccountCredentialService accountCredentials;

    @Autowired
    private com.lxq.common.redis.service.RedisService redisService;

    @PostMapping("login")
    @Operation(summary = "登录账号、邮箱或手机号加密码登录")
    public R<?> login(@RequestBody LoginBody form)
    {
        // 用户登录
        LoginUser userInfo = sysLoginService.login(form.getUsername(), form.getPassword());
        Map<String, Object> token = tokenService.createToken(userInfo);
        boolean credentialsCurrent = false;
        try
        {
            // 登录校验可能早于并发改密，签发后复核，避免旧密码校验结果产生新会话。
            SysUser verifiedUser = userInfo.getSysUser();
            String identifier = form.getUsername();
            boolean phoneIdentifier = SysLoginService.isPhoneSignInIdentifier(identifier);
            // 手机号可能已经换绑，或出现重复资料和同号登录账号。复核同一个登录标识。
            R<LoginUser> current = phoneIdentifier
                    ? remoteUserService.getUserInfoByUsernameOrPhone(identifier, SecurityConstants.INNER)
                    : remoteUserService.getUserInfoById(verifiedUser.getUserId(), SecurityConstants.INNER);
            SysUser currentUser = current != null && R.isSuccess(current) && current.getData() != null
                    ? current.getData().getSysUser() : null;
            credentialsCurrent = currentUser != null
                    && Objects.equals(verifiedUser.getUserId(), currentUser.getUserId())
                    && Objects.equals(verifiedUser.getPassword(), currentUser.getPassword())
                    && (!phoneIdentifier || ("0".equals(currentUser.getStatus()) && "0".equals(currentUser.getDelFlag())));
            return credentialsCurrent ? R.ok(token) : R.fail("登录凭据已变更，请重新登录");
        }
        finally
        {
            if (!credentialsCurrent)
            {
                tokenService.delLoginUser((String) token.get("access_token"));
            }
        }
    }

    @DeleteMapping("logout")
    public R<?> logout(HttpServletRequest request)
    {
        String token = SecurityUtils.getToken(request);
        if (StringUtils.isNotEmpty(token))
        {
            String username = JwtUtils.getUserName(token);
            // 删除用户缓存记录
            AuthUtil.logoutByToken(token);
            // 记录用户退出日志
            sysLoginService.logout(username);
        }
        return R.ok();
    }

    @PostMapping("refresh")
    public R<?> refresh(HttpServletRequest request)
    {
        LoginUser loginUser = tokenService.getLoginUser(request);
        if (StringUtils.isNotNull(loginUser))
        {
            // 刷新令牌有效期
            tokenService.refreshToken(loginUser);
            return R.ok();
        }
        return R.ok();
    }

    @PostMapping("register")
    @Operation(summary = "使用一次性邮箱验证码注册")
    public R<?> register(@RequestBody RegisterBody registerBody)
    {
        // 用户注册
        sysLoginService.register(registerBody);
        return R.ok();
    }

    /** 用户名预检每 IP 每分钟上限 */
    private static final long AVAILABILITY_LIMIT_PER_MINUTE = 30L;

    /**
     * 注册用户名防重复预检（匿名）：只返回用户名是否可注册。
     *
     * <p>不再回答邮箱/手机号：匿名接口直接回答"某邮箱/手机号是否已注册"等于给撞库与社工提供名单核验。
     * 邮箱重复在提交注册、邮箱验证码校验通过（已证明是邮箱本人）之后才提示，手机号同理随提交兜底。
     * 用户名另加按 IP 限流（IP 取自代理头，只能抬高批量探测成本）。</p>
     */
    @PostMapping("register/availability")
    @Operation(summary = "注册用户名可用性预检", description = "只接受 username，返回是否未被占用；email/phone 不再预检。")
    public R<Map<String, Boolean>> registerAvailability(@RequestBody RegisterBody body)
    {
        String username = body.getUsername() == null ? "" : body.getUsername().trim();
        if (username.isEmpty() || username.length() > 30)
        {
            return R.ok(Map.of());
        }
        String limitKey = "register:availability:" + com.lxq.common.core.utils.ip.IpUtils.getIpAddr();
        if (redisService.increment(limitKey, 1, java.util.concurrent.TimeUnit.MINUTES) > AVAILABILITY_LIMIT_PER_MINUTE)
        {
            return R.fail("操作过于频繁，请稍后再试");
        }
        SysUser probe = new SysUser();
        probe.setUserName(username);
        R<Map<String, Boolean>> result = remoteUserService.checkRegisterAvailability(probe, SecurityConstants.INNER);
        if (result == null || R.isError(result) || result.getData() == null)
        {
            return result;
        }
        // 只透出用户名一项，防止下游实现变化时把其他字段带出去
        Boolean available = result.getData().get("username");
        return R.ok(available == null ? Map.of() : Map.of("username", available));
    }

    /** 发送统一邮箱验证码（5分钟有效，同邮箱同场景60秒冷却）。 */
    @PostMapping("email/code")
    @Operation(summary = "发送统一邮箱验证码", description = "支持 REGISTER、RESET_PASSWORD、CHANGE_PASSWORD、CHANGE_EMAIL；5分钟有效，同邮箱同场景60秒冷却。")
    public R<?> sendEmailCode(@RequestBody EmailCodeBody body)
    {
        return R.ok(emailVerificationService.send(body.getEmail(), body.getScene()));
    }

    /** 忘记密码：消费一次性邮箱验证码并设置新密码。 */
    @PostMapping("password/reset")
    @Operation(summary = "通过邮箱验证码重置密码")
    public R<?> resetPassword(@RequestBody ResetPasswordBody body)
    {
        sysLoginService.resetPassword(body);
        return R.ok();
    }

    /**
     * 兼容旧版登录态绑定邮箱接口，验证后刷新当前会话的邮箱资料。
     */
    @PostMapping("email/bind")
    @Operation(summary = "绑定/换绑本人邮箱（场景 BIND_EMAIL）")
    public R<?> bindEmail(@RequestBody BindEmailBody body)
    {
        com.lxq.system.api.model.LoginUser loginUser = SecurityUtils.getLoginUser();
        String email = emailVerificationService.normalizeEmail(body.getEmail());
        emailVerificationService.verifyAndConsume(email, EmailVerificationConstants.SCENE_BIND_EMAIL, body.getCode());
        R<Boolean> result = remoteUserService.bindUserEmail(loginUser.getUserid(), email, SecurityConstants.INNER);
        if (result == null || R.isError(result))
        {
            return R.fail(result == null ? "系统服务暂不可用" : result.getMsg());
        }
        // 只在邮箱持久化成功后更新当前会话。
        if (!Boolean.TRUE.equals(result.getData()))
        {
            return R.fail("绑定邮箱失败，请稍后重试");
        }
        loginUser.getSysUser().setEmail(email);
        loginUser.getSysUser().setEmailVerified("1");
        tokenService.setLoginUser(loginUser);
        recordLogService.recordLogininfor(loginUser.getUsername(), Constants.LOGIN_SUCCESS, "绑定邮箱成功");
        return R.ok();
    }

    @PostMapping("password/set")
    @Operation(summary = "已验证邮箱的无密码账号设置登录密码")
    public R<?> setPassword(@RequestBody SetPasswordBody body)
    {
        LoginUser loginUser = SecurityUtils.getLoginUser();
        accountCredentials.setPassword(loginUser, body);
        recordLogService.recordLogininfor(loginUser.getUsername(), Constants.LOGIN_SUCCESS, "设置密码成功");
        return R.ok();
    }

    @PostMapping("password/remove")
    @Operation(summary = "验证当前密码，保留可用的第三方登录后移除密码")
    public R<?> removePassword(@RequestBody RemovePasswordBody body)
    {
        LoginUser loginUser = SecurityUtils.getLoginUser();
        accountCredentials.removePassword(loginUser.getUserid(), body.password());
        tokenService.delLoginUserByUserId(loginUser.getUserid());
        recordLogService.recordLogininfor(loginUser.getUsername(), Constants.LOGIN_SUCCESS, "移除登录密码");
        return R.ok();
    }

    public record RemovePasswordBody(String password) {}

    /**
     * 解锁屏幕
     */
    @PostMapping("/unlockscreen")
    public R<?> unlockScreen(@RequestBody UnLockBody unLockBody)
    {
        sysLoginService.unlock(unLockBody.getPassword());
        return R.ok();
    }
}
