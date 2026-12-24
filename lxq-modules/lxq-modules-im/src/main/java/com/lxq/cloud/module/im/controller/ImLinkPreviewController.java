package com.lxq.cloud.module.im.controller;

import com.lxq.cloud.module.im.service.ImLinkPreviewService;
import com.lxq.cloud.module.im.vo.ImLinkPreviewVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 聊天链接解析预览接口。
 *
 * @author lxq
 */
@RestController
@RequestMapping("/api/im")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "即时聊天链接解析", description = "解析聊天消息中的网页链接标题与摘要")
public class ImLinkPreviewController
{
    private final ImLinkPreviewService linkPreviewService;

    @GetMapping("/link-preview")
    @RequiresLogin
    @Operation(summary = "解析聊天链接预览卡片元数据")
    public R<ImLinkPreviewVO> preview(@RequestParam String url, HttpServletRequest request)
    {
        String host = request != null ? request.getHeader("Host") : "";
        return R.ok(linkPreviewService.resolve(url, host));
    }
}
