package com.lxq.system.service.impl;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import com.lxq.common.core.constant.GlobalBotConstants;
import com.lxq.common.core.constant.UserConstants;
import com.lxq.common.core.event.UserModifiedEvent;
import com.lxq.common.core.event.UserProfileChangedEvent;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.core.utils.SpringUtils;
import com.lxq.common.core.utils.StringUtils;
import com.lxq.common.core.utils.bean.BeanValidators;
import com.lxq.common.datascope.annotation.DataScope;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.domain.SysRole;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.domain.SysPost;
import com.lxq.system.domain.SysUserPost;
import com.lxq.system.domain.SysUserRole;
import com.lxq.system.mapper.SysPostMapper;
import com.lxq.system.mapper.SysRoleMapper;
import com.lxq.system.mapper.SysUserMapper;
import com.lxq.system.mapper.SysUserPostMapper;
import com.lxq.system.mapper.SysUserRoleMapper;
import com.lxq.system.mapper.SysUserSocialMapper;
import com.lxq.system.service.ISysConfigService;
import com.lxq.system.service.ISysDeptService;
import com.lxq.system.service.ISysUserService;

/**
 * 用户 业务层处理
 * 
 * @author lxq
 */
@Service
public class SysUserServiceImpl implements ISysUserService
{
    private static final Logger log = LoggerFactory.getLogger(SysUserServiceImpl.class);

    @Autowired
    private SysUserMapper userMapper;

    @Autowired
    private SysRoleMapper roleMapper;

    @Autowired
    private SysPostMapper postMapper;

    @Autowired
    private SysUserRoleMapper userRoleMapper;

    @Autowired
    private SysUserPostMapper userPostMapper;

    @Autowired
    private SysUserSocialMapper userSocialMapper;

    @Autowired
    private ISysConfigService configService;

    @Autowired
    private ISysDeptService deptService;

    @Autowired
    protected Validator validator;

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    /**
     * 根据条件分页查询用户列表
     * 
     * @param user 用户信息
     * @return 用户信息集合信息
     */
    @Override
    @DataScope(deptAlias = "d", userAlias = "u")
    public List<SysUser> selectUserList(SysUser user)
    {
        return userMapper.selectUserList(user);
    }

    /**
     * 根据条件分页查询已分配用户角色列表
     * 
     * @param user 用户信息
     * @return 用户信息集合信息
     */
    @Override
    @DataScope(deptAlias = "d", userAlias = "u")
    public List<SysUser> selectAllocatedList(SysUser user)
    {
        return userMapper.selectAllocatedList(user);
    }

    /**
     * 根据条件分页查询未分配用户角色列表
     * 
     * @param user 用户信息
     * @return 用户信息集合信息
     */
    @Override
    @DataScope(deptAlias = "d", userAlias = "u")
    public List<SysUser> selectUnallocatedList(SysUser user)
    {
        return userMapper.selectUnallocatedList(user);
    }

    /**
     * 通过用户名查询用户
     * 
     * @param userName 用户名
     * @return 用户对象信息
     */
    @Override
    public SysUser selectUserByUserName(String userName)
    {
        return userMapper.selectUserByUserName(userName);
    }

    @Override
    public SysUser selectUserByEmail(String email)
    {
        return userMapper.selectUserByEmail(email);
    }

    @Override
    public SysUser selectUserByUsernameOrPhone(String identifier)
    {
        return userMapper.selectUserByUsernameOrPhone(identifier);
    }

    /**
     * 通过用户ID查询用户
     * 
     * @param userId 用户ID
     * @return 用户对象信息
     */
    @Override
    public SysUser selectUserById(Long userId)
    {
        return userMapper.selectUserById(userId);
    }

    /**
     * 查询用户所属角色组
     * 
     * @param userName 用户名
     * @return 结果
     */
    @Override
    public String selectUserRoleGroup(String userName)
    {
        List<SysRole> list = roleMapper.selectRolesByUserName(userName);
        if (CollectionUtils.isEmpty(list))
        {
            return StringUtils.EMPTY;
        }
        return list.stream().map(SysRole::getRoleName).collect(Collectors.joining(","));
    }

