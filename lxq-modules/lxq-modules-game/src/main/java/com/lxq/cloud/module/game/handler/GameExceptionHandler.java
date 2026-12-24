package com.lxq.cloud.module.game.handler;

import com.lxq.common.core.constant.HttpStatus;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.auth.NotLoginException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 游戏接口异常处理（与 im 的 ImExceptionHandler 同款：仅修正未登录业务码，
 * 不改变其他已有业务的响应行为）。
 *
 * @author lxq
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackages = "com.lxq.cloud.module.game.controller")
public class GameExceptionHandler
{
    @ExceptionHandler(NotLoginException.class)
    public R<Void> handleNotLoginException(NotLoginException exception)
    {
        return R.fail(HttpStatus.UNAUTHORIZED, exception.getMessage());
    }
}
