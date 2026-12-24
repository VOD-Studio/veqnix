package com.lxq.cloud.module.im.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.im.dto.ImTitleGrantRequest;
import com.lxq.cloud.module.im.dto.ImTitleSaveRequest;
import com.lxq.cloud.module.im.entity.ImTitle;
import com.lxq.cloud.module.im.entity.ImUserTitle;
import com.lxq.cloud.module.im.event.ImAppearanceChangedEvent;
import com.lxq.cloud.module.im.mapper.ImTitleMapper;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.cloud.module.im.vo.ImTitleUserVO;
import com.lxq.cloud.module.im.vo.ImTitleVO;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class ImTitleService
{
    private static final Pattern TITLE_CODE_PATTERN = Pattern.compile("[a-z][a-z0-9-]{1,31}");
    private static final int ENABLED = 0;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_KEYWORD_LENGTH = 32;

    private final ImTitleMapper titleMapper;
    private final ImUserMapper userMapper;
    private final ApplicationEventPublisher eventPublisher;

    public List<ImTitleVO> listEnabled()
    {
        return titleMapper.selectEnabled();
    }

    public List<ImTitleVO> listActiveGrants(long userId)
    {
        return titleMapper.selectActiveGrants(List.of(userId)).stream()
                .map(ImUserTitle::toVO)
                .toList();
    }

    public ImPageResult<ImTitleVO> listTitles(String keyword, long pageNum, long pageSize)
    {
        return pageResult(titleMapper.selectTitlePage(page(pageNum, pageSize), normalizeKeyword(keyword)));
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void createTitle(ImTitleSaveRequest request)
    {
        ImTitle title = validateTitle(request.getTitleCode(), request);
        try
        {
            titleMapper.insertTitle(title);
        }
        catch (DuplicateKeyException exception)
        {
            // 主键保留软删除的编码，同时拦截并发创建。
            throw new ServiceException("该头衔编码已被使用", 400);
        }
        if (title.getStatus() == ENABLED)
        {
            eventPublisher.publishEvent(ImAppearanceChangedEvent.forCatalog());
        }
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void updateTitle(String titleCode, ImTitleSaveRequest request)
    {
        if (request.getTitleCode() != null && !request.getTitleCode().equals(titleCode))
        {
            throw new ServiceException("头衔编码不能修改", 400);
        }
        ImTitle title = validateTitle(titleCode, request);
        int previousStatus = requireTitleStatusForUpdate(titleCode);
        titleMapper.updateTitle(title);
        if (previousStatus == ENABLED || title.getStatus() == ENABLED)
        {
            eventPublisher.publishEvent(ImAppearanceChangedEvent.forCatalog());
        }
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void deleteTitle(String titleCode)
    {
        validateTitleCode(titleCode);
        int previousStatus = requireTitleStatusForUpdate(titleCode);
        titleMapper.softDeleteTitle(titleCode);
        titleMapper.deleteGrantsByTitle(titleCode);
        if (previousStatus == ENABLED)
        {
            eventPublisher.publishEvent(ImAppearanceChangedEvent.forCatalog());
        }
    }

    public ImPageResult<ImTitleUserVO> listUsers(String keyword, long pageNum, long pageSize)
    {
        return pageResult(titleMapper.selectUserPage(page(pageNum, pageSize), normalizeKeyword(keyword)));
    }

    public List<ImTitleVO> listUserGrants(long userId)
    {
        requireAvailableUser(userId);
        return titleMapper.selectGrantsForAdmin(userId);
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void grantTitles(long userId, long awardedBy, ImTitleGrantRequest request)
    {
        requireAvailableUser(userId);
        List<String> requestedCodes = request.getTitleCodes();
        if (requestedCodes == null || requestedCodes.isEmpty())
        {
            throw new ServiceException("请选择要授予的头衔", 400);
        }
        Set<String> titleCodes = new TreeSet<>();
        for (String titleCode : requestedCodes)
        {
            validateTitleCode(titleCode);
            titleCodes.add(titleCode);
        }
        if (titleMapper.selectEnabledCodesForUpdate(titleCodes).size() != titleCodes.size())
        {
            throw new ServiceException("所选头衔中含停用或不存在的项目", 400);
        }
        if (titleMapper.insertGrants(userId, titleCodes, awardedBy) > 0)
        {
            eventPublisher.publishEvent(ImAppearanceChangedEvent.forUser(userId));
        }
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void revokeTitle(long userId, String titleCode)
    {
        validateUserId(userId);
        validateTitleCode(titleCode);
        if (titleMapper.deleteGrant(userId, titleCode) > 0)
        {
            eventPublisher.publishEvent(ImAppearanceChangedEvent.forUser(userId));
        }
    }

    private ImTitle validateTitle(String titleCode, ImTitleSaveRequest request)
    {
        validateTitleCode(titleCode);
        String titleName = normalizeText(request.getTitleName());
        String description = normalizeText(request.getDescription());
        String colorKey = request.getColorKey();
        String iconKey = request.getIconKey();
        Integer sortNo = request.getSortNo();
        Integer status = request.getStatus();
        if (titleName.isEmpty() || length(titleName) > 20)
        {
            throw new ServiceException("头衔名称须为 1 至 20 个字符", 400);
        }
        if (colorKey == null || !ImChatAppearanceService.TITLE_COLOR_KEYS.contains(colorKey))
        {
            throw new ServiceException("头衔配色不合法", 400);
        }
        if (iconKey == null || !ImChatAppearanceService.TITLE_ICON_KEYS.contains(iconKey))
        {
            throw new ServiceException("头衔图标不合法", 400);
        }
        if (length(description) > 120)
        {
            throw new ServiceException("头衔描述不能超过 120 个字符", 400);
        }
        if (sortNo == null || sortNo < 0 || sortNo > 9999)
        {
            throw new ServiceException("头衔排序须在 0 至 9999 之间", 400);
        }
        if (status == null || (status != 0 && status != 1))
        {
            throw new ServiceException("头衔状态不合法", 400);
        }
        return new ImTitle(titleCode, titleName, colorKey, iconKey, description, sortNo, status);
    }

    private int requireTitleStatusForUpdate(String titleCode)
    {
        Integer status = titleMapper.selectTitleStatusForUpdate(titleCode);
        if (status == null)
        {
            throw new ServiceException("头衔不存在", 404);
        }
        return status;
    }

    private void validateTitleCode(String titleCode)
    {
        if (titleCode == null || !TITLE_CODE_PATTERN.matcher(titleCode).matches())
        {
            throw new ServiceException("头衔编码须为 2 至 32 位小写字母、数字或连字符，并以字母开头", 400);
        }
    }

    private void requireAvailableUser(long userId)
    {
        validateUserId(userId);
        if (userMapper.selectAvailableUserById(userId) == null)
        {
            throw new ServiceException("用户不存在或已停用", 404);
        }
    }

    private void validateUserId(long userId)
    {
        if (userId <= 0)
        {
            throw new ServiceException("用户 ID 不合法", 400);
        }
    }

    private <T> Page<T> page(long pageNum, long pageSize)
    {
        return new Page<>(Math.max(1, pageNum), Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize)));
    }

    private <T> ImPageResult<T> pageResult(Page<T> page)
    {
        return new ImPageResult<>(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    private String normalizeKeyword(String keyword)
    {
        String value = normalizeText(keyword);
        if (length(value) > MAX_KEYWORD_LENGTH)
        {
            throw new ServiceException("搜索关键词不能超过 32 个字符", 400);
        }
        return value;
    }

    private String normalizeText(String value)
    {
        return value == null ? "" : value.strip();
    }

    private int length(String value)
    {
        return value.codePointCount(0, value.length());
    }
}
