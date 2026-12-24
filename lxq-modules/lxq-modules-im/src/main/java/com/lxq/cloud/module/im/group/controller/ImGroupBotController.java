package com.lxq.cloud.module.im.group.controller;

import com.lxq.cloud.module.im.group.dto.UpdateGroupBotRequest;
import com.lxq.cloud.module.im.group.service.ImGroupBotService;
import com.lxq.cloud.module.im.group.vo.ImGroupBotVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * IM 群聊虚拟 AI 机器人管理接口。
 */
@RestController
@RequestMapping("/api/im/groups")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "IM 群机器人", description = "群聊虚拟 AI 机器人查询与昵称头像配置（仅群主和管理员可修改）")
public class ImGroupBotController
{
    private final ImGroupBotService groupBotService;

    @GetMapping("/{groupId}/bot")
    @Operation(summary = "查询群机器人配置")
    public R<ImGroupBotVO> getBot(@PathVariable Long groupId)
    {
        return R.ok(groupBotService.getBot(SecurityUtils.getUserId(), groupId));
    }

    @PutMapping("/{groupId}/bot")
    @Log(title = "IM 群机器人", businessType = BusinessType.UPDATE)
    @Operation(summary = "修改群机器人昵称、头像或启停状态（仅群主和管理员）")
    public R<ImGroupBotVO> updateBot(@PathVariable Long groupId,
                                     @Valid @RequestBody UpdateGroupBotRequest request)
    {
        return R.ok(groupBotService.updateBot(SecurityUtils.getUserId(), groupId, request));
    }
}
