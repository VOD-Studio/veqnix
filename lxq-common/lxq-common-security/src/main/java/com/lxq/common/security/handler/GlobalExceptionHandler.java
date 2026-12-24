package com.lxq.common.security.handler;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.validation.BindException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import com.lxq.common.core.constant.HttpStatus;
import com.lxq.common.core.exception.DemoModeException;
import com.lxq.common.core.exception.InnerAuthException;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.core.exception.auth.NotPermissionException;
import com.lxq.common.core.exception.auth.NotRoleException;
import com.lxq.common.core.text.Convert;
import com.lxq.common.core.utils.StringUtils;
import com.lxq.common.core.utils.html.EscapeUtil;
import com.lxq.common.core.web.domain.AjaxResult;

/**
 * 全局异常处理器
 *
 * @author lxq
 */
@RestControllerAdvice
public class GlobalExceptionHandler
{
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * 权限码异常
     */
    @ExceptionHandler(NotPermissionException.class)
    public AjaxResult handleNotPermissionException(NotPermissionException e, HttpServletRequest request)
    {
        String requestURI = request.getRequestURI();
        log.error("请求地址'{}',权限码校验失败'{}'", requestURI, e.getMessage());
        return AjaxResult.error(HttpStatus.FORBIDDEN, "没有访问权限，请联系管理员授权");
    }

    /**
     * 角色权限异常
     */
    @ExceptionHandler(NotRoleException.class)
    public AjaxResult handleNotRoleException(NotRoleException e, HttpServletRequest request)
    {
        String requestURI = request.getRequestURI();
        log.error("请求地址'{}',角色权限校验失败'{}'", requestURI, e.getMessage());
        return AjaxResult.error(HttpStatus.FORBIDDEN, "没有访问权限，请联系管理员授权");
    }

    /**
     * 静态资源/未知路径 404：内网穿透探活（如 natapp 的 /checkAliveServer）、
     * 端口扫描等常触发，不按系统异常记录，避免日志噪音
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public AjaxResult handleNoResourceFoundException(NoResourceFoundException e, HttpServletRequest request)
    {
        String requestURI = request.getRequestURI();
        log.debug("请求地址'{}',资源不存在", requestURI);
        return AjaxResult.error(HttpStatus.NOT_FOUND, String.format("请求地址[%s]不存在", requestURI));
    }

    /**
     * 请求方式不支持
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public AjaxResult handleHttpRequestMethodNotSupported(HttpRequestMethodNotSupportedException e, HttpServletRequest request)
    {
        String requestURI = request.getRequestURI();
        log.error("请求地址'{}',不支持'{}'请求", requestURI, e.getMethod());
        return AjaxResult.error(e.getMessage());
    }

    /**
     * 业务异常
     */
    @ExceptionHandler(ServiceException.class)
    public AjaxResult handleServiceException(ServiceException e, HttpServletRequest request)
    {
        log.error(e.getMessage(), e);
        Integer code = e.getCode();
        return StringUtils.isNotNull(code) ? AjaxResult.error(code, e.getMessage()) : AjaxResult.error(e.getMessage());
    }

    /**
     * 请求路径中缺少必需的路径变量
     */
    @ExceptionHandler(MissingPathVariableException.class)
    public AjaxResult handleMissingPathVariableException(MissingPathVariableException e, HttpServletRequest request)
    {
        String requestURI = request.getRequestURI();
        log.error("请求路径中缺少必需的路径变量'{}',发生系统异常.", requestURI, e);
        return AjaxResult.error(String.format("请求路径中缺少必需的路径变量[%s]", e.getVariableName()));
    }

    /**
     * 请求参数类型不匹配
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public AjaxResult handleMethodArgumentTypeMismatchException(MethodArgumentTypeMismatchException e, HttpServletRequest request)
    {
        String requestURI = request.getRequestURI();
        String value = Convert.toStr(e.getValue());
        if (StringUtils.isNotEmpty(value))
        {
            value = EscapeUtil.clean(value);
        }
        log.error("请求参数类型不匹配'{}',发生系统异常.", requestURI, e);
        return AjaxResult.error(String.format("请求参数类型不匹配，参数[%s]要求类型为：'%s'，但输入值为：'%s'", e.getName(), e.getRequiredType().getName(), value));
    }

    /**
     * 拦截未知的运行时异常
     */
    @ExceptionHandler(RuntimeException.class)
    public AjaxResult handleRuntimeException(RuntimeException e, HttpServletRequest request)
    {
        String requestURI = request.getRequestURI();
        log.error("请求地址'{}',发生未知异常.", requestURI, e);
        return AjaxResult.error(clientMessage(e));
    }

