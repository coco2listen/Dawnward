package com.coco8talk.dawnward.common.util;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.coco8talk.dawnward.common.constant.CommonConstant;
import com.coco8talk.dawnward.common.exception.ErrorCode;
import com.coco8talk.dawnward.common.exception.ThrowUtils;
import cn.hutool.core.util.StrUtil;

import java.util.Map;

/**
 * 查询条件构建工具类
 * 用于处理MyBatis-Plus查询条件的通用逻辑，避免重复代码
 *
 * @author coco8talk
 * @since 2025/6/30 18:00
 **/
public class QueryWrapperUtil {

    /** 降序的外部取值 */
    private static final String DESC = "descend";

    /**
     * 为查询条件添加排序逻辑：请求中的字段名只用于在白名单中查找固定列，不参与 SQL 文本拼接
     *
     * <p>排序字段与排序方式都为空时不排序；只提供其一、字段不在白名单内、排序方式不是
     * {@code ascend}/{@code descend} 时，一律以 400 拒绝。
     *
     * @param wrapper   查询条件包装器
     * @param sortField 排序字段（外部字段名）
     * @param sortOrder 排序方式（{@code ascend} 或 {@code descend}）
     * @param whitelist 当前接口允许的外部字段名到固定列的映射
     * @param <T>       实体类型
     * @return 添加了排序条件的查询包装器
     */
    public static <T> LambdaQueryWrapper<T> applySorting(LambdaQueryWrapper<T> wrapper, String sortField,
                                                         String sortOrder, Map<String, SFunction<T, ?>> whitelist) {
        if (StrUtil.isAllBlank(sortField, sortOrder)) {
            return wrapper;
        }
        ThrowUtils.throwIfTrue(StrUtil.hasBlank(sortField, sortOrder),
            ErrorCode.BAD_REQUEST, "排序字段与排序方式必须同时提供");
        SFunction<T, ?> column = whitelist.get(sortField);
        ThrowUtils.throwIfNull(column, ErrorCode.BAD_REQUEST, "不支持的排序字段");
        boolean isAsc = CommonConstant.ASC.equals(sortOrder);
        ThrowUtils.throwIfFalse(isAsc || DESC.equals(sortOrder),
            ErrorCode.BAD_REQUEST, "排序方式只支持 ascend 或 descend");
        return wrapper.orderBy(true, isAsc, column);
    }

    /**
     * 为 {@link QueryWrapper} 添加排序逻辑：用于排序列不是实体字段（如查询时计算的别名）的接口。
     * 白名单的值是固定的列名或别名，请求中的字段名只用于查找，不参与 SQL 文本拼接。
     *
     * <p>校验规则与 {@link #applySorting(LambdaQueryWrapper, String, String, Map)} 一致。
     *
     * @param wrapper   查询条件包装器
     * @param sortField 排序字段（外部字段名）
     * @param sortOrder 排序方式（{@code ascend} 或 {@code descend}）
     * @param whitelist 当前接口允许的外部字段名到固定列名的映射
     * @param <T>       实体类型
     * @return 添加了排序条件的查询包装器
     */
    public static <T> QueryWrapper<T> applyColumnSorting(QueryWrapper<T> wrapper, String sortField,
                                                         String sortOrder, Map<String, String> whitelist) {
        if (StrUtil.isAllBlank(sortField, sortOrder)) {
            return wrapper;
        }
        ThrowUtils.throwIfTrue(StrUtil.hasBlank(sortField, sortOrder),
            ErrorCode.BAD_REQUEST, "排序字段与排序方式必须同时提供");
        String column = whitelist.get(sortField);
        ThrowUtils.throwIfNull(column, ErrorCode.BAD_REQUEST, "不支持的排序字段");
        boolean isAsc = CommonConstant.ASC.equals(sortOrder);
        ThrowUtils.throwIfFalse(isAsc || DESC.equals(sortOrder),
            ErrorCode.BAD_REQUEST, "排序方式只支持 ascend 或 descend");
        return wrapper.orderBy(true, isAsc, column);
    }
}
