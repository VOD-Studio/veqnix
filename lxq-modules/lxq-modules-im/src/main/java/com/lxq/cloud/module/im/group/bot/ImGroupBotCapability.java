package com.lxq.cloud.module.im.group.bot;

import java.util.Map;

/**
 * 群聊虚拟 AI 机器人可扩展能力插件 SPI。
 *
 * <p>任何群内功能（现有群投票、群任务、群公告、群置顶，或未来新增的群接龙、群日程、群打卡、群文档等）
 * 实现本接口并注册为 Spring Bean 后，由 {@link ImGroupBotCapabilityRegistry} 发现。
 * 新工具需要显式配置允许的角色和群类型，再由模型适配器按动作类型决定是否需确认。</p>
 *
 * <p>安全与权限约定：所有写操作一律以 {@link BotActionContext#triggerUserId()} 作为操作人调用领域服务，
 * 复用系统既有的群主/管理员/发起人权限校验与实时事件推送链路，绝不越权。</p>
 */
public interface ImGroupBotCapability
{
    /** 唯一工具名（snake_case，供大模型 Function Calling 调用） */
    String name();

    /** 简短中文能力名称（自动注入系统提示词，让模型知晓自身拥有该能力） */
    String displayLabel();

    /** 给大模型看的详细说明（何时调用、参数含义、权限说明） */
    String description();

    /** OpenAI / Spring AI 兼容的 JSON Schema 参数定义 */
    String inputSchemaJson();

    /**
     * 执行群内能力。
     *
     * @param context   当前群与触发用户的上下文（含 groupId、triggerUserId、quotedMsgId 等）
     * @param arguments 大模型传入的参数 Map（可能为空或部分缺省，需做好容错）
     * @return 给大模型阅读的结构化执行结果文本（成功摘要或清晰错误原因）
     */
    String execute(BotActionContext context, Map<String, Object> arguments);

    /**
     * 群机器人单次唤醒的操作上下文，严格绑定单个群与触发用户。
     */
    record BotActionContext(
            Long groupId,
            String groupName,
            Long triggerUserId,
            String triggerUserName,
            Integer triggerUserRole,
            Long triggerMsgId,
            Long quotedMsgId,
            boolean shared
    )
    {
        public BotActionContext(Long groupId, String groupName, Long userId, String name, Integer role,
                                Long messageId, Long quotedId)
        {
            this(groupId, groupName, userId, name, role, messageId, quotedId, false);
        }
    }
}
