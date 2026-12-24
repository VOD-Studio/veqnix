package com.lxq.system.controller;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.constant.CacheConstants;
import com.lxq.common.core.constant.UserConstants;
import com.lxq.common.core.constant.EmailVerificationConstants;
import com.lxq.common.core.utils.StringUtils;
import com.lxq.common.core.utils.file.FileTypeUtils;
import com.lxq.common.core.web.controller.BaseController;
import com.lxq.common.core.web.domain.AjaxResult;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.service.TokenService;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.common.redis.service.RedisService;
import com.lxq.system.api.RemoteFileService;
import com.lxq.system.api.domain.SysFile;
import com.lxq.system.api.domain.SysDept;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.model.LoginUser;
import com.lxq.system.domain.ProfileEmailRequest;
import com.lxq.system.domain.ProfilePasswordRequest;
import com.lxq.system.service.ISysUserService;
import com.lxq.system.service.ISysDeptService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 个人信息 业务处理
 * 
 * @author lxq
 */
@RestController
@RequestMapping("/user/profile")
@Tag(name = "门户个人中心")
public class SysProfileController extends BaseController
{
    private static final long AVATAR_MAX_BYTES = 10L * 1024L * 1024L;
    // 与门户注册规则一致：8-20 位、必须同时包含字母和数字、不含空格（2026-09-08 起不再强制大小写混合）
    private static final Pattern STRONG_PASSWORD = Pattern.compile("^(?=.*[A-Za-z])(?=.*\\d)\\S{8,20}$");
    private static final Pattern PHONE = Pattern.compile("^1[3-9]\\d{9}$");
    private static final Pattern EMAIL = Pattern.compile("^[\\w.%+-]+@[\\w-]+(?:\\.[\\w-]+)+$");

    @Autowired
    private ISysUserService userService;

    @Autowired
    private ISysDeptService deptService;
    
    @Autowired
    private TokenService tokenService;
    
    @Autowired
    private RemoteFileService remoteFileService;

    @Autowired
    private RedisService redisService;

    /**
     * 个人信息
     */
    @GetMapping
    @Operation(summary = "读取当前用户个人资料")
    public AjaxResult profile()
    {
        String username = SecurityUtils.getUsername();
        SysUser user = userService.selectUserByUserName(username);
        // BCrypt 哈希也属于凭据，个人中心响应不得返回 password 字段内容。
        user.setPassword(null);
        AjaxResult ajax = AjaxResult.success(user);
        ajax.put("roleGroup", userService.selectUserRoleGroup(username));
        ajax.put("postGroup", userService.selectUserPostGroup(username));
        return ajax;
    }

    /** 个人资料可选部门（仅暴露启用部门的编号、名称与层级关系）。 */
    @GetMapping("/departments")
    @Operation(summary = "查询个人资料可选的启用部门")
    public AjaxResult departments()
    {
        SysDept query = new SysDept();
        query.setStatus("0");
        List<SysDept> source = deptService.selectDeptList(query);
        List<Map<String, Object>> result = source.stream().map(dept -> Map.<String, Object>of(
                "deptId", dept.getDeptId(),
                "deptName", dept.getDeptName(),
                "parentId", dept.getParentId() == null ? 0L : dept.getParentId()
        )).toList();
        return success(result);
    }

    /**
     * 修改用户
     */
    @Log(title = "个人信息", businessType = BusinessType.UPDATE)
    @PutMapping
    @Operation(summary = "修改当前用户基础资料")
    public AjaxResult updateProfile(@RequestBody SysUser user)
    {
        LoginUser loginUser = SecurityUtils.getLoginUser();
        if (StringUtils.isEmpty(user.getNickName()) || user.getNickName().length() > 30)
        {
            return error("姓名长度应为1-30个字符");
        }
        if (StringUtils.isNotEmpty(user.getPhonenumber()) && !PHONE.matcher(user.getPhonenumber()).matches())
        {
            return error("手机号码格式不正确");
        }
        SysUser patch = new SysUser(loginUser.getUserid());
        patch.setNickName(user.getNickName());
        patch.setPhonenumber(user.getPhonenumber());
        patch.setSex(user.getSex());
        if (user.getDeptId() != null)
        {
            SysDept dept = deptService.selectDeptById(user.getDeptId());
            if (dept == null || !"0".equals(dept.getStatus()))
            {
                return error("所选部门不存在或已停用");
            }
            patch.setDeptId(user.getDeptId());
        }
        if (StringUtils.isNotEmpty(patch.getPhonenumber()) && !userService.checkPhoneUnique(patch))
        {
            return error("修改用户'" + loginUser.getUsername() + "'失败，手机号码已存在");
        }
        if (userService.updateUserProfile(patch))
        {
            SysUser currentUser = loginUser.getSysUser();
            currentUser.setNickName(patch.getNickName());
            if (patch.getPhonenumber() != null)
            {
                currentUser.setPhonenumber(patch.getPhonenumber());
            }
            if (StringUtils.isNotEmpty(patch.getSex()))
            {
                currentUser.setSex(patch.getSex());
            }
            if (patch.getDeptId() != null)
            {
                currentUser.setDeptId(patch.getDeptId());
            }
            tokenService.setLoginUser(loginUser);
            return success();
        }
        return error("修改个人信息异常，请联系管理员");
    }

