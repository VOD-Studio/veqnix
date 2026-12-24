package com.lxq.cloud.module.ai.config;

import com.lxq.cloud.module.ai.service.AiModelManager;
import com.lxq.common.core.exception.ServiceException;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import java.util.function.Supplier;

/**
 * 委托式 ChatModel：call/stream 逐请求转发给选择器给出的当前生效模型，
 * 使数据库配置的模型热切换对既有 ChatClient 注入方（对话编排/上下文压缩）完全透明。
 * 两个静态工厂分别对应文本对话（chat，Nacos 兜底永非 null）与视觉多模态（vision，
 * 未启用视觉模型时抛 ServiceException，由调用方降级为文字作答）。
 * <p>
 * 注意：不覆写 {@link #getDefaultOptions()}——它只在 ChatClient 构建时被调用一次并拷贝进
 * request spec，若转发当前模型会把构建瞬间的参数永久固化，切换新模型后旧参数反而生效；
 * 保留接口默认空实现（merge 语义过滤 null 字段），最终行为等价于各模型自身默认值。
 *
 * @author lxq
 */
public class DelegatingChatModel implements ChatModel
{
    private final Supplier<ChatModel> selector;

    private DelegatingChatModel(Supplier<ChatModel> selector)
    {
        this.selector = selector;
    }

    /** 文本对话委托：转发 AiModelManager 当前生效文本模型（无启用行回退 Nacos 兜底） */
    public static DelegatingChatModel chat(AiModelManager manager)
    {
        return new DelegatingChatModel(manager::getCurrent);
    }

    /** 视觉多模态委托：转发当前生效视觉模型；未启用时抛异常阻止盲发（调用方需先判断降级） */
    public static DelegatingChatModel vision(AiModelManager manager)
    {
        return new DelegatingChatModel(() -> {
            ChatModel model = manager.getVision();
            if (model == null)
            {
                throw new ServiceException("平台未启用视觉模型，无法处理图片消息");
            }
            return model;
        });
    }

    @Override
    public ChatResponse call(Prompt prompt)
    {
        return selector.get().call(prompt);
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt)
    {
        return selector.get().stream(prompt);
    }
}
