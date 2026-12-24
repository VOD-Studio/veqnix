package com.lxq.auth.service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.alibaba.fastjson2.JSONObject;
import com.lxq.auth.form.WechatBindBody;
import com.lxq.auth.form.WechatUnbindBody;
import com.lxq.auth.wechat.WechatClient;
import com.lxq.auth.wechat.WechatProperties;
import com.lxq.common.core.constant.CacheConstants;
import com.lxq.common.core.constant.Constants;
import com.lxq.common.core.constant.EmailVerificationConstants;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.core.utils.StringUtils;
import com.lxq.common.core.utils.ip.IpUtils;
import com.lxq.common.redis.service.RedisService;
import com.lxq.system.api.RemoteUserService;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.domain.SysUserWechat;
import com.lxq.system.api.model.LoginUser;

/**
 * 微信登录/绑定状态机
 *
 * <p>Redis 票据约定（key 前缀见 CacheConstants，值 FastJson2 序列化）：
 * wechat:state:{state}    OAuth state（5 分钟一次性，bind 模式存发起者 userId，防 CSRF+冒绑）；
 * wechat:ticket:{uuid}    已绑定微信的一次性登录票据（120 秒，存 LoginUser，防 token 进 URL）；
 * wechat:bind-ticket:{uuid} 未绑定微信的画像票据（10 分钟，存微信快照，绑定页消费）。</p>
 *
 * @author lxq
 */
@Service
public class WechatLoginService
{
    private static final long STATE_TTL_MINUTES = 5L;
    private static final long LOGIN_TICKET_TTL_SECONDS = 120L;
    private static final long BIND_TICKET_TTL_MINUTES = 10L;
    private static final long RATE_LIMIT_PER_MINUTE = 30L;

    /** state 值：登录场景。 */
    private static final String STATE_MODE_LOGIN = "login";
    /** state 值：已登录绑定场景（后接 :userId）。 */
    private static final String STATE_MODE_BIND = "bind";

    private final SecureRandom random = new SecureRandom();

    @Autowired
    private WechatClient wechatClient;

    @Autowired
    private WechatProperties wechatProperties;

    @Autowired
    private RedisService redisService;

    @Autowired
    private RemoteUserService remoteUserService;

    @Autowired
    private SysLoginService sysLoginService;

    @Autowired
    private SysPasswordService passwordService;

    @Autowired
    private EmailVerificationService emailVerificationService;

    @Autowired
    private SysRecordLogService recordLogService;

    // ==================== 授权 URL ====================

    /** 生成微信登录授权地址（匿名场景；redirect 为登录后回跳路径，随 state 存后端——微信不透传额外参数）。 */
    public String buildLoginUrl(String platform, String redirect)
    {
        wechatClient.requireAppid(platform);
        String safeRedirect = safeRedirect(redirect);
        String stateValue = STATE_MODE_LOGIN
                + (StringUtils.isEmpty(safeRedirect) ? "" : "|" + safeRedirect);
        String state = newState(stateValue);
        return wechatClient.buildAuthorizeUrl(platform, buildCallbackUrl(platform), state);
    }

    /** 生成已登录用户的绑定授权地址（state 关联发起者，回调后以 state 为准绑定）。 */
    public String buildBindUrl(String platform, Long userId)
    {
        wechatClient.requireAppid(platform);
        String state = newState(STATE_MODE_BIND + ":" + userId);
        return wechatClient.buildAuthorizeUrl(platform, buildCallbackUrl(platform), state);
    }

    private String buildCallbackUrl(String platform)
    {
        String base = wechatProperties.getRedirectBase();
        if (StringUtils.isEmpty(base))
        {
            throw new ServiceException("微信回调地址未配置（wechat.redirect-base）");
        }
        return base + "/auth/wechat/callback?platform=" + platform;
    }

    // ==================== 回调处理 ====================

