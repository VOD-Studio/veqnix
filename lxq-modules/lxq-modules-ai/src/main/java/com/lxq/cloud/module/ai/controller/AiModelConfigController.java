package com.lxq.cloud.module.ai.controller;

import com.lxq.common.core.domain.R;
import com.lxq.common.core.web.controller.BaseController;
import com.lxq.common.core.web.page.TableDataInfo;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.InnerAuth;
import com.lxq.common.security.annotation.RequiresPermissions;
import com.lxq.cloud.module.ai.entity.AiModelConfig;
import com.lxq.cloud.module.ai.service.AiModelConfigService;
import com.lxq.cloud.module.ai.service.AiModelManager;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import java.util.HashMap;
import java.util.Map;

/**
 * AI 模型配置管理（多服务商 OpenAI 兼容端点，同类型互斥启用：chat 文本 / vision 视觉各一个）
 *
 * @author lxq
 */
@RestController
@RequestMapping("/model")
public class AiModelConfigController extends BaseController
{
    private final AiModelConfigService modelConfigService;
    private final AiModelManager modelManager;

    public AiModelConfigController(AiModelConfigService modelConfigService, AiModelManager modelManager)
    {
        this.modelConfigService = modelConfigService;
        this.modelManager = modelManager;
    }

    @RequiresPermissions("ai:model:list")
    @GetMapping("/list")
    public TableDataInfo list(@RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
                              @RequestParam(value = "pageSize", defaultValue = "20") int pageSize,
                              @RequestParam(value = "modelName", required = false) String modelName,
                              @RequestParam(value = "provider", required = false) String provider,
                              @RequestParam(value = "status", required = false) String status,
                              @RequestParam(value = "modelType", required = false) String modelType)
    {
        Page<AiModelConfig> page = modelConfigService.page(pageNum, pageSize, modelName, provider, status, modelType);
        TableDataInfo table = new TableDataInfo();
        table.setRows(page.getRecords());
        table.setTotal(page.getTotal());
        return table;
    }

    /** 当前生效模型（前端横幅）：无启用行时 model 为空、source=NACOS兜底 */
    @RequiresPermissions("ai:model:list")
    @GetMapping("/current")
    public R current()
    {
        return R.ok(modelConfigService.current());
    }

    @RequiresPermissions("ai:model:query")
    @GetMapping("/{id}")
    public R get(@PathVariable("id") Long id)
    {
        return R.ok(modelConfigService.getById(id));
    }

    @RequiresPermissions("ai:model:add")
    @Log(title = "AI-模型配置", businessType = BusinessType.INSERT, isSaveRequestData = false, isSaveResponseData = false)
    @PostMapping
    public R add(@RequestBody AiModelConfig entity)
    {
        modelConfigService.add(entity);
        return R.ok();
    }

    @RequiresPermissions("ai:model:edit")
    @Log(title = "AI-模型配置", businessType = BusinessType.UPDATE, isSaveRequestData = false, isSaveResponseData = false)
    @PutMapping
    public R edit(@RequestBody AiModelConfig entity)
    {
        modelConfigService.update(entity);
        return R.ok();
    }

    /** 互斥启用：启用本模型，其余自动停用 */
    @RequiresPermissions("ai:model:status")
    @Log(title = "AI-模型配置-启用", businessType = BusinessType.UPDATE)
    @PutMapping("/enable/{id}")
    public R enable(@PathVariable("id") Long id)
    {
        modelConfigService.enable(id);
        return R.ok();
    }

    /** 停用：停用后回退 Nacos 兜底配置 */
    @RequiresPermissions("ai:model:status")
    @Log(title = "AI-模型配置-停用", businessType = BusinessType.UPDATE)
    @PutMapping("/disable/{id}")
    public R disable(@PathVariable("id") Long id)
    {
        modelConfigService.disable(id);
        return R.ok();
    }

    @RequiresPermissions("ai:model:remove")
    @Log(title = "AI-模型配置", businessType = BusinessType.DELETE)
    @DeleteMapping("/{id}")
    public R remove(@PathVariable("id") Long id)
    {
        modelConfigService.delete(id);
        return R.ok();
    }

    @RequiresPermissions("ai:model:test")
    @PostMapping("/test-bot")
    public R testBot()
    {
        return R.ok(modelManager.botChat().test());
    }

    /** 测试连接：按表单（或已有配置）真实调用一次，返回耗时与回复 */
    @RequiresPermissions("ai:model:test")
    @Log(title = "AI-模型配置-测试连接", businessType = BusinessType.OTHER, isSaveRequestData = false, isSaveResponseData = false)
    @PostMapping("/test")
    public R test(@RequestBody AiModelConfig entity)
    {
        return R.ok(modelConfigService.test(entity));
    }

    /**
     * 当前启用模型完整配置（含密钥明文，内部接口）。
     * 供需要自行组装模型调用的特殊场景经 Feign 拉取；常规场景应改用
     * lxq-api-ai 的 RemoteAiChatService（/chat/inner 直调，调用方零模型依赖）。
     * 无启用行时返回失败。
     */
    @InnerAuth
    @GetMapping("/inner/active")
    public R<Map<String, Object>> innerActive()
    {
        AiModelConfig row = modelManager.activeRow();
        if (row == null)
        {
            return R.fail("平台未配置启用的模型");
        }
        Map<String, Object> config = new HashMap<>();
        config.put("modelName", row.getModelName());
        config.put("provider", row.getProvider());
        config.put("baseUrl", row.getBaseUrl());
        config.put("apiKey", row.getApiKey());
        config.put("modelCode", row.getModelCode());
        config.put("temperature", row.getTemperature());
        config.put("maxTokens", row.getMaxTokens());
        config.put("topP", row.getTopP());
        return R.ok(config);
    }
}
