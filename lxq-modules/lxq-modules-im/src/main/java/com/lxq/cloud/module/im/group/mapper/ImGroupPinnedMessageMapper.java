package com.lxq.cloud.module.im.group.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.im.group.entity.ImGroupPinnedMessage;
import com.lxq.cloud.module.im.group.vo.ImGroupPinnedMessageVO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 群内置顶记录及按消息可见范围过滤的展示查询。 */
public interface ImGroupPinnedMessageMapper extends BaseMapper<ImGroupPinnedMessage>
{
    String PIN_ROW = """
            SELECT id, group_id, message_id, pinned_by, create_time
              FROM im_group_pinned_message
             WHERE group_id = #{groupId} AND message_id = #{messageId}
            """;

    String PIN_VIEW = """
            SELECT p.id, p.group_id, p.message_id, p.pinned_by, p.create_time AS pinned_at,
                   m.msg_type, CASE WHEN m.msg_type = 4 THEN '' ELSE m.content END AS content,
                   m.sender_id, m.send_time, m.mention_json
              FROM im_group_pinned_message p
              JOIN im_group_message m ON m.id = p.message_id AND m.group_id = p.group_id
             WHERE p.group_id = #{groupId}
            """;

    @Select(PIN_VIEW + ImGroupMessageMapper.VISIBLE_TO_USER + " ORDER BY p.create_time DESC, p.id DESC")
    List<ImGroupPinnedMessageVO> selectVisiblePins(@Param("groupId") Long groupId, @Param("userId") Long userId,
                                                   @Param("joinMessageId") long joinMessageId);

    /** 仅供已通过接收者可见性检查的推送组装当前置顶。 */
    @Select(PIN_VIEW + " AND p.message_id = #{messageId} AND m.del_flag = '0'")
    ImGroupPinnedMessageVO selectPinForDelivery(@Param("groupId") Long groupId, @Param("messageId") Long messageId);

    @Select(PIN_ROW)
    ImGroupPinnedMessage selectPin(@Param("groupId") Long groupId, @Param("messageId") Long messageId);

    /** 唯一键冲突后用当前读，避免事务原有的快照看不到刚提交的行。 */
    @Select(PIN_ROW + " FOR UPDATE")
    ImGroupPinnedMessage selectCurrentPin(@Param("groupId") Long groupId, @Param("messageId") Long messageId);

    @Select("SELECT COUNT(*) FROM im_group_pinned_message WHERE group_id = #{groupId}")
    int countPins(@Param("groupId") Long groupId);

    @Delete("DELETE FROM im_group_pinned_message WHERE group_id = #{groupId} AND message_id = #{messageId}")
    int deletePin(@Param("groupId") Long groupId, @Param("messageId") Long messageId);
}
