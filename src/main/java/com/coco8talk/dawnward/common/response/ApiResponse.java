package com.coco8talk.dawnward.common.response;

import com.coco8talk.dawnward.common.exception.ErrorCode;
import lombok.Getter;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * @author coco8talk
 * @since 2025/6/23 15:48
 **/
@Getter
@Schema(description = "统一响应封装；code 与 HTTP 状态码一致")
public class ApiResponse<T> {
    
    /**
     * 响应状态码
     */
    @Schema(description = "响应状态码，与 HTTP 状态码一致，200 表示成功，其余为错误码")
    private final int code;
    /**
     * 响应数据
     */
    @Schema(description = "响应数据，失败或无数据时不返回")
    private final T data;
    /**
     * 响应消息
     */
    @Schema(description = "响应消息，失败时为错误原因")
    private final String message;
    
    /**
     * 私有构造参数
     * @param code 响应状态码
     * @param data 响应数据
     * @param message 响应详细
     */
    private ApiResponse(int code, T data, String message){
        this.code = code;
        this.data = data;
        this.message = message;
    }
    
    //--------------------------------------------success--------------------------------------------
    /**
     * 创建成功响应，无数据
     * @param errorCode 响应状态码
     * @return 响应成功结果
     * @param <T> 数据泛型
     */
    public static <T> ApiResponse<T> success(ErrorCode errorCode){
        return new ApiResponse<>(errorCode.getCode(), null, "操作成功");
    }
    
    /**
     * 创建成功响应，带数据
     * @param errorCode 响应状态吗
     * @param data 相应数据
     * @return 返回响应结果
     * @param <T> 数据泛型
     */
    public static <T> ApiResponse<T> success(ErrorCode errorCode, T data){
        return new ApiResponse<>(errorCode.getCode(), data, errorCode.getMessage());
    }
    
    
    //----------------------------------------------fail----------------------------------------------
    /**
     * 创建错误响应
     * @param errorCode 响应状态码
     * @return 响应结果
     * @param <T> 数据泛型
     */
    public static <T> ApiResponse<T> fail(ErrorCode errorCode){
        return new ApiResponse<>(errorCode.getCode(), null, errorCode.getMessage());
    }
    
    /**
     * 创建错误响应，带自定义错误信息
     * @param errorCode 响应状态码
     * @param trace 响应错误信息
     * @return 响应结果
     * @param <T> 响应泛型
     */
    public static <T> ApiResponse<T> fail(ErrorCode errorCode, String trace){
        return new ApiResponse<>(errorCode.getCode(), null, trace);
    }
    
    /**
     * 创建错误响应，用于 BusinessException 返回错误信息
     * @param code 响应状态码
     * @param trace 响应信息
     * @return 响应结果
     * @param <T> 泛型数据
     */
    public static <T> ApiResponse<T> error(int code, String trace){
        return new ApiResponse<>(code, null, trace);
    }
}
