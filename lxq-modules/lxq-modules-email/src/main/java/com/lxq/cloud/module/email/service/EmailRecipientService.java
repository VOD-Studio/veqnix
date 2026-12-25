package com.lxq.cloud.module.email.service;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lxq.cloud.module.email.entity.EmailRecipient;
import com.lxq.cloud.module.email.mapper.EmailRecipientMapper;
import com.lxq.common.core.constant.EmailVerificationConstants;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.event.UserModifiedEvent;
import com.lxq.common.redis.service.RedisService;
import com.lxq.system.api.RemoteUserService;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.model.LoginUser;
import jakarta.annotation.Resource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 收件人服务
 *
 * @author lxq
 */
@Service
public class EmailRecipientService {

    private static final Pattern EMAIL = Pattern.compile("^[\\w.%+-]+@[\\w-]+(?:\\.[\\w-]+)+$");

    @Resource
    private EmailRecipientMapper recipientMapper;

    @Resource
    private RedisService redisService;

    @Resource
    private ApplicationEventPublisher eventPublisher;

    @Resource
    private RemoteUserService remoteUserService;

    /**
     * 查询全部收件人
     */
    public List<EmailRecipient> listAll() {
        return recipientMapper.selectList(
                new LambdaQueryWrapper<EmailRecipient>().orderByAsc(EmailRecipient::getId));
    }

    /** 按登录账号强制收敛数据范围；管理员显式传入 true 时可查看全量。 */
    public List<EmailRecipient> listForUser(Long userId, boolean admin) {
        if (admin) {
            return recipientMapper.selectListWithOwnerName();
        }
        return recipientMapper.selectList(new LambdaQueryWrapper<EmailRecipient>()
                .eq(EmailRecipient::getUserId, userId)
                .orderByAsc(EmailRecipient::getId));
    }

    /**
     * 查询启用的收件人（定时任务用）
     */
    public List<EmailRecipient> listEnabled() {
        return recipientMapper.selectList(
                new LambdaQueryWrapper<EmailRecipient>()
                        .eq(EmailRecipient::getEnabled, true)
                        .orderByAsc(EmailRecipient::getId));
    }

    public EmailRecipient getById(Long id) {
        return recipientMapper.selectById(id);
    }

    public EmailRecipient getForUser(Long id, Long userId, boolean admin) {
        EmailRecipient recipient = recipientMapper.selectById(id);
        if (recipient == null || (!admin && !Objects.equals(userId, recipient.getUserId()))) {
            throw new RuntimeException("收件人不存在或无权访问");
        }
        return recipient;
    }

    /**
     * 新增收件人（允许同一邮箱重复订阅不同城市，不做唯一性拦截）。
     * 邮箱必须先经 SUBSCRIBE 场景验证码验证（一次性消费），防止订阅无效邮箱。
     * 订阅到本人账号已验证的邮箱时不再要求验证码。
     */
    public EmailRecipient addForUser(EmailRecipient recipient, Long userId, boolean admin) {
        checkParam(recipient);
        if (!isOwnVerifiedEmail(userId, recipient.getEmail())) {
            verifySubscribeCode(recipient.getEmail(), recipient.getVerifyCode());
        }
        recipient.setId(null);
        recipient.setCreateTime(null);
        recipient.setUpdateTime(null);
        if (!admin || recipient.getUserId() == null) {
            recipient.setUserId(userId);
        }
        if (recipient.getEnabled() == null) {
            recipient.setEnabled(true);
        }
        recipientMapper.insert(recipient);
        // 管理员为他人新建订阅也属"用户数据被他人修改"
        if (admin && recipient.getUserId() != null && !Objects.equals(userId, recipient.getUserId())) {
            publishRecipientModified(userId, recipient.getUserId(), recipient,
                    "为你添加了订阅" + recipientLabel(recipient),
                    changesOf(UserModifiedEvent.diff("订阅", null, recipientLabel(recipient))));
        }
        return recipient;
    }

    /** 以数据库中的当前邮箱为准，换绑后旧会话里的地址不再有效。 */
    private boolean isOwnVerifiedEmail(Long userId, String email) {
        R<LoginUser> result = remoteUserService.getUserInfoById(userId, SecurityConstants.INNER);
        SysUser user = result != null && R.isSuccess(result) && result.getData() != null
                ? result.getData().getSysUser() : null;
        return user != null && "1".equals(user.getEmailVerified()) && email.equalsIgnoreCase(user.getEmail());
    }

    /**
     * 校验并一次性消费订阅验证码。验证码由认证中心 /auth/email/code（scene=SUBSCRIBE）发送，
     * 状态存于共享 Redis（key 约定见 EmailVerificationConstants），本服务直接按约定消费。
     */
    private void verifySubscribeCode(String email, String inputCode) {
        if (inputCode == null || !inputCode.matches("\\d{6}")) {
            throw new RuntimeException("请输入 6 位邮箱验证码");
        }
        String stored = redisService.getAndDeleteCacheObject(
                EmailVerificationConstants.codeKey(EmailVerificationConstants.SCENE_SUBSCRIBE, email));
        if (stored == null) {
            throw new RuntimeException("验证码已失效，请重新获取");
        }
        if (!MessageDigest.isEqual(stored.getBytes(StandardCharsets.UTF_8),
                inputCode.getBytes(StandardCharsets.UTF_8))) {
            throw new RuntimeException("邮箱验证码不正确");
        }
    }

