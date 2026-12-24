package com.lxq.cloud.module.im.controller;

import com.lxq.cloud.module.im.dto.ImAppearanceUpdateRequest;
import com.lxq.cloud.module.im.service.ImChatAppearanceService;
import com.lxq.cloud.module.im.service.ImTitleService;
import com.lxq.cloud.module.im.vo.ImAppearancePublicVO;
import com.lxq.cloud.module.im.vo.ImAppearanceVO;
import com.lxq.cloud.module.im.vo.ImTitleVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/im")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "即时聊天外观", description = "查询和设置个人聊天外观")
public class ImAppearanceController
{
    private final ImChatAppearanceService appearanceService;
    private final ImTitleService titleService;

    @GetMapping("/appearance/me")
    @Operation(summary = "查询我的聊天外观")
    public R<ImAppearanceVO> getMine()
    {
        return R.ok(appearanceService.getMine(SecurityUtils.getUserId()));
    }

    @PutMapping("/appearance/me")
    @Operation(summary = "保存我的聊天外观")
    public R<ImAppearanceVO> saveMine(@RequestBody ImAppearanceUpdateRequest request)
    {
        return R.ok(appearanceService.saveMine(SecurityUtils.getUserId(), request));
    }

    @GetMapping("/appearances")
    @Operation(summary = "批量查询公开聊天外观")
    public R<Map<Long, ImAppearancePublicVO>> appearances(@RequestParam(value = "userIds", required = false) String userIds)
    {
        List<Long> parsedIds = new ArrayList<>();
        if (userIds != null)
        {
            for (String id : userIds.split(",", -1))
            {
                try
                {
                    parsedIds.add(Long.parseLong(id.strip()));
                }
                catch (NumberFormatException e)
                {
                    throw new ServiceException("用户 ID 不合法", 400);
                }
            }
        }
        return R.ok(appearanceService.listPublicAppearances(parsedIds));
    }

    @GetMapping("/titles")
    @Operation(summary = "查询启用的头衔")
    public R<List<ImTitleVO>> titles()
    {
        return R.ok(titleService.listEnabled());
    }

    @GetMapping("/titles/mine")
    @Operation(summary = "查询我获得的头衔")
    public R<List<ImTitleVO>> myTitles()
    {
        return R.ok(titleService.listActiveGrants(SecurityUtils.getUserId()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public R<Void> invalidRequestBody()
    {
        return R.fail(400, "外观请求格式不正确");
    }
}
