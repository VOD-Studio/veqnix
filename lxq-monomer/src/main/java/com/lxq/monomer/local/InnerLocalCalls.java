package com.lxq.monomer.local;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import com.alibaba.fastjson2.JSON;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.aspect.InnerAuthAspect;

/**
 * 本地内部调用工具：直调 @InnerAuth 端点所在 Controller 时的旁路标记 + 类型转换。
 *
 * <p>原 Feign 调用经 HTTP/JSON，天然完成两件事：带 from-source 头（@InnerAuth 放行）、
 * 跨模块 DTO 序列化（如 system 域 SysUser ↔ api 域 SysUser）。本地直调以 ThreadLocal
 * 标记替代头校验，以 fastjson2 往返替代 JSON 序列化，行为等价。
 *
 * @author lxq
 */
public final class InnerLocalCalls
{
    private InnerLocalCalls()
    {
    }

    /** 以"本地内部调用"身份执行（@InnerAuth 切面放行，finally 恢复） */
    public static <T> T invoke(Supplier<T> supplier)
    {
        // 嵌套调用时只由最外层清除标记：内层 finally 直接 remove 会让外层后续的内部调用被 @InnerAuth 拒绝
        boolean outer = !InnerAuthAspect.isLocalInner();
        InnerAuthAspect.beginLocalInner();
        try
        {
            return supplier.get();
        }
        finally
        {
            if (outer)
            {
                InnerAuthAspect.endLocalInner();
            }
        }
    }

    /**
     * 以"本地内部调用 + 显式安全上下文"身份执行。
     *
     * <p>Feign 时代 RemoteAgent\* 接口的 {@code @RequestHeader Map<String,String> headers} 参数
     * 会作为 HTTP 头传到提供方，由 HeaderInterceptor 重建 SecurityContextHolder——
     * 接收方 controller 的 checkAccess(SecurityUtils.getUserId()) 依赖它。
     * 本地直调后该链路断裂（尤其 AI 流式对话的工具调用运行在 aiChatExecutor 线程池，
     * ThreadLocal 上下文为空），这里按同样语义：先记录线程现有上下文 → 用 headers
     * （DETAILS_USER_ID/DETAILS_USERNAME）临时覆盖 → 执行 → finally 恢复原状。
     */
    public static <T> T invokeAs(Map<String, String> headers, Supplier<T> supplier)
    {
        Long prevUserId = com.lxq.common.core.context.SecurityContextHolder.getUserId();
        String prevUserName = com.lxq.common.core.context.SecurityContextHolder.getUserName();
        boolean touched = false;
        if (headers != null)
        {
            String userId = headers.get(SecurityConstants.DETAILS_USER_ID);
            String userName = headers.get(SecurityConstants.DETAILS_USERNAME);
            if (userId != null)
            {
                com.lxq.common.core.context.SecurityContextHolder.setUserId(userId);
                touched = true;
            }
            if (userName != null)
            {
                com.lxq.common.core.context.SecurityContextHolder.setUserName(userName);
                touched = true;
            }
        }
        try
        {
            return invoke(supplier);
        }
        finally
        {
            if (touched)
            {
                // 原先为空也要还原为空（set(null) 存空串，getUserId() 随之为 null）：只在非空时恢复，
                // 会让 aiChatExecutor 等池化线程残留本次覆盖的身份，串到下一个任务
                com.lxq.common.core.context.SecurityContextHolder.setUserId(
                        prevUserId == null ? null : String.valueOf(prevUserId));
                com.lxq.common.core.context.SecurityContextHolder.setUserName(prevUserName);
            }
        }
    }

    /** 对象类型转换（POJO → 目标类型，等价 Feign 的 JSON 反序列化） */
    public static <T> T convert(Object source, Class<T> type)
    {
        if (source == null)
        {
            return null;
        }
        return JSON.parseObject(JSON.toJSONString(source), type);
    }

    /** 列表元素类型转换 */
    public static <T> List<T> convertList(Object source, Class<T> elementType)
    {
        if (source == null)
        {
            return null;
        }
        return JSON.parseArray(JSON.toJSONString(source), elementType);
    }

    /** R 包装类型转换（保持 code/msg，转换 data） */
    public static <T> R<T> convertR(R<?> result, Class<T> type)
    {
        if (result == null)
        {
            return null;
        }
        if (result.getCode() == R.SUCCESS)
        {
            return R.ok(convert(result.getData(), type));
        }
        return R.fail(result.getCode(), result.getMsg());
    }

    /** R 包装转 R&lt;Map&lt;K,V&gt;&gt;（规避 Map.class 原始类型与泛型参数的不兼容） */
    @SuppressWarnings("unchecked")
    public static <K, V> R<Map<K, V>> convertRMap(R<?> result)
    {
        if (result == null)
        {
            return null;
        }
        if (result.getCode() == R.SUCCESS)
        {
            return R.ok((Map<K, V>) result.getData());
        }
        return R.fail(result.getCode(), result.getMsg());
    }
}
