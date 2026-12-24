package com.lxq.cloud.module.im.controller;

import com.lxq.cloud.module.im.dto.ImTitleGrantRequest;
import com.lxq.cloud.module.im.dto.ImTitleSaveRequest;
import com.lxq.cloud.module.im.service.ImTitleService;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.cloud.module.im.vo.ImTitleUserVO;
import com.lxq.cloud.module.im.vo.ImTitleVO;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.annotation.RequiresPermissions;
import com.lxq.common.security.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;

@RestController
@RequestMapping("/api/im/monitor/titles")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "IM 头衔管理")
public class ImTitleAdminController
{
    private final ImTitleService titleService;

    @GetMapping
    @RequiresPermissions("im:title:list")
    public R<ImPageResult<ImTitleVO>> listTitles(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "10") long pageSize)
    {
        return R.ok(titleService.listTitles(keyword, pageNum, pageSize));
    }

    @PostMapping
    @RequiresPermissions("im:title:add")
    public R<Void> createTitle(@RequestBody ImTitleSaveRequest request)
    {
        titleService.createTitle(request);
        return R.ok();
    }

    @PutMapping("/{titleCode}")
    @RequiresPermissions("im:title:edit")
    public R<Void> updateTitle(@PathVariable String titleCode, @RequestBody ImTitleSaveRequest request)
    {
        titleService.updateTitle(titleCode, request);
        return R.ok();
    }

    @DeleteMapping("/{titleCode}")
    @RequiresPermissions("im:title:remove")
    public R<Void> deleteTitle(@PathVariable String titleCode)
    {
        titleService.deleteTitle(titleCode);
        return R.ok();
    }

    @GetMapping("/users")
    @RequiresPermissions("im:title:grant")
    public R<ImPageResult<ImTitleUserVO>> listUsers(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "12") long pageSize)
    {
        return R.ok(titleService.listUsers(keyword, pageNum, pageSize));
    }

    @GetMapping("/{userId}/grants")
    @RequiresPermissions("im:title:grant")
    public R<List<ImTitleVO>> listGrants(@PathVariable long userId)
    {
        return R.ok(titleService.listUserGrants(userId));
    }

    @PutMapping("/{userId}/grants")
    @RequiresPermissions("im:title:grant")
    public R<Void> grantTitles(@PathVariable long userId, @RequestBody ImTitleGrantRequest request)
    {
        titleService.grantTitles(userId, SecurityUtils.getUserId(), request);
        return R.ok();
    }

    @DeleteMapping("/{userId}/grants/{titleCode}")
    @RequiresPermissions("im:title:grant")
    public R<Void> revokeTitle(@PathVariable long userId, @PathVariable String titleCode)
    {
        titleService.revokeTitle(userId, titleCode);
        return R.ok();
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public R<Void> invalidRequest()
    {
        return R.fail(400, "头衔管理请求格式不正确");
    }
}
