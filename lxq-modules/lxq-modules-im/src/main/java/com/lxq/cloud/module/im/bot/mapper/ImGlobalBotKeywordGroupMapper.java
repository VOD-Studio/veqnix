package com.lxq.cloud.module.im.bot.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotKeywordGroup;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 全局机器人关键词分组 Mapper。
 */
public interface ImGlobalBotKeywordGroupMapper extends BaseMapper<ImGlobalBotKeywordGroup>
{
    @Select("SELECT * FROM im_global_bot_keyword_group ORDER BY sort_order ASC, id ASC")
    List<ImGlobalBotKeywordGroup> selectAllOrdered();
}
