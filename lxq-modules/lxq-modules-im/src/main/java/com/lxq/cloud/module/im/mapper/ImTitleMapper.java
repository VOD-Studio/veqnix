package com.lxq.cloud.module.im.mapper;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.im.entity.ImTitle;
import com.lxq.cloud.module.im.entity.ImUserTitle;
import com.lxq.cloud.module.im.vo.ImTitleUserVO;
import com.lxq.cloud.module.im.vo.ImTitleVO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Collection;
import java.util.List;

/** 头衔目录、授予台账及后台用户选择查询。 */
public interface ImTitleMapper
{
    String TITLE_COLUMNS = """
            t.title_code AS titleCode, t.title_name AS titleName, t.color_key AS colorKey,
            t.icon_key AS iconKey, t.description, t.sort_no AS sortNo, t.status
            """;

    String GRANT_COLUMNS = "g.user_id AS userId, g.awarded_by AS awardedBy, g.awarded_at AS awardedAt, ";

    String TITLE_CODE_LIST = """
            <foreach collection="titleCodes" item="code" open="(" separator="," close=")">#{code}</foreach>
            """;

    @Select("SELECT " + TITLE_COLUMNS + """
              FROM im_title t
             WHERE t.del_flag = '0' AND t.status = 0
             ORDER BY t.sort_no, t.title_code
            """)
    List<ImTitleVO> selectEnabled();

    @Select("<script> SELECT " + GRANT_COLUMNS + TITLE_COLUMNS + """
              FROM im_user_title g
              JOIN im_title t ON t.title_code = g.title_code AND t.del_flag = '0' AND t.status = 0
             WHERE g.user_id IN
               <foreach collection="userIds" item="userId" open="(" separator="," close=")">#{userId}</foreach>
             ORDER BY g.user_id, g.awarded_at, g.title_code
            </script>
            """)
    List<ImUserTitle> selectActiveGrants(@Param("userIds") Collection<Long> userIds);

    /**
     * 先按主键锁定目录，再查找并锁定授予行，与后台删除/授予的锁顺序一致。
     */
    @Select("<script> SELECT " + GRANT_COLUMNS + TITLE_COLUMNS + """
              FROM im_title t FORCE INDEX (PRIMARY)
              STRAIGHT_JOIN im_user_title g ON g.title_code = t.title_code AND g.user_id = #{userId}
             WHERE t.del_flag = '0' AND t.status = 0 AND t.title_code IN
            """ + TITLE_CODE_LIST + """
             ORDER BY t.title_code
             FOR UPDATE
            </script>
            """)
    List<ImUserTitle> selectActiveGrantsForUpdate(@Param("userId") long userId,
                                                 @Param("titleCodes") Collection<String> titleCodes);

    @Select("<script> SELECT " + TITLE_COLUMNS + """
              FROM im_title t
             WHERE t.del_flag = '0'
               <if test="keyword != null and keyword != ''">
                 AND (t.title_code LIKE CONCAT('%', #{keyword}, '%')
                      OR t.title_name LIKE CONCAT('%', #{keyword}, '%'))
               </if>
             ORDER BY t.sort_no, t.title_code
            </script>
            """)
    Page<ImTitleVO> selectTitlePage(Page<ImTitleVO> page, @Param("keyword") String keyword);

    @Insert("""
            INSERT INTO im_title (title_code, title_name, color_key, icon_key, description, sort_no, status)
            VALUES (#{titleCode}, #{titleName}, #{colorKey}, #{iconKey}, #{description}, #{sortNo}, #{status})
            """)
    int insertTitle(ImTitle title);

    @Select("SELECT status FROM im_title WHERE title_code = #{titleCode} AND del_flag = '0' FOR UPDATE")
    Integer selectTitleStatusForUpdate(@Param("titleCode") String titleCode);

    @Update("""
            UPDATE im_title
               SET title_name = #{titleName}, color_key = #{colorKey}, icon_key = #{iconKey},
                   description = #{description}, sort_no = #{sortNo}, status = #{status}
             WHERE title_code = #{titleCode} AND del_flag = '0'
            """)
    int updateTitle(ImTitle title);

    @Update("UPDATE im_title SET del_flag = '2' WHERE title_code = #{titleCode} AND del_flag = '0'")
    int softDeleteTitle(@Param("titleCode") String titleCode);

    @Delete("DELETE FROM im_user_title WHERE title_code = #{titleCode}")
    int deleteGrantsByTitle(@Param("titleCode") String titleCode);

    @Select("""
            <script>
            SELECT u.user_id AS userId, u.user_name AS userName, u.nick_name AS nickName, u.avatar
              FROM sys_user u
             WHERE u.del_flag = '0' AND u.status = '0'
               <if test="keyword != null and keyword != ''">
                 AND (u.user_name LIKE CONCAT('%', #{keyword}, '%')
                      OR u.nick_name LIKE CONCAT('%', #{keyword}, '%'))
               </if>
             ORDER BY u.user_name, u.user_id
            </script>
            """)
    Page<ImTitleUserVO> selectUserPage(Page<ImTitleUserVO> page, @Param("keyword") String keyword);

    @Select("SELECT " + TITLE_COLUMNS + """
              FROM im_user_title g
              JOIN im_title t ON t.title_code = g.title_code AND t.del_flag = '0'
             WHERE g.user_id = #{userId}
             ORDER BY g.awarded_at, g.title_code
            """)
    List<ImTitleVO> selectGrantsForAdmin(@Param("userId") long userId);

    @Select("""
            <script>
            SELECT t.title_code
              FROM im_title t FORCE INDEX (PRIMARY)
             WHERE t.del_flag = '0' AND t.status = 0 AND t.title_code IN
            """ + TITLE_CODE_LIST + """
             ORDER BY t.title_code
             FOR UPDATE
            </script>
            """)
    List<String> selectEnabledCodesForUpdate(@Param("titleCodes") Collection<String> titleCodes);

    @Insert("""
            <script>
            INSERT IGNORE INTO im_user_title (user_id, title_code, awarded_by) VALUES
            <foreach collection="titleCodes" item="code" separator=",">(#{userId}, #{code}, #{awardedBy})</foreach>
            </script>
            """)
    int insertGrants(@Param("userId") long userId, @Param("titleCodes") Collection<String> titleCodes,
                     @Param("awardedBy") long awardedBy);

    @Delete("DELETE FROM im_user_title WHERE user_id = #{userId} AND title_code = #{titleCode}")
    int deleteGrant(@Param("userId") long userId, @Param("titleCode") String titleCode);
}
