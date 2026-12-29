package com.lxq.cloud.module.im.group.controller;

import com.lxq.cloud.module.im.dto.ImConversationNotifyRequest;
import com.lxq.cloud.module.im.dto.ImConversationPinRequest;
import com.lxq.cloud.module.im.group.dto.CreateGroupRequest;
import com.lxq.cloud.module.im.group.dto.InviteMembersRequest;
import com.lxq.cloud.module.im.group.dto.PinGroupMessageRequest;
import com.lxq.cloud.module.im.group.dto.UpdateGroupAnnouncementRequest;
import com.lxq.cloud.module.im.group.dto.UpdateGroupIdentityRequest;
import com.lxq.cloud.module.im.group.dto.UpdateGroupRequest;
import com.lxq.cloud.module.im.group.service.ImGroupPinService;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.group.vo.ImGroupAnnouncementVO;
import com.lxq.cloud.module.im.group.vo.ImGroupConversationVO;
import com.lxq.cloud.module.im.group.vo.ImGroupMemberVO;
import com.lxq.cloud.module.im.group.vo.ImGroupPinnedMessageVO;
import com.lxq.cloud.module.im.group.vo.ImGroupVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

/**
 * IM 群聊管理接口（建群/成员/角色/群信息/解散/退群）。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/im/groups")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "IM 群聊管理", description = "群聊创建、成员与角色管理、群信息修改、解散与退群")
public class ImGroupController
{
    private final ImGroupService groupService;
    private final ImGroupPinService groupPinService;

    @PostMapping
    @RequiresLogin
    @Log(title = "IM 群聊", businessType = BusinessType.INSERT)
    @Operation(summary = "创建群聊")
    public R<ImGroupConversationVO> create(@Valid @RequestBody CreateGroupRequest request)
    {
        return R.ok(groupService.create(SecurityUtils.getUserId(), request));
    }

    @GetMapping("/conversations")
    @RequiresLogin
    @Operation(summary = "查询当前用户的群会话列表")
    public R<List<ImGroupConversationVO>> conversations()
    {
        return R.ok(groupService.groupConversations(SecurityUtils.getUserId()));
    }

    @PutMapping("/{groupId}/conversation/pin")
    @Operation(summary = "调整本人群会话的置顶状态")
    public R<ImGroupConversationVO> setPinned(@PathVariable Long groupId,
                                              @Valid @RequestBody ImConversationPinRequest request)
    {
        return R.ok(groupService.setPinned(SecurityUtils.getUserId(), groupId, request.getPinned()));
    }

    @PutMapping("/{groupId}/conversation/notify")
    @Operation(summary = "调整本人对群会话的免打扰状态（被 @ 时仍会提醒）")
    public R<ImGroupConversationVO> setNotifyMuted(@PathVariable Long groupId,
                                                   @Valid @RequestBody ImConversationNotifyRequest request)
    {
        return R.ok(groupService.setNotifyMuted(SecurityUtils.getUserId(), groupId, request.getMuted()));
    }

    public record HeaderVisibilityRequest(Boolean announcementHidden, Boolean pinsHidden) {}

    @PutMapping("/{groupId}/conversation/header")
    @Operation(summary = "调整本人聊天顶部的群公告和置顶栏，未传的选项保持不变")
    public R<Void> updateHeaderVisibility(@PathVariable Long groupId, @RequestBody HeaderVisibilityRequest request)
    {
        groupService.updateHeaderVisibility(SecurityUtils.getUserId(), groupId, request.announcementHidden(), request.pinsHidden());
        return R.ok();
    }

    @GetMapping("/contacts")
    @Operation(summary = "查询本人仍在的群聊")
    public R<List<ImGroupConversationVO>> contacts()
    {
        return R.ok(groupService.groupContacts(SecurityUtils.getUserId()));
    }

    @PostMapping("/{groupId}/conversation")
    @Operation(summary = "重新打开群会话")
    public R<ImGroupConversationVO> reopenConversation(@PathVariable Long groupId)
    {
        return R.ok(groupService.reopenConversation(SecurityUtils.getUserId(), groupId));
    }

    @DeleteMapping("/{groupId}/conversation")
    @Operation(summary = "从本人会话列表移除群聊")
    public R<Void> hideConversation(@PathVariable Long groupId)
    {
        groupService.hideConversation(SecurityUtils.getUserId(), groupId);
        return R.ok();
    }

    @GetMapping("/{groupId}")
    @RequiresLogin
    @Operation(summary = "查询群详情")
    public R<ImGroupVO> detail(@PathVariable Long groupId)
    {
        return R.ok(groupService.getGroup(SecurityUtils.getUserId(), groupId));
    }

    @GetMapping("/{groupId}/announcement")
    @RequiresLogin
    @Operation(summary = "查看群公告")
    public R<ImGroupAnnouncementVO> announcement(@PathVariable Long groupId)
    {
        return R.ok(groupService.getAnnouncement(SecurityUtils.getUserId(), groupId));
    }

    @PutMapping("/{groupId}/announcement")
    @RequiresLogin
    @Operation(summary = "修改群公告")
    public R<ImGroupAnnouncementVO> updateAnnouncement(@PathVariable Long groupId,
                                                       @Valid @RequestBody UpdateGroupAnnouncementRequest request)
    {
        return R.ok(groupService.updateAnnouncement(SecurityUtils.getUserId(), groupId, request.getContent()));
    }

    @PostMapping("/{groupId}/announcement/read")
    @RequiresLogin
    @Operation(summary = "确认群公告已读")
    public R<Void> markAnnouncementRead(@PathVariable Long groupId,
                                        @RequestParam(value = "updatedAt", required = false)
                                        @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS") LocalDateTime updatedAt)
    {
        groupService.markAnnouncementRead(SecurityUtils.getUserId(), groupId, updatedAt);
        return R.ok();
    }

    @GetMapping("/{groupId}/pins")
    @RequiresLogin
    @Operation(summary = "查看群内置顶消息")
    public R<List<ImGroupPinnedMessageVO>> pins(@PathVariable Long groupId)
    {
        return R.ok(groupPinService.pins(SecurityUtils.getUserId(), groupId));
    }

    @PostMapping("/{groupId}/pins")
    @RequiresLogin
    @Operation(summary = "置顶群内消息")
    public R<ImGroupPinnedMessageVO> pin(@PathVariable Long groupId, @Valid @RequestBody PinGroupMessageRequest request)
    {
        return R.ok(groupPinService.pin(SecurityUtils.getUserId(), groupId, request.getMessageId()));
    }

    @DeleteMapping("/{groupId}/pins/{messageId}")
    @RequiresLogin
    @Operation(summary = "取消群内消息置顶")
    public R<Void> unpin(@PathVariable Long groupId, @PathVariable Long messageId)
    {
        groupPinService.unpin(SecurityUtils.getUserId(), groupId, messageId);
        return R.ok();
    }

    @GetMapping("/{groupId}/members")
    @RequiresLogin
    @Operation(summary = "查询群成员名录（含已退出成员）")
    public R<List<ImGroupMemberVO>> members(@PathVariable Long groupId)
    {
        return R.ok(groupService.members(SecurityUtils.getUserId(), groupId));
    }

    @PostMapping("/{groupId}/members")
    @RequiresLogin
    @Log(title = "IM 群聊", businessType = BusinessType.INSERT, isSaveResponseData = false)
    @Operation(summary = "邀请成员入群（全员可拉）")
    public R<ImGroupVO> invite(@PathVariable Long groupId, @Valid @RequestBody InviteMembersRequest request)
    {
        return R.ok(groupService.invite(SecurityUtils.getUserId(), groupId, request));
    }

    @DeleteMapping("/{groupId}/members/{userId}")
    @RequiresLogin
    @Log(title = "IM 群聊", businessType = BusinessType.DELETE)
    @Operation(summary = "移出群成员（仅群主）")
    public R<Void> removeMember(@PathVariable Long groupId, @PathVariable Long userId)
    {
        groupService.removeMember(SecurityUtils.getUserId(), groupId, userId);
        return R.ok();
    }

    @PostMapping("/{groupId}/admins/{userId}")
    @RequiresLogin
    @Log(title = "IM 群聊", businessType = BusinessType.GRANT)
    @Operation(summary = "设置管理员（仅群主）")
    public R<Void> grantAdmin(@PathVariable Long groupId, @PathVariable Long userId)
    {
        groupService.grantAdmin(SecurityUtils.getUserId(), groupId, userId);
        return R.ok();
    }

    @DeleteMapping("/{groupId}/admins/{userId}")
    @RequiresLogin
    @Log(title = "IM 群聊", businessType = BusinessType.GRANT)
    @Operation(summary = "取消管理员（仅群主）")
    public R<Void> revokeAdmin(@PathVariable Long groupId, @PathVariable Long userId)
    {
        groupService.revokeAdmin(SecurityUtils.getUserId(), groupId, userId);
        return R.ok();
    }

    @PostMapping("/{groupId}/mute/{userId}")
    @RequiresLogin
    @Log(title = "IM 群聊", businessType = BusinessType.UPDATE)
    @Operation(summary = "禁言成员（群主+管理员；管理员只能禁言普通成员）")
    public R<Void> mute(@PathVariable Long groupId, @PathVariable Long userId,
                        @RequestBody(required = false) MuteOptions options)
    {
        groupService.mute(SecurityUtils.getUserId(), groupId, userId, true,
                options == null ? 0 : options.minutes(), options == null ? null : options.reason());
        return R.ok();
    }

    public record MuteOptions(int minutes, String reason) {}

    @DeleteMapping("/{groupId}/mute/{userId}")
    @RequiresLogin
    @Log(title = "IM 群聊", businessType = BusinessType.UPDATE)
    @Operation(summary = "解除禁言（群主+管理员；与禁言同权限）")
    public R<Void> unmute(@PathVariable Long groupId, @PathVariable Long userId)
    {
        groupService.mute(SecurityUtils.getUserId(), groupId, userId, false);
        return R.ok();
    }

    @PutMapping("/{groupId}")
    @RequiresLogin
    @Log(title = "IM 群聊", businessType = BusinessType.UPDATE, isSaveResponseData = false)
    @Operation(summary = "修改群名或群头像（群主和管理员）")
    public R<ImGroupVO> update(@PathVariable Long groupId, @Valid @RequestBody UpdateGroupRequest request)
    {
        return R.ok(groupService.updateGroup(SecurityUtils.getUserId(), groupId, request));
    }

    @PutMapping("/{groupId}/identity")
    @RequiresLogin
    @Log(title = "IM 群聊", businessType = BusinessType.UPDATE)
    @Operation(summary = "更新我的群昵称（仅本人）")
    public R<ImGroupMemberVO> updateMyIdentity(@PathVariable Long groupId,
                                               @Valid @RequestBody UpdateGroupIdentityRequest request)
    {
        return R.ok(groupService.updateMyIdentity(SecurityUtils.getUserId(), groupId, request));
    }

    @PostMapping("/{groupId}/dissolve")
    @RequiresLogin
    @Log(title = "IM 群聊", businessType = BusinessType.DELETE)
    @Operation(summary = "解散群聊（仅群主）")
    public R<Void> dissolve(@PathVariable Long groupId)
    {
        groupService.dissolve(SecurityUtils.getUserId(), groupId);
        return R.ok();
    }

    @PostMapping("/{groupId}/leave")
    @RequiresLogin
    @Log(title = "IM 群聊", businessType = BusinessType.DELETE)
    @Operation(summary = "退出群聊（群主自动转让或解散）")
    public R<Void> leave(@PathVariable Long groupId)
    {
        groupService.leave(SecurityUtils.getUserId(), groupId);
        return R.ok();
    }
}
