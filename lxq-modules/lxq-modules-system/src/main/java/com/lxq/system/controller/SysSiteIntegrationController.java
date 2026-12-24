package com.lxq.system.controller;

import com.lxq.common.core.web.controller.BaseController;
import com.lxq.common.core.web.domain.AjaxResult;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.RequiresPermissions;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.service.impl.SiteIntegrationConfigService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 站点与外部集成配置接口（经 ModulePathPrefixConfig 自动加前缀 /system）。
 * <ul>
 *   <li>{@code GET /system/site/public}：匿名只读，仅返回非敏感公开站点展示项。</li>
 *   <li>{@code GET /system/integration/config}：超管查看配置视图，敏感项永不回显明文。</li>
 *   <li>{@code PUT /system/integration/config/{groupCode}}：超管按分组保存配置，审计日志禁录请求体。</li>
 * </ul>
 */
@RestController
public class SysSiteIntegrationController extends BaseController
{
    private final SiteIntegrationConfigService configService;

    public SysSiteIntegrationController(SiteIntegrationConfigService configService)
    {
        this.configService = configService;
    }

    public record SaveGroupRequest(Map<String, String> values, List<String> clearKeys)
    {
    }

    /** 门户匿名只读：返回站点名称、公开源地址、联系邮箱、签名文案等非敏感展示信息。 */
    @GetMapping("/site/public")
    public AjaxResult publicSite()
    {
        return success(configService.getPublicSiteConfig());
    }

    /** 管理端查看当前站点与外部集成配置（密文字段仅返回脱敏掩码与来源状态）。 */
    @RequiresPermissions("system:integration:query")
    @GetMapping("/integration/config")
    public AjaxResult adminView()
    {
        return success(configService.getAdminView());
    }

    /** 管理端按分组保存配置（isSaveRequestData=false 防止任何密钥明文进入 sys_oper_log）。 */
    @RequiresPermissions("system:integration:edit")
    @Log(title = "站点与集成配置", businessType = BusinessType.UPDATE, isSaveRequestData = false, isSaveResponseData = false)
    @PutMapping("/integration/config/{groupCode}")
    public AjaxResult saveGroup(@PathVariable String groupCode, @RequestBody(required = false) SaveGroupRequest body)
    {
        Map<String, String> values = body == null ? Map.of() : body.values();
        List<String> clearKeys = body == null ? List.of() : body.clearKeys();
        return success(configService.saveGroup(groupCode, values, clearKeys, SecurityUtils.getUsername()));
    }
}
