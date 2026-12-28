package com.lxq.cloud.module.im.bot.controller;

import com.lxq.cloud.module.im.bot.dto.SaveGroupOverrideRequest;
import com.lxq.cloud.module.im.bot.dto.SaveKeywordGroupRequest;
import com.lxq.cloud.module.im.bot.dto.SimulateTriggerRequest;
import com.lxq.cloud.module.im.bot.dto.UpdateBotUserProfileRequest;
import com.lxq.cloud.module.im.bot.dto.UpdateGlobalBotConfigRequest;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotMemoryService;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotService;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotTriggerService;
import com.lxq.cloud.module.im.bot.vo.GlobalBotAdminConfigVO;
import com.lxq.cloud.module.im.bot.vo.GlobalBotGroupOverrideVO;
import com.lxq.cloud.module.im.bot.vo.GlobalBotInfoVO;
import com.lxq.cloud.module.im.bot.vo.GlobalBotKeywordGroupVO;
import com.lxq.cloud.module.im.bot.vo.GlobalBotLogVO;
import com.lxq.cloud.module.im.bot.vo.GlobalBotSimulateResultVO;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 全站全局机器人公开信息、后台控制台与 App 管理员控制接口。
 */
@RestController
@RequestMapping("/api/im/global-bot")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "全局智能机器人", description = "全局机器人身份设定、触发规则、关键词分组、群例外、频控、模拟测试与日志")
public class ImGlobalBotController
{
    private final ImGlobalBotService globalBotService;
    private final ImGlobalBotMemoryService memoryService;
    private final ImGlobalBotTriggerService triggerService;

    @GetMapping("/info")
    @Operation(summary = "查询全局机器人公开信息（门户与 App 客户端使用）")
    public R<GlobalBotInfoVO> info()
    {
        return R.ok(globalBotService.getPublicInfo());
    }

    @GetMapping("/admin/config")
    @RequiresPermissions("ai:bot:query")
    @Operation(summary = "获取全局机器人完整配置、触发策略与统计")
    public R<GlobalBotAdminConfigVO> getAdminConfig()
    {
        return R.ok(globalBotService.getAdminConfig());
    }

    @PutMapping("/admin/config")
    @RequiresPermissions("ai:bot:edit")
    @Log(title = "全局机器人配置", businessType = BusinessType.UPDATE)
    @Operation(summary = "修改全局机器人身份、性格、人设、模仿策略或触发频控规则")
    public R<GlobalBotAdminConfigVO> updateAdminConfig(@RequestBody UpdateGlobalBotConfigRequest request)
    {
        Long uid = SecurityUtils.getUserId();
        GlobalBotAdminConfigVO updated = globalBotService.updateConfig(uid, request);
        triggerService.recordConfigChange(uid, currentOperatorName(), summarizeConfigChange(request));
        return R.ok(updated);
    }

    @PutMapping("/admin/features")
    @RequiresPermissions("ai:bot:edit")
    @Log(title = "全局机器人功能开关", businessType = BusinessType.UPDATE)
    @Operation(summary = "保存全局机器人与群机器人全量功能开关（AI 管理员与超级管理员均可用）")
    public R<GlobalBotAdminConfigVO> updateFeatureToggles(@RequestBody Map<String, Boolean> toggles)
    {
        Long uid = SecurityUtils.getUserId();
        String operator = currentOperatorName();
        GlobalBotAdminConfigVO updated = globalBotService.updateFeatureToggles(toggles, operator);
        triggerService.recordConfigChange(uid, operator, "更新全局机器人功能开关（共 " + (toggles == null ? 0 : toggles.size()) + " 项）");
        return R.ok(updated);
    }

    // ---- 关键词分组管理 ----

    @GetMapping("/admin/keyword-groups")
    @RequiresPermissions("ai:bot:query")
    @Operation(summary = "查询全部关键词触发分组")
    public R<List<GlobalBotKeywordGroupVO>> listKeywordGroups()
    {
        return R.ok(triggerService.listKeywordGroups());
    }

    @PostMapping("/admin/keyword-groups")
    @RequiresPermissions("ai:bot:edit")
    @Log(title = "全局机器人关键词组", businessType = BusinessType.INSERT)
    @Operation(summary = "新增关键词触发分组")
    public R<GlobalBotKeywordGroupVO> createKeywordGroup(@RequestBody SaveKeywordGroupRequest request)
    {
        return R.ok(triggerService.createKeywordGroup(SecurityUtils.getUserId(), currentOperatorName(), request));
    }

    @PutMapping("/admin/keyword-groups/{id}")
    @RequiresPermissions("ai:bot:edit")
    @Log(title = "全局机器人关键词组", businessType = BusinessType.UPDATE)
    @Operation(summary = "编辑或启停关键词触发分组")
    public R<GlobalBotKeywordGroupVO> updateKeywordGroup(@PathVariable Long id,
                                                         @RequestBody SaveKeywordGroupRequest request)
    {
        return R.ok(triggerService.updateKeywordGroup(SecurityUtils.getUserId(), currentOperatorName(), id, request));
    }

    @DeleteMapping("/admin/keyword-groups/{id}")
    @RequiresPermissions("ai:bot:edit")
    @Log(title = "全局机器人关键词组", businessType = BusinessType.DELETE)
    @Operation(summary = "删除关键词触发分组")
    public R<Void> deleteKeywordGroup(@PathVariable Long id)
    {
        triggerService.deleteKeywordGroup(SecurityUtils.getUserId(), currentOperatorName(), id);
        return R.ok();
    }