    /**
     * 查询用户所属岗位组
     * 
     * @param userName 用户名
     * @return 结果
     */
    @Override
    public String selectUserPostGroup(String userName)
    {
        List<SysPost> list = postMapper.selectPostsByUserName(userName);
        if (CollectionUtils.isEmpty(list))
        {
            return StringUtils.EMPTY;
        }
        return list.stream().map(SysPost::getPostName).collect(Collectors.joining(","));
    }

    /**
     * 校验用户名称是否唯一
     * 
     * @param user 用户信息
     * @return 结果
     */
    @Override
    public boolean checkUserNameUnique(SysUser user)
    {
        Long userId = StringUtils.isNull(user.getUserId()) ? -1L : user.getUserId();
        SysUser info = userMapper.checkUserNameUnique(user.getUserName());
        if (StringUtils.isNotNull(info) && info.getUserId().longValue() != userId.longValue())
        {
            return UserConstants.NOT_UNIQUE;
        }
        return UserConstants.UNIQUE;
    }

    /**
     * 校验手机号码是否唯一
     *
     * @param user 用户信息
     * @return
     */
    @Override
    public boolean checkPhoneUnique(SysUser user)
    {
        Long userId = StringUtils.isNull(user.getUserId()) ? -1L : user.getUserId();
        SysUser info = userMapper.checkPhoneUnique(user.getPhonenumber());
        if (StringUtils.isNotNull(info) && info.getUserId().longValue() != userId.longValue())
        {
            return UserConstants.NOT_UNIQUE;
        }
        return UserConstants.UNIQUE;
    }

    /**
     * 校验email是否唯一
     *
     * @param user 用户信息
     * @return
     */
    @Override
    public boolean checkEmailUnique(SysUser user)
    {
        Long userId = StringUtils.isNull(user.getUserId()) ? -1L : user.getUserId();
        SysUser info = userMapper.checkEmailUnique(user.getEmail());
        if (StringUtils.isNotNull(info) && info.getUserId().longValue() != userId.longValue())
        {
            return UserConstants.NOT_UNIQUE;
        }
        return UserConstants.UNIQUE;
    }

    /**
     * 校验用户是否允许操作
     * 
     * @param user 用户信息
     */
    @Override
    public void checkUserAllowed(SysUser user)
    {
        if (StringUtils.isNotNull(user.getUserId()) && user.isAdmin())
        {
            throw new ServiceException("不允许操作超级管理员用户");
        }
        if (GlobalBotConstants.isBotUserName(user.getUserName()))
        {
            throw new ServiceException("系统内置全局机器人账号请在「全局机器人」页面管理");
        }
        if (StringUtils.isNotNull(user.getUserId()))
        {
            SysUser existing = userMapper.selectUserById(user.getUserId());
            if (existing != null && GlobalBotConstants.isBotUserName(existing.getUserName()))
            {
                throw new ServiceException("系统内置全局机器人账号请在「全局机器人」页面管理");
            }
        }
    }

    /**
     * 校验用户是否有数据权限
     * 
     * @param userId 用户id
     */
    @Override
    public void checkUserDataScope(Long userId)
    {
        if (!SecurityUtils.isAdmin())
        {
            SysUser user = new SysUser();
            user.setUserId(userId);
            List<SysUser> users = SpringUtils.getAopProxy(this).selectUserList(user);
            if (StringUtils.isEmpty(users))
            {
                throw new ServiceException("没有权限访问用户数据！");
            }
        }
    }

