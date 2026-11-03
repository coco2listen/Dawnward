package com.coco8talk.dawnward.interaction.internal.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.coco8talk.dawnward.shared.Result;
import com.coco8talk.dawnward.shared.HttpStatusEnum;
import com.coco8talk.dawnward.shared.ThrowUtils;
import com.coco8talk.dawnward.interaction.internal.persistence.UserFavouriteMapper;
import com.coco8talk.dawnward.interaction.internal.persistence.UserFavourite;
import com.coco8talk.dawnward.question.QuestionApi;
import com.coco8talk.dawnward.question.QuestionForBankVO;
import com.coco8talk.dawnward.shared.util.DtoValidationUtil;
import com.coco8talk.dawnward.auth.CurrentUserProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 题目收藏service层实现类
 *
 * @author coco8talk
 * @description 针对表【user_favourite(用户收藏表)】的数据库操作Service实现
 * @createDate 2025-06-22 23:21:23
 */
@Service
@Slf4j
public class UserFavouriteServiceImpl extends ServiceImpl<UserFavouriteMapper, UserFavourite>
    implements UserFavouriteService {

    private final CurrentUserProvider currentUserProvider;
    private final QuestionApi questionApi;
    private final TransactionTemplate transactionTemplate;

    public UserFavouriteServiceImpl(QuestionApi questionApi,
                                    CurrentUserProvider currentUserProvider,
                                    TransactionTemplate transactionTemplate) {
        this.currentUserProvider = currentUserProvider;
        this.questionApi = questionApi;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * 收藏题目
     *
     * @param questionId 题目ID
     * @return 收藏结果
     */
    @Override
    public Result<Boolean> favouriteQuestion(Long questionId) {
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
        UserFavourite record = new UserFavourite();
        record.setUserId(currentUserId);
        record.setQuestionId(questionId);
        record.setCreateTime(LocalDateTime.now());
        try {
            transactionTemplate.executeWithoutResult(status -> {
                int inserted = getBaseMapper().insert(record);
                ThrowUtils.throwIfFalse(inserted == 1, HttpStatusEnum.INTERNAL_SERVER_ERROR, "收藏失败");
                questionApi.incrementFavourCount(questionId, 1);
            });
        } catch (DuplicateKeyException e) {
            return Result.fail(HttpStatusEnum.CONFLICT, "已经收藏过该题目");
        }

        log.info("用户 {} 收藏题目 {}", currentUserId, questionId);
        return Result.success(HttpStatusEnum.OK, true);
    }

    /**
     * 取消收藏题目
     *
     * @param questionId 题目ID
     * @return 取消收藏结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Result<Boolean> unFavouriteQuestion(Long questionId) {
        // 验证题目是否存在
        DtoValidationUtil.validateIdNotNullFormat(questionId, "题目");
        ThrowUtils.throwIfFalse(questionApi.exists(questionId), HttpStatusEnum.BAD_REQUEST, "题目不存在");

        // 获取当前用户
        Long currentUserId = currentUserProvider.currentUserId();

        // 以实际删除行数决定是否减计数:0 行说明已被取消或从未收藏
        LambdaQueryWrapper<UserFavourite> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(UserFavourite::getUserId, currentUserId)
                .eq(UserFavourite::getQuestionId, questionId);
        int deleted = getBaseMapper().delete(wrapper);
        if (deleted == 0) {
            return Result.fail(HttpStatusEnum.BAD_REQUEST, "尚未收藏该题目");
        }

        // 更新题目收藏数
        questionApi.incrementFavourCount(questionId, -1);

        log.info("用户 {} 取消收藏题目 {}", currentUserId, questionId);
        return Result.success(HttpStatusEnum.OK, true);
    }

    /**
     * 检查用户是否已收藏题目
     *
     * @param questionId 题目ID
     * @return 是否已收藏
     */
    @Override
    public Result<Boolean> hasFavouriteQuestion(Long questionId) {
        // 参数校验
        DtoValidationUtil.validateIdFormat(questionId, "题目");

        // 检查用户是否登录
        if (!currentUserProvider.isLoggedIn()) {
            return Result.success(HttpStatusEnum.OK, false);
        }

        // 获取当前用户
        Long currentUserId = currentUserProvider.currentUserId();

        // 检查是否已经收藏
        UserFavourite existingFavourite = getUserFavouriteRecord(currentUserId, questionId);

        return Result.success(HttpStatusEnum.OK, existingFavourite != null);
    }

    /**
     * 获取题目的收藏数
     *
     * @param questionId 题目ID
     * @return 收藏数
     */
    @Override
    public Result<Integer> getQuestionFavourCount(Long questionId) {
        // 验证题目是否存在
        DtoValidationUtil.validateIdNotNullFormat(questionId, "题目");
        ThrowUtils.throwIfFalse(questionApi.exists(questionId), HttpStatusEnum.BAD_REQUEST, "题目不存在");

        return Result.success(HttpStatusEnum.OK, questionApi.getFavourCount(questionId));
    }

    /**
     * 获取用户收藏的题目列表
     *
     * @param current  当前页
     * @param pageSize 页面大小
     * @return 收藏的题目列表
     */
    @Override
    public Result<Page<QuestionForBankVO>> getUserFavouriteQuestions(Integer current, Integer pageSize) {
        // 参数校验
        DtoValidationUtil.validatePageCurrentFormat(current);
        DtoValidationUtil.validatePageSizeFormat(pageSize);

        // 获取当前用户
        Long currentUserId = currentUserProvider.currentUserId();

        // 查询用户收藏的题目ID列表
        LambdaQueryWrapper<UserFavourite> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(UserFavourite::getUserId, currentUserId)
               .orderByDesc(UserFavourite::getCreateTime);

        Page<UserFavourite> favouritePage = this.page(new Page<>(current, pageSize), wrapper);

        // 获取题目ID列表
        List<Long> questionIds = favouritePage.getRecords().stream()
                                              .map(UserFavourite::getQuestionId)
                                              .collect(Collectors.toList());

        //根据题目Id列表获取题目简要信息
        Page<QuestionForBankVO> questionForBankVoPage =
            questionApi.queryApprovedForBank(
                questionIds, current, pageSize, favouritePage.getTotal());

        return Result.success(HttpStatusEnum.OK, questionForBankVoPage);
    }

    /**
     * 获取用户收藏记录
     *
     * @param userId     用户ID
     * @param questionId 题目ID
     * @return 收藏记录
     */
    private UserFavourite getUserFavouriteRecord(Long userId, Long questionId) {
        LambdaQueryWrapper<UserFavourite> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(UserFavourite::getUserId, userId)
               .eq(UserFavourite::getQuestionId, questionId);
        return this.getOne(wrapper);
    }

    /**
     * 根据题目ID删除所有收藏记录（用于题目删除时清理）
     *
     * @param questionId 题目ID
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteAllFavouritesByQuestionId(Long questionId) {
        // 参数校验
        DtoValidationUtil.validateIdFormat(questionId, "题目");

        // 查询该题目的所有收藏记录
        LambdaQueryWrapper<UserFavourite> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(UserFavourite::getQuestionId, questionId);

        List<UserFavourite> favouriteList = this.list(wrapper);
        if (favouriteList.isEmpty()) {
            log.info("题目 {} 没有收藏记录，无需删除", questionId);
            Result.success(HttpStatusEnum.OK, true);
            return;
        }

        // 删除所有收藏记录
        boolean removeResult = this.remove(wrapper);
        ThrowUtils.throwIfFalse(removeResult, HttpStatusEnum.INTERNAL_SERVER_ERROR, "删除题目收藏记录失败");

        log.info("删除题目 {} 的所有收藏记录，共删除 {} 条记录", questionId, favouriteList.size());
        Result.success(HttpStatusEnum.OK, true);
    }
}
