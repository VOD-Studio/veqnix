package com.lxq.cloud.module.im.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.dto.ImAppearanceUpdateRequest;
import com.lxq.cloud.module.im.entity.ImUserAppearance;
import com.lxq.cloud.module.im.entity.ImUserTitle;
import com.lxq.cloud.module.im.event.ImAppearanceChangedEvent;
import com.lxq.cloud.module.im.mapper.ImTitleMapper;
import com.lxq.cloud.module.im.mapper.ImUserAppearanceMapper;
import com.lxq.cloud.module.im.vo.ImAppearancePublicVO;
import com.lxq.cloud.module.im.vo.ImAppearanceVO;
import com.lxq.cloud.module.im.vo.ImTitleVO;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ImChatAppearanceService
{
    public static final Set<String> ALLOWED_AVATAR_FRAMES = Set.of(
            "", "cyberpunk", "xianxia", "ironman", "sakura", "aurora", "flame", "cat", "dog");
    public static final Set<String> ALLOWED_BUBBLE_THEMES = Set.of(
            "", "ink", "paper", "washi", "mint", "sunset", "midnight", "sakura", "ocean", "lavender", "cat", "dog");
    public static final int MAX_EQUIPPED_TITLES = 3;
    public static final int MAX_BATCH_USERS = 50;
    public static final Set<String> TITLE_COLOR_KEYS = Set.of("gold", "violet", "cyan", "rose", "green", "slate");
    public static final Set<String> TITLE_ICON_KEYS = Set.of(
            "star", "sparkles", "shield", "heart", "music", "gamepad", "users", "edit", "message", "moon");

    private static final TypeReference<List<String>> TITLE_CODES_TYPE = new TypeReference<>() {};
    private static final ImAppearancePublicVO DEFAULT_PUBLIC = new ImAppearancePublicVO("", "", List.of());

    private final ImUserAppearanceMapper appearanceMapper;
    private final ImTitleMapper titleMapper;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;

    public ImAppearanceVO getMine(Long userId)
    {
        requireUserId(userId);
        ImUserAppearance appearance = appearanceMapper.selectByUserId(userId);
        if (appearance == null)
        {
            return new ImAppearanceVO("", "", List.of(), List.of(), 0);
        }

        List<String> codes = readTitleCodes(appearance);
        List<ImTitleVO> titles = codes.isEmpty() ? List.of() : resolveTitles(codes,
                indexTitles(titleMapper.selectActiveGrants(List.of(userId))));
        return toMine(appearance, titles, appearance.getRevision());
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImAppearanceVO saveMine(Long userId, ImAppearanceUpdateRequest request)
    {
        requireUserId(userId);
        List<String> codes = validateSelection(request);
        List<ImTitleVO> titles = codes.isEmpty() ? List.of() : resolveTitles(codes,
                indexTitles(titleMapper.selectActiveGrantsForUpdate(userId, codes)));
        if (titles.size() != codes.size())
        {
            throw new ServiceException("只能佩戴已获得且启用的头衔", 400);
        }

        ImUserAppearance selection = new ImUserAppearance();
        selection.setUserId(userId);
        selection.setAvatarFrameId(request.avatarFrameId());
        selection.setBubbleThemeId(request.bubbleThemeId());
        selection.setTitleCodes(writeTitleCodes(codes));
        selection.setRevision(request.revision());
        long nextRevision = selection.getRevision() + 1;

        if (selection.getRevision() == 0)
        {
            appearanceMapper.insertInitial(selection);
        }
        else if (appearanceMapper.updateIfRevisionMatches(selection) == 1)
        {
            eventPublisher.publishEvent(ImAppearanceChangedEvent.forUser(userId));
            return toMine(selection, titles, nextRevision);
        }

        // 当前读可见并发事务刚提交的结果。只接受版本恰好前进一次且选择完全一致的重放。
        ImUserAppearance current = appearanceMapper.selectCurrentByUserId(userId);
        if (current == null || current.getRevision() != nextRevision
                || !selection.getAvatarFrameId().equals(current.getAvatarFrameId())
                || !selection.getBubbleThemeId().equals(current.getBubbleThemeId())
                || !selection.getTitleCodes().equals(current.getTitleCodes()))
        {
            throw new ServiceException("外观已在其他设备修改，请重新加载后再保存", 409);
        }
        eventPublisher.publishEvent(ImAppearanceChangedEvent.forUser(userId));
        return toMine(current, titles, nextRevision);
    }

    public Map<Long, ImAppearancePublicVO> listPublicAppearances(List<Long> userIds)
    {
        if (userIds == null || userIds.isEmpty() || userIds.size() > MAX_BATCH_USERS)
        {
            throw new ServiceException("每次可查询 1 至 50 个用户的外观", 400);
        }
        userIds.forEach(ImChatAppearanceService::requireUserId);
        Set<Long> uniqueUserIds = new LinkedHashSet<>(userIds);
        Map<Long, ImAppearancePublicVO> result = new LinkedHashMap<>();
        uniqueUserIds.forEach(userId -> result.put(userId, DEFAULT_PUBLIC));

        List<ImUserAppearance> appearances = appearanceMapper.selectByUserIds(uniqueUserIds);
        if (appearances.isEmpty())
        {
            return result;
        }

        List<Long> savedUserIds = appearances.stream().map(ImUserAppearance::getUserId).toList();
        Map<Long, Map<String, ImTitleVO>> titlesByUser = new HashMap<>();
        for (ImUserTitle grant : titleMapper.selectActiveGrants(savedUserIds))
        {
            titlesByUser.computeIfAbsent(grant.getUserId(), ignored -> new HashMap<>())
                    .put(grant.getTitleCode(), grant.toVO());
        }
        for (ImUserAppearance appearance : appearances)
        {
            Map<String, ImTitleVO> grants = titlesByUser.getOrDefault(appearance.getUserId(), Map.of());
            List<ImTitleVO> titles = resolveTitles(readTitleCodes(appearance), grants);
            result.put(appearance.getUserId(), new ImAppearancePublicVO(
                    appearance.getAvatarFrameId(), appearance.getBubbleThemeId(), titles));
        }
        return result;
    }

    private static void requireUserId(Long userId)
    {
        if (userId == null || userId <= 0)
        {
            throw new ServiceException("用户 ID 不合法", 400);
        }
    }

    private static List<String> validateSelection(ImAppearanceUpdateRequest request)
    {
        if (request == null || request.revision() == null || request.revision() < 0 || request.revision() == Long.MAX_VALUE)
        {
            throw new ServiceException("外观版本不合法", 400);
        }
        if (request.avatarFrameId() == null || !ALLOWED_AVATAR_FRAMES.contains(request.avatarFrameId()))
        {
            throw new ServiceException("不支持的头像框", 400);
        }
        if (request.bubbleThemeId() == null || !ALLOWED_BUBBLE_THEMES.contains(request.bubbleThemeId()))
        {
            throw new ServiceException("不支持的气泡主题", 400);
        }
        List<String> titleCodes = request.titleCodes();
        if (titleCodes == null || titleCodes.stream().anyMatch(code -> code == null || code.isEmpty() || code.length() > 32))
        {
            throw new ServiceException("头衔编码不合法", 400);
        }
        List<String> codes = titleCodes.stream().distinct().toList();
        if (codes.size() > MAX_EQUIPPED_TITLES)
        {
            throw new ServiceException("最多佩戴 3 枚头衔", 400);
        }
        return codes;
    }

    private List<String> readTitleCodes(ImUserAppearance appearance)
    {
        if (appearance.getTitleCodes() == null)
        {
            return List.of();
        }
        try
        {
            List<String> codes = objectMapper.readValue(appearance.getTitleCodes(), TITLE_CODES_TYPE);
            return codes == null ? List.of() : codes;
        }
        catch (JsonProcessingException e)
        {
            return List.of();
        }
    }

    private String writeTitleCodes(List<String> codes)
    {
        try
        {
            return objectMapper.writeValueAsString(codes);
        }
        catch (JsonProcessingException e)
        {
            throw new ServiceException("外观头衔保存失败", 500);
        }
    }

    private static Map<String, ImTitleVO> indexTitles(List<ImUserTitle> grants)
    {
        return grants.stream().collect(Collectors.toMap(ImUserTitle::getTitleCode, ImUserTitle::toVO));
    }

    private static List<ImTitleVO> resolveTitles(List<String> codes, Map<String, ImTitleVO> grants)
    {
        return codes.stream().filter(Objects::nonNull).distinct().map(grants::get).filter(Objects::nonNull)
                .limit(MAX_EQUIPPED_TITLES).toList();
    }

    private static ImAppearanceVO toMine(ImUserAppearance appearance, List<ImTitleVO> titles, long revision)
    {
        return new ImAppearanceVO(appearance.getAvatarFrameId(), appearance.getBubbleThemeId(),
                titles.stream().map(ImTitleVO::getTitleCode).toList(), titles, revision);
    }
}