    /**
     * 新增保存用户信息
     * 
     * @param user 用户信息
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int insertUser(SysUser user)
    {
        // 新增用户信息
        int rows = userMapper.insertUser(user);
        // 新增用户岗位关联
        insertUserPost(user);
        // 新增用户与角色管理
        insertUserRole(user);
        return rows;
    }

    /**
     * 注册用户信息
     *
     * <p>用于门户自助注册，直接填写的邮箱已在认证流程校验验证码，创建后标记为已验证。
     * 仅凭外部身份建号时邮箱可以为空，用户仍可正常使用自己的账号。</p>
     *
     * @param user 用户信息
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean registerUser(SysUser user)
    {
        boolean registered = userMapper.insertUser(user) > 0;
        if (registered)
        {
            bindDefaultRegisterRole(user.getUserId());
            if (StringUtils.isNotEmpty(user.getEmail()))
            {
                userMapper.updateEmailVerified(user.getUserId(), "1");
                user.setEmailVerified("1");
            }
        }
        return registered;
    }

    /**
     * 门户自助注册默认绑定普通角色（role_key=qrdinary_character，即 sys_role 的“普通角色”），
     * 保证登录后基础功能与权限可见；角色缺失时仅告警不阻断注册。
     */
    private void bindDefaultRegisterRole(Long userId)
    {
        SysRole query = new SysRole();
        query.setRoleKey("qrdinary_character");
        query.setStatus("0");
        List<SysRole> roles = roleMapper.selectRoleList(query);
        if (CollectionUtils.isEmpty(roles))
        {
            log.warn("注册用户 {} 未找到默认角色(qrdinary_character)，已跳过角色绑定", userId);
            return;
        }
        SysUserRole userRole = new SysUserRole();
        userRole.setUserId(userId);
        userRole.setRoleId(roles.get(0).getRoleId());
        userRoleMapper.batchUserRole(List.of(userRole));
    }

    /**
     * 修改保存用户信息
     * 
     * @param user 用户信息
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateUser(SysUser user)
    {
        Long userId = user.getUserId();
        // 修改前快照：站内通知的字段级变更明细（须在任何写操作前取）
        SysUser before = userMapper.selectUserById(userId);
        List<SysRole> beforeRoles = roleMapper.selectRolePermissionByUserId(userId);
        // 删除用户与角色关联
        userRoleMapper.deleteUserRoleByUserId(userId);
        // 新增用户与角色管理
        insertUserRole(user);
        // 删除用户与岗位关联
        userPostMapper.deleteUserPostByUserId(userId);
        // 新增用户与岗位管理
        insertUserPost(user);
        int rows = userMapper.updateUser(user);
        if (notifyProfileChanged(userId, rows))
        {
            // 覆盖后台用户编辑与 AI 助手跨用户改资料两条入口
            publishUserModified(UserModifiedEvent.DOMAIN_USER, userId, null, "",
                    buildUserChanges(before, beforeRoles, user));
        }
        return rows;
    }

    /**
     * 用户授权角色
     * 
     * @param userId 用户ID
     * @param roleIds 角色组
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void insertUserAuth(Long userId, Long[] roleIds)
    {
        String beforeRoles = joinRoleNames(roleMapper.selectRolePermissionByUserId(userId));
        userRoleMapper.deleteUserRoleByUserId(userId);
        insertUserRole(userId, roleIds);
        publishUserModified(UserModifiedEvent.DOMAIN_USER_ROLE, userId, null, "（角色授权已调整）",
                changesOf(UserModifiedEvent.diff("角色", beforeRoles, joinRoleNamesByIds(roleIds))));
    }

    /**
     * 修改用户状态
     * 
     * @param user 用户信息
     * @return 结果
     */
    @Override
    public int updateUserStatus(SysUser user)
    {
        SysUser before = userMapper.selectUserById(user.getUserId());
        int rows = userMapper.updateUserStatus(user.getUserId(), user.getStatus());
        if (notifyProfileChanged(user.getUserId(), rows))
        {
            publishUserModified(UserModifiedEvent.DOMAIN_USER_STATUS, user.getUserId(), null,
                    "0".equals(user.getStatus()) ? "（已启用）" : "（已停用）",
                    before == null ? List.of()
                            : changesOf(UserModifiedEvent.diff("账号状态", statusText(before.getStatus()), statusText(user.getStatus()))));
        }
        return rows;
    }

    /**
     * 修改用户基本信息
     * 
     * @param user 用户信息
     * @return 结果
     */
    @Override
    public boolean updateUserProfile(SysUser user)
    {
        return notifyProfileChanged(user.getUserId(), userMapper.updateUserProfile(user));
    }

    /**
     * 修改用户头像
     * 
     * @param userId 用户ID
     * @param avatar 头像地址
     * @return 结果
     */
    @Override
    public boolean updateUserAvatar(Long userId, String avatar)
    {
        return notifyProfileChanged(userId, userMapper.updateUserAvatar(userId, avatar));
    }

    /**
     * 更新用户登录信息（IP和登录时间）
     * 
     * @param user 用户信息
     * @return 结果
     */
    public boolean updateLoginInfo(SysUser user)
    {
        return userMapper.updateLoginInfo(user) > 0;
    }

