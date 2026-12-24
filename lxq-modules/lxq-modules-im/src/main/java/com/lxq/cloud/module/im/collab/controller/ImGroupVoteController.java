package com.lxq.cloud.module.im.collab.controller;

import com.lxq.cloud.module.im.collab.dto.CastVoteRequest;
import com.lxq.cloud.module.im.collab.dto.CreateGroupVoteRequest;
import com.lxq.cloud.module.im.collab.service.ImGroupVoteService;
import com.lxq.cloud.module.im.collab.vo.ImGroupVoteVO;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * IM 群投票接口（创建卡片/投票/统计结果/截止）。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/im/groups/{groupId}/votes")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "IM 群投票", description = "群投票创建、投票与结果统计")
public class ImGroupVoteController
{
    private final ImGroupVoteService voteService;

    @PostMapping
    @RequiresLogin
    @Log(title = "IM 群投票", businessType = BusinessType.INSERT)
    @Operation(summary = "创建群投票（进聊天流卡片，2~10 个选项）")
    public R<ImGroupVoteVO> create(@PathVariable Long groupId, @Valid @RequestBody CreateGroupVoteRequest request)
    {
        return R.ok(voteService.create(SecurityUtils.getUserId(), groupId, request));
    }

    @PostMapping("/{voteId}/ballots")
    @RequiresLogin
    @Log(title = "IM 群投票", businessType = BusinessType.INSERT)
    @Operation(summary = "投票/改票（单选 1 项，多选多项；统计实时同步全员）")
    public R<ImGroupVoteVO> cast(@PathVariable Long groupId, @PathVariable Long voteId,
                                 @Valid @RequestBody CastVoteRequest request)
    {
        return R.ok(voteService.cast(SecurityUtils.getUserId(), groupId, voteId, request));
    }

    @GetMapping("/{voteId}")
    @RequiresLogin
    @Operation(summary = "投票详情与结果统计（选项票数/投票人名单/本人所选）")
    public R<ImGroupVoteVO> detail(@PathVariable Long groupId, @PathVariable Long voteId)
    {
        return R.ok(voteService.detail(SecurityUtils.getUserId(), groupId, voteId));
    }

    @PostMapping("/{voteId}/close")
    @RequiresLogin
    @Log(title = "IM 群投票", businessType = BusinessType.UPDATE)
    @Operation(summary = "截止投票（仅发起人；截止时间到点亦自动截止）")
    public R<ImGroupVoteVO> close(@PathVariable Long groupId, @PathVariable Long voteId)
    {
        return R.ok(voteService.close(SecurityUtils.getUserId(), groupId, voteId));
    }
}
