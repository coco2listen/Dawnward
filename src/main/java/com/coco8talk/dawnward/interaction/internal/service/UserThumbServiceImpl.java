package com.coco8talk.dawnward.interaction.internal.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.coco8talk.dawnward.shared.Result;
import com.coco8talk.dawnward.shared.HttpStatusEnum;
import com.coco8talk.dawnward.shared.ThrowUtils;
import com.coco8talk.dawnward.interaction.internal.persistence.UserThumbMapper;
import com.coco8talk.dawnward.interaction.internal.persistence.UserThumb;
import com.coco8talk.dawnward.question.api.QuestionApi;
import com.coco8talk.dawnward.shared.util.DtoValidationUtil;
import com.coco8talk.dawnward.auth.api.CurrentUserProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 用户点赞service层实现类
 *
 * @author coco8talk
 * @description 针对表【user_thumb(用户点赞表)】的数据库操作Service实现
 * @createDate 2025-06-22 23:21:25
 */
@Service
@Slf4j
public class UserThumbServiceImpl extends ServiceImpl<UserThumbMapper, UserThumb>
        implements UserThumbService {

    private final CurrentUserProvider currentUserProvider;
    private final QuestionApi questionApi;
    private final TransactionTemplate transactionTemplate;

    public UserThumbServiceImpl(QuestionApi questionApi,
                               CurrentUserProvider currentUserProvider,
                               TransactionTemplate transactionTemplate) {
        this.currentUserProvider = currentUserProvider;
        this.questionApi = questionApi;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * 点赞题目
     *
     * @param questionId 题目ID
     * @return 点赞结果
     */
    @Override
    public Result<Boolean> thumbQuestion(Long questionId) {
        // 验证题目是否存在
        DtoValidationUtil.validateIdNotNullFormat(questionId, "题目");
        ThrowUtils.throwIfFalse(questionApi.exists(questionId), HttpStatusEnum.BAD_REQUEST, "题目不存在");

        // 检查题目是否已审核通过
        if (!questionApi.isApproved(questionId)) {
            return Result.fail(HttpStatusEnum.BAD_REQUEST, "该题目未通过审核");
        }

        // 获取当前用户
        Long currentUserId = currentUserProvider.currentUserId();

        // 唯一键 uk_user_question 决定新增是否成功:插入与计数 +1 在同一事务内,
        // 唯一键冲突在事务回滚之后、事务边界之外映射为 409。
        UserThumb record = new UserThumb();
        record.setUserId(currentUserId);
        record.setQuestionId(questionId);
        record.setCreateTime(LocalDateTime.now());
        try {
            transactionTemplate.executeWithoutResult(status -> {
                int inserted = getBaseMapper().insert(record);
                ThrowUtils.throwIfFalse(inserted == 1, HttpStatusEnum.INTERNAL_SERVER_ERROR, "点赞失败");
                questionApi.incrementThumbCount(questionId, 1);
            });
        } catch (DuplicateKeyException e) {
            return Result.fail(HttpStatusEnum.CONFLICT, "已经点赞过该题目");
        }

        log.info("用户 {} 点赞题目 {}", currentUserId, questionId);
        return Result.success(HttpStatusEnum.OK, true);
    }

    /**
     * 取消点赞题目
     *
     * @param questionId 题目ID
     * @return 取消点赞结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Result<Boolean> unThumbQuestion(Long questionId) {
        // 验证题目是否存在
        DtoValidationUtil.validateIdNotNullFormat(questionId, "题目");
        ThrowUtils.throwIfFalse(questionApi.exists(questionId), HttpStatusEnum.BAD_REQUEST, "题目不存在");

        // 获取当前用户
        Long currentUserId = currentUserProvider.currentUserId();

        // 以实际删除行数决定是否减计数:0 行说明已被取消或从未点赞
        LambdaQueryWrapper<UserThumb> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(UserThumb::getUserId, currentUserId)
                .eq(UserThumb::getQuestionId, questionId);
        int deleted = getBaseMapper().delete(wrapper);
        if (deleted == 0) {
            return Result.fail(HttpStatusEnum.BAD_REQUEST, "尚未点赞该题目");
        }

        // 更新题目点赞数
        questionApi.incrementThumbCount(questionId, -1);

        log.info("用户 {} 取消点赞题目 {}", currentUserId, questionId);
        return Result.success(HttpStatusEnum.OK, true);
    }

    /**
     * 检查用户是否已点赞题目
     *
     * @param questionId 题目ID
     * @return 是否已点赞
     */
    @Override
    public Result<Boolean> hasThumbQuestion(Long questionId) {
        // 参数校验
        DtoValidationUtil.validateIdFormat(questionId, "题目");

        // 检查用户是否登录
        if (!currentUserProvider.isLoggedIn()) {
            return Result.success(HttpStatusEnum.OK, false);
        }

        // 获取当前用户
        Long currentUserId = currentUserProvider.currentUserId();

        // 检查是否已经点赞
        UserThumb existingThumb = getUserThumbRecord(currentUserId, questionId);

        return Result.success(HttpStatusEnum.OK, existingThumb != null);
    }

    /**
     * 获取题目的点赞数
     *
     * @param questionId 题目ID
     * @return 点赞数
     */
    @Override
    public Result<Integer> getQuestionThumbCount(Long questionId) {
        // 验证题目是否存在
        DtoValidationUtil.validateIdNotNullFormat(questionId, "题目");
        ThrowUtils.throwIfFalse(questionApi.exists(questionId), HttpStatusEnum.BAD_REQUEST, "题目不存在");

        return Result.success(HttpStatusEnum.OK, questionApi.getThumbCount(questionId));
    }

    /**
     * 获取用户点赞记录
     *
     * @param userId     用户ID
     * @param questionId 题目ID
     * @return 点赞记录
     */
    private UserThumb getUserThumbRecord(Long userId, Long questionId) {
        LambdaQueryWrapper<UserThumb> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(UserThumb::getUserId, userId)
                .eq(UserThumb::getQuestionId, questionId);
        return this.getOne(wrapper);
    }

    /**
     * 根据题目ID删除所有点赞记录（用于题目删除时清理）
     *
     * @param questionId 题目ID
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteAllThumbsByQuestionId(Long questionId) {
        // 参数校验
        DtoValidationUtil.validateIdFormat(questionId, "题目");

        // 查询该题目的所有点赞记录
        LambdaQueryWrapper<UserThumb> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(UserThumb::getQuestionId, questionId);

        List<UserThumb> thumbList = this.list(wrapper);
        if (thumbList.isEmpty()) {
            log.info("题目 {} 没有点赞记录，无需删除", questionId);
            Result.success(HttpStatusEnum.OK, true);
            return;
        }

        // 删除所有点赞记录
        boolean removeResult = this.remove(wrapper);
        ThrowUtils.throwIfFalse(removeResult, HttpStatusEnum.INTERNAL_SERVER_ERROR, "删除题目点赞记录失败");

        log.info("删除题目 {} 的所有点赞记录，共删除 {} 条记录", questionId, thumbList.size());
        Result.success(HttpStatusEnum.OK, true);
    }
}
