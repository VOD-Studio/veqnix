package com.lxq.common.core.event;

import java.nio.file.Path;

/** 业务模块直接写入公开图片后通知文件服务。只传路径，避免异步任务持有原图字节。 */
public record PublicImageStored(Path source) {}
