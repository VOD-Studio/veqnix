package com.lxq.system.service.impl;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.lxq.common.core.constant.Constants;
import com.lxq.system.api.domain.SysRole;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.model.LoginUser;
import com.lxq.system.mapper.SysUserMapper;
import com.lxq.system.service.ISysPermissionService;

@Service
public class SysPermissionServiceImpl implements ISysPermissionService
{
    private final SysUserMapper userMapper;

    public SysPermissionServiceImpl(SysUserMapper userMapper)
    {
        this.userMapper = userMapper;
    }

    @Override
    public boolean loadLoginPermissions(LoginUser loginUser)
    {
        SysUser sessionUser = loginUser.getSysUser();
        if (sessionUser == null || sessionUser.getUserId() == null)
        {
            return false;
        }

        SysUser current = userMapper.selectUserAuthorization(sessionUser.getUserId());
        Set<String> roleKeys = new HashSet<>();
        Set<String> permissions = new HashSet<>();
        List<SysRole> roles = current == null ? List.of() : current.getRoles();
        sessionUser.setRoles(roles);
        loginUser.setRoles(roleKeys);
        loginUser.setPermissions(permissions);
        if (current == null)
        {
            return false;
        }

        sessionUser.setDeptId(current.getDeptId());
        if (current.isAdmin())
        {
            roleKeys.add(Constants.SUPER_ADMIN);
            permissions.add(Constants.ALL_PERMISSION);
        }
        else
        {
            for (SysRole role : roles)
            {
                addCodes(roleKeys, role.getRoleKey());
                Set<String> rolePermissions = new HashSet<>();
                for (String codes : role.getPermissions())
                {
                    addCodes(rolePermissions, codes);
                }
                role.setPermissions(rolePermissions);
                permissions.addAll(rolePermissions);
            }
            // 超级管理员和角色匹配模式只能由系统授予，不能作为自定义角色标识生效。
            roleKeys.removeIf(key -> Constants.SUPER_ADMIN.equals(key) || key.contains("*"));
        }
        return true;
    }

    private static void addCodes(Set<String> target, String codes)
    {
        if (codes != null)
        {
            Arrays.stream(codes.split(",")).map(String::trim).filter(code -> !code.isEmpty()).forEach(target::add);
        }
    }
}
