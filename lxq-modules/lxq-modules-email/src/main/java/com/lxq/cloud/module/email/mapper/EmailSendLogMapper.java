package com.lxq.cloud.module.email.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.email.entity.EmailSendLog;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 邮件发送日志 Mapper
 *
 * @author lxq
 */
public interface EmailSendLogMapper extends BaseMapper<EmailSendLog> {
    @Select("""
            SELECT l.*
              FROM email_send_log l
              JOIN email_recipient r ON r.id = l.recipient_id
             WHERE r.user_id = #{userId}
             ORDER BY l.id DESC
            """)
    Page<EmailSendLog> selectPageForUser(Page<?> page, @Param("userId") Long userId);
}
