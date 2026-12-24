package com.lxq.cloud.module.im.collab.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

/** 群任务清单项，名字优先取群昵称。 */
@Data
public class ImGroupTaskItemVO
{
    private Long itemId;

    private String content;

    /** 负责人，空为任何人都可以完成 */
    private Long assigneeId;

    private String assigneeName;

    private boolean done;

    private Long doneBy;

    private String doneByName;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private LocalDateTime doneTime;
}
