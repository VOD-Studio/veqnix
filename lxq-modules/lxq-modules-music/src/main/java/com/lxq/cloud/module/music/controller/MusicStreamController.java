package com.lxq.cloud.module.music.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.music.service.MusicStreamService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 签名播放跳转（白名单 /api/music/stream/**：{@code <audio src>} 不带鉴权头，身份由 HMAC 签名承载）。
 *
 * <p>与 kite /player/v1 stream 语义一致：302 到上游 https 直链；试听片段带 X-Kite-Trial；错误为
 * {@code {"error":{"reason","message"}}}；no-store 防止浏览器/CDN 复用其它身份的跳转结果。</p>
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/music/stream")
@Tag(name = "云音乐播放", description = "签名播放链接 302 跳转")
public class MusicStreamController
{
    private final MusicStreamService streamService;

    private final ObjectMapper objectMapper;

    public MusicStreamController(MusicStreamService streamService, ObjectMapper objectMapper)
    {
        this.streamService = streamService;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/{songId}")
    @Operation(summary = "302 跳转到上游播放直链")
    public void stream(@PathVariable String songId,
            @RequestParam(name = "u", defaultValue = "0") long uid,
            @RequestParam(name = "exp", defaultValue = "0") long exp,
            @RequestParam(name = "sig", required = false) String sig,
            @RequestParam(name = "quality", required = false) String quality,
            HttpServletResponse response) throws IOException
    {
        MusicStreamService.StreamResult result = streamService.resolve(songId, uid, exp, sig, quality);
        response.setHeader("Cache-Control", "no-store");
        if (result.url() != null)
        {
            if (result.trial())
            {
                response.setHeader("X-Kite-Trial", "start=" + result.trialStartMs() + "; end=" + result.trialEndMs());
            }
            response.setStatus(HttpServletResponse.SC_FOUND);
            response.setHeader("Location", result.url());
            return;
        }
        response.setStatus(result.status());
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(objectMapper.writeValueAsString(
                Map.of("error", Map.of("reason", result.reason(), "message", result.message()))));
    }
}
