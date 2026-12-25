package com.lxq.cloud.module.im.mapper;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.im.vo.ImUserProfileVO;
import com.lxq.cloud.module.im.vo.ImUserVO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Set;

/**
 * 平台用户只读查询 Mapper。
 *
 * @author lxq
 */
public interface ImUserMapper
{
    @Select("""
            <script>
            SELECT u.user_id, u.user_name, u.nick_name,
                   (u.user_type = '01') AS bot,
                   EXISTS (SELECT 1 FROM sys_user_social s WHERE s.user_id = u.user_id AND s.provider IN ('qq', 'qqandroid')) AS qq_bound,
                   COALESCE(NULLIF(r.remark, ''), NULLIF(u.nick_name, ''), u.user_name) AS remark,
                   u.avatar
              FROM `sys_user` u
              LEFT JOIN im_friend_remark r
                ON r.owner_user_id = #{currentUserId}
               AND r.friend_user_id = u.user_id
             WHERE u.del_flag = '0'
               AND u.status = '0'
               AND u.user_id != #{currentUserId}
               <if test="keyword != null and keyword != ''">
                 AND (u.user_name LIKE CONCAT('%', #{keyword}, '%')
                      OR u.nick_name LIKE CONCAT('%', #{keyword}, '%')
                      OR r.remark LIKE CONCAT('%', #{keyword}, '%'))
               </if>
               <choose>
                 <when test="onlineIds != null and onlineIds.size() > 0">
                   ORDER BY (u.user_type = '01') DESC,
                   (u.user_id IN
                     <foreach collection="onlineIds" item="onlineId" open="(" separator="," close=")">#{onlineId}</foreach>
                   ) DESC,
                   COALESCE(NULLIF(r.remark, ''), NULLIF(u.nick_name, ''), u.user_name) ASC,
                   u.user_id ASC
                 </when>
                 <otherwise>
                   ORDER BY (u.user_type = '01') DESC,
                            COALESCE(NULLIF(r.remark, ''), NULLIF(u.nick_name, ''), u.user_name) ASC,
                            u.user_id ASC
                 </otherwise>
               </choose>
            </script>
            """)
    Page<ImUserVO> selectUserPage(Page<ImUserVO> page,
                                  @Param("currentUserId") Long currentUserId,
                                  @Param("keyword") String keyword,
                                  @Param("onlineIds") Set<Long> onlineIds);

    @Select("""
            SELECT u.user_id, u.user_name, u.nick_name,
                   (u.user_type = '01') AS bot,
                   EXISTS (SELECT 1 FROM sys_user_social s WHERE s.user_id = u.user_id AND s.provider IN ('qq', 'qqandroid')) AS qq_bound, u.avatar
              FROM `sys_user` u
             WHERE u.user_id = #{userId}
               AND u.del_flag = '0'
               AND u.status = '0'
             LIMIT 1
            """)
    ImUserVO selectAvailableUserById(@Param("userId") Long userId);

    @Select("""
            SELECT EXISTS (SELECT 1 FROM im_message
              WHERE sender_id = #{target} AND receiver_id = #{from}
                AND del_flag = '0' AND msg_type <> 4 AND sender_hidden = 0 AND receiver_hidden = 0)
            """)
    boolean hasReceivedDirectMessage(@Param("from") Long from, @Param("target") Long target);

    /** 安卓应用范围内的 QQ OpenID，仅手机 QQ 授权的绑定才有；网站应用的 OpenID 不能用于 App 内定向分享。 */
    @Select("""
            SELECT subject FROM sys_user_social
             WHERE user_id = #{userId} AND provider = 'qqandroid' AND client_id = #{clientId}
            """)
    String selectQqAndroidOpenid(@Param("userId") Long userId, @Param("clientId") String clientId);

