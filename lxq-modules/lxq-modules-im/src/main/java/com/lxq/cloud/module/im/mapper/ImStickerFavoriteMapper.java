package com.lxq.cloud.module.im.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.lxq.cloud.module.im.entity.ImStickerFavorite;

/**
 * 自定义表情收藏 Mapper。
 *
 * <p>表为 user_id + url 联合主键、无单列主键：刻意不继承 BaseMapper——
 * 无主键实体会触发 MP 的 "Can not find table primary key" /
 * "Cannot use xxById Method" 告警，且 ById 语义本就不成立；
 * 全部方法按联合键注解化（不依赖 mapUnderscoreToCamelCase，列名显式 AS 驼峰）。
 *
 * @author lxq
 */
public interface ImStickerFavoriteMapper
{
    /** 幂等收藏：联合主键冲突返回 0（视为已在收藏中），create_time 由列默认值填充。 */
    @Insert("""
            INSERT IGNORE INTO im_sticker_favorite (user_id, url)
            VALUES (#{userId}, #{url})
            """)
    int insertIgnore(@Param("userId") Long userId, @Param("url") String url);

    /** 某人的全部收藏（新的在前）。 */
    @Select("""
            SELECT user_id AS userId, url, create_time AS createTime
            FROM im_sticker_favorite
            WHERE user_id = #{userId}
            ORDER BY create_time DESC
            """)
    List<ImStickerFavorite> listByUser(@Param("userId") Long userId);

    /** 某人是否已收藏该表情。 */
    @Select("""
            SELECT COUNT(*)
            FROM im_sticker_favorite
            WHERE user_id = #{userId} AND url = #{url}
            """)
    int countByUserAndUrl(@Param("userId") Long userId, @Param("url") String url);

    /** 某人收藏总数（上限校验用）。 */
    @Select("""
            SELECT COUNT(*)
            FROM im_sticker_favorite
            WHERE user_id = #{userId}
            """)
    int countByUser(@Param("userId") Long userId);

    /** 取消收藏（联合键定位）。 */
    @Delete("""
            DELETE FROM im_sticker_favorite
            WHERE user_id = #{userId} AND url = #{url}
            """)
    int deleteByUserAndUrl(@Param("userId") Long userId, @Param("url") String url);
}