    /**
     * 微信回调：state 原子消费 → code 换 token → 拉画像 → 按场景分派，
     * 返回 302 目标（前端 {portal}/wechat/callback 统一入口，四态分派）。
     */
    public String handleCallback(String platform, String code, String state)
    {
        rateLimit("callback");
        if (!wechatClient.isEnabled(platform))
        {
            return redirectError("微信登录未开启");
        }
        // state 一次性原子消费：过期/不存在/重放一律失败
        String stateValue = redisService.getAndDeleteCacheObject(CacheConstants.WECHAT_STATE_KEY + state);
        if (StringUtils.isEmpty(stateValue))
        {
            return redirectError("state_expired");
        }

        try
        {
            JSONObject token = wechatClient.getAccessToken(platform, code);
            JSONObject profile = wechatClient.getUserInfo(platform,
                    token.getString("access_token"), token.getString("openid"));
            SysUserWechat wechat = buildWechatSnapshot(platform, token, profile);

            if (stateValue.startsWith(STATE_MODE_BIND))
            {
                return handleBindCallback(wechat, stateValue);
            }
            // login 模式 state 可带登录后回跳路径（login|/target）
            String redirect = stateValue.contains("|") ? stateValue.substring(stateValue.indexOf('|') + 1) : "";
            return handleLoginCallback(wechat, redirect);
        }
        catch (ServiceException e)
        {
            return redirectError(e.getMessage());
        }
    }

    /** 已登录绑定场景：以 state 中的发起者为准（302 上下文无 token）。 */
    private String handleBindCallback(SysUserWechat wechat, String stateValue)
    {
        Long userId = Long.valueOf(stateValue.substring(STATE_MODE_BIND.length() + 1));
        R<LoginUser> initiator = remoteUserService.getUserInfoById(userId, SecurityConstants.INNER);
        if (initiator == null || R.isError(initiator) || initiator.getData() == null
                || initiator.getData().getSysUser() == null)
        {
            return redirectError("绑定发起账号不存在或已删除");
        }
        String userName = initiator.getData().getUsername();
        if ("1".equals(initiator.getData().getSysUser().getStatus()))
        {
            return redirectError("绑定发起账号已停用");
        }
        R<SysUserWechat> exist = remoteUserService.findWechatBinding(wechat, SecurityConstants.INNER);
        SysUserWechat active = exist == null ? null : exist.getData();
        if (active != null)
        {
            if (active.getUserId().equals(userId))
            {
                return redirectPortal("bind=already");
            }
            recordLogService.recordLogininfor(userName, Constants.LOGIN_FAIL, "微信绑定失败：微信已被其他账号绑定");
            return redirectError("bound_by_other");
        }
        R<Boolean> bindResult = remoteUserService.bindWechat(userId, wechat, SecurityConstants.INNER);
        if (bindResult == null || R.isError(bindResult))
        {
            return redirectError(bindResult == null ? "绑定失败，请稍后重试" : bindResult.getMsg());
        }
        recordLogService.recordLogininfor(userName, Constants.LOGIN_SUCCESS, "微信绑定成功");
        return redirectPortal("bind=success");
    }

    /** 登录场景：已绑定直接签发一次性登录票据；未绑定发画像票据进绑定流程。 */
    private String handleLoginCallback(SysUserWechat wechat, String redirect)
    {
        String redirectQuery = StringUtils.isEmpty(redirect)
                ? "" : "&redirect=" + URLEncoder.encode(redirect, StandardCharsets.UTF_8);
        R<SysUserWechat> exist = remoteUserService.findWechatBinding(wechat, SecurityConstants.INNER);
        SysUserWechat active = exist == null ? null : exist.getData();
        if (active == null)
        {
            // 未绑定：画像票据 10 分钟，前端绑定页消费
            String ticket = newToken();
            redisService.setCacheObject(CacheConstants.WECHAT_BIND_TICKET_KEY + ticket, wechat,
                    BIND_TICKET_TTL_MINUTES, TimeUnit.MINUTES);
            return redirectPortal("bindTicket=" + ticket + redirectQuery);
        }

        R<LoginUser> userResult = remoteUserService.getUserInfoById(active.getUserId(), SecurityConstants.INNER);
        if (userResult == null || R.isError(userResult) || userResult.getData() == null
                || userResult.getData().getSysUser() == null)
        {
            recordLogService.recordLogininfor("wx:" + wechat.getOpenid(), Constants.LOGIN_FAIL, "微信登录失败：绑定账号不存在或已删除");
            return redirectError("绑定账号不存在或已停用，请联系管理员");
        }
        LoginUser userInfo = userResult.getData();
        if ("2".equals(userInfo.getSysUser().getDelFlag()))
        {
            return redirectError("绑定账号已删除，请联系管理员");
        }
        if ("1".equals(userInfo.getSysUser().getStatus()))
        {
            return redirectError("绑定账号已停用，请联系管理员");
        }
        // 登录票据 120 秒一次性，避免 access_token 进 URL
        String ticket = newToken();
        redisService.setCacheObject(CacheConstants.WECHAT_TICKET_KEY + ticket, userInfo,
                LOGIN_TICKET_TTL_SECONDS, TimeUnit.SECONDS);
        recordLogService.recordLogininfor(userInfo.getUsername(), Constants.LOGIN_SUCCESS, "微信登录成功");
        sysLoginService.recordLoginInfo(userInfo.getUserid());
        return redirectPortal("ticket=" + ticket + redirectQuery);
    }

