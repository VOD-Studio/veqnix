package com.lxq.cloud.module.im.notify.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.notify.entity.ImNotify;
import com.lxq.cloud.module.im.notify.mapper.ImNotifyMapper;
import com.lxq.cloud.module.im.notify.vo.ImNotifyChangeVO;
import com.lxq.cloud.module.im.notify.vo.ImNotifyCountVO;
import com.lxq.cloud.module.im.notify.vo.ImNotifyVO;
import com.lxq.cloud.module.im.vo.ImPageResult;
import com.lxq.cloud.module.im.vo.ImUserVO;
import com.lxq.common.core.event.UserModifiedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 站内通知服务（铃铛通知中心）。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ImNotifyService
{
    private static final int MAX_PAGE_SIZE = 50;
    private static final int TITLE_MAX_LENGTH = 64;
    private static final int CONTENT_MAX_LENGTH = 500;
    private static final String FALLBACK_ACTOR_NAME = "平台管理员";

    private final ImNotifyMapper notifyMapper;
    private final ImUserMapper userMapper;
    private final ObjectMapper objectMapper;

    /**
     * 落一条定向提醒。REQUIRES_NEW：本方法多在业务事务 AFTER_COMMIT 回调里被调用，
     * 默认 REQUIRED 会把 insert 挂到已完成提交的事务资源上静默丢失，必须独立开事务提交。
     */
    @Transactional(value = "imTransactionManager", propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public ImNotifyVO create(UserModifiedEvent event)
    {
        ImNotify notify = new ImNotify();
        notify.setUserId(event.targetUserId());
        notify.setDomain(event.domain());
        notify.setRelatedId(event.relatedId());
        notify.setActorUserId(event.actorUserId());
        notify.setReadFlag(false);
        notify.setCreateTime(LocalDateTime.now());

        String actorName = resolveActorName(event.actorUserId(), event.targetUserId());
        String detail = event.detail() == null ? "" : event.detail();
        notify.setTitle(clip(resolveTitle(event.domain()), TITLE_MAX_LENGTH));
        notify.setContent(clip(resolveContent(event.domain()).formatted(actorName, detail), CONTENT_MAX_LENGTH));
        notify.setDetailJson(toChangesJson(event.changes()));

        notifyMapper.insert(notify);
        return ImNotifyVO.from(notify, parseChanges(notify.getDetailJson()));
    }

    public ImNotifyCountVO unreadCount(Long userId)
    {
        Long count = notifyMapper.selectCount(new LambdaQueryWrapper<ImNotify>()
                .eq(ImNotify::getUserId, userId)
                .eq(ImNotify::getReadFlag, false));
        return new ImNotifyCountVO(count == null ? 0 : count.intValue());
    }

    public ImPageResult<ImNotifyVO> page(Long userId, long pageNum, long pageSize)
    {
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        Page<ImNotify> page = notifyMapper.selectPage(new Page<>(safePageNum, safePageSize),
                new LambdaQueryWrapper<ImNotify>()
                        .eq(ImNotify::getUserId, userId)
                        .orderByDesc(ImNotify::getId));

        List<ImNotifyVO> records = page.getRecords().stream()
                .map(item -> ImNotifyVO.from(item, parseChanges(item.getDetailJson())))
                .toList();
        return new ImPageResult<>(records, page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    public boolean markRead(Long userId, Long id)
    {
        return notifyMapper.update(null, new LambdaUpdateWrapper<ImNotify>()
                .eq(ImNotify::getId, id)
                .eq(ImNotify::getUserId, userId)
                .eq(ImNotify::getReadFlag, false)
                .set(ImNotify::getReadFlag, true)) > 0;
    }

    public int markAllRead(Long userId)
    {
        return notifyMapper.update(null, new LambdaUpdateWrapper<ImNotify>()
                .eq(ImNotify::getUserId, userId)
                .eq(ImNotify::getReadFlag, false)
                .set(ImNotify::getReadFlag, true));
    }

    /**
     * 操作人展示名按接收者视角解析：接收者给操作人设置的私有备注优先（门户统一口径），
     * 无备注回退昵称；查不到账号时给兜底名。每条通知只归属一个接收者，落库即定格。
     */
    private String resolveActorName(Long actorUserId, Long viewerUserId)
    {
        if (viewerUserId != null && !viewerUserId.equals(actorUserId))
        {
            String remark = userMapper.selectRawFriendRemark(viewerUserId, actorUserId);
            if (remark != null && !remark.isBlank())
            {
                return remark;
            }
        }
        ImUserVO actor = userMapper.selectAvailableUserById(actorUserId);
        if (actor != null && actor.getNickName() != null && !actor.getNickName().isBlank())
        {
            return actor.getNickName();
        }
        return FALLBACK_ACTOR_NAME;
    }

    private String resolveTitle(String domain)
    {
        return switch (domain == null ? "" : domain)
        {
            case UserModifiedEvent.DOMAIN_USER -> "个人资料变更";
            case UserModifiedEvent.DOMAIN_USER_ROLE -> "角色授权变更";
            case UserModifiedEvent.DOMAIN_USER_PASSWORD -> "密码重置";
            case UserModifiedEvent.DOMAIN_USER_STATUS -> "账号状态变更";
            case UserModifiedEvent.DOMAIN_FORUM_POST -> "帖子变更";
            case UserModifiedEvent.DOMAIN_FORUM_COMMENT -> "评论删除";
            case UserModifiedEvent.DOMAIN_MAIL_CONFIG -> "邮件配置变更";
            case UserModifiedEvent.DOMAIN_MAIL_RECIPIENT -> "订阅变更";
            case UserModifiedEvent.DOMAIN_RESUME -> "简历档案变更";
            case UserModifiedEvent.DOMAIN_IM_GROUP -> "群聊变更";
            case UserModifiedEvent.DOMAIN_GAME -> "游戏对战";
            case UserModifiedEvent.DOMAIN_GAME_INVITE -> "对战邀请";
            case UserModifiedEvent.DOMAIN_DDZ -> "斗地主对局";
            case UserModifiedEvent.DOMAIN_DDZ_INVITE -> "斗地主邀请";
            case UserModifiedEvent.DOMAIN_NMS -> "牛马杀对局";
            case UserModifiedEvent.DOMAIN_NMS_INVITE -> "牛马杀邀请";
            case UserModifiedEvent.DOMAIN_MAHJONG -> "麻将对局";
            case UserModifiedEvent.DOMAIN_MAHJONG_INVITE -> "麻将邀请";
            case UserModifiedEvent.DOMAIN_WEREWOLF -> "狼人杀对局";
            case UserModifiedEvent.DOMAIN_WEREWOLF_INVITE -> "狼人杀邀请";
            default -> "数据变更";
        };
    }

    /** 文案模板：两个占位符依次为操作人昵称、业务细节（细节可为空串）。 */
    private String resolveContent(String domain)
    {
        return switch (domain == null ? "" : domain)
        {
            case UserModifiedEvent.DOMAIN_USER -> "「%s」修改了你的个人资料%s";
            case UserModifiedEvent.DOMAIN_USER_ROLE -> "「%s」调整了你的角色授权%s";
            case UserModifiedEvent.DOMAIN_USER_PASSWORD -> "「%s」重置了你的账号密码，请及时确认";
            case UserModifiedEvent.DOMAIN_USER_STATUS -> "「%s」变更了你的账号状态%s";
            case UserModifiedEvent.DOMAIN_FORUM_POST -> "「%s」%s";
            case UserModifiedEvent.DOMAIN_FORUM_COMMENT -> "「%s」%s";
            case UserModifiedEvent.DOMAIN_MAIL_CONFIG -> "「%s」修改了你的邮件配置%s";
            case UserModifiedEvent.DOMAIN_MAIL_RECIPIENT -> "「%s」%s";
            case UserModifiedEvent.DOMAIN_RESUME -> "「%s」%s";
            case UserModifiedEvent.DOMAIN_IM_GROUP -> "「%s」%s";
            case UserModifiedEvent.DOMAIN_GAME -> "「%s」%s";
            case UserModifiedEvent.DOMAIN_GAME_INVITE -> "「%s」%s";
            case UserModifiedEvent.DOMAIN_DDZ -> "「%s」%s";
            case UserModifiedEvent.DOMAIN_DDZ_INVITE -> "「%s」%s";
            case UserModifiedEvent.DOMAIN_NMS -> "「%s」%s";
            case UserModifiedEvent.DOMAIN_NMS_INVITE -> "「%s」%s";
            case UserModifiedEvent.DOMAIN_MAHJONG -> "「%s」%s";
            case UserModifiedEvent.DOMAIN_MAHJONG_INVITE -> "「%s」%s";
            case UserModifiedEvent.DOMAIN_WEREWOLF -> "「%s」%s";
            case UserModifiedEvent.DOMAIN_WEREWOLF_INVITE -> "「%s」%s";
            default -> "「%s」修改了与你相关的数据%s";
        };
    }

    private String clip(String value, int max)
    {
        return value.length() <= max ? value : value.substring(0, max);
    }

    /** 变更明细序列化：空明细不落库（null），序列化失败降级为不存明细（通知本体不受影响） */
    private String toChangesJson(List<UserModifiedEvent.ChangeItem> changes)
    {
        if (changes == null || changes.isEmpty())
        {
            return null;
        }
        try
        {
            return objectMapper.writeValueAsString(changes);
        }
        catch (Exception exception)
        {
            log.warn("站内通知变更明细序列化失败：{}", exception.getMessage());
            return null;
        }
    }

    /** 变更明细解析：空/脏数据容错返回空列表（对齐论坛附件的容错取舍） */
    private List<ImNotifyChangeVO> parseChanges(String detailJson)
    {
        if (detailJson == null || detailJson.isBlank())
        {
            return List.of();
        }
        try
        {
            return objectMapper.readValue(detailJson, objectMapper.getTypeFactory()
                    .constructCollectionType(List.class, ImNotifyChangeVO.class));
        }
        catch (Exception exception)
        {
            log.warn("站内通知变更明细解析失败：{}", exception.getMessage());
            return List.of();
        }
    }
}
