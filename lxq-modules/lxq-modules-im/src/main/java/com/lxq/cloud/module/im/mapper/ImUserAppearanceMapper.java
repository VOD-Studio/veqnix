package com.lxq.cloud.module.im.mapper;

import com.lxq.cloud.module.im.entity.ImUserAppearance;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Collection;
import java.util.List;

public interface ImUserAppearanceMapper
{
    String COLUMNS = """
            user_id AS userId, avatar_frame_id AS avatarFrameId,
            bubble_theme_id AS bubbleThemeId, title_codes AS titleCodes, revision
            """;

    @Select("SELECT " + COLUMNS + " FROM im_user_appearance WHERE user_id = #{userId}")
    ImUserAppearance selectByUserId(@Param("userId") long userId);

    @Select("SELECT " + COLUMNS + " FROM im_user_appearance WHERE user_id = #{userId} FOR UPDATE")
    ImUserAppearance selectCurrentByUserId(@Param("userId") long userId);

    @Select("<script> SELECT " + COLUMNS + " FROM im_user_appearance WHERE user_id IN " + """
            <foreach collection="userIds" item="userId" open="(" separator="," close=")">
                #{userId}
            </foreach>
            </script>
            """)
    List<ImUserAppearance> selectByUserIds(@Param("userIds") Collection<Long> userIds);

    /** 首次保存采用原子插入，已有记录时保留其内容并锁住当前行。 */
    @Insert("""
            INSERT INTO im_user_appearance (user_id, avatar_frame_id, bubble_theme_id, title_codes, revision)
            VALUES (#{userId}, #{avatarFrameId}, #{bubbleThemeId}, #{titleCodes}, 1)
            ON DUPLICATE KEY UPDATE user_id = user_id
            """)
    void insertInitial(ImUserAppearance appearance);

    @Update("""
            UPDATE im_user_appearance
               SET avatar_frame_id = #{avatarFrameId}, bubble_theme_id = #{bubbleThemeId},
                   title_codes = #{titleCodes}, revision = revision + 1, update_time = CURRENT_TIMESTAMP(3)
             WHERE user_id = #{userId} AND revision = #{revision}
            """)
    int updateIfRevisionMatches(ImUserAppearance appearance);
}
