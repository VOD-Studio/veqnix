package com.lxq.cloud.module.im.controller;

import com.lxq.cloud.module.im.dto.CreateConversationRequest;
import com.lxq.cloud.module.im.dto.ImConversationNotifyRequest;
import com.lxq.cloud.module.im.dto.ImConversationPinRequest;
import com.lxq.cloud.module.im.service.ImConversationService;
import com.lxq.cloud.module.im.vo.ImConversationVO;
import com.lxq.cloud.module.im.vo.ImUnreadVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 一对一会话接口。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/im")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "即时聊天会话", description = "一对一会话创建、列表与未读统计")
public class ImConversationController
{
    private final ImConversationService conversationService;

    @GetMapping("/conversations")
    @RequiresLogin
    @Operation(summary = "查询当前用户会话列表")
    public R<List<ImConversationVO>> conversations()
    {
        return R.ok(conversationService.list(SecurityUtils.getUserId()));
    }

    @PostMapping("/conversation")
    @RequiresLogin
    @Log(title = "即时聊天会话", businessType = BusinessType.INSERT)
    @Operation(summary = "创建或获取一对一会话")
    public R<ImConversationVO> conversation(@Valid @RequestBody CreateConversationRequest request)
    {
        return R.ok(conversationService.createOrGet(SecurityUtils.getUserId(), request.getUserId()));
    }

    @DeleteMapping("/conversations/{conversationId}")
    @Operation(summary = "从本人会话列表移除单聊")
    public R<Void> hideConversation(@PathVariable Long conversationId)
    {
        conversationService.hideConversation(SecurityUtils.getUserId(), conversationId);
        return R.ok();
    }

    @PutMapping("/conversations/{conversationId}/pin")
    @Operation(summary = "调整本人单聊会话的置顶状态")
    public R<ImConversationVO> setPinned(@PathVariable Long conversationId,
                                         @Valid @RequestBody ImConversationPinRequest request)
    {
        return R.ok(conversationService.setPinned(SecurityUtils.getUserId(), conversationId, request.getPinned()));
    }

    @PutMapping("/conversations/{conversationId}/notify")
    @Operation(summary = "调整本人单聊会话的免打扰状态")
    public R<ImConversationVO> setNotifyMuted(@PathVariable Long conversationId,
                                              @Valid @RequestBody ImConversationNotifyRequest request)
    {
        return R.ok(conversationService.setNotifyMuted(SecurityUtils.getUserId(), conversationId, request.getMuted()));
    }

    @GetMapping("/unread/count")
    @RequiresLogin
    @Operation(summary = "查询总未读消息数量")
    public R<ImUnreadVO> unreadCount()
    {
        return R.ok(conversationService.unreadSummary(SecurityUtils.getUserId()));
    }
}
