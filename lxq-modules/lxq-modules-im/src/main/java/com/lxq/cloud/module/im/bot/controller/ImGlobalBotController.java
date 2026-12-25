package com.lxq.cloud.module.im.bot.controller;

import com.lxq.cloud.module.im.bot.dto.UpdateBotUserProfileRequest;
import com.lxq.cloud.module.im.bot.dto.UpdateGlobalBotConfigRequest;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotMemoryService;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotService;
import com.lxq.cloud.module.im.bot.vo.GlobalBotAdminConfigVO;
import com.lxq.cloud.module.im.bot.vo.GlobalBotInfoVO;
import com.lxq.cloud.module.im.bot.vo.GlobalBotUserProfileVO;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.common.core.domain.R;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.annotation.RequiresPermissions;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
 * 全站全局机器人公开信息与后台管理接口。
 */
@RestController
@RequestMapping("/api/im/global-bot")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "全局智能机器人", description = "全局机器人身份设定、性格配置、用户风格记忆档案与全量功能开关")
public class ImGlobalBotController
{
    private final ImGlobalBotService globalBotService;
    private final ImGlobalBotMemoryService memoryService;

    @GetMapping("/info")
    @Operation(summary = "查询全局机器人公开信息（门户与 App 客户端使用）")
    public R<GlobalBotInfoVO> info()
    {
        return R.ok(globalBotService.getPublicInfo());
    }

    @GetMapping("/admin/config")
    @RequiresPermissions("ai:bot:query")
    @Operation(summary = "获取全局机器人完整配置与统计")
    public R<GlobalBotAdminConfigVO> getAdminConfig()
    {
        return R.ok(globalBotService.getAdminConfig());
    }

    @PutMapping("/admin/config")
    @RequiresPermissions("ai:bot:edit")
    @Log(title = "全局机器人配置", businessType = BusinessType.UPDATE)
    @Operation(summary = "修改全局机器人身份、性格、人设与风格模仿策略")
    public R<GlobalBotAdminConfigVO> updateAdminConfig(@RequestBody UpdateGlobalBotConfigRequest request)
    {
        return R.ok(globalBotService.updateConfig(SecurityUtils.getUserId(), request));
    }

    @GetMapping("/admin/profiles")
    @RequiresPermissions("ai:bot:query")
    @Operation(summary = "分页查询全站用户性格与说话风格档案")
    public R<ImPageResult<GlobalBotUserProfileVO>> pageProfiles(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "false") boolean onlyProfiled,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "15") long pageSize)
    {
        return R.ok(memoryService.pageProfiles(keyword, onlyProfiled, pageNum, pageSize));
    }

    @GetMapping("/admin/profiles/{userId}")
    @RequiresPermissions("ai:bot:query")
    @Operation(summary = "查询单个用户的性格与说话风格详情")
    public R<GlobalBotUserProfileVO> getProfile(@PathVariable Long userId)
    {
        return R.ok(memoryService.getProfileDetail(userId));
    }

    @PutMapping("/admin/profiles/{userId}")
    @RequiresPermissions("ai:bot:profile:edit")
    @Log(title = "全局机器人用户风格档案", businessType = BusinessType.UPDATE)
    @Operation(summary = "人工编辑或锁定指定用户的性格与说话风格记录")
    public R<GlobalBotUserProfileVO> saveProfile(@PathVariable Long userId,
                                                 @RequestBody UpdateBotUserProfileRequest request)
    {
        return R.ok(memoryService.saveProfile(SecurityUtils.getUserId(), userId, request));
    }

    @PostMapping("/admin/profiles/{userId}/reanalyze")
    @RequiresPermissions("ai:bot:profile:edit")
    @Log(title = "全局机器人用户风格档案", businessType = BusinessType.OTHER)
    @Operation(summary = "基于历史发言样本重新执行 AI 性格与风格提炼")
    public R<GlobalBotUserProfileVO> reanalyzeProfile(@PathVariable Long userId)
    {
        return R.ok(memoryService.reanalyzeProfile(userId));
    }

    @DeleteMapping("/admin/profiles/{userId}")
    @RequiresPermissions("ai:bot:profile:edit")
    @Log(title = "全局机器人用户风格档案", businessType = BusinessType.DELETE)
    @Operation(summary = "清空重置指定用户的风格记忆档案")
    public R<Void> resetProfile(@PathVariable Long userId)
    {
        memoryService.resetProfile(userId);
        return R.ok();
    }
}
