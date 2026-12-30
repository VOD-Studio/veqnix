package com.lxq.system.mapper;

import com.lxq.system.api.domain.SocialIdentity;
import com.lxq.system.api.domain.SysUser;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Date;
import java.util.List;

public interface SysUserSocialMapper
{
    record Binding(String provider, String subject, Date createdAt) {}

    @Select("""
            SELECT provider, subject, created_at AS createdAt FROM sys_user_social
            WHERE user_id = #{userId} AND provider <> 'qqunion' ORDER BY created_at, provider
            """)
    List<Binding> listByUserId(@Param("userId") Long userId);

    @Delete("DELETE FROM sys_user_social WHERE user_id = #{userId} AND provider = #{provider}")
    int deleteProvider(@Param("userId") Long userId, @Param("provider") String provider);

    /** 只释放已软删除账号的全部登录标识，包括 QQ 跨端关联。停用账号保留绑定。 */
    @Delete("""
            <script>
            DELETE s FROM sys_user_social s
            JOIN sys_user u ON u.user_id = s.user_id
            WHERE u.del_flag = '2' AND u.user_id IN
            <foreach collection="userIds" item="id" open="(" separator="," close=")">
                #{id}
            </foreach>
            </script>
            """)
    int deleteForDeletedUsers(@Param("userIds") Long... userIds);

    record QqKey(String provider, String clientId, String subject) {}

    @Select("""
            SELECT provider, client_id AS clientId, subject FROM sys_user_social
            WHERE user_id = #{userId} AND provider IN ('qq', 'qqandroid', 'qqunion') FOR UPDATE
            """)
    List<QqKey> lockQqKeys(@Param("userId") Long userId);

    @Delete("DELETE FROM sys_user_social WHERE user_id = #{userId} AND provider IN ('qq', 'qqandroid', 'qqunion')")
    int deleteQq(@Param("userId") Long userId);

    @Select("""
            SELECT user_id FROM sys_user_social
            WHERE provider = #{provider} AND client_id = #{clientId} AND subject = #{subject}
            """)
    Long selectUserId(SocialIdentity identity);

    @Select("""
            SELECT user_id AS userId, user_name AS userName, email, email_verified AS emailVerified, password,
                   status, del_flag AS delFlag
            FROM sys_user WHERE user_id = #{userId} FOR UPDATE
            """)
    SysUser lockUser(@Param("userId") Long userId);

    @Select("""
            SELECT subject FROM sys_user_social
            WHERE user_id = #{userId} AND provider = #{provider} AND client_id = #{clientId}
            LIMIT 1 FOR UPDATE
            """)
    String selectSubject(@Param("userId") Long userId, @Param("provider") String provider,
            @Param("clientId") String clientId);

    @Insert("""
            INSERT INTO sys_user_social (provider, client_id, subject, user_id)
            VALUES (#{identity.provider}, #{identity.clientId}, #{identity.subject}, #{userId})
            """)
    void insert(@Param("identity") SocialIdentity identity, @Param("userId") Long userId);

    @Delete("""
            DELETE FROM sys_user_social
            WHERE user_id = #{userId} AND provider = #{provider} AND client_id = #{clientId}
            """)
    int delete(@Param("userId") Long userId, @Param("provider") String provider, @Param("clientId") String clientId);
}
