package com.lxq.monomer.web;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import com.lxq.cloud.module.ai.service.AiModelConfigService;
import com.lxq.cloud.module.email.utils.MailUtils;
import com.lxq.cloud.module.email.utils.WeatherUtil;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.core.web.domain.AjaxResult;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.Logical;
import com.lxq.common.security.annotation.RequiresPermissions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 后台「站点与集成配置」连通性测试与能力就绪度端点。
 */
@RestController
@RequestMapping("/system/integration")
public class SiteIntegrationTestController
{
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]{1,64}@[^\\s@]{1,190}\\.[^\\s@]{2,32}$");
    private static final Pattern PLACE = Pattern.compile("^[\\u4e00-\\u9fffA-Za-z ]{1,32}$");

    private final MailUtils mailUtils;
    private final WeatherUtil weatherUtil;
    private final AiModelConfigService aiModelConfigService;

    public SiteIntegrationTestController(MailUtils mailUtils,
                                         WeatherUtil weatherUtil,
                                         AiModelConfigService aiModelConfigService)
    {
        this.mailUtils = mailUtils;
        this.weatherUtil = weatherUtil;
        this.aiModelConfigService = aiModelConfigService;
    }

    public record MailTestRequest(String to)
    {
    }

    public record WeatherTestRequest(String province, String city)
    {
    }

    /** 汇总「模型配置」中各项外部 API / 多模态能力的当前就绪状态，供「站点与集成配置」及「全局机器人」展示（不含任何密钥）。 */
    @RequiresPermissions(value = {"system:integration:query", "ai:bot:query"}, logical = Logical.OR)
    @GetMapping("/capabilities")
    public AjaxResult capabilities()
    {
        Map<String, Object> current = aiModelConfigService.current();
        return AjaxResult.success(current.getOrDefault("extensions", Map.of()));
    }

    @RequiresPermissions("system:integration:test")
    @Log(title = "站点与集成配置测试", businessType = BusinessType.OTHER, isSaveRequestData = false)
    @PostMapping("/test/mail")
    public AjaxResult testMail(@RequestBody(required = false) MailTestRequest request)
    {
        String to = request == null || request.to() == null ? "" : request.to().trim();
        if (!EMAIL.matcher(to).matches())
        {
            throw new ServiceException("请填写有效的测试收件人邮箱");
        }
        String now = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        try
        {
            mailUtils.sendSimpleMail(
                    to,
                    "LXQ 云门户 · SMTP 连通性测试邮件",
                    "这是一封来自「系统管理 → 站点与集成配置」的测试邮件，发送时间：" + now + "。\n收到本邮件说明当前 SMTP 配置工作正常。");
            return AjaxResult.success("测试邮件已发送至 " + to);
        }
        catch (Exception ex)
        {
            String msg = ex.getCause() != null && ex.getCause().getMessage() != null
                    ? ex.getCause().getMessage()
                    : ex.getMessage();
            throw new ServiceException("测试邮件发送失败：" + (msg == null ? "请检查 SMTP 地址、端口与授权码" : msg));
        }
    }

    @RequiresPermissions("system:integration:test")
    @Log(title = "站点与集成配置测试", businessType = BusinessType.OTHER, isSaveRequestData = false)
    @PostMapping("/test/weather")
    public AjaxResult testWeather(@RequestBody(required = false) WeatherTestRequest request)
    {
        String province = request == null || request.province() == null || request.province().isBlank()
                ? "北京" : request.province().trim();
        String city = request == null || request.city() == null || request.city().isBlank()
                ? "北京" : request.city().trim();
        if (!PLACE.matcher(province).matches() || !PLACE.matcher(city).matches())
        {
            throw new ServiceException("省份和城市仅支持中英文名称");
        }
        try
        {
            JSONObject lookup = weatherUtil.selectCityCode(city, province);
            JSONArray locations = lookup.getJSONArray("location");
            if (locations == null || locations.isEmpty())
            {
                throw new ServiceException("未查询到该城市，请检查省份与城市名称");
            }
            JSONObject loc = locations.getJSONObject(0);
            JSONObject weather = weatherUtil.getRealWeather(loc.getStr("id"));
            if (!"200".equals(weather.getStr("code")))
            {
                throw new ServiceException("和风天气接口返回状态异常: " + weather.getStr("code"));
            }
            JSONObject now = weather.getJSONObject("now");
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("location", loc.getStr("adm1", province) + " · " + loc.getStr("name", city));
            summary.put("text", now.getStr("text", ""));
            summary.put("temp", now.getStr("temp", ""));
            summary.put("feelsLike", now.getStr("feelsLike", ""));
            summary.put("humidity", now.getStr("humidity", ""));
            summary.put("obsTime", now.getStr("obsTime", ""));
            return AjaxResult.success("和风天气查询成功", summary);
        }
        catch (ServiceException ex)
        {
            throw ex;
        }
        catch (Exception ex)
        {
            throw new ServiceException("和风天气测试失败：" + ex.getMessage());
        }
    }
}
