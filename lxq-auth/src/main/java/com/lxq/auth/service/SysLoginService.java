package com.lxq.auth.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import com.lxq.common.core.constant.CacheConstants;
import com.lxq.common.core.constant.Constants;
import com.lxq.common.core.constant.GlobalBotConstants;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.constant.UserConstants;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.enums.UserStatus;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.core.text.Convert;
import com.lxq.common.core.utils.DateUtils;
import com.lxq.common.core.utils.StringUtils;
import com.lxq.common.core.utils.ip.IpUtils;
import com.lxq.common.redis.service.RedisService;
import com.lxq.common.security.service.TokenService;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.RemoteUserService;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.model.LoginUser;
import com.lxq.auth.form.RegisterBody;
import com.lxq.auth.form.ResetPasswordBody;

import java.util.regex.Pattern;

/**
 * 登录校验方法
 * 
 * @author lxq
 */
@Component
public class SysLoginService
{
    private static final Pattern STRONG_PASSWORD = Pattern.compile("^(?=.*[A-Za-z])(?=.*\\d)\\S{8,20}$");
    private static final Pattern PHONE = Pattern.compile("^1[3-9]\\d{9}$");

    @Autowired
    private RemoteUserService remoteUserService;

    @Autowired
    private SysPasswordService passwordService;

    @Autowired
    private SysRecordLogService recordLogService;

    @Autowired
    private RedisService redisService;

    @Autowired
    private EmailVerificationService emailVerificationService;

    @Autowired
    private TokenService tokenService;

    public static boolean isPhoneSignInIdentifier(String identifier)
    {
        return identifier != null && PHONE.matcher(identifier).matches();
    }

    /** 登录账号、已验证邮箱或手机号加密码登录。 */
    public LoginUser login(String username, String password)
    {
        // 用户名或密码为空 错误
        if (StringUtils.isAnyBlank(username, password))
        {
            recordLogService.recordLogininfor(username, Constants.LOGIN_FAIL, "用户/密码必须填写");
            throw new ServiceException("用户/密码必须填写");
        }
        // 密码如果不在指定范围内 错误
        if (password.length() < UserConstants.PASSWORD_MIN_LENGTH
                || password.length() > UserConstants.PASSWORD_MAX_LENGTH)
        {
            recordLogService.recordLogininfor(username, Constants.LOGIN_FAIL, "用户密码不在指定范围");
            throw new ServiceException("用户密码不在指定范围");
        }
        // 邮箱登录分流：必须在用户名长度校验之前（邮箱长度可达 50，超用户名上限 20）
        if (username.contains("@"))
        {
            return loginByEmail(username, password);
        }
        // 用户名不在指定范围内 错误
        if (username.length() < UserConstants.USERNAME_MIN_LENGTH
                || username.length() > UserConstants.USERNAME_MAX_LENGTH)
        {
            recordLogService.recordLogininfor(username, Constants.LOGIN_FAIL, "用户名不在指定范围");
            throw new ServiceException("用户名不在指定范围");
        }
        // IP黑名单校验
        String blackStr = Convert.toStr(redisService.getCacheObject(CacheConstants.SYS_LOGIN_BLACKIPLIST));
        if (IpUtils.isMatchedIp(blackStr, IpUtils.getIpAddr()))
        {
            recordLogService.recordLogininfor(username, Constants.LOGIN_FAIL, "很遗憾，访问IP已被列入系统黑名单");
            throw new ServiceException("很遗憾，访问IP已被列入系统黑名单");
        }
        R<LoginUser> userResult = isPhoneSignInIdentifier(username)
                ? remoteUserService.getUserInfoByUsernameOrPhone(username, SecurityConstants.INNER)
                : remoteUserService.getUserInfo(username, SecurityConstants.INNER);
        if (userResult == null || R.isError(userResult) || userResult.getData() == null
                || userResult.getData().getSysUser() == null)
        {
            throw new ServiceException("用户名或密码错误");
        }

        LoginUser userInfo = userResult.getData();
        SysUser user = userInfo.getSysUser();
        if (GlobalBotConstants.isBotUserName(user.getUserName()))
        {
            recordLogService.recordLogininfor(username, Constants.LOGIN_FAIL, "系统内置机器人账号不支持登录");
            throw new ServiceException("系统内置机器人账号不支持登录");
        }
        if (UserStatus.DELETED.getCode().equals(user.getDelFlag()))
        {
            recordLogService.recordLogininfor(username, Constants.LOGIN_FAIL, "对不起，您的账号已被删除");
            throw new ServiceException("对不起，您的账号：" + username + " 已被删除");
        }
        if (UserStatus.DISABLE.getCode().equals(user.getStatus()))
        {
            recordLogService.recordLogininfor(username, Constants.LOGIN_FAIL, "用户已停用，请联系管理员");
            throw new ServiceException("对不起，您的账号：" + username + " 已停用");
        }
        passwordService.validate(user, password);
        recordLogService.recordLogininfor(user.getUserName(), Constants.LOGIN_SUCCESS, "登录成功");
        recordLoginInfo(user.getUserId());
        return userInfo;
    }

