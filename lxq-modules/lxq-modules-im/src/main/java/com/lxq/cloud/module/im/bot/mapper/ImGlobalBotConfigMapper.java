package com.lxq.cloud.module.im.bot.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotConfig;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 全局机器人配置与 sys_user 身份同步 Mapper。
 */
public interface ImGlobalBotConfigMapper extends BaseMapper<ImGlobalBotConfig>
{
    @Select("""
            SELECT user_id
              FROM `sys_user`
             WHERE user_name = #{userName}
               AND del_flag = '0'
             ORDER BY user_id ASC
             LIMIT 1
            """)
    Long selectBotUserIdByUserName(@Param("userName") String userName);

    @Update("""
            UPDATE `sys_user`
               SET nick_name = #{nickName},
                   avatar = #{avatar},
                   im_signature = #{signature},
                   user_type = '01',
                   status = '0',
                   update_time = CURRENT_TIMESTAMP
             WHERE user_id = #{userId}
               AND del_flag = '0'
            """)
    int syncBotSysUser(@Param("userId") Long userId,
                       @Param("nickName") String nickName,
                       @Param("avatar") String avatar,
                       @Param("signature") String signature);
}
