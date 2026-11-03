package com.coco8talk.dawnward.question.internal.service;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.question.internal.QuestionReviewConstant;
import com.coco8talk.dawnward.auth.api.AuthConstant;
import com.coco8talk.dawnward.common.exception.ErrorCode;
import com.coco8talk.dawnward.common.exception.ThrowUtils;
import com.coco8talk.dawnward.question.internal.persistence.QuestionMapper;
import com.coco8talk.dawnward.question.internal.persistence.QuestionReviewMapper;
import com.coco8talk.dawnward.question.internal.convert.QuestionReviewMapStruct;
import com.coco8talk.dawnward.question.internal.model.dto.QueryQuestionReviewDTO;
import com.coco8talk.dawnward.question.internal.model.dto.ReviewQuestionDTO;
import com.coco8talk.dawnward.question.internal.persistence.Question;
import com.coco8talk.dawnward.question.internal.persistence.QuestionReview;
import com.coco8talk.dawnward.user.api.UserView;
import com.coco8talk.dawnward.question.internal.model.vo.QuestionReviewVO;
import com.coco8talk.dawnward.question.internal.model.vo.QuestionReviewWithDetailVO;
import com.coco8talk.dawnward.question.internal.service.QuestionReviewService;
import com.coco8talk.dawnward.user.api.UserApi;
import com.coco8talk.dawnward.common.util.DtoValidationUtil;
import com.coco8talk.dawnward.auth.api.CurrentUserProvider;
import com.coco8talk.dawnward.common.util.QueryWrapperUtil;
import com.coco8talk.dawnward.common.cache.MultiLevelCache;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 题目审核service层实现类
 *
 * @author coco8talk
 * @description 针对表【question_review(题目审核表)】的数据库操作Service实现
 * @createDate 2025-07-05 19:58:33
 */