    /**
     * 修改收件人
     */
    public void updateForUser(EmailRecipient recipient, Long userId, boolean admin) {
        if (recipient.getId() == null) {
            throw new RuntimeException("id不能为空");
        }
        EmailRecipient existing = getForUser(recipient.getId(), userId, admin);
        checkParam(recipient);
        EmailRecipient safeUpdate = new EmailRecipient();
        safeUpdate.setId(existing.getId());
        safeUpdate.setUserId(existing.getUserId());
        safeUpdate.setName(recipient.getName());
        safeUpdate.setEmail(recipient.getEmail());
        safeUpdate.setProvince(recipient.getProvince());
        safeUpdate.setCity(recipient.getCity());
        safeUpdate.setRemark(recipient.getRemark());
        safeUpdate.setEnabled(recipient.getEnabled() == null ? existing.getEnabled() : recipient.getEnabled());
        recipientMapper.updateById(safeUpdate);
        if (admin && existing.getUserId() != null && !Objects.equals(userId, existing.getUserId())) {
            publishRecipientModified(userId, existing.getUserId(), existing,
                    "修改了你的订阅" + recipientLabel(safeUpdate) + (Boolean.TRUE.equals(safeUpdate.getEnabled())
                            ? "（已启用）" : "（已停用）"),
                    buildRecipientChanges(existing, safeUpdate));
        }
    }

    public void deleteForUser(Long id, Long userId, boolean admin) {
        EmailRecipient existing = getForUser(id, userId, admin);
        recipientMapper.deleteById(id);
        if (admin && existing.getUserId() != null && !Objects.equals(userId, existing.getUserId())) {
            publishRecipientModified(userId, existing.getUserId(), existing,
                    "删除了你的订阅" + recipientLabel(existing),
                    changesOf(UserModifiedEvent.diff("订阅", recipientLabel(existing), "已删除")));
        }
    }

    /** 发布"邮件订阅被管理员修改"站内通知事件（监听器统一过滤本人操作）。 */
    private void publishRecipientModified(Long actorUserId, Long targetUserId, EmailRecipient recipient,
                                           String action, java.util.List<UserModifiedEvent.ChangeItem> changes) {
        eventPublisher.publishEvent(UserModifiedEvent.of(actorUserId, targetUserId,
                UserModifiedEvent.DOMAIN_MAIL_RECIPIENT, recipient.getId(), action, changes));
    }

    /** 订阅字段级 diff：updateForUser 为全量替换语义，各字段直接比对 */
    private java.util.List<UserModifiedEvent.ChangeItem> buildRecipientChanges(EmailRecipient before, EmailRecipient after) {
        java.util.List<UserModifiedEvent.ChangeItem> changes = new java.util.ArrayList<>();
        UserModifiedEvent.ChangeItem item;
        if ((item = UserModifiedEvent.diff("订阅名称", before.getName(), after.getName())) != null) changes.add(item);
        if ((item = UserModifiedEvent.diff("订阅邮箱", before.getEmail(), after.getEmail())) != null) changes.add(item);
        if ((item = UserModifiedEvent.diff("省份", before.getProvince(), after.getProvince())) != null) changes.add(item);
        if ((item = UserModifiedEvent.diff("城市", before.getCity(), after.getCity())) != null) changes.add(item);
        if ((item = UserModifiedEvent.diff("备注", before.getRemark(), after.getRemark())) != null) changes.add(item);
        if ((item = UserModifiedEvent.diff("启用状态", enabledText(before.getEnabled()), enabledText(after.getEnabled()))) != null) changes.add(item);
        return changes;
    }

    private List<UserModifiedEvent.ChangeItem> changesOf(UserModifiedEvent.ChangeItem item) {
        return item == null ? List.of() : List.of(item);
    }

    private String enabledText(Boolean enabled) {
        if (enabled == null) return null;
        return enabled ? "启用" : "停用";
    }

    private String recipientLabel(EmailRecipient recipient) {
        String name = recipient.getName() == null ? "" : recipient.getName();
        String email = recipient.getEmail() == null ? "" : recipient.getEmail();
        return "「" + name + "<" + email + ">」";
    }

    /** 定时任务的系统级更新入口。 */
    public void updateSystem(EmailRecipient recipient) {
        recipientMapper.updateById(recipient);
    }

    private void checkParam(EmailRecipient recipient) {
        if (StrUtil.isBlank(recipient.getName())) {
            throw new RuntimeException("姓名不能为空");
        }
        if (StrUtil.isBlank(recipient.getEmail())) {
            throw new RuntimeException("邮箱不能为空");
        }
        recipient.setName(recipient.getName().trim());
        recipient.setEmail(recipient.getEmail().trim().toLowerCase());
        if (recipient.getName().length() > 64) throw new RuntimeException("姓名不能超过64个字符");
        if (recipient.getEmail().length() > 128 || !EMAIL.matcher(recipient.getEmail()).matches())
            throw new RuntimeException("邮箱格式不正确");
        if (StrUtil.isBlank(recipient.getProvince())) {
            throw new RuntimeException("省份不能为空");
        }
        if (StrUtil.isBlank(recipient.getCity())) {
            throw new RuntimeException("城市不能为空");
        }
        if (recipient.getProvince() != null && recipient.getProvince().length() > 32)
            throw new RuntimeException("省份不能超过32个字符");
        if (recipient.getCity() != null && recipient.getCity().length() > 32)
            throw new RuntimeException("城市不能超过32个字符");
        recipient.setProvince(trimToNull(recipient.getProvince()));
        recipient.setCity(trimToNull(recipient.getCity()));
        recipient.setRemark(trimToNull(recipient.getRemark()));
        if (recipient.getRemark() != null && recipient.getRemark().length() > 255)
            throw new RuntimeException("备注不能超过255个字符");
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
