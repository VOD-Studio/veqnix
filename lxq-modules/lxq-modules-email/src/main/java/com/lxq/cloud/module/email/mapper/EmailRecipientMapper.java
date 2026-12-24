package com.lxq.cloud.module.email.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.email.entity.EmailRecipient;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 收件人 Mapper
 *
 * @author lxq
 */
public interface EmailRecipientMapper extends BaseMapper<EmailRecipient> {

    /** 订阅人可能为空或为历史账号，管理员列表保留这类收件人。 */
    @Select("""
            SELECT r.*, u.nick_name AS owner_name
              FROM email_recipient r
              LEFT JOIN `sys_user` u ON u.user_id = r.user_id
             ORDER BY r.id
            """)
    List<EmailRecipient> selectListWithOwnerName();
}
