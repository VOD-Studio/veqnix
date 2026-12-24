package com.lxq.common.core.event;

import java.util.List;

/**
 * 用户数据被他人修改事件（站内通知埋点）。
 *
 * <p>各业务模块（system/forum/email/resume）在修改成功分支发布本事件；
 * im 模块 NotifyEventListener 在事务提交后消费：落 im_notify 表并经 WS 实时推送。
 * 监听器统一过滤 actor==null（内部/定时/自助调用）与 actor==target（本人路径），业务侧无需重复判断。</p>
 *
 * <p>注意：本事件仅单体分支生效（监听器在 im 模块内，微服务分支无消费者，功能静默降级）。</p>
 *
 * @param actorUserId 操作人用户ID（SecurityUtils.getUserId()）
 * @param targetUserId 被修改用户ID（通知接收者）
 * @param domain 业务域常量（见本类 DOMAIN_* ）
 * @param relatedId 关联业务ID（帖子/评论/简历等，可空）
 * @param detail 业务片段（角色名/帖子标题/启停状态等，用于拼通知文案）
 * @param changes 字段级变更明细（旧值→新值，供通知详情展示；可为空列表）
 * @author lxq
 */
public record UserModifiedEvent(Long actorUserId, Long targetUserId, String domain, Long relatedId,
        String detail, List<ChangeItem> changes)
{
    /** 个人资料（后台编辑 / AI 助手跨用户改资料 / 导入更新） */
    public static final String DOMAIN_USER = "user";

    /** 角色授权调整 */
    public static final String DOMAIN_USER_ROLE = "user-role";

    /** 密码被管理员重置 */
    public static final String DOMAIN_USER_PASSWORD = "user-password";

    /** 账号停用/启用 */
    public static final String DOMAIN_USER_STATUS = "user-status";

    /** 帖子被管理员编辑/删除 */
    public static final String DOMAIN_FORUM_POST = "forum-post";

    /** 评论/回复被他人删除 */
    public static final String DOMAIN_FORUM_COMMENT = "forum-comment";

    /** 邮件配置被管理员修改 */
    public static final String DOMAIN_MAIL_CONFIG = "mail-config";

    /** 邮件订阅收件人被管理员修改/删除 */
    public static final String DOMAIN_MAIL_RECIPIENT = "mail-recipient";

    /** 简历档案被修改（AI 助手 / HR 补录） */
    public static final String DOMAIN_RESUME = "resume";

    /** 群聊成员关系/存续变更（被拉入/被移出/被设管理员/群解散/群主转让） */
    public static final String DOMAIN_IM_GROUP = "im-group";

    /** 游戏对战（对局结束通知，relatedId=roomId，铃铛点击跳房间） */
    public static final String DOMAIN_GAME = "game";

    /** 游戏对战邀请（relatedId=inviteId，铃铛点击跳游戏大厅处理邀请） */
    public static final String DOMAIN_GAME_INVITE = "game-invite";

    /** 斗地主对局（relatedId=ddz房间ID，铃铛点击跳斗地主房间；开局/结束/邀请处理结果） */
    public static final String DOMAIN_DDZ = "ddz";

    /** 斗地主对战邀请（relatedId=inviteId，铃铛点击跳斗地主大厅 ?invite= 处理） */
    public static final String DOMAIN_DDZ_INVITE = "ddz-invite";

    /** 牛马杀对局（relatedId=nms房间ID，铃铛点击跳牛马杀房间；开局/结束/邀请处理结果） */
    public static final String DOMAIN_NMS = "nms";

    /** 牛马杀对战邀请（relatedId=inviteId，铃铛点击跳牛马杀大厅 ?invite= 处理） */
    public static final String DOMAIN_NMS_INVITE = "nms-invite";

    /** 红中麻将对局（relatedId=mahjong房间ID，铃铛点击跳麻将房间；结束/邀请处理结果/流局） */
    public static final String DOMAIN_MAHJONG = "mahjong";

    /** 红中麻将对战邀请（relatedId=inviteId，铃铛点击跳麻将大厅 ?invite= 处理） */
    public static final String DOMAIN_MAHJONG_INVITE = "mahjong-invite";

    /** 狼人杀对局（relatedId=werewolf房间ID，铃铛点击跳狼人杀房间；结束/邀请处理结果/流局） */
    public static final String DOMAIN_WEREWOLF = "werewolf";

    /** 狼人杀对战邀请（relatedId=inviteId，铃铛点击跳狼人杀大厅 ?invite= 处理） */
    public static final String DOMAIN_WEREWOLF_INVITE = "werewolf-invite";

    /** 明细值的最大展示长度（超长截断，正文/经历类长文本不整段入库） */
    private static final int VALUE_MAX = 160;

    /**
     * 单字段变更明细：label 为字段中文名，值为脱敏/截断后的展示文本（非原始值）。
     */
    public record ChangeItem(String label, String oldValue, String newValue)
    {
    }

    public static UserModifiedEvent of(Long actorUserId, Long targetUserId, String domain, Long relatedId, String detail)
    {
        return new UserModifiedEvent(actorUserId, targetUserId, domain, relatedId, detail, List.of());
    }

    public static UserModifiedEvent of(Long actorUserId, Long targetUserId, String domain, Long relatedId,
            String detail, List<ChangeItem> changes)
    {
        return new UserModifiedEvent(actorUserId, targetUserId, domain, relatedId, detail,
                changes == null ? List.of() : changes);
    }

    /**
     * 字段级 diff：值未变化返回 null（调用方 Objects::nonNull 过滤），
     * null/空白值统一显示为"空"，超长文本截断加省略号。禁止把密码等敏感原文传入。
     */
    public static ChangeItem diff(String label, Object oldValue, Object newValue)
    {
        String oldText = display(oldValue);
        String newText = display(newValue);
        return oldText.equals(newText) ? null : new ChangeItem(label, oldText, newText);
    }

    private static String display(Object value)
    {
        if (value == null)
        {
            return "空";
        }
        String text = String.valueOf(value).strip();
        if (text.isEmpty())
        {
            return "空";
        }
        return text.length() > VALUE_MAX ? text.substring(0, VALUE_MAX) + "…" : text;
    }
}