    /**
     * 重置用户密码
     * 
     * @param user 用户信息
     * @return 结果
     */
    @Override
    public int resetPwd(SysUser user)
    {
        int rows = userMapper.resetUserPwd(user.getUserId(), user.getPassword());
        if (rows > 0)
        {
            // 密码原文不入明细，仅提醒本人尽快确认
            publishUserModified(UserModifiedEvent.DOMAIN_USER_PASSWORD, user.getUserId(), null, "", List.of());
        }
        return rows;
    }

    /**
     * 重置用户密码
     *
     * @param userId 用户ID
     * @param password 密码
     * @return 结果
     */
    @Override
    public int resetUserPwd(Long userId, String password)
    {
        return userMapper.resetUserPwd(userId, password);
    }

    @Override
    public int resetPasswordByVerifiedEmail(Long userId, String email, String password)
    {
        return userMapper.resetPasswordByVerifiedEmail(userId, email, password);
    }

    @Override
    public int changeUserPwd(Long userId, String currentPassword, String newPassword)
    {
        return userMapper.changeUserPwd(userId, currentPassword, newPassword);
    }

    /**
     * 绑定/换绑本人邮箱并置已验证（登录链路专用，见接口注释）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean bindEmailVerified(Long userId, String email)
    {
        SysUser user = userMapper.selectUserById(userId);
        if (user == null || "2".equals(user.getDelFlag()))
        {
            throw new ServiceException("用户不存在或已删除");
        }
        // 邮箱占用校验：被其他账号占用才拒绝，本人重复绑定允许（幂等）
        SysUser owner = userMapper.checkEmailUnique(email);
        if (owner != null && !owner.getUserId().equals(userId))
        {
            throw new ServiceException("该邮箱已被其他账号使用");
        }
        try
        {
            return notifyProfileChanged(userId, userMapper.updateUserEmailBind(userId, email));
        }
        catch (DuplicateKeyException ex)
        {
            throw new ServiceException("该邮箱已被其他账号使用");
        }
    }

    /**
     * 为无密码账号设置密码（已有密码账号拒绝，见接口注释）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean setPasswordIfAbsent(Long userId, String password)
    {
        SysUser user = userMapper.selectUserById(userId);
        if (user == null || "2".equals(user.getDelFlag()))
        {
            throw new ServiceException("用户不存在或已删除");
        }
        if (StringUtils.isNotEmpty(user.getPassword()))
        {
            throw new ServiceException("当前账号已设置密码，请使用修改密码功能");
        }
        return userMapper.setPasswordIfAbsent(userId, password) > 0;
    }

    /**
     * 新增用户角色信息
     * 
     * @param user 用户对象
     */
    public void insertUserRole(SysUser user)
    {
        this.insertUserRole(user.getUserId(), user.getRoleIds());
    }

    /**
     * 新增用户岗位信息
     * 
     * @param user 用户对象
     */
    public void insertUserPost(SysUser user)
    {
        Long[] posts = user.getPostIds();
        if (StringUtils.isNotEmpty(posts))
        {
            // 新增用户与岗位管理
            List<SysUserPost> list = new ArrayList<SysUserPost>();
            for (Long postId : posts)
            {
                SysUserPost up = new SysUserPost();
                up.setUserId(user.getUserId());
                up.setPostId(postId);
                list.add(up);
            }
            userPostMapper.batchUserPost(list);
        }
    }

    /**
     * 新增用户角色信息
     * 
     * @param userId 用户ID
     * @param roleIds 角色组
     */
    public void insertUserRole(Long userId, Long[] roleIds)
    {
        if (StringUtils.isNotEmpty(roleIds))
        {
            // 新增用户与角色管理
            List<SysUserRole> list = new ArrayList<SysUserRole>();
            for (Long roleId : roleIds)
            {
                SysUserRole ur = new SysUserRole();
                ur.setUserId(userId);
                ur.setRoleId(roleId);
                list.add(ur);
            }
            userRoleMapper.batchUserRole(list);
        }
    }

