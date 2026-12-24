package com.lxq.cloud.module.im.group.vo;

/** 群消息已读人数和仍在群内、可见该消息的接收人数。 */
public record ImGroupReadSummaryVO(Long msgId, int readCount, int recipientCount)
{
}