    /**
     * 系统异常
     */
    @ExceptionHandler(Exception.class)
    public AjaxResult handleException(Exception e, HttpServletRequest request)
    {
        String requestURI = request.getRequestURI();
        log.error("请求地址'{}',发生系统异常.", requestURI, e);
        return AjaxResult.error(clientMessage(e));
    }

    /** 数据库异常不回显原文（MyBatis/JDBC 的 message 含完整 SQL、表列名与 Duplicate entry 取值），细节只进日志 */
    static String clientMessage(Throwable e)
    {
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause())
        {
            String name = t.getClass().getName();
            if (t instanceof java.sql.SQLException || name.startsWith("org.springframework.dao.")
                    || name.startsWith("org.apache.ibatis.") || name.startsWith("org.mybatis."))
            {
                return "数据操作异常，请联系管理员";
            }
        }
        return e.getMessage();
    }

    /**
     * IO 异常细分（2026-09-11）：客户端主动中断连接的降级处理。
     *
     * <p>典型场景：聊天视频气泡（video 元素）按 HTTP Range 分段拉流，拿到元数据/用户拖动
     * 进度条/切换会话时浏览器会立即掐断连接——Tomcat 表现为 ClientAbortException
     * （Connection reset by peer / Broken pipe），属播放器标准行为而非故障。</p>
     *
     * <p>此前它会落入 handleException 记成 ERROR，且响应的 Content-Type 已被资源处理器
     * 置为 video/mp4，回写 JSON 错误体再抛一次 HttpMessageNotWritableException，双重噪音。
     * 此处降级为 DEBUG 且不回写（响应已中止，写不进任何内容）。</p>
     *
     * <p>注：ClientAbortException 在 tomcat-embed-core 中，本模块编译类路径无该依赖，
     * 故按类名/消息特征识别（生产 Linux 上为 Broken pipe）。</p>
     */
    @ExceptionHandler(java.io.IOException.class)
    public AjaxResult handleIOException(java.io.IOException e, HttpServletRequest request)
    {
        String message = String.valueOf(e.getMessage());
        boolean clientAbort = "org.apache.catalina.connector.ClientAbortException".equals(e.getClass().getName())
                || message.contains("Connection reset") || message.contains("Broken pipe");
        if (clientAbort)
        {
            log.debug("客户端中断响应（视频/音频分段拉流取消等正常行为）：{}，{}",
                    request.getRequestURI(), message);
            return null;
        }
        log.error("请求地址'{}',发生IO异常.", request.getRequestURI(), e);
        return AjaxResult.error(e.getMessage());
    }

    /**
     * 自定义验证异常
     */
    @ExceptionHandler(BindException.class)
    public AjaxResult handleBindException(BindException e)
    {
        log.error(e.getMessage(), e);
        String message = e.getAllErrors().get(0).getDefaultMessage();
        return AjaxResult.error(message);
    }

    /**
     * 自定义验证异常
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public Object handleMethodArgumentNotValidException(MethodArgumentNotValidException e)
    {
        log.error(e.getMessage(), e);
        String message = e.getBindingResult().getFieldError().getDefaultMessage();
        return AjaxResult.error(message);
    }

    /**
     * 内部认证异常
     */
    @ExceptionHandler(InnerAuthException.class)
    public AjaxResult handleInnerAuthException(InnerAuthException e)
    {
        return AjaxResult.error(e.getMessage());
    }

    /**
     * 演示模式异常
     */
    @ExceptionHandler(DemoModeException.class)
    public AjaxResult handleDemoModeException(DemoModeException e)
    {
        return AjaxResult.error("演示模式，不允许操作");
    }
}
