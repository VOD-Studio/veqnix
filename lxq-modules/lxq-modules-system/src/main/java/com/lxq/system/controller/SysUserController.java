package com.lxq.system.controller;

import java.io.IOException;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.commons.lang3.ArrayUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.text.Convert;
import com.lxq.common.core.utils.DateUtils;
import com.lxq.common.core.utils.StringUtils;
import com.lxq.common.core.utils.poi.ExcelUtil;
import com.lxq.common.core.web.controller.BaseController;
import com.lxq.common.core.web.domain.AjaxResult;
import com.lxq.common.core.web.page.TableDataInfo;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.InnerAuth;
import com.lxq.common.security.annotation.Logical;
import com.lxq.common.security.annotation.RequiresPermissions;
import com.lxq.common.security.service.TokenService;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.domain.SysDept;
import com.lxq.system.api.domain.SysRole;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.model.LoginUser;
import com.lxq.system.service.ISysConfigService;
import com.lxq.system.service.ISysDeptService;
import com.lxq.system.service.ISysPermissionService;
import com.lxq.system.service.ISysPostService;
import com.lxq.system.service.ISysRoleService;
import com.lxq.system.service.ISysUserService;

/**
 * 用户信息
 * 
 * @author lxq
 */
@RestController
@RequestMapping("/user")
public class SysUserController extends BaseController
{
    @Autowired
    private ISysUserService userService;

    @Autowired
    private ISysRoleService roleService;

    @Autowired
    private ISysDeptService deptService;

    @Autowired
    private ISysPostService postService;

    @Autowired
    private ISysPermissionService permissionService;

    @Autowired
    private ISysConfigService configService;

    @Autowired
    private TokenService tokenService;

    /**
     * 获取用户列表
     */
    @RequiresPermissions("system:user:list")
    @GetMapping("/list")
    public TableDataInfo list(SysUser user)
    {
        startPage();
        List<SysUser> list = userService.selectUserList(user);
        return getDataTable(list);
    }

    @Log(title = "用户管理", businessType = BusinessType.EXPORT)
    @RequiresPermissions("system:user:export")
    @PostMapping("/export")
    public void export(HttpServletResponse response, SysUser user)
    {
        List<SysUser> list = userService.selectUserList(user);
        ExcelUtil<SysUser> util = new ExcelUtil<SysUser>(SysUser.class);
        util.exportExcel(response, list, "用户数据");
    }

    @Log(title = "用户管理", businessType = BusinessType.IMPORT)
    @RequiresPermissions("system:user:import")
    @PostMapping("/importData")
    public AjaxResult importData(MultipartFile file, boolean updateSupport) throws Exception
    {
        ExcelUtil<SysUser> util = new ExcelUtil<SysUser>(SysUser.class);
        List<SysUser> userList = util.importExcel(file.getInputStream());
        String operName = SecurityUtils.getUsername();
        String message = userService.importUser(userList, updateSupport, operName);
        return success(message);
    }

    @PostMapping("/importTemplate")
    public void importTemplate(HttpServletResponse response) throws IOException
    {
        ExcelUtil<SysUser> util = new ExcelUtil<SysUser>(SysUser.class);
        util.importTemplateExcel(response, "用户数据");
    }

    /**
     * 获取当前用户信息
     */
    @InnerAuth
    @GetMapping("/info/{username}")
    public R<LoginUser> info(@PathVariable("username") String username)
    {
        SysUser sysUser = userService.selectUserByUserName(username);
        if (StringUtils.isNull(sysUser))
        {
            return R.fail("用户名或密码错误");
        }
        return R.ok(buildLoginUser(sysUser));
    }

