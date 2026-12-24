package com.lxq.cloud.module.ai.knowledge.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.ai.knowledge.entity.KbImage;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 知识库文档图片 Mapper。
 *
 * <p>图片行由索引任务在描述生成过程中逐张写入（自动提交），分片落库事务只引用已存在的行；
 * {@link #deleteByDocumentIdExcept} 在分片整体重写前清掉不再被引用的旧行（其引用分片已先行删除，FK 不冲突）。</p>
 *
 * @author lxq
 */
public interface KbImageMapper extends BaseMapper<KbImage>
{
    /** 某文档的全部图片（按入库顺序） */
    @Select("SELECT * FROM kb_image WHERE document_id = #{documentId} ORDER BY id ASC")
    List<KbImage> selectByDocument(@Param("documentId") Long documentId);

    /** 删除该文档里不在保留集合中的图片行（重新分片时 hash 未命中的旧图）；保留集合为空即全删 */
    @Delete("""
            <script>
            DELETE FROM kb_image WHERE document_id = #{documentId}
            <if test="keepIds != null and keepIds.size() > 0">
              AND id NOT IN
              <foreach collection="keepIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            </if>
            </script>
            """)
    int deleteByDocumentIdExcept(@Param("documentId") Long documentId, @Param("keepIds") Collection<Long> keepIds);

    /** 识别成功：落描述并置 READY */
    @Update("UPDATE kb_image SET description = #{description}, status = 'READY', error_msg = NULL WHERE id = #{id}")
    int markReady(@Param("id") Long id, @Param("description") String description);

    /** 识别失败：落原因（未启用视觉模型 / 单图超限 / 上游报错都走这里，重新分片可重试） */
    @Update("UPDATE kb_image SET status = 'FAILED', error_msg = #{message} WHERE id = #{id}")
    int markFailed(@Param("id") Long id, @Param("message") String message);

    /** 后台状态卡片：图片总数与各状态数量 */
    @Select("SELECT status, COUNT(*) AS cnt FROM kb_image GROUP BY status")
    List<Map<String, Object>> countByStatus();

    /** 文档列表的附加统计：每个文档的图片数与已识别数 */
    @Select("""
            <script>
            SELECT document_id AS documentId, COUNT(*) AS total, SUM(status = 'READY') AS ready, SUM(status = 'FAILED') AS failed
              FROM kb_image WHERE document_id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
             GROUP BY document_id
            </script>
            """)
    List<Map<String, Object>> countByDocuments(@Param("ids") Collection<Long> ids);
}
