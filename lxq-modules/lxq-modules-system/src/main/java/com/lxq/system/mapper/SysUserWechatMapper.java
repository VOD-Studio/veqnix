package com.lxq.system.mapper;

import java.util.List;
import org.apache.ibatis.annotations.Param;
import com.lxq.system.api.domain.SysUserWechat;

/**
 * 用户微信绑定 数据层
 *
 * @author lxq
 */
public interface SysUserWechatMapper
{
    /** 按 unionid 查活跃绑定（跨平台同一微信主体全局定位）。 */
    public SysUserWechat selectActiveByUnionid(@Param("unionid") String unionid);

    /** 按 platform+appid+openid 查活跃绑定（无 unionid 时的降级定位）。 */
    public SysUserWechat selectActiveByOpenid(@Param("platform") String platform,
                                              @Param("appid") String appid,
                                              @Param("openid") String openid);

    /** 查用户全部活跃绑定。 */
    public List<SysUserWechat> selectActiveByUserId(@Param("userId") Long userId);

    /** 按记录ID查绑定（解绑时校验归属）。 */
    public SysUserWechat selectById(@Param("id") Long id);

    /** 新增绑定（列清单不含 active_openid/active_unionid 生成列）。 */
    public int insertWechat(SysUserWechat wechat);

    /** 软删解绑：status='1' + 解绑时间（生成列随之置 NULL 让出唯一键）。 */
    public int unbindById(@Param("id") Long id);
}