    /**
     * 通过用户ID删除用户
     * 
     * @param userId 用户ID
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteUserById(Long userId)
    {
        // 删除用户与角色关联
        userRoleMapper.deleteUserRoleByUserId(userId);
        // 删除用户与岗位表
        userPostMapper.deleteUserPostByUserId(userId);
        int rows = userMapper.deleteUserById(userId);
        // 先更新用户行，与授权绑定时的用户行锁串行，避免删除期间又写入绑定。
        userSocialMapper.deleteForDeletedUsers(userId);
        notifyProfileChanged(userId, rows);
        return rows;
    }

    /**
     * 批量删除用户信息
     * 
     * @param userIds 需要删除的用户ID
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteUserByIds(Long[] userIds)
    {
        for (Long userId : userIds)
        {
            checkUserAllowed(new SysUser(userId));
            checkUserDataScope(userId);
        }
        // 删除用户与角色关联
        userRoleMapper.deleteUserRole(userIds);
        // 删除用户与岗位关联
        userPostMapper.deleteUserPost(userIds);
        int rows = userMapper.deleteUserByIds(userIds);
        userSocialMapper.deleteForDeletedUsers(userIds);
        if (rows > 0)
        {
            Arrays.stream(userIds).distinct().forEach(this::publishProfileChanged);
        }
        return rows;
    }

    /**
     * 导入用户数据
     * 
     * @param userList 用户数据列表
     * @param isUpdateSupport 是否更新支持，如果已存在，则进行更新数据
     * @param operName 操作用户
     * @return 结果
     */
    @Override
    public String importUser(List<SysUser> userList, Boolean isUpdateSupport, String operName)
    {
        if (StringUtils.isNull(userList) || userList.size() == 0)
        {
            throw new ServiceException("导入用户数据不能为空！");
        }
        int successNum = 0;
        int failureNum = 0;
        StringBuilder successMsg = new StringBuilder();
        StringBuilder failureMsg = new StringBuilder();
        for (SysUser user : userList)
        {
            try
            {
                // 验证是否存在这个用户
                SysUser u = userMapper.selectUserByUserName(user.getUserName());
                if (StringUtils.isNull(u))
                {
                    BeanValidators.validateWithException(validator, user);
                    deptService.checkDeptDataScope(user.getDeptId());
                    String password = configService.selectConfigByKey("sys.user.initPassword");
                    user.setPassword(SecurityUtils.encryptPassword(password));
                    user.setCreateBy(operName);
                    userMapper.insertUser(user);
                    successNum++;
                    successMsg.append("<br/>" + successNum + "、账号 " + user.getUserName() + " 导入成功");
                }
                else if (isUpdateSupport)
                {
                    BeanValidators.validateWithException(validator, user);
                    checkUserAllowed(u);
                    checkUserDataScope(u.getUserId());
                    deptService.checkDeptDataScope(user.getDeptId());
                    user.setUserId(u.getUserId());
                    user.setDeptId(u.getDeptId());
                    user.setUpdateBy(operName);
                    if (notifyProfileChanged(u.getUserId(), userMapper.updateUser(user)))
                    {
                        publishUserModified(UserModifiedEvent.DOMAIN_USER, u.getUserId(), null, "（账号数据导入更新）",
                                buildUserChanges(u, null, user));
                    }
                    successNum++;
                    successMsg.append("<br/>" + successNum + "、账号 " + user.getUserName() + " 更新成功");
                }
                else
                {
                    failureNum++;
                    failureMsg.append("<br/>" + failureNum + "、账号 " + user.getUserName() + " 已存在");
                }
            }
            catch (Exception e)
            {
                failureNum++;
                String msg = "<br/>" + failureNum + "、账号 " + user.getUserName() + " 导入失败：";
                failureMsg.append(msg + e.getMessage());
                log.error(msg, e);
            }
        }
        if (failureNum > 0)
        {
            failureMsg.insert(0, "很抱歉，导入失败！共 " + failureNum + " 条数据格式不正确，错误如下：");
            throw new ServiceException(failureMsg.toString());
        }
        else
        {
            successMsg.insert(0, "恭喜您，数据已全部导入成功！共 " + successNum + " 条，数据如下：");
        }
        return successMsg.toString();
    }

    private boolean notifyProfileChanged(Long userId, int rows)
    {
        if (rows > 0)
        {
            publishProfileChanged(userId);
            return true;
        }
        return false;
    }

    private void publishProfileChanged(Long userId)
    {
        eventPublisher.publishEvent(new UserProfileChangedEvent(userId));
    }

