package com.lxq.cloud.module.im.attachment;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("im_attachment")
public class ImAttachment
{
    @TableId(type = IdType.INPUT)
    private String id;
    private Long ownerId;
    private String fileName;
    private Long sizeBytes;
    private String mediaType;
    private Long directMessageId;
    private Long groupMessageId;
    private LocalDateTime createdAt;

    ImAttachmentDescriptor descriptor()
    {
        return new ImAttachmentDescriptor(id, fileName, sizeBytes, mediaType);
    }
}