    /**
     * 注册用户信息
     */
    @InnerAuth
    @PostMapping("/register")
    public R<Boolean> register(@RequestBody SysUser sysUser)
    {
        String username = sysUser.getUserName();
        if (!("true".equals(configService.selectConfigByKey("sys.account.registerUser"))))
        {
            return R.fail("当前系统没有开启注册功能！");
        }
        if (!userService.checkUserNameUnique(sysUser))
        {
            return R.fail("保存用户'" + username + "'失败，注册账号已存在");
        }
        if (StringUtils.isNotEmpty(sysUser.getEmail()) && !userService.checkEmailUnique(sysUser))
        {
            return R.fail("该邮箱已注册");
        }
        if (StringUtils.isNotEmpty(sysUser.getPhonenumber()) && !userService.checkPhoneUnique(sysUser))
        {
            return R.fail("该手机号已注册");
        }
        return R.ok(userService.registerUser(sysUser));
    }

    /**
     * 注册字段可用性预检（仅内部调用）：按传入字段返回是否可注册，
     * 供门户注册页失焦防重复提示使用，不回显任何已有账号信息。
     * 类上已有 @RequestMapping("/user")，实际路径为 /user/availability（与 Feign 声明一致）。
     */
    @InnerAuth
    @PostMapping("/availability")
    public R<Map<String, Boolean>> registerAvailability(@RequestBody SysUser user)
    {
        Map<String, Boolean> result = new HashMap<>();
        if (StringUtils.isNotEmpty(user.getUserName()))
        {
            result.put("username", userService.checkUserNameUnique(user));
        }
        if (StringUtils.isNotEmpty(user.getEmail()))
        {
            result.put("email", userService.checkEmailUnique(user));
        }
        if (StringUtils.isNotEmpty(user.getPhonenumber()))
        {
            result.put("phone", userService.checkPhoneUnique(user));
        }
        return R.ok(result);
    }

    /**
     *记录用户登录IP地址和登录时间
     */
    @InnerAuth
    @PutMapping("/recordlogin")
    public R<Boolean> recordlogin(@RequestBody SysUser sysUser)
    {
        return R.ok(userService.updateLoginInfo(sysUser));
    }

    /** 认证中心内部按邮箱定位账号，响应会由调用方立即裁剪，不对公网开放。 */
    @InnerAuth
    @GetMapping("/by-email")
    public R<SysUser> byEmail(@RequestParam("email") String email)
    {
        SysUser user = userService.selectUserByEmail(email);
        if (user == null || !"1".equals(user.getEmailVerified()) || !"0".equals(user.getStatus()))
        {
            return R.fail("该邮箱未绑定可用账号");
        }
        SysUser safe = new SysUser(user.getUserId());
        safe.setUserName(user.getUserName());
        safe.setEmail(user.getEmail());
        safe.setStatus(user.getStatus());
        safe.setDelFlag(user.getDelFlag());
        return R.ok(safe);
    }

    /** 邮箱验证码已在认证中心原子消费后，由内部调用完成密码重置。 */
    @InnerAuth
    @PutMapping("/reset-by-email")
    public R<Boolean> resetByEmail(@RequestParam("userId") Long userId,
                                   @RequestParam("email") String email,
                                   @RequestParam("password") String encryptedPassword)
    {
        return R.ok(userService.resetPasswordByVerifiedEmail(userId, email, encryptedPassword) > 0);
    }

    /** 认证中心邮箱登录用：按邮箱定位账号并组装 LoginUser（与 /info/{username} 同构）。 */
    @InnerAuth
    @GetMapping("/info-by-email")
    public R<LoginUser> infoByEmail(@RequestParam("email") String email)
    {
        SysUser sysUser = userService.selectUserByEmail(email);
        if (StringUtils.isNull(sysUser))
        {
            return R.fail("用户不存在/密码错误");
        }
        return R.ok(buildLoginUser(sysUser));
    }

    /** 手机号形式输入优先匹配登录账号，再匹配唯一的手机号。 */
    @InnerAuth
    @GetMapping("/info-by-username-or-phone")
    public R<LoginUser> infoByUsernameOrPhone(@RequestParam("identifier") String identifier)
    {
        SysUser user = userService.selectUserByUsernameOrPhone(identifier);
        return user == null ? R.fail("用户名或密码错误") : R.ok(buildLoginUser(user));
    }

