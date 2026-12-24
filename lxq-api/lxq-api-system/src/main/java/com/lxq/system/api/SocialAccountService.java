package com.lxq.system.api;

import com.lxq.system.api.domain.SocialIdentity;
import com.lxq.system.api.domain.SysUser;

/** 认证流程使用的第三方账号持久化接口。 */
public interface SocialAccountService
{
    Long findUserId(SocialIdentity identity);

    /** 仅在新的 QQ 授权成功后调用，不能用于登录票据复核。 */
    Long resolveQqLogin(SocialIdentity identity, boolean allowCrossLogin);

    Long register(SocialIdentity identity, SysUser user);

    /** 在凭据变更事务中锁定用户行。密码和第三方绑定变更共用这把锁。 */
    SysUser lockUser(Long userId);

    boolean hasProvider(Long userId, String provider, String clientId);

    boolean bind(Long userId, SocialIdentity identity, String expectedPasswordHash);

    boolean unlink(Long userId, String provider, String clientId, String expectedPasswordHash);
}
