package com.lxq.cloud.module.im.notify.vo;

import com.lxq.cloud.module.im.notify.entity.ImNotify;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 站内通知视图（门户铃铛面板与 WS 实时推送共用）。
 *
 * @author lxq
 */
@Data
public class ImNotifyVO
{
    private Long id;

    private String domain;

    private String title;

    private String content;

    private Long relatedId;

    private boolean read;

    private LocalDateTime createTime;

    /** 字段级变更明细（详情展示），无明细为空列表 */
    private List<ImNotifyChangeVO> changes;

    public static ImNotifyVO from(ImNotify notify, List<ImNotifyChangeVO> changes)
    {
        ImNotifyVO view = new ImNotifyVO();
        view.setId(notify.getId());
        view.setDomain(notify.getDomain());
        view.setTitle(notify.getTitle());
        view.setContent(notify.getContent());
        view.setRelatedId(notify.getRelatedId());
        view.setRead(Boolean.TRUE.equals(notify.getReadFlag()));
        view.setCreateTime(notify.getCreateTime());
        view.setChanges(changes == null ? List.of() : changes);
        return view;
    }
}
