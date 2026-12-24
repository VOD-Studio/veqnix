package com.lxq.cloud.module.im.group.controller;

import com.lxq.cloud.module.im.group.dto.RevokeGroupMessageRequest;
import com.lxq.cloud.module.im.group.dto.SendGroupMessageRequest;
import com.lxq.cloud.module.im.group.service.ImGroupMessageService;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.group.vo.ImGroupReadAckVO;
import com.lxq.cloud.module.im.group.vo.ImGroupReadSummaryVO;
import com.lxq.cloud.module.im.group.vo.ImGroupReaderVO;
import com.lxq.cloud.module.im.vo.ImHistoryWindow;
import com.lxq.cloud.module.im.vo.ImPageResult;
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

import java.util.List;

/**
 * IM 群聊消息接口。
 *
 * <p>发送/撤回刻意不加 @Log，避免聊天正文进入操作日志（对齐单聊约定）。</p>
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/im/groups")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "IM 群聊消息", description = "群消息发送、历史分页、已读与撤回")
public class ImGroupMessageController
{
    private final ImGroupMessageService groupMessageService;

    @PostMapping("/messages")
    @RequiresLogin
    @Operation(summary = "REST 发送群消息（WebSocket 不可用时兜底）")
    public R<ImGroupMessageVO> send(@Valid @RequestBody SendGroupMessageRequest request)
    {
        return R.ok(groupMessageService.send(SecurityUtils.getUserId(), request));
    }

    @GetMapping(value = "/{groupId}/messages", params = "cursor")
    @RequiresLogin
    @Operation(summary = "按消息位置查询可见历史消息")
    public R<ImHistoryWindow<ImGroupMessageVO>> historyWindow(
            @PathVariable Long groupId,
            @RequestParam String cursor,
            @RequestParam(required = false) Long anchorId,
            @RequestParam(defaultValue = "30") int pageSize)
    {
        return R.ok(groupMessageService.historyWindow(SecurityUtils.getUserId(), groupId, pageSize, cursor, anchorId));
    }

    @GetMapping("/{groupId}/messages")
    @RequiresLogin
    @Operation(summary = "分页查询群历史消息（本人入群水位之后，旧→新正序）")
    public R<ImPageResult<ImGroupMessageVO>> history(@PathVariable Long groupId,
                                                     @RequestParam(defaultValue = "1") long pageNum,
                                                     @RequestParam(defaultValue = "30") long pageSize)
    {
        return R.ok(groupMessageService.history(SecurityUtils.getUserId(), groupId, pageNum, pageSize));
    }

    @GetMapping("/{groupId}/messages/search")
    @RequiresLogin
    @Operation(summary = "搜索群聊/跨站会话历史消息（支持关键词与类型筛选，倒序）")
    public R<ImPageResult<ImGroupMessageVO>> search(@PathVariable Long groupId,
                                                    @RequestParam(required = false) String keyword,
                                                    @RequestParam(defaultValue = "all") String category,
                                                    @RequestParam(defaultValue = "1") long pageNum,
                                                    @RequestParam(defaultValue = "20") long pageSize)
    {
        return R.ok(groupMessageService.search(SecurityUtils.getUserId(), groupId, keyword, category, pageNum, pageSize));
    }

    @GetMapping("/{groupId}/activities")
    @RequiresLogin
    @Operation(summary = "分页查询群历史动态（倒序，支持 all/member/manage 分类筛选）")
    public R<ImPageResult<ImGroupMessageVO>> activities(@PathVariable Long groupId,
                                                        @RequestParam(defaultValue = "all") String category,
                                                        @RequestParam(defaultValue = "1") long pageNum,
                                                        @RequestParam(defaultValue = "30") long pageSize)
    {
        return R.ok(groupMessageService.activities(SecurityUtils.getUserId(), groupId, category, pageNum, pageSize));
    }

    @PutMapping("/{groupId}/read")
    @RequiresLogin
    @Operation(summary = "标记群消息已读（REST 兜底，WS 断连时降级用）")
    public R<ImGroupReadAckVO> read(@PathVariable Long groupId)
    {
        return R.ok(groupMessageService.markRead(SecurityUtils.getUserId(), groupId));
    }

    @GetMapping("/{groupId}/messages/read-receipts")
    @Operation(summary = "批量查询本人发送的群消息已读人数")
    public R<List<ImGroupReadSummaryVO>> readSummaries(@PathVariable Long groupId, @RequestParam List<Long> messageIds)
    {
        return R.ok(groupMessageService.readSummaries(SecurityUtils.getUserId(), groupId, messageIds));
    }

    @GetMapping("/{groupId}/messages/{messageId}/readers")
    @Operation(summary = "查询本人发送的群消息已读人员")
    public R<List<ImGroupReaderVO>> readers(@PathVariable Long groupId, @PathVariable Long messageId)
    {
        return R.ok(groupMessageService.readers(SecurityUtils.getUserId(), groupId, messageId));
    }

    @PostMapping("/messages/revoke")
    @RequiresLogin
    @Operation(summary = "撤回自己发送的群消息（2 分钟内）")
    public R<ImGroupMessageVO> revoke(@Valid @RequestBody RevokeGroupMessageRequest request)
    {
        return R.ok(groupMessageService.revoke(SecurityUtils.getUserId(), request.getMessageId()));
    }

    @DeleteMapping("/{groupId}/messages/{messageId}")
    @Operation(summary = "从本人记录删除群聊消息")
    public R<Void> hideMessage(@PathVariable Long groupId, @PathVariable Long messageId)
    {
        groupMessageService.hideMessageForUser(SecurityUtils.getUserId(), groupId, messageId);
        return R.ok();
    }
}
