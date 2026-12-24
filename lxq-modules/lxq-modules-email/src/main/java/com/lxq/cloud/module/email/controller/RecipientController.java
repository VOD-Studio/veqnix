package com.lxq.cloud.module.email.controller;

import com.lxq.cloud.module.email.entity.EmailRecipient;
import com.lxq.cloud.module.email.service.EmailRecipientService;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 收件人管理接口
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/recipient")
@RequiresLogin
public class RecipientController {

    @Resource
    private EmailRecipientService recipientService;

    /**
     * 收件人列表
     */
    @GetMapping("/list")
    public R<List<EmailRecipient>> list() {
        return R.ok(recipientService.listForUser(SecurityUtils.getUserId(), SecurityUtils.isAdmin()));
    }

    /**
     * 新增收件人
     */
    @PostMapping("/add")
    @Log(title = "个人邮件订阅", businessType = BusinessType.INSERT)
    public R<EmailRecipient> add(@RequestBody EmailRecipient recipient) {
        return R.ok(recipientService.addForUser(recipient, SecurityUtils.getUserId(), SecurityUtils.isAdmin()));
    }

    /**
     * 修改收件人
     */
    @PostMapping("/update")
    @Log(title = "个人邮件订阅", businessType = BusinessType.UPDATE)
    public R<Void> update(@RequestBody EmailRecipient recipient) {
        recipientService.updateForUser(recipient, SecurityUtils.getUserId(), SecurityUtils.isAdmin());
        return R.ok();
    }

    /**
     * 删除收件人
     */
    @PostMapping("/delete/{id}")
    @Log(title = "个人邮件订阅", businessType = BusinessType.DELETE)
    public R<Void> delete(@PathVariable Long id) {
        recipientService.deleteForUser(id, SecurityUtils.getUserId(), SecurityUtils.isAdmin());
        return R.ok();
    }

    /**
     * 启用/禁用
     */
    @PostMapping("/toggle/{id}")
    @Log(title = "个人邮件订阅启停", businessType = BusinessType.UPDATE)
    public R<Void> toggle(@PathVariable Long id) {
        EmailRecipient recipient = recipientService.getForUser(id, SecurityUtils.getUserId(), SecurityUtils.isAdmin());
        recipient.setEnabled(!Boolean.TRUE.equals(recipient.getEnabled()));
        recipientService.updateForUser(recipient, SecurityUtils.getUserId(), SecurityUtils.isAdmin());
        return R.ok();
    }
}
