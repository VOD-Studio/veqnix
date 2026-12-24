package com.lxq.cloud.module.ai.knowledge.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.ai.knowledge.entity.KbDocument;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 知识库文档 Mapper。状态流转全部是条件 UPDATE（返回行数即"是否抢到"），
 * 防止并发重建 / 解析期间被删除后又被写回。
 *
 * @author lxq
 */
public interface KbDocumentMapper extends BaseMapper<KbDocument>
{
    /** 重建索引抢占：仅 READY / FAILED 可进入 PARSING（解析中的不能重复触发） */
    @Update("UPDATE kb_document SET status = 'PARSING', error_msg = NULL WHERE id = #{id} AND status IN ('READY', 'FAILED')")
    int claimForRebuild(@Param("id") Long id);

    /** 重新向量化抢占：仅 READY 可进入 EMBEDDING（保留分片，只重算向量） */
    @Update("UPDATE kb_document SET status = 'EMBEDDING', error_msg = NULL WHERE id = #{id} AND status = 'READY'")
    int claimForReembed(@Param("id") Long id);

    /** 重新向量化完成：回到 READY（分片数/字数不变） */
    @Update("UPDATE kb_document SET status = 'READY', error_msg = NULL WHERE id = #{id} AND status = 'EMBEDDING'")
    int markReembedded(@Param("id") Long id);

    /** 重新向量化失败：回到 READY（分片还在可检索），原因记在 error_msg 供后台提示 */
    @Update("UPDATE kb_document SET status = 'READY', error_msg = #{message} WHERE id = #{id} AND status = 'EMBEDDING'")
    int markReembedFailed(@Param("id") Long id, @Param("message") String message);

    /** 记下重新分片时选定的策略与参数（claimForRebuild 之后、提交索引之前调用） */
    @Update("UPDATE kb_document SET chunk_strategy = #{strategy}, chunk_params = #{params} WHERE id = #{id}")
    int updateChunkConfig(@Param("id") Long id, @Param("strategy") String strategy, @Param("params") String params);

    /** 整体写入人工分片后同步分片数与字数（不限定状态：PARSING/EMBEDDING 阶段就要记准） */
    @Update("UPDATE kb_document SET chunk_count = #{chunkCount}, char_count = #{charCount} WHERE id = #{id}")
    int updateCounts(@Param("id") Long id, @Param("chunkCount") int chunkCount, @Param("charCount") int charCount);

    /** 手工增删分片后同步文档的分片数与字数（仅就绪文档） */
    @Update("UPDATE kb_document SET chunk_count = #{chunkCount}, char_count = #{charCount} WHERE id = #{id} AND status = 'READY'")
    int refreshCounts(@Param("id") Long id, @Param("chunkCount") int chunkCount, @Param("charCount") int charCount);

    /** 解析 → 向量化（仅在解析阶段允许推进） */
    @Update("UPDATE kb_document SET status = 'EMBEDDING' WHERE id = #{id} AND status = 'PARSING'")
    int toEmbedding(@Param("id") Long id);

    /** 完成：仅处理中的文档可置 READY；返回 0 说明期间已被删除或状态被改，调用方回滚 */
    @Update("""
            UPDATE kb_document
               SET status = 'READY', error_msg = NULL, char_count = #{charCount}, chunk_count = #{chunkCount}
             WHERE id = #{id} AND status IN ('PARSING', 'EMBEDDING')
            """)
    int markReady(@Param("id") Long id, @Param("charCount") int charCount, @Param("chunkCount") int chunkCount);

    /** 手工分片收尾被索引队列挤掉：置就绪但记下图片/向量没补上的原因（分片仍可被关键词检索） */
    @Update("UPDATE kb_document SET status = 'READY', error_msg = #{message} WHERE id = #{id} AND status = 'PARSING'")
    int markReadyWithNote(@Param("id") Long id, @Param("message") String message);

    /** 失败：落原因（调用方已截断到 500 字内），不论当前处于哪个处理中状态 */
    @Update("""
            UPDATE kb_document
               SET status = 'FAILED', error_msg = #{message}, chunk_count = 0
             WHERE id = #{id} AND status IN ('PARSING', 'EMBEDDING')
            """)
    int markFailed(@Param("id") Long id, @Param("message") String message);

    /** 服务启动时：上次进程退出时遗留的处理中文档不会再有人接手，统一置失败等待重建 */
    @Update("""
            UPDATE kb_document
               SET status = 'FAILED', error_msg = '索引过程被中断（服务重启），请点击重建索引', chunk_count = 0
             WHERE status IN ('PARSING', 'EMBEDDING')
            """)
    int failInterrupted();
}