    /** 认证中心微信登录用：按用户ID定位账号并组装 LoginUser。 */
    @InnerAuth
    @GetMapping("/info-by-id/{userId}")
    public R<LoginUser> infoById(@PathVariable("userId") Long userId)
    {
        SysUser sysUser = userService.selectUserById(userId);
        if (StringUtils.isNull(sysUser) || "2".equals(sysUser.getDelFlag()))
        {
            return R.fail("用户不存在或已删除");
        }
        return R.ok(buildLoginUser(sysUser));
    }

    /** 按用户实体组装带角色/权限集的 LoginUser。 */
    private LoginUser buildLoginUser(SysUser sysUser)
    {
        LoginUser sysUserVo = new LoginUser();
        sysUserVo.setSysUser(sysUser);
        permissionService.loadLoginPermissions(sysUserVo);
        return sysUserVo;
    }

    /** 认证中心微信建号用：用户名是否未被占用。 */
    @InnerAuth
    @GetMapping("/check-username")
    public R<Boolean> checkUserName(@RequestParam("userName") String userName)
    {
        SysUser probe = new SysUser();
        probe.setUserName(userName);
        return R.ok(userService.checkUserNameUnique(probe));
    }

    /** 认证中心验证码消费后绑定/换绑本人邮箱并置已验证（强制绑定邮箱链路）。 */
    @InnerAuth
    @PutMapping("/bind-email")
    public R<Boolean> bindEmail(@RequestParam("userId") Long userId,
                                @RequestParam("email") String email)
    {
        return R.ok(userService.bindEmailVerified(userId, email));
    }

    /** 认证中心调用：为无密码账号（微信建号）设置密码，已有密码账号拒绝。 */
    @InnerAuth
    @PutMapping("/set-password")
    public R<Boolean> setPassword(@RequestParam("userId") Long userId,
                                  @RequestParam("password") String encryptedPassword)
    {
        return R.ok(userService.setPasswordIfAbsent(userId, encryptedPassword));
    }

    @InnerAuth
    @PutMapping("/remove-password")
    public R<Boolean> removePassword(@RequestParam("userId") Long userId,
                                     @RequestParam("currentPassword") String currentPassword)
    {
        return R.ok(userService.changeUserPwd(userId, currentPassword, "") > 0);
    }

    /**
     * 获取用户信息
     * 
     * @return 用户信息
     */
    @GetMapping("getInfo")
    public AjaxResult getInfo()
    {
        LoginUser loginUser = SecurityUtils.getLoginUser();
        SysUser user = loginUser.getSysUser();
        AjaxResult ajax = AjaxResult.success();
        SysUser safeUser = userService.selectUserById(user.getUserId());
        boolean hasPassword = SecurityUtils.hasUsablePassword(safeUser == null ? user.getPassword() : safeUser.getPassword());
        if (safeUser == null)
        {
            safeUser = new SysUser(user.getUserId());
            safeUser.setUserName(user.getUserName());
            safeUser.setNickName(user.getNickName());
            safeUser.setEmail(user.getEmail());
            safeUser.setEmailVerified(user.getEmailVerified());
            safeUser.setPhonenumber(user.getPhonenumber());
            safeUser.setAvatar(user.getAvatar());
            safeUser.setDeptId(user.getDeptId());
            safeUser.setDept(user.getDept());
            safeUser.setSex(user.getSex());
        }
        safeUser.setPassword(null);
        ajax.put("user", safeUser);
        ajax.put("roles", loginUser.getRoles());
        ajax.put("permissions", loginUser.getPermissions());
        ajax.put("hasPassword", hasPassword);
        ajax.put("pwdChrtype", getSysAccountChrtype());
        ajax.put("isDefaultModifyPwd", initPasswordIsModify(user.getPwdUpdateDate()));
        ajax.put("isPasswordExpired", passwordIsExpiration(user.getPwdUpdateDate()));
        return ajax;
    }