    /**
     * 邮箱+密码登录：邮箱必须已验证；错误锁定与用户名登录共享同一账号计数（pwd_err_cnt 按用户名）。
     */
    private LoginUser loginByEmail(String rawEmail, String password)
    {
        String email = emailVerificationService.normalizeEmail(rawEmail);
        // IP黑名单校验
        String blackStr = Convert.toStr(redisService.getCacheObject(CacheConstants.SYS_LOGIN_BLACKIPLIST));
        if (IpUtils.isMatchedIp(blackStr, IpUtils.getIpAddr()))
        {
            recordLogService.recordLogininfor(email, Constants.LOGIN_FAIL, "很遗憾，访问IP已被列入系统黑名单");
            throw new ServiceException("很遗憾，访问IP已被列入系统黑名单");
        }
        R<LoginUser> userResult = remoteUserService.getUserInfoByEmail(email, SecurityConstants.INNER);
        if (userResult == null || R.FAIL == userResult.getCode() || userResult.getData() == null
                || userResult.getData().getSysUser() == null)
        {
            recordLogService.recordLogininfor(email, Constants.LOGIN_FAIL, "邮箱登录失败：邮箱未绑定账号");
            throw new ServiceException("用户不存在/密码错误");
        }
        LoginUser userInfo = userResult.getData();
        SysUser user = userInfo.getSysUser();
        if (GlobalBotConstants.isBotUserName(user.getUserName()))
        {
            recordLogService.recordLogininfor(email, Constants.LOGIN_FAIL, "系统内置机器人账号不支持登录");
            throw new ServiceException("系统内置机器人账号不支持登录");
        }
        if (UserStatus.DELETED.getCode().equals(user.getDelFlag()))
        {
            recordLogService.recordLogininfor(email, Constants.LOGIN_FAIL, "对不起，您的账号已被删除");
            throw new ServiceException("对不起，您的账号已删除");
        }
        if (UserStatus.DISABLE.getCode().equals(user.getStatus()))
        {
            recordLogService.recordLogininfor(email, Constants.LOGIN_FAIL, "用户已停用，请联系管理员");
            throw new ServiceException("对不起，您的账号已停用");
        }
        // 邮箱作为登录凭证必须已通过验证（未验证 → 引导用账号密码登录后绑定）
        if (!"1".equals(user.getEmailVerified()))
        {
            recordLogService.recordLogininfor(user.getUserName(), Constants.LOGIN_FAIL, "邮箱登录失败：邮箱未验证");
            throw new ServiceException("该邮箱尚未完成验证，请使用账号密码登录后在个人中心绑定邮箱");
        }
        passwordService.validate(user, password);
        recordLogService.recordLogininfor(user.getUserName(), Constants.LOGIN_SUCCESS, "邮箱登录成功");
        recordLoginInfo(user.getUserId());
        return userInfo;
    }

    /**
     * 记录登录信息
     *
     * @param userId 用户ID
     */
    public void recordLoginInfo(Long userId)
    {
        SysUser sysUser = new SysUser();
        sysUser.setUserId(userId);
        // 更新用户登录IP
        sysUser.setLoginIp(IpUtils.getIpAddr());
        // 更新用户登录时间
        sysUser.setLoginDate(DateUtils.getNowDate());
        remoteUserService.recordUserLogin(sysUser, SecurityConstants.INNER);
    }

    /**
     * 退出
     */
    public void logout(String loginName)
    {
        recordLogService.recordLogininfor(loginName, Constants.LOGOUT, "退出成功");
    }

    /**
     * 解锁
     */
    public void unlock(String password)
    {
        String username = SecurityUtils.getUsername();
        // 或密码为空 错误
        if (StringUtils.isEmpty(password))
        {
            throw new ServiceException("密码不能为空");
        }
        // 查询用户信息
        R<LoginUser> userResult = remoteUserService.getUserInfo(username, SecurityConstants.INNER);

        if (R.FAIL == userResult.getCode())
        {
            throw new ServiceException(userResult.getMsg());
        }

        SysUser user = userResult.getData().getSysUser();
        if (!SecurityUtils.matchesPassword(password, user.getPassword()))
        {
            throw new ServiceException("密码错误，请重新输入");
        }
    }

