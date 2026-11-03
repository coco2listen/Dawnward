package com.coco8talk.dawnward.config;

import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

/**
 * 公共文档声明，仅供 OpenAPI 注册使用，不参与业务对象的序列化。
 */
final class OpenApiDocumentation {

    private OpenApiDocumentation() {
    }

    @ApiResponses({
        @ApiResponse(responseCode = "400",
            description = "请求参数错误、校验失败或请求体无法解析；HTTP 状态码与 ApiResponse.code 一致，均为 400",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "#/components/schemas/ApiResponseVoid"))),
        @ApiResponse(responseCode = "401",
            description = "未登录或登录态无效；HTTP 状态码与 ApiResponse.code 一致，均为 401",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "#/components/schemas/ApiResponseVoid"))),
        @ApiResponse(responseCode = "403",
            description = "权限不足；HTTP 状态码与 ApiResponse.code 一致，均为 403",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "#/components/schemas/ApiResponseVoid"))),
        @ApiResponse(responseCode = "404",
            description = "资源不存在；HTTP 状态码与 ApiResponse.code 一致，均为 404",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "#/components/schemas/ApiResponseVoid"))),
        @ApiResponse(responseCode = "409",
            description = "请求与当前状态冲突，如重复点赞、重复收藏；HTTP 状态码与 ApiResponse.code 一致，均为 409",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "#/components/schemas/ApiResponseVoid"))),
        @ApiResponse(responseCode = "500",
            description = "服务器内部错误；HTTP 状态码与 ApiResponse.code 一致，均为 500",
            content = @Content(mediaType = "application/json", schema = @Schema(ref = "#/components/schemas/ApiResponseVoid")))
    })
    static final class Errors {
    }

    /** 字段只承载说明；实际类型、泛型引用和访问模式由第三方类型解析得到。 */
    @Schema(description = "分页查询结果")
    static final class PageDescriptions {
        @Schema(description = "当前页数据列表")
        private Object records;

        @Schema(description = "符合条件的总记录数")
        private Object total;

        @Schema(description = "每页数量")
        private Object size;

        @Schema(description = "当前页码")
        private Object current;

        @Schema(description = "排序项列表")
        private Object orders;

        @Schema(description = "是否自动优化 count SQL")
        private Object optimizeCountSql;

        @Schema(description = "是否查询总记录数")
        private Object searchCount;

        @Schema(description = "是否优化 count SQL 中的 join")
        private Object optimizeJoinOfCountSql;

        @Schema(description = "单页分页条数上限")
        private Object maxLimit;

        @Schema(description = "手动指定 count 查询使用的 MappedStatement id")
        private Object countId;

        @Schema(description = "总页数")
        private Object pages;
    }

    @Schema(description = "分页排序项")
    static final class OrderItemDescriptions {
        @Schema(description = "排序字段")
        private Object column;

        @Schema(description = "是否升序，true-升序 false-降序")
        private Object asc;
    }
}
