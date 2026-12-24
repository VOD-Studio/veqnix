package com.lxq.cloud.module.music.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.music.entity.MusicAccount;
import com.lxq.cloud.module.music.vo.MusicAccountAdminVO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 音乐平台账号绑定 Mapper（后台列表不查 credential_enc）。 */
public interface MusicAccountMapper extends BaseMapper<MusicAccount>
{
    @Select("<script>"
            + "SELECT a.id, a.user_id, u.user_name, u.nick_name AS user_nick_name, a.provider, a.provider_user_id,"
            + " a.nickname, a.avatar_url, a.status, a.bind_time, a.last_refresh_time"
            + " FROM music_account a LEFT JOIN sys_user u ON u.user_id = a.user_id"
            + " <where>"
            + "  <if test='keyword != null'> AND (u.user_name LIKE CONCAT('%', #{keyword}, '%')"
            + "   OR u.nick_name LIKE CONCAT('%', #{keyword}, '%') OR a.nickname LIKE CONCAT('%', #{keyword}, '%'))</if>"
            + "  <if test='status != null'> AND a.status = #{status}</if>"
            + "  <if test='provider != null'> AND a.provider = #{provider}</if>"
            + " </where>"
            + " ORDER BY a.bind_time DESC, a.id DESC"
            + "</script>")
    Page<MusicAccountAdminVO> selectAdminPage(Page<MusicAccountAdminVO> page, @Param("keyword") String keyword,
            @Param("status") String status, @Param("provider") String provider);
}