    /**
     * 注册
     */
    public void register(RegisterBody body)
    {
        String username = body.getUsername() == null ? "" : body.getUsername().trim();
        String password = body.getPassword();
        // 用户名或密码为空 错误
        if (StringUtils.isAnyBlank(username, password))
        {
            throw new ServiceException("用户/密码必须填写");
        }
        if (username.length() < UserConstants.USERNAME_MIN_LENGTH
                || username.length() > UserConstants.USERNAME_MAX_LENGTH)
        {
            throw new ServiceException("账户长度必须在2到20个字符之间");
        }
        validateStrongPassword(password);
        if (!password.equals(body.getConfirmPassword()))
        {
            throw new ServiceException("两次输入的密码不一致");
        }
        String email = emailVerificationService.normalizeEmail(body.getEmail());
        String realName = body.getRealName() == null ? "" : body.getRealName().trim();
        if (realName.isEmpty() || realName.length() > 30)
        {
            throw new ServiceException("真实姓名不能为空且不能超过30个字符");
        }
        String phone = body.getPhone() == null ? "" : body.getPhone().trim();
        if (phone.isEmpty())
        {
            throw new ServiceException("手机号不能为空");
        }
        if (!PHONE.matcher(phone).matches())
        {
            throw new ServiceException("手机号格式不正确");
        }

        emailVerificationService.verifyAndConsume(email,
                com.lxq.common.core.constant.EmailVerificationConstants.SCENE_REGISTER, body.getCode());

        // 注册用户信息
        SysUser sysUser = new SysUser();
        sysUser.setUserName(username);
        sysUser.setNickName(realName);
        sysUser.setEmail(email);
        sysUser.setPhonenumber(phone);
        sysUser.setPwdUpdateDate(DateUtils.getNowDate());
        sysUser.setPassword(SecurityUtils.encryptPassword(password));
        R<?> registerResult = remoteUserService.registerUserInfo(sysUser, SecurityConstants.INNER);

        if (R.FAIL == registerResult.getCode())
        {
            throw new ServiceException(registerResult.getMsg());
        }
        recordLogService.recordLogininfor(username, Constants.REGISTER, "注册成功");
    }

    /** 邮箱验证码校验通过后重置密码。 */
    public void resetPassword(ResetPasswordBody body)
    {
        String email = emailVerificationService.normalizeEmail(body.getEmail());
        validateStrongPassword(body.getPassword());
        if (!body.getPassword().equals(body.getConfirmPassword()))
        {
            throw new ServiceException("两次输入的密码不一致");
        }
        // 先校验验证码再查账号：反过来时匿名请求不用验证码就能问出"该邮箱是否注册过"
        emailVerificationService.verifyAndConsume(email,
                com.lxq.common.core.constant.EmailVerificationConstants.SCENE_RESET_PASSWORD, body.getCode());
        R<SysUser> userResult = remoteUserService.getUserByEmail(email, SecurityConstants.INNER);
        if (userResult == null || R.isError(userResult) || userResult.getData() == null)
        {
            throw new ServiceException("该邮箱未绑定可用账号");
        }
        String encrypted = SecurityUtils.encryptPassword(body.getPassword());
        R<Boolean> resetResult = remoteUserService.resetPasswordByEmail(userResult.getData().getUserId(), email, encrypted, SecurityConstants.INNER);
        if (resetResult == null || R.isError(resetResult) || !Boolean.TRUE.equals(resetResult.getData()))
        {
            throw new ServiceException(resetResult == null ? "系统服务暂不可用" : resetResult.getMsg());
        }
        // 找回密码多半意味着旧密码已泄露或遗忘：踢掉该账号全部在线会话（含可能的攻击者会话），并解除错误锁定
        int kicked = tokenService.delLoginUserByUserId(userResult.getData().getUserId());
        passwordService.clearLoginRecordCache(userResult.getData().getUserName());
        recordLogService.recordLogininfor(userResult.getData().getUserName(), Constants.LOGIN_SUCCESS,
                "通过邮箱重置密码成功" + (kicked > 0 ? "，已下线 " + kicked + " 个会话" : ""));
    }

    public void validateStrongPassword(String password)
    {
        if (password == null || password.length() > UserConstants.PASSWORD_MAX_LENGTH
                || !STRONG_PASSWORD.matcher(password).matches())
        {
            throw new ServiceException("密码需为 8-20 位，且同时包含字母和数字，不能含有空格");
        }
    }
}
