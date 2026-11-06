package com.coco8talk.dawnward.common.exception;

import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.exception.NotRoleException;
import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.common.exception.ErrorCode;
import com.coco8talk.dawnward.common.exception.BusinessException;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.apache.coyote.BadRequestException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;

import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

/**
 * 全局异常处理器
 *
 * @author coco8talk
 * @since 2025/6/23 16:12
 **/
@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {
    
    /**
     * 处理客户端错误请求异常
     *
     * @param e 详细异常信息
     * @return 包含简要异常信息的返回结果
     */
    @ExceptionHandler(BadRequestException.class)
    public ApiResponse<Void> handleBadRequestException(BadRequestException e) {
        log.warn("客户端请求错误: {}", e.getMessage(), e);
        return ApiResponse.fail(ErrorCode.BAD_REQUEST, "请求参数错误");
    }
    
    /**
     * 处理权限不足异常
     *
     * @param e 详细异常信息
     * @return 包含简要异常信息的返回结果
     */
    @ExceptionHandler(NotRoleException.class)
    public ApiResponse<Void> handleNotRoleException(NotRoleException e) {
        log.warn("用户权限不足: 用户尝试访问需要角色 [{}] 的资源", e.getRole());
        return ApiResponse.fail(ErrorCode.FORBIDDEN, "权限不足，无法访问该资源");
    }
    
    /**
     * 处理用户未登录异常
     *
     * @param e 详细异常信息
     * @return 包含简要异常信息的返回结果
     */
    @ExceptionHandler(NotLoginException.class)
    public ApiResponse<Void> handleNotLoginException(NotLoginException e) {
        log.warn("用户未登录: 尝试访问需要登录的资源, 异常类型: {}", e.getType());
        return ApiResponse.fail(ErrorCode.UNAUTHORIZED, "用户未登录，请先登录");
    }
    
    /**
     * 处理资源不存在异常
     *
     * @param e 详细异常信息
     * @return 包含简要异常信息的返回结果
     */
    @ExceptionHandler(NoHandlerFoundException.class)
    public ApiResponse<Void> handleNoHandlerFoundException(NoHandlerFoundException e) {
        log.warn("请求的资源不存在: {} {}", e.getHttpMethod(), e.getRequestURL());
        return ApiResponse.fail(ErrorCode.NOT_FOUND, "请求的资源不存在");
    }
    
    /**
     * 处理静态资源（未命中任何接口的路径）不存在异常
     *
     * @param e 详细异常信息
     * @return 包含简要异常信息的返回结果
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ApiResponse<Void> handleNoResourceFoundException(NoResourceFoundException e) {
        log.warn("请求的资源不存在: {} {}", e.getHttpMethod(), e.getResourcePath());
        return ApiResponse.fail(ErrorCode.NOT_FOUND, "请求的资源不存在");
    }
    
    /**
     * 处理请求体、表单参数绑定校验失败异常
     * 异常消息会携带 rejected value（可能是密码等原始输入），因此只记录字段名与校验消息
     *
     * @param e 详细异常信息
     * @return 包含简要异常信息的返回结果
     */
    @ExceptionHandler(BindException.class)
    public ApiResponse<Void> handleBindException(BindException e) {
        String fields = e.getBindingResult().getFieldErrors().stream()
            .map(error -> error.getField() + ": " + error.getDefaultMessage())
            .collect(Collectors.joining("; "));
        log.warn("请求参数校验失败: 异常类型 [{}], 字段错误 [{}], 对象错误数 [{}]",
            e.getClass().getSimpleName(), fields, e.getBindingResult().getGlobalErrorCount());
        return ApiResponse.fail(ErrorCode.BAD_REQUEST, "请求参数错误");
    }
    
    /**
     * 处理请求参数校验失败与请求参数、请求体无法解析的异常
     *
     * @param e 详细异常信息
     * @return 包含简要异常信息的返回结果
     */
    @ExceptionHandler({
        HandlerMethodValidationException.class,
        ConstraintViolationException.class,
        HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class,
        MissingServletRequestParameterException.class
    })
    public ApiResponse<Void> handleInvalidRequestException(Exception e) {
        log.warn("请求参数校验失败或无法解析: {}", e.getMessage());
        return ApiResponse.fail(ErrorCode.BAD_REQUEST, "请求参数错误");
    }
    
    /**
     * 处理请求方式错误异常
     *
     * @param e 详细异常信息
     * @return 包含简要异常信息的返回结果
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ApiResponse<Void> handleHttpRequestMethodNotSupportedException(HttpRequestMethodNotSupportedException e) {
        log.warn("请求方法不支持: 当前方法 [{}], 支持的方法: {}", e.getMethod(), e.getSupportedHttpMethods());
        return ApiResponse.fail(ErrorCode.METHOD_NOT_ALLOWED, "请求方法不支持");
    }
    
    /**
     * 处理请求超时异常
     *
     * @param e 详细异常信息
     * @return 包含简要异常信息的返回结果
     */
    @ExceptionHandler(TimeoutException.class)
    public ApiResponse<Void> handleTimeoutException(TimeoutException e) {
        log.error("请求处理超时: {}", e.getMessage(), e);
        return ApiResponse.fail(ErrorCode.REQUEST_TIMEOUT, "请求处理超时，请稍后重试");
    }
    
    /**
     * 处理数据库死锁与加锁超时：整个事务已回滚，服务端不自动重试，由调用方决定是否重试
     *
     * @param e 详细异常信息
     * @return 409 操作冲突
     */
    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ApiResponse<Void> handlePessimisticLockingFailureException(PessimisticLockingFailureException e) {
        log.warn("数据库死锁或加锁超时: {}", e.getMessage());
        return ApiResponse.fail(ErrorCode.CONFLICT, "操作冲突，请重试");
    }
    
    /**
     * 处理业务代码未就地处理的唯一键冲突（如并发写入同名数据）：数据由唯一键保护，本次写入未生效
     * 日志只记录驱动的原始错误信息（含冲突的键，不含 SQL），响应不暴露 SQL 与约束名
     *
     * @param e 详细异常信息
     * @return 409 数据已存在
     */
    @ExceptionHandler(DuplicateKeyException.class)
    public ApiResponse<Void> handleDuplicateKeyException(DuplicateKeyException e) {
        log.warn("唯一键冲突: {}", e.getMostSpecificCause().getMessage());
        return ApiResponse.fail(ErrorCode.CONFLICT, "数据已存在，请检查后重试");
    }
    
    /**
     * 处理业务异常
     *
     * @param e 业务异常信息
     * @return 包含简要异常信息的返回结果
     */
    @ExceptionHandler(BusinessException.class)
    public ApiResponse<Void> handleBusinessException(BusinessException e) {
        log.warn("业务异常: 错误码 [{}], 错误信息: {}", e.getCode(), e.getMessage());
        return ApiResponse.error(e.getCode(), e.getMessage());
    }
    
    /**
     * 处理其它所有未捕获异常
     * 并打印详细信息
     *
     * @param e 详细异常信息
     * @return 包含简要异常信息的返回结果
     */
    @ExceptionHandler(Exception.class)
    public ApiResponse<Void> handleException(Exception e) {
        log.error("系统内部错误: {}", e.getMessage(), e);
        return ApiResponse.fail(ErrorCode.INTERNAL_SERVER_ERROR, "系统内部错误，请联系管理员");
    }
}
