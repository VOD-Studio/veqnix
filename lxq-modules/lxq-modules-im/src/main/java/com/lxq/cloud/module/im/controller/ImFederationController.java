package com.lxq.cloud.module.im.controller;

import java.util.Locale;
import java.util.regex.Pattern;

import com.lxq.cloud.module.im.federation.ImFederationPreferenceService;
import com.lxq.cloud.module.im.federation.ImFederationFailure;
import com.lxq.cloud.module.im.federation.ImFederationPreferenceService.Preferences;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.service.ImFederationControlClient;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.group.vo.ImGroupConversationVO;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiresLogin
@RequiredArgsConstructor
@ConditionalOnProperty(name = "lxq.im.federation.enabled", havingValue = "true")
@RequestMapping("/api/im/federation")
public class ImFederationController
{
    private static final Pattern ADDRESS = Pattern.compile("[A-Za-z0-9._-]{1,64}@[A-Za-z0-9][A-Za-z0-9.-]{0,252}");

    private final ImFederationPreferenceService preferences;
    private final ImFederationStore federation;
    private final ImFederationControlClient control;
    private final ImGroupService groups;

    @GetMapping("/preferences")
    public R<Preferences> preferences()
    {
        return R.ok(preferences.get(SecurityUtils.getUserId()));
    }

    @PutMapping("/preferences")
    public R<Preferences> updatePreferences(@RequestBody PreferenceUpdate request)
    {
        return R.ok(preferences.update(SecurityUtils.getUserId(), request.allowFederatedDm(), request.shareReadReceipts(), request.sharePresence()));
    }

    @PostMapping("/direct-messages")
    public R<ImGroupConversationVO> openDirectMessage(@RequestBody DirectMessageRequest request)
    {
        long userId = SecurityUtils.getUserId();
        String address = request.address() == null ? "" : request.address().strip();
        if (!ADDRESS.matcher(address).matches()) throw new ServiceException("请输入 用户ID@站点域名 格式的联邦地址");
        int separator = address.indexOf('@');
        String domain = address.substring(separator + 1).toLowerCase(Locale.ROOT);
        if (domain.equals(federation.domain())) throw new ServiceException("请选择跨站群中的远端用户");
        address = address.substring(0, separator + 1) + domain;
        Long roomId = federation.findDirectConversation(userId, address);
        if (roomId == null)
        {
            control.requirePeer(domain);
            roomId = control.openDirectMessage(userId, address);
        }
        return R.ok(groups.reopenConversation(userId, roomId));
    }

    public record PreferenceUpdate(Boolean allowFederatedDm, Boolean shareReadReceipts, Boolean sharePresence) {}

    public record DirectMessageRequest(String address) {}

    @PatchMapping("/rooms/{groupId}/messages/{messageId}")
    public R<ImGroupMessageVO> edit(@PathVariable long groupId, @PathVariable long messageId, @RequestBody Edit request)
    {
        return R.ok(federation.editLocal(groupId, messageId, SecurityUtils.getUserId(), request.text()));
    }

    @PutMapping("/rooms/{groupId}/messages/{messageId}/reactions")
    public R<ImGroupMessageVO> react(@PathVariable long groupId, @PathVariable long messageId, @RequestBody Reaction request)
    {
        if (request.active() == null) return R.fail("请选择添加或移除消息回应");
        return R.ok(federation.reactLocal(groupId, messageId, SecurityUtils.getUserId(), request.emoji(), request.active(),
                request.media() == null ? null : request.media().url(), request.media() == null ? null : request.media().alt()));
    }

    @PostMapping("/rooms/{groupId}/messages/{messageId}/card/answer")
    public R<Void> answerCard(@PathVariable long groupId, @PathVariable long messageId, @RequestBody CardAnswer request)
    {
        federation.answerCard(groupId, messageId, SecurityUtils.getUserId(), request.action(), request.values());
        return R.ok();
    }

    @PostMapping("/rooms/{groupId}/messages/{messageId}/card/withdraw")
    public R<Void> withdrawCard(@PathVariable long groupId, @PathVariable long messageId)
    {
        return changeCard(groupId, messageId, "withdraw");
    }

    @PostMapping("/rooms/{groupId}/messages/{messageId}/card/revoke")
    public R<Void> revokeCard(@PathVariable long groupId, @PathVariable long messageId)
    {
        return changeCard(groupId, messageId, "revoke");
    }

    private R<Void> changeCard(long groupId, long messageId, String operation)
    {
        long userId = SecurityUtils.getUserId();
        control.changeCard(federation.cardAddress(groupId, messageId, userId), userId, operation);
        return R.ok();
    }

    public record CardAnswer(String action, java.util.Map<String, Object> values) {}

    @ExceptionHandler(ImFederationFailure.class)
    public R<Void> federationFailed(ImFederationFailure failure)
    {
        return R.fail(failure.getMessage());
    }

    public record Edit(String text) {}

    public record Reaction(String emoji, Boolean active, ReactionMedia media) {}

    public record ReactionMedia(String url, String alt) {}
}