    // ==================== 票据 ====================

    /** 一次性登录票据换 token（已绑定微信的登录终点）。 */
    public LoginUser exchangeTicket(String ticket)
    {
        rateLimit("ticket");
        LoginUser userInfo = redisService.getAndDeleteCacheObject(CacheConstants.WECHAT_TICKET_KEY + ticket);
        if (userInfo == null || userInfo.getSysUser() == null)
        {
            throw new ServiceException("登录凭证已失效，请重新发起微信登录");
        }
        return userInfo;
    }

    /** 画像票据预览（只读不消费，绑定页展示微信身份）。 */
    public SysUserWechat peekBindTicket(String ticket)
    {
        SysUserWechat wechat = redisService.getCacheObject(CacheConstants.WECHAT_BIND_TICKET_KEY + ticket);
        if (wechat == null)
        {
            throw new ServiceException("微信授权已过期，请重新发起微信登录");
        }
        return wechat;
    }

    // ==================== 未绑定微信的绑定完成 ====================

    /**
     * 绑定票据完成绑定：EXISTING=老账号+密码；NEW=新邮箱+验证码建号。
     * 成功即登录（返回 LoginUser 供签发 token）。
     */
    public LoginUser completeBind(WechatBindBody body)
    {
        rateLimit("bind");
        String mode = body.getMode() == null ? "" : body.getMode().trim().toUpperCase(Locale.ROOT);
        SysUserWechat wechat = redisService.getCacheObject(CacheConstants.WECHAT_BIND_TICKET_KEY + body.getTicket());
        if (wechat == null)
        {
            throw new ServiceException("微信授权已过期，请重新发起微信登录");
        }
        LoginUser userInfo;
        if (WechatBindBody.MODE_EXISTING.equals(mode))
        {
            userInfo = bindExisting(body, wechat);
        }
        else if (WechatBindBody.MODE_NEW.equals(mode))
        {
            userInfo = registerNew(body, wechat);
        }
        else
        {
            throw new ServiceException("不支持的绑定方式");
        }
        // 绑定成功才消费票据（一次性）
        redisService.deleteObject(CacheConstants.WECHAT_BIND_TICKET_KEY + body.getTicket());
        return userInfo;
    }

    /** 绑定已有账号：复用完整登录校验（IP 黑名单/停用删除/密码错误锁定），通过后绑定。 */
    private LoginUser bindExisting(WechatBindBody body, SysUserWechat wechat)
    {
        if (StringUtils.isAnyBlank(body.getUsername(), body.getPassword()))
        {
            throw new ServiceException("请输入已有账号的用户名和密码");
        }
        LoginUser userInfo = sysLoginService.login(body.getUsername(), body.getPassword());
        R<Boolean> bindResult = remoteUserService.bindWechat(userInfo.getUserid(), wechat, SecurityConstants.INNER);
        if (bindResult == null || R.isError(bindResult))
        {
            throw new ServiceException(bindResult == null ? "绑定失败，请稍后重试" : bindResult.getMsg());
        }
        recordLogService.recordLogininfor(userInfo.getUsername(), Constants.LOGIN_SUCCESS, "微信绑定已有账号成功");
        return userInfo;
    }

