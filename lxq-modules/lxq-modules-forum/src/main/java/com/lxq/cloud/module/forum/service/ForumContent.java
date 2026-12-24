package com.lxq.cloud.module.forum.service;

import com.lxq.common.core.exception.ServiceException;

/** 发帖、编辑和评论共用正文长度校验，按 Unicode 码点计数。 */
final class ForumContent
{
    static final int MAX_CHARACTERS = 200_000;

    private ForumContent()
    {
    }

    static String normalize(String content, String label)
    {
        if (content == null)
        {
            return "";
        }
        if (content.length() > MAX_CHARACTERS && content.codePointCount(0, content.length()) > MAX_CHARACTERS)
        {
            throw new ServiceException(label + "不能超过" + MAX_CHARACTERS + "个字符");
        }
        return content.strip();
    }
}