    // ---- 群级例外（禁用群 / 降频群） ----

    @GetMapping("/admin/group-overrides")
    @RequiresPermissions("ai:bot:query")
    @Operation(summary = "查询群级例外名单（禁用或单独降频的群）")
    public R<List<GlobalBotGroupOverrideVO>> listGroupOverrides()
    {
        return R.ok(triggerService.listGroupOverrides());
    }

    @GetMapping("/admin/groups/search")
    @RequiresPermissions("ai:bot:query")
    @Operation(summary = "按群名搜索全站群聊（用于添加禁用或降频群）")
    public R<List<GlobalBotGroupOverrideVO>> searchGroups(@RequestParam(required = false) String keyword)
    {
        return R.ok(triggerService.searchCandidateGroups(keyword));
    }

    @PutMapping("/admin/group-overrides")
    @RequiresPermissions("ai:bot:edit")
    @Log(title = "全局机器人群级例外", businessType = BusinessType.UPDATE)
    @Operation(summary = "新增或更新群级例外（禁用/降频）")
    public R<GlobalBotGroupOverrideVO> saveGroupOverride(@RequestBody SaveGroupOverrideRequest request)
    {
        return R.ok(triggerService.saveGroupOverride(SecurityUtils.getUserId(), currentOperatorName(), request));
    }

    @DeleteMapping("/admin/group-overrides/{groupId}")
    @RequiresPermissions("ai:bot:edit")
    @Log(title = "全局机器人群级例外", businessType = BusinessType.DELETE)
    @Operation(summary = "移除群级例外，恢复默认覆盖全部群策略")
    public R<Void> deleteGroupOverride(@PathVariable Long groupId)
    {
        triggerService.deleteGroupOverride(SecurityUtils.getUserId(), currentOperatorName(), groupId);
        return R.ok();
    }

    // ---- 实时触发模拟测试（不发消息、不写日志） ----

    @PostMapping("/admin/simulate")
    @RequiresPermissions("ai:bot:query")
    @Operation(summary = "模拟测试一条群聊消息是否会触发回复及判定理由（不写日志）")
    public R<GlobalBotSimulateResultVO> simulate(@RequestBody SimulateTriggerRequest request)
    {
        return R.ok(triggerService.simulate(request));
    }

    // ---- 实际回复与配置变更日志（不含未触发静默消息） ----

    @GetMapping("/admin/logs")
    @RequiresPermissions("ai:bot:query")
    @Operation(summary = "分页查询实际回复记录与管理员配置变更日志")
    public R<ImPageResult<GlobalBotLogVO>> pageLogs(
            @RequestParam(required = false) String logType,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "15") long pageSize)
    {
        return R.ok(triggerService.pageLogs(logType, pageNum, pageSize));
    }

    @PutMapping("/admin/logs/{id}/feedback")
    @RequiresPermissions("ai:bot:edit")
    @Operation(summary = "标记某条实际回复的用户反馈（helpful / unwanted）")
    public R<Void> markLogFeedback(@PathVariable Long id, @RequestBody Map<String, String> body)
    {
        triggerService.markReplyFeedback(id, body == null ? "" : body.get("feedback"));
        return R.ok();
    }

    // ---- 用户性格与说话风格档案 ----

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

    private static String currentOperatorName()
    {
        String name = SecurityUtils.getUsername();
        return name == null || name.isBlank() ? "管理员" : name;
    }

    private static String summarizeConfigChange(UpdateGlobalBotConfigRequest req)
    {
        if (req == null) return "更新全局机器人配置";
        List<String> parts = new ArrayList<>();
        if (req.getBotName() != null || req.getPersonaPrompt() != null || req.getPersonality() != null)
        {
            parts.add("身份与人设");
        }
        if (req.getTriggerMode() != null)
        {
            String label = switch (req.getTriggerMode())
            {
                case "explicit" -> "仅响应明确调用";
                case "active" -> "高活跃参与讨论";
                default -> "调用 + AI 话题主动判断";
            };
            parts.add("接话模式→" + label);
        }
        if (req.getAllowAiOpinion() != null)
        {
            parts.add((req.getAllowAiOpinion() ? "开启" : "关闭") + "AI 话题主动发表观点");
        }
        if (req.getAutoSummaryEnabled() != null)
        {
            parts.add((req.getAutoSummaryEnabled() ? "开启" : "关闭") + "主动总结群聊");
        }
        if (req.getGroupCooldownSeconds() != null)
        {
            parts.add("单群冷却→" + (req.getGroupCooldownSeconds() <= 0 ? "无限制" : req.getGroupCooldownSeconds() + "秒"));
        }
        if (req.getGroupWindowMaxReplies() != null)
        {
            parts.add("10分钟上限→" + (req.getGroupWindowMaxReplies() <= 0 ? "无限制" : req.getGroupWindowMaxReplies() + "次"));
        }
        if (req.getQuietHoursEnabled() != null || req.getQuietHoursStart() != null || req.getQuietHoursEnd() != null)
        {
            parts.add("更新免打扰设置");
        }
        return parts.isEmpty() ? "更新全局机器人配置" : "调整 " + String.join("、", parts);
    }
}
