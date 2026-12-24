package com.lxq.auth.wechat;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import com.alibaba.fastjson2.JSONObject;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.core.utils.StringUtils;

/**
 * 微信 OAuth 服务端接口客户端（JDK HttpClient，零额外依赖）
 *
 * <p>WEBSITE = 开放平台网站应用扫码登录（snsapi_login，access_token 走 open.weixin.qq.com）；
 * OA = 认证服务号网页授权（snsapi_userinfo，access_token 走 api.weixin.qq.com）。
 * AppSecret 仅存在于后端配置，任何响应/日志不输出。</p>
 *
 * @author lxq
 */
@Component
public class WechatClient
{
    public static final String PLATFORM_WEBSITE = "WEBSITE";
    public static final String PLATFORM_OA = "OA";

    private static final String OPEN_AUTHORIZE_URL = "https://open.weixin.qq.com/connect/qrconnect";
    private static final String OPEN_TOKEN_URL = "https://open.weixin.qq.com/sns/oauth2/access_token";
    private static final String OPEN_USERINFO_URL = "https://open.weixin.qq.com/sns/userinfo";

    private static final String OA_AUTHORIZE_URL = "https://open.weixin.qq.com/connect/oauth2/authorize";
    private static final String OA_TOKEN_URL = "https://api.weixin.qq.com/sns/oauth2/access_token";
    private static final String OA_USERINFO_URL = "https://api.weixin.qq.com/sns/userinfo";

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Autowired
    private WechatProperties properties;

    /** 平台是否已启用（appid/secret 配齐且 enabled=true）。 */
    public boolean isEnabled(String platform)
    {
        WechatProperties.Website website = properties.getWebsite();
        WechatProperties.Oa oa = properties.getOa();
        if (PLATFORM_WEBSITE.equals(platform))
        {
            return website.isEnabled() && StringUtils.isNotEmpty(website.getAppid())
                    && StringUtils.isNotEmpty(website.getSecret());
        }
        if (PLATFORM_OA.equals(platform))
        {
            return oa.isEnabled() && StringUtils.isNotEmpty(oa.getAppid())
                    && StringUtils.isNotEmpty(oa.getSecret());
        }
        return false;
    }

    /** 校验平台可用性，返回该平台的 appid；未启用时抛业务异常。 */
    public String requireAppid(String platform)
    {
        if (PLATFORM_WEBSITE.equals(platform))
        {
            if (!isEnabled(platform))
            {
                throw new ServiceException("微信网站扫码登录未开启");
            }
            return properties.getWebsite().getAppid();
        }
        if (PLATFORM_OA.equals(platform))
        {
            if (!isEnabled(platform))
            {
                throw new ServiceException("微信公众号登录未开启");
            }
            return properties.getOa().getAppid();
        }
        throw new ServiceException("不支持的微信平台");
    }

    /** 构造微信授权跳转地址（整页跳转；redirect_uri 须 URL 编码）。 */
    public String buildAuthorizeUrl(String platform, String redirectUri, String state)
    {
        String appid = requireAppid(platform);
        String encodedRedirect = URLEncoder.encode(redirectUri, StandardCharsets.UTF_8);
        if (PLATFORM_WEBSITE.equals(platform))
        {
            return OPEN_AUTHORIZE_URL + "?appid=" + appid
                    + "&redirect_uri=" + encodedRedirect
                    + "&response_type=code&scope=snsapi_login&state=" + state
                    + "#wechat_redirect";
        }
        return OA_AUTHORIZE_URL + "?appid=" + appid
                + "&redirect_uri=" + encodedRedirect
                + "&response_type=code&scope=snsapi_userinfo&state=" + state
                + "#wechat_redirect";
    }

    /**
     * 后端用 code 换 access_token（code 5 分钟一次性）。
     *
     * @return 含 access_token/openid/unionid 的 JSON
     */
    public JSONObject getAccessToken(String platform, String code)
    {
        String appid = requireAppid(platform);
        String secret = PLATFORM_WEBSITE.equals(platform)
                ? properties.getWebsite().getSecret() : properties.getOa().getSecret();
        String tokenUrl = PLATFORM_WEBSITE.equals(platform) ? OPEN_TOKEN_URL : OA_TOKEN_URL;
        String url = tokenUrl + "?appid=" + appid + "&secret=" + secret
                + "&code=" + URLEncoder.encode(code, StandardCharsets.UTF_8)
                + "&grant_type=authorization_code";
        JSONObject result = getJson(url);
        requireOk(result, "code 换取 access_token");
        return result;
    }

    /**
     * 拉取微信用户信息（昵称/头像/地区等，字段以微信实际返回为准，缺失不补）。
     *
     * @return 微信返回的用户信息 JSON（openid/unionid/nickname/headimgurl/sex/country/province/city/language/privilege）
     */
    public JSONObject getUserInfo(String platform, String accessToken, String openid)
    {
        String userinfoUrl = PLATFORM_WEBSITE.equals(platform) ? OPEN_USERINFO_URL : OA_USERINFO_URL;
        String url = userinfoUrl + "?access_token=" + URLEncoder.encode(accessToken, StandardCharsets.UTF_8)
                + "&openid=" + URLEncoder.encode(openid, StandardCharsets.UTF_8)
                + "&lang=zh_CN";
        JSONObject result = getJson(url);
        requireOk(result, "拉取微信用户信息");
        return result;
    }

    private void requireOk(JSONObject result, String action)
    {
        // 微信错误时返回 errcode/errmsg（成功时两字段缺席或 errcode=0）
        Integer errcode = result.getInteger("errcode");
        if (errcode != null && errcode != 0)
        {
            String errmsg = result.getString("errmsg");
            // 40163=code been used, 40029=invalid code, 42037=code 过期等统一映射为可重试提示
            String friendly = (errcode == 40163 || errcode == 40029 || errcode == 42037)
                    ? "微信授权已失效（code 已使用或过期），请重新发起" : "微信接口调用失败（" + errcode + "）";
            throw new ServiceException(friendly + (StringUtils.isEmpty(errmsg) ? "" : "：" + errmsg));
        }
        if (StringUtils.isEmpty(result.getString("openid")))
        {
            throw new ServiceException(action + "异常：微信未返回 openid");
        }
    }

    private JSONObject getJson(String url)
    {
        try
        {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200)
            {
                throw new ServiceException("微信接口网络异常（HTTP " + response.statusCode() + "）");
            }
            return JSONObject.parseObject(response.body());
        }
        catch (ServiceException e)
        {
            throw e;
        }
        catch (Exception e)
        {
            throw new ServiceException("微信接口请求失败，请稍后重试");
        }
    }
}