    /**
     * 更换绑定邮箱。验证码发送到新邮箱，避免未验证地址被用于账号恢复或历史数据归属。
     */
    @Log(title = "绑定邮箱", businessType = BusinessType.UPDATE)
    @PutMapping("/email")
    @Operation(summary = "通过新邮箱验证码绑定或更换邮箱")
    public AjaxResult updateEmail(@RequestBody ProfileEmailRequest request)
    {
        LoginUser loginUser = SecurityUtils.getLoginUser();
        SysUser currentUser = userService.selectUserById(loginUser.getUserid());
        if (currentUser == null)
        {
            return error("当前账号不存在");
        }
        String email = normalizeEmail(request.getEmail());
        if (email == null)
        {
            return error("邮箱格式不正确");
        }
        if ("1".equals(currentUser.getEmailVerified())
                && email.equalsIgnoreCase(StringUtils.defaultString(currentUser.getEmail())))
        {
            return error("新邮箱不能与当前绑定邮箱相同");
        }

        String verificationError = verifyAndConsumeEmailCode(
                EmailVerificationConstants.SCENE_CHANGE_EMAIL, email, request.getEmailCode());
        if (verificationError != null)
        {
            return error(verificationError);
        }

        if (userService.bindEmailVerified(loginUser.getUserid(), email))
        {
            loginUser.getSysUser().setEmail(email);
            loginUser.getSysUser().setEmailVerified("1");
            tokenService.setLoginUser(loginUser);
            return success();
        }
        return error("绑定邮箱失败，请重新获取验证码后再试");
    }

    /**
     * 修改密码
     */
    @Log(title = "个人信息", businessType = BusinessType.UPDATE, isSaveRequestData = false)
    @PutMapping("/updatePwd")
    @Operation(summary = "验证当前密码后修改登录密码")
    public AjaxResult updatePwd(@RequestBody ProfilePasswordRequest request)
    {
        String oldPassword = request.getOldPassword();
        String newPassword = request.getNewPassword();
        String confirmPassword = request.getConfirmPassword();
        Long userId = SecurityUtils.getUserId();
        SysUser currentUser = userService.selectUserById(userId);
        if (currentUser == null)
        {
            return error("当前账号不存在");
        }
        String password = currentUser.getPassword();
        if (!SecurityUtils.hasUsablePassword(password))
        {
            return error("当前账号尚未设置密码");
        }
        if (newPassword == null || newPassword.length() > UserConstants.PASSWORD_MAX_LENGTH
                || !STRONG_PASSWORD.matcher(newPassword).matches())
        {
            return error("新密码需为8-20位，且同时包含字母和数字，不能含有空格");
        }
        if (!newPassword.equals(confirmPassword))
        {
            return error("两次输入的新密码不一致");
        }

        String attemptKey = CacheConstants.PWD_ERR_CNT_KEY + currentUser.getUserName();
        Number failures = redisService.getCacheObject(attemptKey);
        if (failures != null && failures.longValue() >= CacheConstants.PASSWORD_MAX_RETRY_COUNT)
        {
            return error("密码错误次数过多，请稍后重试");
        }
        if (StringUtils.isEmpty(oldPassword) || oldPassword.length() > UserConstants.PASSWORD_MAX_LENGTH
                || !SecurityUtils.matchesPassword(oldPassword, password))
        {
            redisService.increment(attemptKey, CacheConstants.PASSWORD_LOCK_TIME, TimeUnit.MINUTES);
            return error("修改密码失败，旧密码错误");
        }
        if (oldPassword.equals(newPassword))
        {
            return error("新密码不能与旧密码相同");
        }

        String encryptedPassword = SecurityUtils.encryptPassword(newPassword);
        if (userService.changeUserPwd(userId, password, encryptedPassword) > 0)
        {
            tokenService.delLoginUserByUserId(userId);
            redisService.deleteObject(attemptKey);
            return success();
        }
        return error("密码已变更，请重新登录后再试");
    }

    private String normalizeEmail(String rawEmail)
    {
        String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase(Locale.ROOT);
        return email.length() <= 50 && EMAIL.matcher(email).matches() ? email : null;
    }

