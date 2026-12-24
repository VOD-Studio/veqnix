package com.lxq.system.service.impl;

import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.SocialAccountService;
import com.lxq.system.api.domain.SocialIdentity;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.mapper.SysUserSocialMapper;
import com.lxq.system.mapper.SysUserSocialMapper.QqKey;
import com.lxq.system.service.ISysConfigService;
import com.lxq.system.service.ISysUserService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

@Service
public class SysUserSocialService implements SocialAccountService
{
    private final SysUserSocialMapper identities;
    private final ISysUserService users;
    private final ISysConfigService config;

    public SysUserSocialService(SysUserSocialMapper identities, ISysUserService users, ISysConfigService config)
    {
        this.identities = identities;
        this.users = users;
        this.config = config;
    }

    @Override
    public Long findUserId(SocialIdentity identity)
    {
        return identities.selectUserId(storedIdentity(identity));
    }

    /** 唯一键防止多个账号占用同一标识，用户行锁负责串行化登录补齐、主动绑定和解绑。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long resolveQqLogin(SocialIdentity identity, boolean allowCrossLogin)
    {
        SocialIdentity union = unionKey(identity);
        Long exact = findUserId(identity);
        if (union == null)
        {
            // 缺少权限时仅放行原本就能登录的 OpenID，不能触发网页自动注册。
            if (exact == null) throw new ServiceException("暂时无法核验 QQ 身份，请使用原登录方式");
            return exact;
        }
        Long linked = findUserId(union);
        if (!allowCrossLogin && exact == null && linked != null) throw qqConflict();
        if (exact != null && linked != null && !exact.equals(linked)) throw qqConflict();
        Long userId = exact != null ? exact : linked;
        if (userId == null) return null;
        checkActive(lockUser(userId));
        // 初查可能早于并发解绑。持锁后必须重新确认至少一个身份仍然属于该用户。
        var keys = identities.lockQqKeys(userId);
        boolean hasOpen = keys.contains(key(identity));
        boolean hasUnion = keys.contains(key(union));
        if (!hasOpen && !hasUnion) throw qqConflict();
        if (hasOpen && hasUnion) return userId;
        if (!hasUnion && keys.stream().anyMatch(k -> k.provider().equals("qqunion")
                && k.clientId().equals(union.clientId()))) throw qqConflict();
        // 历史双绑可能是两个不同 QQ，保留各自精确登录，不推断两者属于同一个人。
        if (hasOpen && keys.size() > 1) return userId;
        if (!hasOpen && keys.stream().anyMatch(k -> k.provider().equals(identity.provider()))) throw qqConflict();
        try
        {
            identities.insert(hasOpen ? union : storedIdentity(identity), userId);
        }
        catch (DuplicateKeyException ex)
        {
            throw qqConflict();
        }
        return userId;
    }

    private static QqKey key(SocialIdentity identity)
    {
        return new QqKey(identity.provider(), identity.clientId(), identity.subject());
    }

    private static SocialIdentity unionKey(SocialIdentity identity)
    {
        var link = identity.qqUnion();
        if (link == null || link.subject() == null) return null;
        if (!SocialIdentity.isQq(identity.provider())) throw qqConflict();
        return new SocialIdentity("qqunion", storedClientId(link.scope()), link.subject(), "", "", "2");
    }

    private static ServiceException qqConflict()
    {
        return new ServiceException("QQ 绑定状态不一致，请使用原登录方式核对账号", 409);
    }

    private void insertIdentity(SocialIdentity identity, Long userId)
    {
        SocialIdentity union = unionKey(identity);
        if (identity.qqUnion() != null && union == null) throw new ServiceException("暂时无法核验 QQ 身份，请稍后重试");
        identities.insert(storedIdentity(identity), userId);
        if (union != null) identities.insert(union, userId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long register(SocialIdentity identity, SysUser user)
    {
        if (!"true".equals(config.selectConfigByKey("sys.account.registerUser")))
        {
            throw new ServiceException("当前系统未开启注册");
        }
        try
        {
            if (!users.registerUser(user))
            {
                throw new ServiceException("创建账号失败，请稍后重试");
            }
            insertIdentity(identity, user.getUserId());
        }
        catch (DuplicateKeyException ex)
        {
            throw new ServiceException("此第三方账号已完成绑定，请重新发起登录");
        }
        return user.getUserId();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public SysUser lockUser(Long userId)
    {
        return identities.lockUser(userId);
    }

    @Override
    public boolean hasProvider(Long userId, String provider, String clientId)
    {
        return clientId != null && !clientId.isBlank() && identities.selectSubject(userId, provider, storedClientId(clientId)) != null;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean bind(Long userId, SocialIdentity identity, String expectedPasswordHash)
    {
        checkUnchangedPassword(lockUser(userId), expectedPasswordHash);
        if (SocialIdentity.isQq(identity.provider()))
        {
            var keys = identities.lockQqKeys(userId);
            if (!keys.isEmpty()) return keys.contains(key(identity));
            try
            {
                insertIdentity(identity, userId);
                return true;
            }
            catch (DuplicateKeyException ex)
            {
                // 第二条唯一键冲突时也必须回滚第一条。
                throw qqConflict();
            }
        }
        String subject = identities.selectSubject(userId, identity.provider(), storedClientId(identity.clientId()));
        if (subject != null)
        {
            return subject.equals(identity.subject());
        }
        try
        {
            identities.insert(storedIdentity(identity), userId);
            return true;
        }
        catch (DuplicateKeyException ex)
        {
            return false;
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean unlink(Long userId, String provider, String clientId, String expectedPasswordHash)
    {
        SysUser user = lockUser(userId);
        checkUnchangedPassword(user, expectedPasswordHash);
        if (!SecurityUtils.hasUsablePassword(user.getPassword()))
        {
            throw new ServiceException("请先添加密码登录，再解除第三方绑定");
        }
        return SocialIdentity.isQq(provider) ? identities.deleteQq(userId) > 0
                : identities.delete(userId, provider, storedClientId(clientId)) > 0;
    }

    // V080 的 client_id 为 VARCHAR(64)。长标识仅在持久化边界转换，OAuth 始终使用完整客户端 ID。
    private static String storedClientId(String clientId)
    {
        if (clientId.length() <= 64)
        {
            return clientId;
        }
        try
        {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(clientId.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        }
        catch (NoSuchAlgorithmException ex)
        {
            throw new IllegalStateException(ex);
        }
    }

    private static SocialIdentity storedIdentity(SocialIdentity identity)
    {
        return new SocialIdentity(identity.provider(), storedClientId(identity.clientId()), identity.subject(),
                identity.nickname(), identity.avatar(), identity.sex());
    }

    private void checkActive(SysUser user)
    {
        if (user == null || !"0".equals(user.getStatus()) || !"0".equals(user.getDelFlag()))
        {
            throw new ServiceException("账号已停用或不存在");
        }
    }

    private void checkUnchangedPassword(SysUser user, String expectedPasswordHash)
    {
        checkActive(user);
        if (!Objects.equals(user.getPassword(), expectedPasswordHash))
        {
            throw new ServiceException("账号凭据已更新，请重新发起操作");
        }
    }
}
