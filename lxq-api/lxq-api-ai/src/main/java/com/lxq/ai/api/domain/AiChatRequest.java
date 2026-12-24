package com.lxq.ai.api.domain;

import java.io.Serializable;

/**
 * 大模型直调请求
 *
 * @author lxq
 */
public class AiChatRequest implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 提示词（完整提示文本，由调用方组装业务上下文） */
    private String prompt;

    /** 单次调用超时秒数（空/非正数时服务端默认 60s） */
    private Integer timeoutSeconds;

    public AiChatRequest()
    {
    }

    public AiChatRequest(String prompt, Integer timeoutSeconds)
    {
        this.prompt = prompt;
        this.timeoutSeconds = timeoutSeconds;
    }

    public String getPrompt()
    {
        return prompt;
    }

    public void setPrompt(String prompt)
    {
        this.prompt = prompt;
    }

    public Integer getTimeoutSeconds()
    {
        return timeoutSeconds;
    }

    public void setTimeoutSeconds(Integer timeoutSeconds)
    {
        this.timeoutSeconds = timeoutSeconds;
    }
}
