package com.coco8talk.dawnward.common.response;

import com.coco8talk.dawnward.common.response.ApiResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * 让 HTTP 状态码等于 {@link ApiResponse#getCode()}（见 ADR 0001）。
 *
 * <p>同时作用于控制器直接返回的 {@link ApiResponse} 与 {@link GlobalExceptionHandler} 返回的 {@link ApiResponse}；
 * 非 {@link ApiResponse} 的响应（如支付宝页面的 {@code String}）不受影响。响应体结构不变。
 *
 * @author coco8talk
 */
@RestControllerAdvice
@Slf4j
public class ApiResponseStatusAdvice implements ResponseBodyAdvice<Object> {

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return ApiResponse.class.isAssignableFrom(returnType.getParameterType());
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
                                  Class<? extends HttpMessageConverter<?>> selectedConverterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (body instanceof ApiResponse<?> result) {
            HttpStatus status = HttpStatus.resolve(result.getCode());
            if (status == null) {
                log.warn("ApiResponse.code [{}] 无对应 HTTP 状态码，保持原有响应状态", result.getCode());
            } else {
                response.setStatusCode(status);
            }
        }
        return body;
    }
}
