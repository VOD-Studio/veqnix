package com.lxq.cloud.module.im.controller;

import com.lxq.cloud.module.im.dto.ImFriendRemarkRequest;
import com.lxq.cloud.module.im.dto.ImProfileUpdateRequest;
import com.lxq.cloud.module.im.service.ImPatService;
import com.lxq.cloud.module.im.service.ImUserService;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.cloud.module.im.vo.ImPatVO;
import com.lxq.cloud.module.im.vo.ImUserProfileVO;
import com.lxq.cloud.module.im.vo.ImUserVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.redis.service.RedisService;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 聊天用户接口。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/im/users")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "即时聊天用户", description = "查询并搜索可聊天的平台用户")
public class ImUserController
{
    private final ImUserService userService;

    private final ImPatService patService;
    private final RedisService redis;

    @org.springframework.beans.factory.annotation.Value("${social.qq.portal-origin:}")
    private String portalOrigin;

    @org.springframework.beans.factory.annotation.Value("${social.qq.android-client-id:}")
    private String androidClientId;

    @PostMapping("/{userId}/qq-invite")
    @RequiresLogin
    @Operation(summary = "生成 QQ 上线邀请卡片")
    public R<ImUserService.QqInvite> qqInvite(@PathVariable Long userId)
    {
        return R.ok(userService.qqInvite(SecurityUtils.getUserId(), userId, portalOrigin));
    }

    @PostMapping("/{userId}/qq-invite/recipient")
    @RequiresLogin
    @Operation(summary = "手机 QQ 定向邀请，仅原生客户端使用")
    public ResponseEntity<R<ImUserService.QqRecipient>> qqRecipient(@PathVariable Long userId,
            @RequestHeader("X-QQ-App-Id") String appId, @RequestHeader("X-Invite-From") Long inviter,
            HttpServletRequest request)
    {
        Long from = SecurityUtils.getUserId();
        // Fetch 元数据只用于排除浏览器。授权依据为当前会话、来信记录和双方绑定，不能信任客户端自报的应用号。
        ImUserService.QqRecipient recipient = null;
        String status = "unavailable";
        if (!inviter.equals(from)) return ResponseEntity.status(403).build();
        if (request.getHeader("Sec-Fetch-Mode") == null && request.getHeader("Origin") == null
                && appId.matches("[0-9]{5,20}") && appId.equals(androidClientId))
        {
            status = "limited";
            if (redis.increment("im:qq-invite:" + from, 1, TimeUnit.MINUTES) <= 12)
            {
                recipient = userService.qqRecipient(from, userId, androidClientId);
                status = recipient == null ? "manual" : "directed";
            }
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Invite-Status", status).body(R.ok(recipient));
    }

    @GetMapping
    @RequiresLogin
    @Operation(summary = "分页查询可聊天用户")
    public R<ImPageResult<ImUserVO>> users(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize)
    {
        return R.ok(userService.pageUsers(SecurityUtils.getUserId(), keyword, pageNum, pageSize));
    }

    @GetMapping("/{userId}/profile")
    @RequiresLogin
    @Operation(summary = "查看用户资料卡片")
    public R<ImUserProfileVO> profile(@PathVariable Long userId)
    {
        return R.ok(userService.getProfile(SecurityUtils.getUserId(), userId));
    }

    @GetMapping("/remarks")
    @RequiresLogin
    @Operation(summary = "我的全部好友备注（门户各处展示名映射用）")
    public R<List<ImUserVO>> remarks()
    {
        return R.ok(userService.listFriendRemarks(SecurityUtils.getUserId()));
    }

    @PutMapping("/{userId}/remark")
    @RequiresLogin
    @Operation(summary = "设置好友备注（空字符串恢复好友昵称）")
    public R<ImUserProfileVO> updateRemark(@PathVariable Long userId,
                                            @Valid @RequestBody ImFriendRemarkRequest request)
    {
        return R.ok(userService.updateFriendRemark(SecurityUtils.getUserId(), userId, request));
    }

    @PutMapping("/profile")
    @RequiresLogin
    @Operation(summary = "修改本人资料（个人签名/拍一拍用语）")
    public R<ImUserProfileVO> updateProfile(@Valid @RequestBody ImProfileUpdateRequest request)
    {
        return R.ok(userService.updateMyProfile(SecurityUtils.getUserId(), request));
    }

    /** 拍一拍：groupId（群聊）或 conversationId（单聊）二选一定位会话。 */
    @PostMapping("/{userId}/pat")
    @RequiresLogin
    @Operation(summary = "拍一拍（即时提醒，不落库）")
    public R<ImPatVO> pat(@PathVariable Long userId,
                          @RequestParam(required = false) Long groupId,
                          @RequestParam(required = false) Long conversationId)
    {
        return R.ok(patService.pat(SecurityUtils.getUserId(), userId, groupId, conversationId));
    }
}
