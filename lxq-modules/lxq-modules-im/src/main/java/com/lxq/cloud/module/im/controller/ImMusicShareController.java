package com.lxq.cloud.module.im.controller;

import com.lxq.cloud.module.im.service.ImMusicShareService;
import com.lxq.cloud.module.im.vo.ImMusicShareVO;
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

import java.util.List;

/** 聊天里分享过的歌。 */
@RestController
@RequestMapping("/api/im/music")
@RequiredArgsConstructor
@Tag(name = "IM 歌曲分享", description = "本人单聊和群聊里最近分享过的歌")
public class ImMusicShareController
{
    private final ImMusicShareService shareService;

    @GetMapping("/shares")
    @RequiresLogin
    @Operation(summary = "最近 90 天分享过的歌（最新在前，同一首只出现一次）")
    public R<List<ImMusicShareVO>> shares(@RequestParam(defaultValue = "20") int limit)
    {
        return R.ok(shareService.recent(SecurityUtils.getUserId(), limit));
    }
}
