package com.lxq.cloud.module.forum.service;

import com.lxq.cloud.module.forum.vo.ForumAttachment;
import com.lxq.common.core.exception.ServiceException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 附件入参校验（url 必须为 /statics/ 相对路径，IM MEDIA_CONTENT_PATTERN 同款思路）。
 *
 * <p>上限与平台 /file/upload 保持一致：单文件 50MB（FileUploadUtils.DEFAULT_MAX_SIZE 硬编码）。
 * 视频仅放行浏览器可直接播放的 mp4/webm（服务端白名单虽含 avi/rmvb，但浏览器无解码器）。
 *
 * @author lxq
 */
@Component
public class ForumAttachmentValidator
{
    /** 与 FileUploadUtils.DEFAULT_MAX_SIZE 一致 */
    public static final long MAX_ATTACHMENT_BYTES = 50L * 1024 * 1024;

    public static final int POST_MAX_IMAGES = 9;
    public static final int POST_MAX_VIDEOS = 1;
    public static final int COMMENT_MAX_IMAGES = 3;

    private static final String KIND_IMAGE = "image";
    private static final String KIND_VIDEO = "video";

    private static final Set<String> IMAGE_EXTENSIONS = Set.of("png", "jpg", "jpeg", "gif", "webp", "bmp");
    private static final Set<String> VIDEO_EXTENSIONS = Set.of("mp4", "webm");

    /**
     * /file/upload 返回的相对路径形态：/statics/yyyy/MM/dd/xxx_seq.ext。
     * 按需求不做文件名字符限制（原始 basename 可能含空格/中文/引号等任意字符；
     * attachments 由 Jackson 序列化入库，特殊字符会正确转义）——
     * 仅保留 /statics/ 前缀与长度上限；整段 ".."（目录穿越）另行拒绝。
     */
    private static final Pattern URL_PATTERN =
            Pattern.compile("^/statics/[\\s\\S]{1,199}$");

    /**
     * 校验并归一化附件列表。
     *
     * @param attachments 客户端上报附件（可 null/空）
     * @param allowVideo  帖子 true（图 ≤9、视频 ≤1）；评论 false（仅图 ≤3）
     * @return 归一化后的列表（入参为空时返回空列表）
     */
    public List<ForumAttachment> validate(List<ForumAttachment> attachments, boolean allowVideo)
    {
        if (attachments == null || attachments.isEmpty())
        {
            return List.of();
        }
        int images = 0;
        int videos = 0;
        List<ForumAttachment> normalized = new ArrayList<>(attachments.size());
        for (ForumAttachment attachment : attachments)
        {
            if (attachment == null)
            {
                continue;
            }
            String kind = attachment.getKind();
            String url = attachment.getUrl();
            if (kind == null || url == null || !URL_PATTERN.matcher(url).matches() || hasTraversal(url))
            {
                throw new ServiceException("附件地址不合法");
            }
            String extension = extensionOf(url);
            if (KIND_IMAGE.equals(kind))
            {
                if (!IMAGE_EXTENSIONS.contains(extension))
                {
                    throw new ServiceException("图片附件格式不支持（仅支持 png/jpg/jpeg/gif/webp/bmp）");
                }
                images++;
            }
            else if (KIND_VIDEO.equals(kind))
            {
                if (!allowVideo)
                {
                    throw new ServiceException("评论仅支持图片附件");
                }
                if (!VIDEO_EXTENSIONS.contains(extension))
                {
                    throw new ServiceException("视频附件格式不支持（仅支持 mp4/webm）");
                }
                videos++;
            }
            else
            {
                throw new ServiceException("附件类型不合法");
            }
            if (attachment.getSize() != null
                    && (attachment.getSize() < 0 || attachment.getSize() > MAX_ATTACHMENT_BYTES))
            {
                throw new ServiceException("附件大小超出限制（单文件最大 50MB）");
            }
            if (attachment.getName() != null && attachment.getName().length() > 100)
            {
                throw new ServiceException("附件文件名过长");
            }
            normalized.add(attachment);
        }
        if (images > POST_MAX_IMAGES)
        {
            throw new ServiceException("图片最多上传 " + POST_MAX_IMAGES + " 张");
        }
        if (videos > POST_MAX_VIDEOS)
        {
            throw new ServiceException("视频最多上传 " + POST_MAX_VIDEOS + " 个");
        }
        if (!allowVideo && images > COMMENT_MAX_IMAGES)
        {
            throw new ServiceException("评论图片最多上传 " + COMMENT_MAX_IMAGES + " 张");
        }
        if (normalized.isEmpty())
        {
            return List.of();
        }
        return normalized;
    }

    /** 仅整段 ".."（如 /statics/../x）算目录穿越——删除接口按该路径删盘上文件，可越出上传根目录；
        "a..b.png" 这类文件名内部的双点不拦 */
    private boolean hasTraversal(String url)
    {
        for (String segment : url.split("/"))
        {
            if ("..".equals(segment))
            {
                return true;
            }
        }
        return false;
    }

    private String extensionOf(String url)
    {
        int dot = url.lastIndexOf('.');
        if (dot < 0 || dot == url.length() - 1)
        {
            return "";
        }
        return url.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