    /** 校验成功后以原子删除保证验证码只能使用一次。 */
    private String verifyAndConsumeEmailCode(String scene, String email, String inputCode)
    {
        if (inputCode == null || !inputCode.matches("\\d{6}"))
        {
            return "请输入 6 位邮箱验证码";
        }
        String key = EmailVerificationConstants.codeKey(scene, email);
        String storedCode = redisService.getCacheObject(key);
        if (storedCode == null)
        {
            return "邮箱验证码已失效，请重新获取";
        }
        if (!MessageDigest.isEqual(storedCode.getBytes(StandardCharsets.UTF_8),
                inputCode.getBytes(StandardCharsets.UTF_8)))
        {
            // 与认证中心 EmailVerificationService 同一失败计数键：同一验证码输错 5 次即作废，防穷举
            String failKey = key + ":fail";
            if (redisService.increment(failKey, EmailVerificationConstants.CODE_TTL_MINUTES, TimeUnit.MINUTES) >= 5)
            {
                redisService.deleteObject(key);
                redisService.deleteObject(failKey);
                return "验证码错误次数过多已失效，请重新获取";
            }
            return "邮箱验证码不正确";
        }
        String consumedCode = redisService.getAndDeleteCacheObject(key);
        redisService.deleteObject(key + ":fail");
        if (consumedCode == null || !MessageDigest.isEqual(consumedCode.getBytes(StandardCharsets.UTF_8),
                inputCode.getBytes(StandardCharsets.UTF_8)))
        {
            return "验证码已被使用，请重新获取";
        }
        return null;
    }
    
    /**
     * 头像上传
     */
    @Log(title = "用户头像", businessType = BusinessType.UPDATE)
    @PostMapping("/avatar")
    @Operation(summary = "上传当前用户头像", description = "仅 jpg/png/webp，最大2MB。")
    public AjaxResult avatar(@RequestParam("avatarfile") MultipartFile file)
    {
        if (!file.isEmpty())
        {
            if (file.getSize() > AVATAR_MAX_BYTES)
            {
                return error("头像大小不能超过10MB");
            }
            LoginUser loginUser = SecurityUtils.getLoginUser();
            String extension = FileTypeUtils.getExtension(file);
            String contentType = file.getContentType();
            boolean supportedExtension = StringUtils.equalsAnyIgnoreCase(extension, "jpg", "jpeg", "png", "webp");
            boolean supportedMime = StringUtils.equalsAnyIgnoreCase(contentType,
                    "image/jpeg", "image/png", "image/webp");
            if (!supportedExtension || !supportedMime)
            {
                return error("文件格式不正确，请上传 jpg/png/webp 图片");
            }
            if (!hasSupportedImageSignature(file, extension))
            {
                return error("图片内容与文件格式不匹配");
            }
            R<SysFile> fileResult = remoteFileService.upload(file);
            if (StringUtils.isNull(fileResult) || StringUtils.isNull(fileResult.getData()))
            {
                return error("文件服务异常，请联系管理员");
            }
            String url = fileResult.getData().getUrl();
            if (userService.updateUserAvatar(loginUser.getUserid(), url))
            {
                String oldAvatarUrl = loginUser.getSysUser().getAvatar();
                if (StringUtils.isNotEmpty(oldAvatarUrl))
                {
                    remoteFileService.delete(oldAvatarUrl);
                }
                AjaxResult ajax = AjaxResult.success();
                ajax.put("imgUrl", url);
                // 更新缓存用户头像
                loginUser.getSysUser().setAvatar(url);
                tokenService.setLoginUser(loginUser);
                return ajax;
            }
        }
        return error("上传图片异常，请联系管理员");
    }

    private boolean hasSupportedImageSignature(MultipartFile file, String extension)
    {
        try (InputStream input = file.getInputStream())
        {
            byte[] header = input.readNBytes(12);
            if (StringUtils.equalsAnyIgnoreCase(extension, "jpg", "jpeg"))
            {
                return header.length >= 3 && (header[0] & 0xff) == 0xff
                        && (header[1] & 0xff) == 0xd8 && (header[2] & 0xff) == 0xff;
            }
            if (StringUtils.equalsIgnoreCase(extension, "png"))
            {
                int[] signature = {0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a};
                if (header.length < signature.length) return false;
                for (int i = 0; i < signature.length; i++)
                {
                    if ((header[i] & 0xff) != signature[i]) return false;
                }
                return true;
            }
            return header.length >= 12 && header[0] == 'R' && header[1] == 'I'
                    && header[2] == 'F' && header[3] == 'F'
                    && header[8] == 'W' && header[9] == 'E'
                    && header[10] == 'B' && header[11] == 'P';
        }
        catch (IOException ignored)
        {
            return false;
        }
    }
}
