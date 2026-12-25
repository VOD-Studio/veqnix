package com.lxq.cloud.module.im.group.controller;

import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.federation.ImFederationFailure;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.service.ImFederationControlClient;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.group.vo.ImGroupFederationVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** 现有群聊用户入口，与边车私有适配接口分开。 */
@RestController
@RequiresLogin
@RequiredArgsConstructor
@RequestMapping("/api/im/groups/{groupId}/federation")
public class ImGroupFederationController
{
    private static final Pattern ADDRESS = Pattern.compile("[A-Za-z0-9._-]{1,64}@[A-Za-z0-9][A-Za-z0-9.-]{0,252}");
    private static final int MAX_COMMAND_BOTS = 5;
    private static final Pattern REQUEST_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{7,63}");

    private final ImGroupService groups;
    private final ImFederationControlClient control;
    private final ImFederationStore federation;

    @GetMapping
    public R<ImGroupFederationVO> detail(@PathVariable Long groupId)
    {
        return R.ok(groups.federationDetails(SecurityUtils.getUserId(), groupId));
    }

    @PostMapping
    public R<ImGroupFederationVO> enable(@PathVariable Long groupId)
    {
        Long actor = SecurityUtils.getUserId();
        ImGroupFederationVO state = groups.federationDetails(actor, groupId);
        requireManage(state);
        if (state.role() == null)
        {
            control.enable(groupId, actor);
        }
        return R.ok(groups.federationDetails(actor, groupId));
    }

    @PostMapping("/disable")
    public R<ImGroupFederationVO> disable(@PathVariable Long groupId)
    {
        Long actor = SecurityUtils.getUserId();
        ImGroupFederationVO state = groups.requireFederationOwner(actor, groupId);
        if (state.archived())
        {
            return R.ok(state);
        }
        requireManage(state);
        control.disable(groupId, actor);
        return R.ok(groups.federationDetails(actor, groupId));
    }

    @PostMapping("/invitations")
    public R<Map<String, Object>> invite(@PathVariable Long groupId, @Valid @RequestBody InviteRemote request)
    {
        Long actor = SecurityUtils.getUserId();
        ImGroupFederationVO state = groups.federationDetails(actor, groupId);
        requireManage(state);
        if (!"owner".equals(state.role()))
        {
            throw new ServiceException("请先开启该群的联邦");
        }
        String address = request.address().strip();
        if (!ADDRESS.matcher(address).matches())
        {
            throw new ServiceException("请输入 用户ID@站点域名 格式的联邦地址");
        }
        int separator = address.indexOf('@');
        String domain = address.substring(separator + 1).toLowerCase(Locale.ROOT);
        if (domain.equals(federation.domain()))
        {
            throw new ServiceException("请从群成员列表添加本站用户");
        }
        String requestId = request.requestId();
        if (requestId == null || requestId.isBlank())
        {
            requestId = UUID.randomUUID().toString();
        }
        else if (!REQUEST_ID.matcher(requestId).matches())
        {
            throw new ServiceException("邀请请求编号格式不正确");
        }
        control.requirePeer(domain);
        try
        {
            return R.ok(federation.invite(groupId, actor, address.substring(0, separator + 1) + domain, requestId));
        }
        catch (ImFederationFailure exception)
        {
            throw new ServiceException(exception.getMessage());
        }
    }

    public record BotCommands(Long userId, List<ImFederationControlClient.BotCommand> commands) {}

    /** 本群其他站点机器人的命令，供输入框的 / 菜单使用。没有命令的机器人不返回。 */
    @GetMapping("/bot-commands")
    public R<List<BotCommands>> botCommands(@PathVariable Long groupId)
    {
        // members 会校验当前用户仍在群内。
        return R.ok(groups.members(SecurityUtils.getUserId(), groupId).stream()
                .filter(member -> member.isBot() && member.getFederationId() != null
                        && ImGroupMember.STATUS_ACTIVE.equals(member.getStatus()))
                .limit(MAX_COMMAND_BOTS).parallel()
                .map(member -> new BotCommands(member.getUserId(), control.botCommands(groupId, member.getFederationId())))
                .filter(bot -> !bot.commands().isEmpty()).toList());
    }

    private static void requireManage(ImGroupFederationVO state)
    {
        if (!state.available())
        {
            throw new ServiceException("本站暂未开放群联邦");
        }
        if (!state.canManage())
        {
            throw new ServiceException("仅归属站群主可以管理群联邦");
        }
    }

    @PostMapping("/invitations/{invitationId}/revoke")
    public R<Void> revokeInvite(@PathVariable Long groupId, @PathVariable String invitationId)
    {
        if (!REQUEST_ID.matcher(invitationId).matches()) throw new ServiceException("邀请编号格式不正确");
        try
        {
            federation.revokeInvite(groupId, SecurityUtils.getUserId(), invitationId);
            return R.ok();
        }
        catch (ImFederationFailure exception)
        {
            throw new ServiceException(exception.getMessage());
        }
    }

    public record InviteRemote(@NotBlank @Size(max = 318) String address, @Size(max = 64) String requestId)
    {
    }
}
