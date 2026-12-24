package com.lxq.cloud.module.im.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.im.entity.ImMessage;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 一对一消息 Mapper。
 *
 * @author lxq
 */
public interface ImMessageMapper extends BaseMapper<ImMessage>
{
    @Select("SELECT * FROM im_message WHERE id = #{messageId} FOR UPDATE")
    ImMessage selectByIdForUpdate(@Param("messageId") Long messageId);

    @Update("""
            UPDATE im_message
               SET sender_hidden = 1
             WHERE id = #{messageId}
               AND sender_id = #{senderId}
               AND sender_hidden = 0
               AND del_flag = '0'
            """)
    int hideFromSender(@Param("messageId") Long messageId, @Param("senderId") Long senderId);

    @Update("""
            UPDATE im_message
               SET receiver_hidden = 1
             WHERE id = #{messageId}
               AND receiver_id = #{receiverId}
               AND receiver_hidden = 0
               AND del_flag = '0'
            """)
    int hideFromReceiver(@Param("messageId") Long messageId, @Param("receiverId") Long receiverId);

    /**
     * 撤回：只改撤回涉及的列且仅对未撤回消息生效。整实体 updateById 会把并发已读写入的 msg_status
     * 回写成读取时的旧值（对方已读回执丢失），两次并发撤回也会都"成功"并重复推送。
     */
    @Update("""
            UPDATE im_message
               SET msg_type = 4,
                   content = '',
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{messageId}
               AND msg_type <> 4
               AND sender_hidden = 0
               AND del_flag = '0'
            """)
    int revokeMessage(@Param("messageId") Long messageId);

    /**
     * 幂等写入消息。唯一键冲突返回 0，调用方读取原消息且不得重复增加未读数。
     */
    @Options(useGeneratedKeys = true, keyProperty = "id")
    @Insert("""
            INSERT IGNORE INTO im_message
                (client_msg_id, conversation_id, sender_id, receiver_id, content,
                 msg_type, msg_status, del_flag, send_time, update_time)
            VALUES
                (#{clientMsgId}, #{conversationId}, #{senderId}, #{receiverId}, #{content},
                 #{msgType}, #{msgStatus}, #{delFlag}, #{sendTime}, #{updateTime})
            """)
    int insertIdempotently(ImMessage message);

    @Select("""
            SELECT *
              FROM im_message
             WHERE sender_id = #{senderId}
               AND client_msg_id = #{clientMsgId}
             LIMIT 1
            """)
    ImMessage selectByClientMessage(@Param("senderId") Long senderId,
                                    @Param("clientMsgId") String clientMsgId);

    @Update("""
            UPDATE im_message
               SET msg_status = 1,
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE id = #{messageId}
               AND receiver_id = #{receiverId}
               AND msg_status = 0
               AND del_flag = '0'
            """)
    int markDelivered(@Param("messageId") Long messageId, @Param("receiverId") Long receiverId);

    @Update("""
            UPDATE im_message
               SET msg_status = 2,
                   update_time = CURRENT_TIMESTAMP(3)
             WHERE conversation_id = #{conversationId}
               AND receiver_id = #{receiverId}
               AND msg_status < 2
               AND del_flag = '0'
            """)
    int markConversationRead(@Param("conversationId") Long conversationId,
                             @Param("receiverId") Long receiverId);

    @Select("""
            SELECT MAX(id)
              FROM im_message
             WHERE conversation_id = #{conversationId}
               AND receiver_id = #{receiverId}
               AND msg_status = 2
               AND del_flag = '0'
            """)
    Long selectMaxReadMessageId(@Param("conversationId") Long conversationId,
                                @Param("receiverId") Long receiverId);

    @Select("""
            SELECT *
              FROM im_message
             WHERE receiver_id = #{receiverId}
               AND msg_status = 0
               AND del_flag = '0'
               AND receiver_hidden = 0
             ORDER BY id ASC
             LIMIT #{limit}
            """)
    List<ImMessage> selectPendingDelivery(@Param("receiverId") Long receiverId,
                                          @Param("limit") int limit);
}