    @Select("""
            SELECT u.user_id, u.user_name, u.nick_name,
                   (u.user_type = '01') AS bot,
                   EXISTS (SELECT 1 FROM sys_user_social s WHERE s.user_id = u.user_id AND s.provider IN ('qq', 'qqandroid')) AS qq_bound,
                   COALESCE(NULLIF(r.remark, ''), NULLIF(u.nick_name, ''), u.user_name) AS remark,
                   (NULLIF(r.remark, '') IS NOT NULL) AS custom_remark,
                   u.avatar, u.sex, u.email, u.phonenumber,
                   d.dept_name,
                   u.im_signature AS signature,
                   u.pat_suffix AS pat_suffix
              FROM `sys_user` u
              LEFT JOIN `sys_dept` d ON d.dept_id = u.dept_id AND d.del_flag = '0'
              LEFT JOIN im_friend_remark r
                ON r.owner_user_id = #{viewerUserId}
               AND r.friend_user_id = u.user_id
             WHERE u.user_id = #{userId}
               AND u.del_flag = '0'
               AND u.status = '0'
             LIMIT 1
            """)
    ImUserProfileVO selectUserProfile(@Param("viewerUserId") Long viewerUserId,
                                      @Param("userId") Long userId);

    @Select("""
            SELECT s.user_id,
                   s.federation_id AS user_name,
                   s.display_name AS nick_name,
                   COALESCE(NULLIF(r.remark, ''), s.display_name, s.federation_id) AS remark,
                   (NULLIF(r.remark, '') IS NOT NULL) AS custom_remark,
                   s.avatar_url AS avatar,
                   s.bio AS signature,
                   s.federation_id AS federation_id
              FROM im_federation_shadow_user s
              LEFT JOIN im_friend_remark r
                ON r.owner_user_id = #{viewerUserId}
               AND r.friend_user_id = s.user_id
             WHERE s.user_id = #{userId}
             LIMIT 1
            """)
    ImUserProfileVO selectShadowUserProfile(@Param("viewerUserId") Long viewerUserId,
                                            @Param("userId") Long userId);

    /** 当前用户已设置的全部好友备注（包含站内有效账号与跨站影子用户，门户全局统一生效）。 */
    @Select("""
            SELECT r.friend_user_id AS userId, r.remark
              FROM im_friend_remark r
              LEFT JOIN `sys_user` u
                ON u.user_id = r.friend_user_id
               AND u.del_flag = '0'
               AND u.status = '0'
              LEFT JOIN im_federation_shadow_user s
                ON s.user_id = r.friend_user_id
             WHERE r.owner_user_id = #{ownerUserId}
               AND (u.user_id IS NOT NULL OR s.user_id IS NOT NULL)
            """)
    List<ImUserVO> selectFriendRemarks(@Param("ownerUserId") Long ownerUserId);

    /** 原始备注值（未设置返回 null）：站内通知等按接收者视角取操作人展示名用。 */
    @Select("""
            SELECT r.remark
              FROM im_friend_remark r
             WHERE r.owner_user_id = #{ownerUserId}
               AND r.friend_user_id = #{friendUserId}
             LIMIT 1
            """)
    String selectRawFriendRemark(@Param("ownerUserId") Long ownerUserId,
                                 @Param("friendUserId") Long friendUserId);

    /** 新增或覆盖当前用户对好友的私有备注。 */
    @Insert("""
            INSERT INTO im_friend_remark
                (owner_user_id, friend_user_id, remark, create_time, update_time)
            VALUES
                (#{ownerUserId}, #{friendUserId}, #{remark}, CURRENT_TIMESTAMP(3), CURRENT_TIMESTAMP(3))
            ON DUPLICATE KEY UPDATE
                remark = VALUES(remark),
                update_time = CURRENT_TIMESTAMP(3)
            """)
    int upsertFriendRemark(@Param("ownerUserId") Long ownerUserId,
                           @Param("friendUserId") Long friendUserId,
                           @Param("remark") String remark);

    /** 清除自定义备注，展示名自动恢复为好友当前昵称。 */
    @Delete("""
            DELETE FROM im_friend_remark
             WHERE owner_user_id = #{ownerUserId}
               AND friend_user_id = #{friendUserId}
            """)
    int deleteFriendRemark(@Param("ownerUserId") Long ownerUserId,
                           @Param("friendUserId") Long friendUserId);

    /** 本人资料卡修改（仅签名与拍一拍用语两列，23 号脚本）。 */
    @Update("""
            UPDATE `sys_user`
               SET im_signature = COALESCE(#{signature}, im_signature),
                   pat_suffix = COALESCE(#{patSuffix}, pat_suffix)
             WHERE user_id = #{userId} AND del_flag = '0' AND status = '0'
            """)
    int updateImProfile(@Param("userId") Long userId,
                        @Param("signature") String signature,
                        @Param("patSuffix") String patSuffix);
}