    // 获取用户密码自定义配置规则
    public String getSysAccountChrtype()
    {
        return Convert.toStr(configService.selectConfigByKey("sys.account.chrtype"), "0");
    }

    // 检查初始密码是否提醒修改
    public boolean initPasswordIsModify(Date pwdUpdateDate)
    {
        Integer initPasswordModify = Convert.toInt(configService.selectConfigByKey("sys.account.initPasswordModify"));
        return initPasswordModify != null && initPasswordModify == 1 && pwdUpdateDate == null;
    }

    // 检查密码是否过期
    public boolean passwordIsExpiration(Date pwdUpdateDate)
    {
        Integer passwordValidateDays = Convert.toInt(configService.selectConfigByKey("sys.account.passwordValidateDays"));
        if (passwordValidateDays != null && passwordValidateDays > 0)
        {
            if (StringUtils.isNull(pwdUpdateDate))
            {
                // 如果从未修改过初始密码，直接提醒过期
                return true;
            }
            Date nowDate = DateUtils.getNowDate();
            return DateUtils.differentDaysByMillisecond(nowDate, pwdUpdateDate) > passwordValidateDays;
        }
        return false;
    }

    /**
     * 根据用户编号获取详细信息
     */
    @RequiresPermissions("system:user:query")
    @GetMapping("/{userId}")
    public AjaxResult getInfo(@PathVariable("userId") Long userId)
    {
        userService.checkUserDataScope(userId);
        SysUser sysUser = userService.selectUserById(userId);
        if (sysUser == null)
        {
            return error("用户不存在");
        }
        sysUser.setPassword(null);
        AjaxResult ajax = userFormOptions(userId);
        ajax.put(AjaxResult.DATA_TAG, sysUser);
        ajax.put("postIds", postService.selectPostListByUserId(userId));
        ajax.put("roleIds", sysUser.getRoles().stream().map(SysRole::getRoleId).collect(Collectors.toList()));
        return ajax;
    }

    /** 新增表单只读取角色和岗位选项。 */
    @RequiresPermissions(value = { "system:user:add", "system:user:query" }, logical = Logical.OR)
    @GetMapping("/")
    public AjaxResult createFormOptions()
    {
        return userFormOptions(null);
    }

    private AjaxResult userFormOptions(Long userId)
    {
        AjaxResult ajax = AjaxResult.success();
        List<SysRole> roles = roleService.selectRoleAll();
        ajax.put("roles", SecurityUtils.isAdmin(userId) ? roles : roles.stream().filter(r -> !r.isAdmin()).collect(Collectors.toList()));
        ajax.put("posts", postService.selectPostAll());
        return ajax;
    }