@Service
public class QuestionReviewServiceImpl extends ServiceImpl<QuestionReviewMapper, QuestionReview>
        implements QuestionReviewService {
    
    /**
     * 审核记录查询允许的排序字段：外部字段名 → 固定列
     */
    private static final Map<String, SFunction<QuestionReview, ?>> SORT_WHITELIST = Map.of(
        "id", QuestionReview::getId,
        "questionId", QuestionReview::getQuestionId,
        "reviewerId", QuestionReview::getReviewerId,
        "reviewStatus", QuestionReview::getReviewStatus,
        "reviewTime", QuestionReview::getReviewTime);

    private final UserApi userApi;
    private final CurrentUserProvider currentUserProvider;
    private final QuestionMapper questionMapper;
    private final MultiLevelCache questionDetailCache;

    public QuestionReviewServiceImpl(UserApi userApi,
                                     CurrentUserProvider currentUserProvider,
                                     QuestionMapper questionMapper,
                                     @Qualifier("questionDetailCache") MultiLevelCache questionDetailCache) {
        this.userApi = userApi;
        this.currentUserProvider = currentUserProvider;
        this.questionMapper = questionMapper;
        this.questionDetailCache = questionDetailCache;
    }
    
    /**
     * 审核题目（管理员）
     *
     * @param reviewQuestionDTO 审核信息
     * @return 审核结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public ApiResponse<Boolean> reviewQuestion(ReviewQuestionDTO reviewQuestionDTO) {
        // 参数校验（并检查题目是否存在）
        validateReviewQuestionDTO(reviewQuestionDTO);
        
        // 获取当前审核人
        Long currentUserId = currentUserProvider.currentUserId();

        // 以期望版本条件更新题目当前审核状态；版本已变化（被并发审核或用户编辑）则冲突，不写审核记录
        int updated = questionMapper.updateReviewStatusByVersion(
                reviewQuestionDTO.getQuestionId(), reviewQuestionDTO.getVersion(), reviewQuestionDTO.getReviewStatus());
        ThrowUtils.throwIfFalse(updated > 0, ErrorCode.CONFLICT, "题目已被修改或已被审核，请刷新后重试");

        // 审核状态变更后,事务提交时失效详情缓存:已缓存的"已通过"VO 若被改判驳回,必须清掉避免读到陈旧数据;回滚则保留
        questionDetailCache.evictAfterCommit("question:detail:" + reviewQuestionDTO.getQuestionId());

        // 同一事务内追加审核记录（只追加不覆盖）
        QuestionReview review = new QuestionReview();
        review.setQuestionId(reviewQuestionDTO.getQuestionId());
        review.setReviewerId(currentUserId);
        review.setReviewStatus(reviewQuestionDTO.getReviewStatus());
        review.setReviewMessage(reviewQuestionDTO.getReviewMessage());
        review.setReviewTime(LocalDateTime.now());
        ThrowUtils.throwIfFalse(this.save(review), ErrorCode.INTERNAL_SERVER_ERROR, "追加审核记录失败");
        return ApiResponse.success(ErrorCode.OK, true);
    }
    
    /**
     * 根据题目ID查询审核记录
     *
     * @param questionId 题目ID
     * @return 审核记录
     */
    @Override
    public ApiResponse<QuestionReviewVO> getReviewByQuestionId(Long questionId) {
        // 参数校验
        DtoValidationUtil.validateIdFormat(questionId, "题目");
        
        // 查询最新审核记录
        LambdaQueryWrapper<QuestionReview> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(QuestionReview::getQuestionId, questionId)
                .orderByDesc(QuestionReview::getReviewTime)
                .orderByDesc(QuestionReview::getId)
                .last("LIMIT 1");
        
        QuestionReview questionReview = this.getOne(wrapper);
        if (questionReview == null) {
            return ApiResponse.fail(ErrorCode.BAD_REQUEST, "该题目暂无审核记录");
        }
        
        // 转换为VO并填充额外信息
        QuestionReviewVO reviewVO = QuestionReviewMapStruct.INSTANCE.entityToVo(questionReview);
        fillReviewVoExtraInfo(List.of(reviewVO));
        
        return ApiResponse.success(ErrorCode.OK, reviewVO);
    }
    
    /**
     * 分页查询审核记录（管理员）
     *
     * @param queryQuestionReviewDTO 查询条件
     * @return 审核记录分页
     */
    @Override
    @SaCheckRole(AuthConstant.ADMIN_USER_ROLE)
    public ApiResponse<Page<QuestionReviewVO>> adminQueryReviewPage(QueryQuestionReviewDTO queryQuestionReviewDTO) {
        // 参数校验
        validateQueryQuestionReviewDTO(queryQuestionReviewDTO);
        
        // 构建查询条件
        LambdaQueryWrapper<QuestionReview> wrapper = createQueryWrapper(queryQuestionReviewDTO);
        
        // 执行分页查询
        Page<QuestionReview> reviewPage = this.page(
                new Page<>(queryQuestionReviewDTO.getCurrent(), queryQuestionReviewDTO.getPageSize()),
                wrapper
        );
        
        // 转换为VO并填充额外信息
        Page<QuestionReviewVO> voPage = QuestionReviewMapStruct.INSTANCE.entityPageToVoPage(reviewPage);
        fillReviewVoExtraInfo(voPage.getRecords());
        
        return ApiResponse.success(ErrorCode.OK, voPage);
    }
    
    /**
     * 获取待审核题目数量
     *
     * @return 待审核题目数量
     */
    @Override
    public ApiResponse<Long> getPendingReviewCount() {
        // 直接查询question表中review_status为待审核的题目数量
        LambdaQueryWrapper<Question> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Question::getReviewStatus, QuestionReviewConstant.REVIEW_STATUS_PENDING);
        
        long count = questionMapper.selectCount(wrapper);
        return ApiResponse.success(ErrorCode.OK, count);
    }
    
    /**
     * 获取待审核题目列表（包含题目详细信息）
     *
     * @param current  当前页
     * @param pageSize 页面大小
     * @return 待审核题目分页列表
     */
    @Override
    public ApiResponse<Page<QuestionReviewWithDetailVO>> getPendingReviewList(Integer current, Integer pageSize) {
        // 参数校验
        DtoValidationUtil.validatePageCurrentFormat(current);
        DtoValidationUtil.validatePageSizeFormat(pageSize);
        
        // 待审列表从题目当前审核状态查询
        LambdaQueryWrapper<Question> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Question::getReviewStatus, QuestionReviewConstant.REVIEW_STATUS_PENDING)
                .orderByDesc(Question::getUpdateTime)
                .orderByDesc(Question::getId);
        Page<Question> questionPage = questionMapper.selectPage(new Page<>(current, pageSize), wrapper);

        Page<QuestionReviewWithDetailVO> voPage = new Page<>();
        voPage.setCurrent(questionPage.getCurrent());
        voPage.setSize(questionPage.getSize());
        voPage.setTotal(questionPage.getTotal());
        voPage.setRecords(questionPage.getRecords().stream().map(question -> {
            QuestionReviewWithDetailVO vo = QuestionReviewMapStruct.INSTANCE.questionToPendingVO(question);
            vo.setReviewStatusDesc(getReviewStatusDesc(question.getReviewStatus()));
            return vo;
        }).collect(Collectors.toList()));
        return ApiResponse.success(ErrorCode.OK, voPage);
    }

    private LambdaQueryWrapper<QuestionReview> createQueryWrapper(QueryQuestionReviewDTO queryQuestionReviewDTO) {
        LambdaQueryWrapper<QuestionReview> wrapper = new LambdaQueryWrapper<>();
        
        // 审核记录ID
        if (queryQuestionReviewDTO.getId() != null) {
            wrapper.eq(QuestionReview::getId, queryQuestionReviewDTO.getId());
        }
        // 题目ID
        if (queryQuestionReviewDTO.getQuestionId() != null) {
            wrapper.eq(QuestionReview::getQuestionId, queryQuestionReviewDTO.getQuestionId());
        }
        // 审核人ID
        if (queryQuestionReviewDTO.getReviewerId() != null) {
            wrapper.eq(QuestionReview::getReviewerId, queryQuestionReviewDTO.getReviewerId());
        }
        // 审核状态
        if (queryQuestionReviewDTO.getReviewStatus() != null) {
            wrapper.eq(QuestionReview::getReviewStatus, queryQuestionReviewDTO.getReviewStatus());
        }
        // 审核时间范围
        if (queryQuestionReviewDTO.getReviewStartTime() != null) {
            wrapper.ge(QuestionReview::getReviewTime, queryQuestionReviewDTO.getReviewStartTime());
        }
        if (queryQuestionReviewDTO.getReviewEndTime() != null) {
            wrapper.le(QuestionReview::getReviewTime, queryQuestionReviewDTO.getReviewEndTime());
        }
        // 排序
        String sortField = queryQuestionReviewDTO.getSortField();
        String sortOrder = queryQuestionReviewDTO.getSortOrder();
        if (StringUtils.isAllBlank(sortField, sortOrder)) {
            // 默认按审核时间倒序
            wrapper.orderByDesc(QuestionReview::getReviewTime).orderByDesc(QuestionReview::getId);
        } else {
            QueryWrapperUtil.applySorting(wrapper, sortField, sortOrder, SORT_WHITELIST);
        }
        
        return wrapper;
    }
    
    /**
     * 填充审核VO的额外信息
     *
     * @param reviewVOList 审核VO列表
     */
    private void fillReviewVoExtraInfo(List<QuestionReviewVO> reviewVOList) {
        if (reviewVOList == null || reviewVOList.isEmpty()) {
            return;
        }
        
        // 批量获取题目信息
        Set<Long> questionIds = reviewVOList.stream()
                .map(QuestionReviewVO::getQuestionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        
        Map<Long, Question> questionMap = Collections.emptyMap();
        if (!questionIds.isEmpty()) {
            List<Question> questions = questionMapper.selectByIds(questionIds);
            questionMap = questions.stream()
                    .collect(Collectors.toMap(Question::getId, question -> question));
        }
        
        // 批量获取审核人信息
        Set<Long> reviewerIds = reviewVOList.stream()
                .map(QuestionReviewVO::getReviewerId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        
        Map<Long, UserView> reviewerMap = Collections.emptyMap();
        if (!reviewerIds.isEmpty()) {
            List<UserView> reviewers = userApi.getByIds(reviewerIds);
            reviewerMap = reviewers.stream()
                    .collect(Collectors.toMap(UserView::id, user -> user));
        }
        
        // 填充额外信息
        for (QuestionReviewVO reviewVO : reviewVOList) {
            // 填充题目标题
            if (reviewVO.getQuestionId() != null) {
                Question question = questionMap.get(reviewVO.getQuestionId());
                if (question != null) {
                    reviewVO.setQuestionTitle(question.getTitle());
                    reviewVO.setQuestionVersion(question.getVersion());
                }
            }
            
            // 填充审核人名称
            if (reviewVO.getReviewerId() != null) {
                UserView reviewer = reviewerMap.get(reviewVO.getReviewerId());
                if (reviewer != null) {
                    reviewVO.setReviewerName(reviewer.userName());
                }
            }
            
            // 填充审核状态描述
            if (reviewVO.getReviewStatus() != null) {
                reviewVO.setReviewStatusDesc(getReviewStatusDesc(reviewVO.getReviewStatus()));
            }
        }
    }
    
    /**
     * 获取审核状态描述
     *
     * @param reviewStatus 审核状态
     * @return 状态描述
     */
    private String getReviewStatusDesc(Integer reviewStatus) {
        return switch (reviewStatus) {
            case QuestionReviewConstant.REVIEW_STATUS_PENDING -> QuestionReviewConstant.REVIEW_STATUS_PENDING_DESC;
            case QuestionReviewConstant.REVIEW_STATUS_APPROVED -> QuestionReviewConstant.REVIEW_STATUS_APPROVED_DESC;
            case QuestionReviewConstant.REVIEW_STATUS_REJECTED -> QuestionReviewConstant.REVIEW_STATUS_REJECTED_DESC;
            default -> "未知状态";
        };
    }
    
    // ========== 参数校验方法 ==========
    
    /**
     * 验证审核题目DTO
     *
     * @param reviewQuestionDTO 审核题目DTO
     */
    private void validateReviewQuestionDTO(ReviewQuestionDTO reviewQuestionDTO) {
        DtoValidationUtil.validateEntityExists(reviewQuestionDTO.getQuestionId(), questionMapper::selectById, "题目");
        // 审核动作只接受通过或拒绝
        ThrowUtils.throwIfFalse(
                Objects.equals(reviewQuestionDTO.getReviewStatus(), QuestionReviewConstant.REVIEW_STATUS_APPROVED)
                        || Objects.equals(reviewQuestionDTO.getReviewStatus(), QuestionReviewConstant.REVIEW_STATUS_REJECTED),
                ErrorCode.BAD_REQUEST,
                "审核动作只能为通过或拒绝");
        validateReviewMessage(reviewQuestionDTO.getReviewMessage());
    }
    
    /**
     * 验证查询审核记录DTO
     *
     * @param queryQuestionReviewDTO 查询审核记录DTO
     */
    private void validateQueryQuestionReviewDTO(QueryQuestionReviewDTO queryQuestionReviewDTO) {
        DtoValidationUtil.validateIdFormat(queryQuestionReviewDTO.getId(), "审核记录");
        DtoValidationUtil.validateIdFormat(queryQuestionReviewDTO.getQuestionId(), "题目");
        DtoValidationUtil.validateIdFormat(queryQuestionReviewDTO.getReviewerId(), "审核记录");
        DtoValidationUtil.validatePageCurrentFormat(queryQuestionReviewDTO.getCurrent());
        DtoValidationUtil.validatePageSizeFormat(queryQuestionReviewDTO.getPageSize());
        validateReviewStatus(queryQuestionReviewDTO.getReviewStatus());
    }
    
    /**
     * 验证审核状态
     *
     * @param reviewStatus 审核状态
     */
    private void validateReviewStatus(Integer reviewStatus) {
        ThrowUtils.throwIfTrue(
                reviewStatus != null && (reviewStatus < QuestionReviewConstant.REVIEW_STATUS_PENDING ||
                        reviewStatus > QuestionReviewConstant.REVIEW_STATUS_REJECTED),
                ErrorCode.BAD_REQUEST,
                "审核状态不正确");
    }
    
    /**
     * 验证审核意见
     *
     * @param reviewMessage 审核意见
     */
    private void validateReviewMessage(String reviewMessage) {
        ThrowUtils.throwIfTrue(
                StringUtils.isNotBlank(reviewMessage) &&
                        reviewMessage.length() > QuestionReviewConstant.REVIEW_MESSAGE_MAX_LENGTH,
                ErrorCode.BAD_REQUEST,
                "审核意见长度不能超过" + QuestionReviewConstant.REVIEW_MESSAGE_MAX_LENGTH + "个字符");
    }
}




