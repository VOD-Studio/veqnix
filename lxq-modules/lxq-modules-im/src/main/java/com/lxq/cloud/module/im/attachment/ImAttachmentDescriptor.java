package com.lxq.cloud.module.im.attachment;

/** 可写入消息或返回给附件上传者的公开元数据。 */
public record ImAttachmentDescriptor(String attachmentId, String name, long size, String mediaType)
{
}
