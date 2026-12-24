package com.lxq.system.controller;

import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.core.utils.StringUtils;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.InnerAuth;
import com.lxq.common.security.service.TokenService;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.domain.SysDept;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.model.LoginUser;
import com.lxq.system.service.ISysDeptService;
import com.lxq.system.service.ISysUserService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * AI Agent 的用户资料内部适配层。
 *
 * <p>这里再次执行 actor/target 校验，不能仅信任 AI 服务传来的目标 ID；
 * 允许字段也在服务端白名单中收敛。</p>
 */
@RestController
@RequestMapping("/user/agent")
public class SysAgentProfileController
{
    private static final Pattern PHONE = Pattern.compile("^1[3-9]\\d{9}$");

    private final ISysUserService userService;
    private final ISysDeptService deptService;
    private final TokenService tokenService;

    public SysAgentProfileController(ISysUserService userService, ISysDeptService deptService,
                                     TokenService tokenService)
    {
        this.userService = userService;
        this.deptService = deptService;
        this.tokenService = tokenService;
    }

    @InnerAuth(isUser = true)
    @GetMapping("/profile/{targetUserId}")
    public R<Map<String, Object>> profile(@PathVariable Long targetUserId)
    {
        checkAccess(targetUserId);
        SysUser user = requireUser(targetUserId);
        return R.ok(safeProfile(user));
    }

    @InnerAuth(isUser = true)
    @Log(title = "AI修改用户资料", businessType = BusinessType.UPDATE)
    @PutMapping("/profile/{targetUserId}")
    public R<Map<String, Object>> update(@PathVariable Long targetUserId,
                                         @RequestBody Map<String, Object> fields)
    {
        checkAccess(targetUserId);
        SysUser current = requireUser(targetUserId);
        Map<String, Object> before = safeProfile(current);

        SysUser patch = new SysUser();
        patch.setUserId(targetUserId);
        patch.setNickName(current.getNickName());
        patch.setPhonenumber(current.getPhonenumber());
        patch.setSex(current.getSex());
        patch.setDeptId(current.getDeptId());
        patch.setUpdateBy(SecurityUtils.getUsername());

        if (fields.containsKey("nickName") || fields.containsKey("name"))
        {
            String name = text(fields.containsKey("nickName") ? fields.get("nickName") : fields.get("name"));
            if (name.isEmpty() || name.length() > 30) throw new ServiceException("姓名长度应为1-30个字符");
            patch.setNickName(name);
        }
        if (fields.containsKey("phonenumber") || fields.containsKey("phone"))
        {
            String phone = text(fields.containsKey("phonenumber") ? fields.get("phonenumber") : fields.get("phone"));
            if (!PHONE.matcher(phone).matches()) throw new ServiceException("手机号格式不正确");
            patch.setPhonenumber(phone);
        }
        if (fields.containsKey("deptId"))
        {
            Long deptId = longValue(fields.get("deptId"));
            if (deptId == null || deptService.selectDeptById(deptId) == null)
                throw new ServiceException("部门不存在");
            patch.setDeptId(deptId);
        }
        else if (fields.containsKey("department"))
        {
            String department = text(fields.get("department"));
            SysDept query = new SysDept();
            query.setDeptName(department);
            List<SysDept> matches = deptService.selectDeptList(query).stream()
                    .filter(d -> department.equalsIgnoreCase(d.getDeptName()))
                    .toList();
            if (matches.size() != 1) throw new ServiceException("未能唯一匹配部门，请改用部门ID");
            patch.setDeptId(matches.get(0).getDeptId());
        }

        if (StringUtils.isNotEmpty(patch.getPhonenumber()) && !userService.checkPhoneUnique(patch))
            throw new ServiceException("该手机号已被其他账号使用");
        if (userService.updateUser(patch) <= 0) throw new ServiceException("个人资料更新失败");

        SysUser latest = requireUser(targetUserId);
        refreshCurrentToken(targetUserId, latest);
        return R.ok(Map.of("before", before, "after", safeProfile(latest)));
    }

    /** 管理员修改其他账号前的二次密码校验。 */
    @InnerAuth(isUser = true)
    @PostMapping("/verify-admin")
    public R<Boolean> verifyAdmin(@RequestBody Map<String, String> body)
    {
        Long actor = SecurityUtils.getUserId();
        if (!SecurityUtils.isAdmin(actor)) return R.fail("当前账号不是管理员");
        SysUser user = requireUser(actor);
        String password = body == null ? null : body.get("password");
        return Boolean.TRUE.equals(password != null && SecurityUtils.matchesPassword(password, user.getPassword()))
                ? R.ok(Boolean.TRUE) : R.fail("管理员二次密码校验失败");
    }

    private void checkAccess(Long targetUserId)
    {
        Long actor = SecurityUtils.getUserId();
        if (!Objects.equals(actor, targetUserId) && !SecurityUtils.isAdmin(actor))
            throw new ServiceException("无权访问或修改其他用户的数据");
    }

    private SysUser requireUser(Long userId)
    {
        SysUser user = userService.selectUserById(userId);
        if (user == null || "2".equals(user.getDelFlag())) throw new ServiceException("用户不存在");
        return user;
    }

    private Map<String, Object> safeProfile(SysUser user)
    {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("userId", user.getUserId());
        map.put("userName", user.getUserName());
        map.put("nickName", user.getNickName());
        map.put("email", user.getEmail());
        map.put("emailVerified", "1".equals(user.getEmailVerified()));
        map.put("phonenumber", user.getPhonenumber());
        map.put("deptId", user.getDeptId());
        map.put("department", user.getDept() == null ? null : user.getDept().getDeptName());
        return map;
    }

    private void refreshCurrentToken(Long targetUserId, SysUser latest)
    {
        if (!Objects.equals(SecurityUtils.getUserId(), targetUserId)) return;
        LoginUser loginUser = SecurityUtils.getLoginUser();
        if (loginUser != null)
        {
            loginUser.setSysUser(latest);
            tokenService.setLoginUser(loginUser);
        }
    }

    private String text(Object value) { return value == null ? "" : String.valueOf(value).trim(); }

    private Long longValue(Object value)
    {
        try { return value == null ? null : Long.valueOf(String.valueOf(value)); }
        catch (NumberFormatException e) { return null; }
    }
}
