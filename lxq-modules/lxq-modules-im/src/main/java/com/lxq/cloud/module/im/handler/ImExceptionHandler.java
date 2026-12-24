package com.lxq.cloud.module.im.handler;

import com.lxq.common.core.constant.HttpStatus;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.auth.NotLoginException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 即时聊天接口异常处理。
 *
 * <p>现有公共异常处理没有单独处理未登录异常，会将其作为运行时异常返回 500。
 * 本模块仅修正聊天接口的业务状态码，避免改变其他已有业务的响应行为。</p>
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackages = "com.lxq.cloud.module.im.controller")
public class ImExceptionHandler
{
    /**
     * 将未认证请求映射为项目约定的 401 业务码。
     *
     * @param exception 未登录异常
     * @return 统一失败响应
     */
    @ExceptionHandler(NotLoginException.class)
    public R<Void> handleNotLoginException(NotLoginException exception)
    {
        return R.fail(HttpStatus.UNAUTHORIZED, exception.getMessage());
    }
}
