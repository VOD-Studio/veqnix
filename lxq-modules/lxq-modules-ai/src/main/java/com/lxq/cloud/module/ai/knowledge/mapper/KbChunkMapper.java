package com.lxq.cloud.module.ai.knowledge.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.ai.knowledge.entity.KbChunk;
import com.lxq.cloud.module.ai.knowledge.vo.KbChunkHit;
import com.lxq.cloud.module.ai.knowledge.vo.KbChunkVO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 知识库分片 Mapper。
 *
 * <p>检索只看 enabled=1 且 status=READY 的文档里 <b>enabled=1</b> 的分片；FULLTEXT 必须用表上 WITH PARSER ngram 建的索引，
 * 查询词一律走参数绑定（#{}），不拼接进 SQL。</p>
 *
 * @author lxq
 */
public interface KbChunkMapper extends BaseMapper<KbChunk>
{
    // ---------------------------------------------------------------- 检索

    /** 关键词路：FULLTEXT 自然语言模式，按相关度倒序（图片分片带出图片地址） */
    @Select("""
            SELECT c.id AS chunk_id, c.document_id, c.seq, c.content, d.title, d.file_name, i.file_url AS image_url,
                   MATCH(c.content) AGAINST(#{keyword} IN NATURAL LANGUAGE MODE) AS score
              FROM kb_chunk c
              JOIN kb_document d ON d.id = c.document_id
              LEFT JOIN kb_image i ON i.id = c.image_id
             WHERE MATCH(c.content) AGAINST(#{keyword} IN NATURAL LANGUAGE MODE)
               AND c.enabled = 1 AND d.enabled = 1 AND d.status = 'READY'
             ORDER BY score DESC, c.id ASC
             LIMIT #{limit}
            """)
    List<KbChunkHit> searchByFulltext(@Param("keyword") String keyword, @Param("limit") int limit);

