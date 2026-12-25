package com.lxq.cloud.module.im.controller;

import com.lxq.cloud.module.im.service.ImMessageSearchService;
import com.lxq.cloud.module.im.vo.ImSearchPageVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 跨会话的消息搜索，单个会话内的搜索见各消息接口。 */
@RestController
@RequestMapping("/api/im/messages/search")
@RequiredArgsConstructor
@Tag(name = "IM 消息搜索", description = "一次搜索本人全部单聊和群聊")
public class ImMessageSearchController
{
    private final ImMessageSearchService searchService;

    @GetMapping("/global")
    @RequiresLogin
    @Operation(summary = "搜索本人全部单聊和群聊的消息（最新在前，用 nextCursor 翻页）")
    public R<ImSearchPageVO> search(
            @RequestParam String keyword,
            @RequestParam(required = false) String before,
            @RequestParam(defaultValue = "20") int pageSize)
    {
        return R.ok(searchService.search(SecurityUtils.getUserId(), keyword, pageSize, before));
    }
}
