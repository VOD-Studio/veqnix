package com.lxq.ai.api.domain;

import java.io.Serializable;

/**
 * 大模型直调结果
 *
 * @author lxq
 */
public class AiChatResult implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 模型回复文本 */
    private String content;

    /** 实际使用的模型标识（如 qwen-max） */
    private String modelCode;

    public AiChatResult()
    {
    }

    public AiChatResult(String content, String modelCode)
    {
        this.content = content;
        this.modelCode = modelCode;
    }

    public String getContent()
    {
        return content;
    }

    public void setContent(String content)
    {
        this.content = content;
    }

    public String getModelCode()
    {
        return modelCode;
    }

    public void setModelCode(String modelCode)
    {
        this.modelCode = modelCode;
    }
}
