package com.lxq.cloud.module.ai.knowledge.service;

import com.lxq.cloud.module.ai.service.AiModelManager;
import com.lxq.cloud.module.ai.util.ThinkStreamFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.content.Media;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Component;
import org.springframework.util.MimeTypeUtils;

import java.util.List;

/**
 * 知识库图片描述：把 docx 里提取出的一张图片交给当前启用的视觉模型，生成一段用于检索的中文描述。
 *
 * <p>连接参数来自后台「AI助手→模型配置」里启用的 vision 类型模型（{@link AiModelManager#getVision()}），
 * 与带图对话同一条链路（visionChatClient → OpenAI 兼容端点，图片转 base64 image_url），热切换无需重启。
 * 未启用视觉模型时 {@link #available()} 为 false——图片只入库不识别（kb_image.status=FAILED，原因写明），
 * 之后启用模型点「重新分片」即可补齐。同步非流式调用，只用于索引线程池（kbIndexExecutor），
 * 不要在 HTTP 请求线程里调（单张识别要几秒到几十秒）。</p>
 *
 * @author lxq
 */
@Component
public class KbImageCaptioner
{
    private static final Logger log = LoggerFactory.getLogger(KbImageCaptioner.class);

    /** 描述字数上限（提示词要求 100~200 字，超长说明模型在发挥，截断即可） */
    static final int DESCRIPTION_MAX = 600;

    private static final String SYSTEM_PROMPT = "你是企业知识库的图片描述助手。用户会给你一张从文档里提取的图片，"
            + "请用一段连贯的中文（100~200字）客观描述它的内容，用于知识库检索：\n"
            + "- 截图 / 界面图：说明展示的系统、页面与关键操作\n"
            + "- 流程图 / 架构图：说明节点与流向、关键结论\n"
            + "- 数据图表：说明图表类型、坐标轴/图例含义与关键数据结论\n"
            + "- 照片 / 插图：说明主体、场景与文字要点（图内文字尽量转述）\n"
            + "只输出描述正文这一段话，不要任何前言、标题、Markdown 标记或条目列表。";

    private final AiModelManager modelManager;

    private final ChatClient visionChatClient;

    public KbImageCaptioner(AiModelManager modelManager,
                            @Qualifier("visionChatClient") ChatClient visionChatClient)
    {
        this.modelManager = modelManager;
        this.visionChatClient = visionChatClient;
    }

    /** 后台启用了视觉模型（图片识别的前提） */
    public boolean available()
    {
        return modelManager.hasVision();
    }

    /**
     * 识别一张图片并返回中文描述。
     *
     * @param data     图片字节
     * @param mime     image/png 等
     * @param docTitle 所属文档标题（给模型的上下文）
     * @param fileName docx 内原文件名（给模型的上下文）
     * @throws CaptionException 未启用视觉模型 / 上游失败 / 返回为空
     */
    public String caption(byte[] data, String mime, String docTitle, String fileName)
    {
        if (!available())
        {
            throw new CaptionException("未启用视觉模型（请在「AI助手 → 模型配置」新增并启用「视觉」类型模型后重新分片）");
        }
        Media media = new Media(MimeTypeUtils.parseMimeType(mime), new ByteArrayResource(data)
        {
            @Override
            public String getFilename()
            {
                return fileName;
            }
        });
        String question = "请描述这张来自文档《" + docTitle + "》的配图（原文件名：" + fileName + "）。";
        ChatResponse response;
        try
        {
            // 与对话编排的视觉轮同款用法：图片以 Media 挂在 UserMessage 上（端点转 base64 image_url）
            response = visionChatClient.prompt()
                    .system(SYSTEM_PROMPT)
                    .messages(List.of(UserMessage.builder().text(question).media(List.of(media)).build()))
                    .call()
                    .chatResponse();
        }
        catch (CaptionException e)
        {
            throw e;
        }
        catch (Exception e)
        {
            throw new CaptionException("视觉模型调用失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
        String text = response == null || response.getResult() == null || response.getResult().getOutput() == null
                ? null : response.getResult().getOutput().getText();
        // 思考型视觉模型的 <think> 块只取正文（与对话侧 ThinkStreamFilter 同一套剥离）
        String content = text == null ? "" : ThinkStreamFilter.strip(text)[1].strip();
        if (content.isEmpty())
        {
            throw new CaptionException("视觉模型返回了空描述");
        }
        if (content.length() > DESCRIPTION_MAX)
        {
            int end = DESCRIPTION_MAX;
            if (Character.isHighSurrogate(content.charAt(end - 1)))
            {
                end--;
            }
            content = content.substring(0, end) + "…";
        }
        log.debug("[知识库] 图片描述生成成功（{}，{} 字）", fileName, content.length());
        return content;
    }

    /** 图片识别失败（未启用视觉模型 / 上游错误 / 空返回） */
    public static class CaptionException extends RuntimeException
    {
        public CaptionException(String message)
        {
            super(message);
        }
    }
}