    /** 按块 ID 取内容（向量路命中后补全文本与来源，同样只认启用且就绪的文档与分片） */
    @Select("""
            <script>
            SELECT c.id AS chunk_id, c.document_id, c.seq, c.content, d.title, d.file_name, i.file_url AS image_url
              FROM kb_chunk c
              JOIN kb_document d ON d.id = c.document_id
              LEFT JOIN kb_image i ON i.id = c.image_id
             WHERE c.enabled = 1 AND d.enabled = 1 AND d.status = 'READY'
               AND c.id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    List<KbChunkHit> selectHitsByIds(@Param("ids") Collection<Long> ids);

    /** 向量缓存懒加载：按 id 分页取启用且就绪文档中、由当前向量模型（signature）生成的启用分片 */
    @Select("""
            SELECT c.id, c.document_id, c.embedding_dim, c.embedding
              FROM kb_chunk c
              JOIN kb_document d ON d.id = c.document_id
             WHERE d.enabled = 1 AND d.status = 'READY' AND c.enabled = 1 AND c.embedding IS NOT NULL
               AND c.embedding_model = #{signature} AND c.id > #{afterId}
             ORDER BY c.id ASC
             LIMIT #{limit}
            """)
    List<KbChunk> selectEmbeddingPage(@Param("signature") String signature, @Param("afterId") long afterId,
                                      @Param("limit") int limit);

    /** 单个文档由当前向量模型生成的启用分片向量（文档启用 / 分片变更后增量载入缓存） */
    @Select("""
            SELECT id, document_id, embedding_dim, embedding FROM kb_chunk
             WHERE document_id = #{documentId} AND enabled = 1 AND embedding IS NOT NULL AND embedding_model = #{signature}
            """)
    List<KbChunk> selectEmbeddingsByDocument(@Param("documentId") Long documentId, @Param("signature") String signature);

    /**
     * 向量与当前模型不一致的文档数：就绪文档里只要有一块没有向量或向量签名不同就算
     * （启用向量模型之前入库的、或后来换了向量模型的文档），后台据此提示"请重新向量化"。
     */
    @Select("""
            SELECT COUNT(DISTINCT c.document_id)
              FROM kb_chunk c
              JOIN kb_document d ON d.id = c.document_id
             WHERE d.status = 'READY' AND (c.embedding_model IS NULL OR c.embedding_model <> #{signature})
            """)
    long countDocumentsNotMatching(@Param("signature") String signature);

    /** 启用且就绪的分片总数（后台状态卡片与门控的"知识库是否有内容"判断） */
    @Select("SELECT COUNT(*) FROM kb_chunk c JOIN kb_document d ON d.id = c.document_id WHERE c.enabled = 1 AND d.enabled = 1 AND d.status = 'READY'")
    long countSearchableChunks();

    // ---------------------------------------------------------------- 分片查看

    /** 某文档的分片分页（后台「查看分片」）；向量状态：NONE 无向量 / OK 与当前模型一致 / STALE 与当前模型不一致；图片分片带出图片地址 */
    @Select("""
            <script>
            SELECT c.id, c.document_id, c.seq, c.content, c.char_count, c.enabled, c.edited, c.embedding_dim, c.embedding_model,
                   i.file_url AS image_url,
                   CASE WHEN c.embedding IS NULL THEN 'NONE'
                        WHEN c.embedding_model = #{signature} THEN 'OK'
                        ELSE 'STALE' END AS vector_status
              FROM kb_chunk c
              LEFT JOIN kb_image i ON i.id = c.image_id
             WHERE c.document_id = #{documentId}
            <if test="keyword != null and keyword != ''">
               AND c.content LIKE CONCAT('%', #{keyword}, '%')
            </if>
             ORDER BY c.seq ASC
             LIMIT #{offset}, #{size}
            </script>
            """)
    List<KbChunkVO> selectChunkPage(@Param("documentId") Long documentId, @Param("signature") String signature,
                                    @Param("keyword") String keyword, @Param("offset") int offset, @Param("size") int size);

    @Select("""
            <script>
            SELECT COUNT(*) FROM kb_chunk c WHERE c.document_id = #{documentId}
            <if test="keyword != null and keyword != ''">
               AND c.content LIKE CONCAT('%', #{keyword}, '%')
            </if>
            </script>
            """)
    long countChunks(@Param("documentId") Long documentId, @Param("keyword") String keyword);

    /** 文档列表的附加统计：每个文档被手工修改的分片数与停用的分片数 */
    @Select("""
            <script>
            SELECT document_id AS documentId, SUM(edited) AS edited, SUM(1 - enabled) AS disabled
              FROM kb_chunk WHERE document_id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
             GROUP BY document_id
            </script>
            """)
    List<Map<String, Object>> countEditedAndDisabled(@Param("ids") Collection<Long> ids);

    // ---------------------------------------------------------------- 分片编辑

    /** 重新向量化时只取 id 与正文（不读 BLOB），按分片顺序 */
    @Select("SELECT id, seq, content FROM kb_chunk WHERE document_id = #{documentId} ORDER BY seq ASC")
    List<KbChunk> selectContentsByDocument(@Param("documentId") Long documentId);

    /** 手工改正文：向量一并重置（传 null 表示向量尚未/无法重新生成），并打上"手工修改"标记 */
    @Update("""
            UPDATE kb_chunk
               SET content = #{content}, char_count = #{charCount}, embedding = #{embedding},
                   embedding_dim = #{dim}, embedding_model = #{model}, edited = 1
             WHERE id = #{id}
            """)
    int updateContent(@Param("id") Long id, @Param("content") String content, @Param("charCount") int charCount,
                      @Param("embedding") byte[] embedding, @Param("dim") Integer dim, @Param("model") String model);

    @Update("UPDATE kb_chunk SET embedding = #{embedding}, embedding_dim = #{dim}, embedding_model = #{model} WHERE id = #{id}")
    int updateEmbedding(@Param("id") Long id, @Param("embedding") byte[] embedding, @Param("dim") int dim,
                        @Param("model") String model);

    @Update("UPDATE kb_chunk SET enabled = #{enabled} WHERE id = #{id}")
    int updateEnabled(@Param("id") Long id, @Param("enabled") int enabled);

    @Select("SELECT COALESCE(MAX(seq), -1) FROM kb_chunk WHERE document_id = #{documentId}")
    int maxSeq(@Param("documentId") Long documentId);

    @Select("SELECT id FROM kb_chunk WHERE document_id = #{documentId} AND seq = #{seq}")
    Long idBySeq(@Param("documentId") Long documentId, @Param("seq") int seq);

    @Select("SELECT COUNT(*) AS cnt, COALESCE(SUM(char_count), 0) AS chars FROM kb_chunk WHERE document_id = #{documentId}")
    Map<String, Object> countAndChars(@Param("documentId") Long documentId);

    /** 手工新增一个分片（追加在文档末尾） */
    @Insert("""
            INSERT INTO kb_chunk (document_id, seq, content, char_count, embedding, embedding_dim, embedding_model, edited)
            VALUES (#{documentId}, #{seq}, #{content}, #{charCount}, #{embedding}, #{dim}, #{model}, 1)
            """)
    int insertEdited(@Param("documentId") Long documentId, @Param("seq") int seq, @Param("content") String content,
                     @Param("charCount") int charCount, @Param("embedding") byte[] embedding,
                     @Param("dim") Integer dim, @Param("model") String model);

    // ---------------------------------------------------------------- 批量写入 / 删除

    /** 批量插入（调用方每批 100 块左右，embedding 可为空；image_id 图片描述分片专用可为空） */
    @Insert("""
            <script>
            INSERT INTO kb_chunk (document_id, seq, content, char_count, embedding, embedding_dim, embedding_model, image_id) VALUES
            <foreach collection="chunks" item="c" separator=",">
              (#{c.documentId}, #{c.seq}, #{c.content}, #{c.charCount}, #{c.embedding}, #{c.embeddingDim}, #{c.embeddingModel}, #{c.imageId})
            </foreach>
            </script>
            """)
    int insertBatch(@Param("chunks") List<KbChunk> chunks);

    /** 全屏编辑后整体写入的手工分片（edited=1，无向量——向量化交给重新向量化链路）；调用方分批 */
    @Insert("""
            <script>
            INSERT INTO kb_chunk (document_id, seq, content, char_count, embedding, embedding_dim, embedding_model, edited) VALUES
            <foreach collection="chunks" item="c" separator=",">
              (#{c.documentId}, #{c.seq}, #{c.content}, #{c.charCount}, #{c.embedding}, #{c.embeddingDim}, #{c.embeddingModel}, 1)
            </foreach>
            </script>
            """)
    int insertManualBatch(@Param("chunks") List<KbChunk> chunks);

    @Delete("DELETE FROM kb_chunk WHERE document_id = #{documentId}")
    int deleteByDocumentId(@Param("documentId") Long documentId);
}
