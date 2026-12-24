package com.lxq.cloud.module.im.notify.controller;

import com.lxq.cloud.module.im.notify.service.ImNotifyService;
import com.lxq.cloud.module.im.notify.vo.ImNotifyCountVO;
import com.lxq.cloud.module.im.notify.vo.ImNotifyVO;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 站内通知接口（门户铃铛通知中心）。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/im/notify")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "站内通知", description = "用户数据被他人修改的定向提醒：未读数、分页列表与已读")
public class ImNotifyController
{
    private final ImNotifyService notifyService;

    @GetMapping("/unread/count")
    @RequiresLogin
    @Operation(summary = "查询站内通知未读数量")
    public R<ImNotifyCountVO> unreadCount()
    {
        return R.ok(notifyService.unreadCount(SecurityUtils.getUserId()));
    }

    @GetMapping("/list")
    @RequiresLogin
    @Operation(summary = "分页查询当前用户站内通知")
    public R<ImPageResult<ImNotifyVO>> list(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize)
    {
        return R.ok(notifyService.page(SecurityUtils.getUserId(), pageNum, pageSize));
    }

    @PutMapping("/read/{id}")
    @RequiresLogin
    @Operation(summary = "标记单条通知已读")
    public R<Void> read(@PathVariable("id") Long id)
    {
        notifyService.markRead(SecurityUtils.getUserId(), id);
        return R.ok();
    }

    @PutMapping("/read-all")
    @RequiresLogin
    @Operation(summary = "标记全部通知已读")
    public R<Void> readAll()
    {
        notifyService.markAllRead(SecurityUtils.getUserId());
        return R.ok();
    }
}
