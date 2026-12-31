package com.lxq.cloud.module.im.controller;

import com.lxq.cloud.module.im.dto.MessageReactionRequest;
import com.lxq.cloud.module.im.dto.ReadMessagesRequest;
import com.lxq.cloud.module.im.dto.RevokeMessageRequest;
import com.lxq.cloud.module.im.dto.SendMessageRequest;
import com.lxq.cloud.module.im.service.ImMessageReactionService;
import com.lxq.cloud.module.im.service.ImMessageService;
import com.lxq.cloud.module.im.vo.ImMessageVO;
import com.lxq.cloud.module.im.vo.ImHistoryWindow;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.cloud.module.im.vo.ImReceiptVO;
import com.lxq.common.core.domain.R;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 一对一文字消息接口。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/im")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "即时聊天消息", description = "文字消息、历史记录和已读状态")
public class ImMessageController
{
    private final ImMessageService messageService;
    private final ImMessageReactionService reactionService;

    @PostMapping("/message")
    @RequiresLogin
    @Operation(summary = "发送一对一文字消息")
    public R<ImMessageVO> send(@Valid @RequestBody SendMessageRequest request)
    {
        // 不使用 @Log，避免聊天正文进入操作日志。
        return R.ok(messageService.send(SecurityUtils.getUserId(), request));
    }

    @PostMapping("/message/revoke")
    @RequiresLogin
    @Operation(summary = "撤回自己发送的消息（2 分钟内）")
    public R<ImMessageVO> revoke(@Valid @RequestBody RevokeMessageRequest request)
    {
        // 同样不使用 @Log，撤回不涉及新的聊天正文
        return R.ok(messageService.revoke(SecurityUtils.getUserId(), request.getMessageId()));
    }

    @PutMapping("/messages/{messageId}/reactions")
    @RequiresLogin
    @Operation(summary = "添加或取消单聊消息的表情回应")
    public R<ImMessageVO> react(@PathVariable Long messageId, @Valid @RequestBody MessageReactionRequest request)
    {
        return R.ok(reactionService.reactDirect(SecurityUtils.getUserId(), messageId,
                request.getEmoji(), request.getActive()));
    }

    @DeleteMapping("/messages/{messageId}")
    @Operation(summary = "从本人记录删除单聊消息")
    public R<Void> hideMessage(@PathVariable Long messageId)
    {
        messageService.hideMessageForUser(SecurityUtils.getUserId(), messageId);
        return R.ok();
    }

    @GetMapping(value = "/messages", params = "cursor")
    @RequiresLogin
    @Operation(summary = "按消息位置查询可见历史消息")
    public R<ImHistoryWindow<ImMessageVO>> historyWindow(
            @RequestParam Long conversationId,
            @RequestParam String cursor,
            @RequestParam(required = false) Long anchorId,
            @RequestParam(defaultValue = "false") boolean mediaOnly,
            @RequestParam(defaultValue = "30") int pageSize)
    {
        ImHistoryWindow<ImMessageVO> window = messageService.historyWindow(
                SecurityUtils.getUserId(), conversationId, pageSize, cursor, anchorId, mediaOnly);
        reactionService.attachDirect(window.records());
        return R.ok(window);
    }

    @GetMapping("/messages")
    @RequiresLogin
    @Operation(summary = "分页查询会话历史消息")
    public R<ImPageResult<ImMessageVO>> messages(
            @RequestParam Long conversationId,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "30") long pageSize)
    {
        ImPageResult<ImMessageVO> page = messageService.history(SecurityUtils.getUserId(), conversationId, pageNum, pageSize);
        reactionService.attachDirect(page.getRecords());
        return R.ok(page);
    }

    @GetMapping("/messages/search")
    @RequiresLogin
    @Operation(summary = "搜索单聊历史消息（支持关键词与类型筛选，倒序）")
    public R<ImPageResult<ImMessageVO>> search(
            @RequestParam Long conversationId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "all") String category,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize)
    {
        ImPageResult<ImMessageVO> page = messageService.search(SecurityUtils.getUserId(), conversationId,
                keyword, category, pageNum, pageSize);
        reactionService.attachDirect(page.getRecords());
        return R.ok(page);
    }

    @PutMapping("/messages/read")
    @RequiresLogin
    @Operation(summary = "标记会话内接收消息为已读")
    public R<ImReceiptVO> read(@Valid @RequestBody ReadMessagesRequest request)
    {
        return R.ok(messageService.markRead(SecurityUtils.getUserId(), request));
    }
}