    /**
     * 新增用户
     */
    @RequiresPermissions("system:user:add")
    @Log(title = "用户管理", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult add(@Validated @RequestBody SysUser user)
    {
        deptService.checkDeptDataScope(user.getDeptId());
        roleService.checkRoleDataScope(user.getRoleIds());
        if (!userService.checkUserNameUnique(user))
        {
            return error("新增用户'" + user.getUserName() + "'失败，登录账号已存在");
        }
        else if (StringUtils.isNotEmpty(user.getPhonenumber()) && !userService.checkPhoneUnique(user))
        {
            return error("新增用户'" + user.getUserName() + "'失败，手机号码已存在");
        }
        else if (StringUtils.isNotEmpty(user.getEmail()) && !userService.checkEmailUnique(user))
        {
            return error("新增用户'" + user.getUserName() + "'失败，邮箱账号已存在");
        }
        user.setCreateBy(SecurityUtils.getUsername());
        user.setPassword(SecurityUtils.encryptPassword(user.getPassword()));
        return toAjax(userService.insertUser(user));
    }

    /**
     * 修改用户
     */
    @RequiresPermissions("system:user:edit")
    @Log(title = "用户管理", businessType = BusinessType.UPDATE)
    @PutMapping
    public AjaxResult edit(@Validated @RequestBody SysUser user)
    {
        userService.checkUserAllowed(user);
        userService.checkUserDataScope(user.getUserId());
        deptService.checkDeptDataScope(user.getDeptId());
        roleService.checkRoleDataScope(user.getRoleIds());
        if (!userService.checkUserNameUnique(user))
        {
            return error("修改用户'" + user.getUserName() + "'失败，登录账号已存在");
        }
        else if (StringUtils.isNotEmpty(user.getPhonenumber()) && !userService.checkPhoneUnique(user))
        {
            return error("修改用户'" + user.getUserName() + "'失败，手机号码已存在");
        }
        else if (StringUtils.isNotEmpty(user.getEmail()) && !userService.checkEmailUnique(user))
        {
            return error("修改用户'" + user.getUserName() + "'失败，邮箱账号已存在");
        }
        user.setUpdateBy(SecurityUtils.getUsername());
        return toAjax(userService.updateUser(user));
    }

    /**
     * 删除用户
     */
    @RequiresPermissions("system:user:remove")
    @Log(title = "用户管理", businessType = BusinessType.DELETE)
    @DeleteMapping("/{userIds}")
    public AjaxResult remove(@PathVariable Long[] userIds)
    {
        if (ArrayUtils.contains(userIds, SecurityUtils.getUserId()))
        {
            return error("当前用户不能删除");
        }
        return toAjax(userService.deleteUserByIds(userIds));
    }

    /**
     * 重置密码
     */
    @RequiresPermissions("system:user:resetPwd")
    @Log(title = "用户管理", businessType = BusinessType.UPDATE)
    @PutMapping("/resetPwd")
    public AjaxResult resetPwd(@RequestBody SysUser user)
    {
        userService.checkUserAllowed(user);
        userService.checkUserDataScope(user.getUserId());
        user.setPassword(SecurityUtils.encryptPassword(user.getPassword()));
        user.setUpdateBy(SecurityUtils.getUsername());
        int updated = userService.resetPwd(user);
        if (updated > 0)
        {
            // 手机会话可保留 30 天，重置密码后必须让已登录的设备重新登录。
            tokenService.delLoginUserByUserId(user.getUserId());
        }
        return toAjax(updated);
    }

    /**
     * 状态修改
     */
    @RequiresPermissions("system:user:edit")
    @Log(title = "用户管理", businessType = BusinessType.UPDATE)
    @PutMapping("/changeStatus")
    public AjaxResult changeStatus(@RequestBody SysUser user)
    {
        userService.checkUserAllowed(user);
        userService.checkUserDataScope(user.getUserId());
        user.setUpdateBy(SecurityUtils.getUsername());
        return toAjax(userService.updateUserStatus(user));
    }

    /**
     * 根据用户编号获取授权角色
     */
    @RequiresPermissions("system:user:query")
    @GetMapping("/authRole/{userId}")
    public AjaxResult authRole(@PathVariable("userId") Long userId)
    {
        AjaxResult ajax = AjaxResult.success();
        SysUser user = userService.selectUserById(userId);
        List<SysRole> roles = roleService.selectRolesByUserId(userId);
        ajax.put("user", user);
        ajax.put("roles", SecurityUtils.isAdmin(userId) ? roles : roles.stream().filter(r -> !r.isAdmin()).collect(Collectors.toList()));
        return ajax;
    }

    /**
     * 用户授权角色
     */
    @RequiresPermissions("system:user:edit")
    @Log(title = "用户管理", businessType = BusinessType.GRANT)
    @PutMapping("/authRole")
    public AjaxResult insertAuthRole(Long userId, Long[] roleIds)
    {
        userService.checkUserDataScope(userId);
        roleService.checkRoleDataScope(roleIds);
        userService.insertUserAuth(userId, roleIds);
        return success();
    }

    /**
     * 获取部门树列表
     */
    @RequiresPermissions("system:user:list")
    @GetMapping("/deptTree")
    public AjaxResult deptTree(SysDept dept)
    {
        return success(deptService.selectDeptTreeList(dept));
    }
}