    /**
     * 发布"用户数据被他人修改"站内通知事件（监听器统一过滤本人操作与无登录上下文调用，此处无需判断）
     *
     * @param domain 业务域（UserModifiedEvent.DOMAIN_*）
     * @param targetUserId 被修改用户ID
     * @param relatedId 关联业务ID（可空）
     * @param detail 通知文案业务片段
     * @param changes 字段级变更明细（可空）
     */
    private void publishUserModified(String domain, Long targetUserId, Long relatedId, String detail,
            List<UserModifiedEvent.ChangeItem> changes)
    {
        eventPublisher.publishEvent(UserModifiedEvent.of(
                SecurityUtils.getUserId(), targetUserId, domain, relatedId, detail, changes));
    }

    /**
     * 用户资料字段级 diff：updateUser 走动态 SQL 只更新非空字段，故仅对提交值非空的字段比对，
     * 避免把"未提交"误显示成"改为空"；角色例外——编辑必先删后插，null 即清空。
     */
    private List<UserModifiedEvent.ChangeItem> buildUserChanges(SysUser before, List<SysRole> beforeRoles, SysUser after)
    {
        if (before == null)
        {
            return List.of();
        }
        List<UserModifiedEvent.ChangeItem> changes = new ArrayList<>();
        UserModifiedEvent.ChangeItem item;
        if (after.getUserName() != null && (item = UserModifiedEvent.diff("用户名", before.getUserName(), after.getUserName())) != null) changes.add(item);
        if (after.getNickName() != null && (item = UserModifiedEvent.diff("昵称", before.getNickName(), after.getNickName())) != null) changes.add(item);
        if (after.getDeptId() != null && (item = UserModifiedEvent.diff("所属部门", deptName(before.getDeptId()), deptName(after.getDeptId()))) != null) changes.add(item);
        if (after.getEmail() != null && (item = UserModifiedEvent.diff("邮箱", before.getEmail(), after.getEmail())) != null) changes.add(item);
        if (after.getPhonenumber() != null && (item = UserModifiedEvent.diff("手机号", before.getPhonenumber(), after.getPhonenumber())) != null) changes.add(item);
        if (after.getSex() != null && (item = UserModifiedEvent.diff("性别", sexText(before.getSex()), sexText(after.getSex()))) != null) changes.add(item);
        if (beforeRoles != null && (item = UserModifiedEvent.diff("角色", joinRoleNames(beforeRoles), joinRoleNamesByIds(after.getRoleIds()))) != null) changes.add(item);
        if (after.getRemark() != null && (item = UserModifiedEvent.diff("备注", before.getRemark(), after.getRemark())) != null) changes.add(item);
        return changes;
    }

    /** 单条 diff 装箱（null 表示无变化） */
    private List<UserModifiedEvent.ChangeItem> changesOf(UserModifiedEvent.ChangeItem item)
    {
        return item == null ? List.of() : List.of(item);
    }

    private String joinRoleNames(List<SysRole> roles)
    {
        if (roles == null || roles.isEmpty())
        {
            return null;
        }
        return roles.stream().map(SysRole::getRoleName).filter(Objects::nonNull).collect(Collectors.joining("、"));
    }

    private String joinRoleNamesByIds(Long[] roleIds)
    {
        if (roleIds == null || roleIds.length == 0)
        {
            return null;
        }
        return Arrays.stream(roleIds).map(roleId -> {
            SysRole role = roleMapper.selectRoleById(roleId);
            return role == null ? "角色#" + roleId : role.getRoleName();
        }).collect(Collectors.joining("、"));
    }

    private String deptName(Long deptId)
    {
        if (deptId == null)
        {
            return null;
        }
        var dept = deptService.selectDeptById(deptId);
        return dept == null ? "部门#" + deptId : dept.getDeptName();
    }

    private String sexText(String sex)
    {
        if (sex == null)
        {
            return null;
        }
        return switch (sex)
        {
            case "0" -> "男";
            case "1" -> "女";
            case "2" -> "未知";
            default -> sex;
        };
    }

    private String statusText(String status)
    {
        if (status == null)
        {
            return null;
        }
        return switch (status)
        {
            case "0" -> "正常";
            case "1" -> "停用";
            default -> status;
        };
    }

}
