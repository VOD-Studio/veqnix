package com.lxq.system.service.impl;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.core.utils.StringUtils;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.domain.SysUserWechat;
import com.lxq.system.mapper.SysUserMapper;
import com.lxq.system.mapper.SysUserWechatMapper;
import com.lxq.system.service.ISysUserService;
import com.lxq.system.service.ISysUserWechatService;

/**
 * 用户微信绑定 服务实现
 *
 * <p>活跃唯一性由生成列唯一键兜底（uk(platform,appid,active_openid) / uk(active_unionid)），
 * 先查后插存在竞态时唯一键是最终防线，DuplicateKeyException 统一转友好提示。</p>
 *
 * @author lxq
 */
@Service
public class SysUserWechatServiceImpl implements ISysUserWechatService
{
    @Autowired
    private SysUserWechatMapper wechatMapper;

    @Autowired
    private SysUserBindingService bindings;

    @Autowired
    private SysUserMapper userMapper;

    @Autowired
    private ISysUserService userService;

    @Override
    public SysUserWechat findActiveBinding(SysUserWechat probe)
    {
        // 优先 unionid 全局定位（跨平台同一微信主体）；无 unionid 降级 platform+appid+openid
        if (StringUtils.isNotEmpty(probe.getUnionid()))
        {
            SysUserWechat byUnionid = wechatMapper.selectActiveByUnionid(probe.getUnionid());
            if (byUnionid != null)
            {
                return byUnionid;
            }
        }
        return wechatMapper.selectActiveByOpenid(probe.getPlatform(), probe.getAppid(), probe.getOpenid());
    }

    @Override
    public List<SysUserWechat> listActiveByUserId(Long userId)
    {
        return wechatMapper.selectActiveByUserId(userId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void bindWechat(Long userId, SysUserWechat wechat)
    {
        SysUser user = userMapper.selectUserById(userId);
        if (user == null || "2".equals(user.getDelFlag()))
        {
            throw new ServiceException("用户不存在或已删除");
        }
        // 同平台只允许一个活跃绑定（WEBSITE/OA 各一）
        List<SysUserWechat> exist = wechatMapper.selectActiveByUserId(userId);
        if (exist.stream().anyMatch(w -> w.getPlatform().equals(wechat.getPlatform())))
        {
            throw new ServiceException("当前账号已绑定该平台的微信，请先解绑再重新绑定");
        }
        wechat.setUserId(userId);
        try
        {
            wechatMapper.insertWechat(wechat);
        }
        catch (DuplicateKeyException e)
        {
            throw new ServiceException("该微信已绑定其他账号，请使用原账号登录或联系管理员处理");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SysUser registerWechatUser(SysUserWechat wechat, String userName, String email)
    {
        // 占用校验（认证中心已生成查重过的用户名，此处兜底）
        if (userMapper.checkUserNameUnique(userName) != null)
        {
            throw new ServiceException("用户名已被占用，请重试");
        }
        if (userMapper.checkEmailUnique(email) != null)
        {
            throw new ServiceException("该邮箱已被其他账号使用");
        }

        SysUser user = new SysUser();
        user.setUserName(userName);
        // 微信昵称作默认显示名（不覆盖已有资料——此为新建号），超长截断对齐 nick_name varchar(30)
        String nickname = StringUtils.isEmpty(wechat.getNickname()) ? userName : wechat.getNickname();
        user.setNickName(nickname.length() > 30 ? nickname.substring(0, 30) : nickname);
        user.setEmail(email);
        // 微信头像作默认头像（绝对 URL；用户可在个人中心自行更换）
        user.setAvatar(StringUtils.isEmpty(wechat.getAvatar()) ? "" : wechat.getAvatar());
        user.setSex(convertWechatSex(wechat.getSex()));
        // 密码留空：无密码账号，BCrypt 空值无法通过比对天然不可密码登录，引导后续设置密码
        user.setPassword("");
        // 复用门户注册流程（含默认角色 qrdinary_character 绑定）
        if (!userService.registerUser(user))
        {
            throw new ServiceException("创建账号失败，请稍后重试");
        }
        // 邮箱已通过验证码校验（auth 侧消费后才调用本方法），建号即置已验证
        userMapper.updateEmailVerified(user.getUserId(), "1");
        user.setEmailVerified("1");

        wechat.setUserId(user.getUserId());
        try
        {
            wechatMapper.insertWechat(wechat);
        }
        catch (DuplicateKeyException e)
        {
            // 建号已成功但绑定撞唯一键：整体回滚（同事务），避免产生无绑定的孤儿账号
            throw new ServiceException("该微信已绑定其他账号，请使用原账号登录或联系管理员处理");
        }
        return user;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void unbindWithCheck(Long userId, Long bindId)
    {
        SysUser user = bindings.lockUser(userId);
        SysUserWechat bind = wechatMapper.selectById(bindId);
        if (bind == null || !"0".equals(bind.getStatus()) || !bind.getUserId().equals(userId))
        {
            throw new ServiceException("绑定记录不存在或不属于当前账号");
        }
        bindings.requireRemainingMethod(user, !bindings.listSocial(userId).isEmpty(), bindId);
        if (wechatMapper.unbindById(bindId) == 0)
        {
            throw new ServiceException("绑定记录不存在或不属于当前账号");
        }
    }

    /** 微信性别语义（1男 2女 0未知）转平台 sys_user.sex 语义（0男 1女 2未知）。 */
    private String convertWechatSex(String wechatSex)
    {
        if ("1".equals(wechatSex))
        {
            return "0";
        }
        if ("2".equals(wechatSex))
        {
            return "1";
        }
        return "2";
    }
}