    /** 注册新账号：消费 BIND_EMAIL 验证码 → wx_ 唯一登录名 → 建号即邮箱已验证 → 绑定。 */
    private LoginUser registerNew(WechatBindBody body, SysUserWechat wechat)
    {
        String email = emailVerificationService.normalizeEmail(body.getEmail());
        emailVerificationService.verifyAndConsume(email, EmailVerificationConstants.SCENE_BIND_EMAIL, body.getCode());
        String userName = generateUniqueUserName();
        R<SysUser> registerResult = remoteUserService.registerWechatUser(wechat, userName, email, SecurityConstants.INNER);
        if (registerResult == null || R.isError(registerResult) || registerResult.getData() == null)
        {
            throw new ServiceException(registerResult == null ? "创建账号失败，请稍后重试" : registerResult.getMsg());
        }
        SysUser created = registerResult.getData();
        recordLogService.recordLogininfor(created.getUserName(), Constants.REGISTER, "微信注册新账号成功");
        sysLoginService.recordLoginInfo(created.getUserId());
        // 建号后按用户名取完整 LoginUser（含角色/权限集）
        R<LoginUser> userResult = remoteUserService.getUserInfo(created.getUserName(), SecurityConstants.INNER);
        if (userResult == null || R.isError(userResult) || userResult.getData() == null)
        {
            throw new ServiceException("账号已创建但登录信息组装失败，请使用邮箱登录");
        }
        return userResult.getData();
    }

    // ==================== 已登录绑定管理 ====================

    /** 我的微信绑定列表。 */
    public List<SysUserWechat> listMyBindings(Long userId)
    {
        R<List<SysUserWechat>> result = remoteUserService.listWechatBinding(userId, SecurityConstants.INNER);
        if (result == null || R.isError(result))
        {
            throw new ServiceException(result == null ? "系统服务暂不可用" : result.getMsg());
        }
        return result.getData();
    }

    /** 解绑微信：先密码或邮箱验证码验证身份，再走 system 侧剩余登录方式检查。 */
    public void unbind(LoginUser loginUser, WechatUnbindBody body)
    {
        if (body.getId() == null)
        {
            throw new ServiceException("缺少绑定记录ID");
        }
        boolean byPassword = StringUtils.isNotEmpty(body.getPassword());
        boolean byEmailCode = StringUtils.isNotEmpty(body.getEmailCode());
        if (!byPassword && !byEmailCode)
        {
            throw new ServiceException("请输入账号密码或邮箱验证码完成身份验证");
        }
        if (byPassword)
        {
            R<LoginUser> userResult = remoteUserService.getUserInfo(loginUser.getUsername(), SecurityConstants.INNER);
            if (userResult == null || R.isError(userResult) || userResult.getData() == null
                    || userResult.getData().getSysUser() == null)
            {
                throw new ServiceException("用户不存在/密码错误");
            }
            passwordService.validate(userResult.getData().getSysUser(), body.getPassword());
        }
        else
        {
            SysUser sysUser = loginUser.getSysUser();
            String email = sysUser == null ? null : sysUser.getEmail();
            if (StringUtils.isEmpty(email) || !"1".equals(sysUser.getEmailVerified()))
            {
                throw new ServiceException("当前账号无已验证邮箱，请使用密码验证身份");
            }
            emailVerificationService.verifyAndConsume(email,
                    EmailVerificationConstants.SCENE_UNBIND_WECHAT, body.getEmailCode());
        }
        R<Boolean> result = remoteUserService.unbindWechat(loginUser.getUserid(), body.getId(), SecurityConstants.INNER);
        if (result == null || R.isError(result))
        {
            throw new ServiceException(result == null ? "解绑失败，请稍后重试" : result.getMsg());
        }
        recordLogService.recordLogininfor(loginUser.getUsername(), Constants.LOGIN_SUCCESS, "微信解绑成功");
    }

    // ==================== 内部工具 ====================

