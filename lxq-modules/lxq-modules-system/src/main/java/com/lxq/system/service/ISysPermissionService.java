package com.lxq.system.service;

import com.lxq.system.api.model.LoginUser;

/**
 * 权限信息 服务层
 * 
 * @author lxq
 */
public interface ISysPermissionService
{
    /** 从当前账号、角色及菜单授权加载本次请求的权限。账号已删除或停用时返回 false。 */
    boolean loadLoginPermissions(LoginUser loginUser);
}