    /** 生成 wx_ + 12 位小写 hex 的唯一登录名（≤15 字符，循环查重兜底唯一键）。 */
    private String generateUniqueUserName()
    {
        for (int i = 0; i < 5; i++)
        {
            byte[] bytes = new byte[6];
            random.nextBytes(bytes);
            StringBuilder hex = new StringBuilder("wx_");
            for (byte b : bytes)
            {
                hex.append(String.format("%02x", b));
            }
            String candidate = hex.toString();
            R<Boolean> available = remoteUserService.checkUserNameAvailable(candidate, SecurityConstants.INNER);
            if (available != null && !R.isError(available) && Boolean.TRUE.equals(available.getData()))
            {
                return candidate;
            }
        }
        throw new ServiceException("生成登录名失败，请重试");
    }

    /** 微信返回组装绑定快照（字段以实际返回为准，缺失置空）。 */
    private SysUserWechat buildWechatSnapshot(String platform, JSONObject token, JSONObject profile)
    {
        SysUserWechat wechat = new SysUserWechat();
        wechat.setPlatform(platform);
        wechat.setAppid(WechatClient.PLATFORM_WEBSITE.equals(platform)
                ? wechatProperties.getWebsite().getAppid() : wechatProperties.getOa().getAppid());
        wechat.setOpenid(defaultString(profile.getString("openid"), token.getString("openid")));
        wechat.setUnionid(defaultString(profile.getString("unionid"), token.getString("unionid")));
        wechat.setNickname(truncate(profile.getString("nickname"), 64));
        wechat.setAvatar(truncate(profile.getString("headimgurl"), 500));
        wechat.setSex(defaultString(profile.getString("sex"), "0"));
        wechat.setCountry(truncate(profile.getString("country"), 50));
        wechat.setProvince(truncate(profile.getString("province"), 50));
        wechat.setCity(truncate(profile.getString("city"), 50));
        wechat.setLanguage(truncate(profile.getString("language"), 20));
        Object privilege = profile.get("privilege");
        wechat.setPrivilege(privilege == null ? "" : truncate(privilege.toString(), 500));
        return wechat;
    }

    private String newState(String value)
    {
        String state = newToken();
        redisService.setCacheObject(CacheConstants.WECHAT_STATE_KEY + state, value,
                STATE_TTL_MINUTES, TimeUnit.MINUTES);
        return state;
    }

    private String newToken()
    {
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        StringBuilder sb = new StringBuilder(32);
        for (byte b : bytes)
        {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    /** 匿名微信端点 IP 限流（每场景每分钟 RATE_LIMIT_PER_MINUTE 次）。 */
    private void rateLimit(String scene)
    {
        String key = CacheConstants.WECHAT_RATE_LIMIT_KEY + scene + ":" + IpUtils.getIpAddr();
        Long count = redisService.redisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L)
        {
            redisService.redisTemplate.expire(key, java.time.Duration.ofSeconds(60));
        }
        if (count != null && count > RATE_LIMIT_PER_MINUTE)
        {
            throw new ServiceException("操作过于频繁，请稍后再试");
        }
    }

    private String redirectError(String message)
    {
        return redirectPortal("error=" + URLEncoder.encode(message, StandardCharsets.UTF_8));
    }

    private String redirectPortal(String query)
    {
        // 未配置时用站内相对路径：原先回落为 "/" 再拼 "/wechat/callback" 得到 "//wechat/callback"，
        // 浏览器按协议相对 URL 解析成主机 wechat，跳出本站
        String base = StringUtils.defaultString(wechatProperties.getPortalBase());
        while (base.endsWith("/"))
        {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/wechat/callback?" + query;
    }

    /** 登录后回跳只接受站内路径（单个 / 开头，非 // 或 /\ 协议相对形式），其余丢弃 */
    static String safeRedirect(String redirect)
    {
        if (StringUtils.isEmpty(redirect) || redirect.length() > 500 || !redirect.startsWith("/")
                || redirect.startsWith("//") || redirect.startsWith("/\\"))
        {
            return "";
        }
        return redirect;
    }

    private String defaultString(String value, String fallback)
    {
        return StringUtils.isEmpty(value) ? (fallback == null ? "" : fallback) : value;
    }

    private String truncate(String value, int max)
    {
        if (value == null)
        {
            return "";
        }
        return value.length() > max ? value.substring(0, max) : value;
    }
}
