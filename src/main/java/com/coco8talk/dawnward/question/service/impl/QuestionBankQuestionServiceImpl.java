package com.coco8talk.dawnward.question.service.impl;

import com.coco8talk.dawnward.question.service.QuestionBankQuestionService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.coco8talk.dawnward.auth.api.CurrentUserProvider;
import com.coco8talk.dawnward.question.api.QuestionForBankVO;
import com.coco8talk.dawnward.question.convert.QuestionBankQuestionConverter;
import com.coco8talk.dawnward.question.model.dto.CreateQbqDTO;
import com.coco8talk.dawnward.question.mapper.QuestionBankMapper;
import com.coco8talk.dawnward.question.model.entity.QuestionBankQuestion;
import com.coco8talk.dawnward.question.mapper.QuestionBankQuestionMapper;
import com.coco8talk.dawnward.question.model.entity.Question;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import com.coco8talk.dawnward.common.exception.ErrorCode;
import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.common.exception.ThrowUtils;
import com.coco8talk.dawnward.common.util.DtoValidationUtil;
import com.coco8talk.dawnward.user.api.UserApi;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 题目-题库服务层实现类
 *
 * @author coco8talk
 * @description 针对表【question_bank_question(题库-题目关联表)】的数据库操作Service实现
 * @createDate 2025-06-22 23:21:17
 */
@Service
@Slf4j
public class QuestionBankQuestionServiceImpl extends ServiceImpl<QuestionBankQuestionMapper, QuestionBankQuestion>
    implements QuestionBankQuestionService {

    /** “题库 + 题目”唯一键名，见建表脚本 */
    private static final String RELATION_UNIQUE_KEY = "uk_question_bank_id_question_id";
    
    private final QuestionBankMapper questionBankMapper;
    private final QuestionMapper questionMapper;
    private final CurrentUserProvider currentUserProvider;
    private final UserApi userApi;

    public QuestionBankQuestionServiceImpl(QuestionBankMapper questionBankMapper,
                                           QuestionMapper questionMapper,
                                           CurrentUserProvider currentUserProvider, UserApi userApi) {
        this.questionBankMapper = questionBankMapper;
        this.questionMapper = questionMapper;
        this.currentUserProvider = currentUserProvider;
        this.userApi = userApi;
    }
    
    /**
     * 将 题目-题库关联信息写入关联表
     *
     * <p>先按题目、用户、题库的顺序做普通读校验，再在事务内对题库、题目加共享锁复核仍然存活，
     * 最后用普通 INSERT 写入；只有违反“题库 + 题目”唯一键才视为已存在。
     *
     * @param createQbqDTO 关联信息封装类
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void adminCreateQbq(CreateQbqDTO createQbqDTO) {
        //1.检查参数是否合法并判断是否存在
        Long questionId = createQbqDTO.getQuestionId();
        DtoValidationUtil.validateEntityExists(questionId, questionMapper::selectById, "题目");
        Long createUserId = createQbqDTO.getCreateUserId();
        DtoValidationUtil.validateEntityExists(createUserId, userApi::getById, "用户");
        Long questionBankId = createQbqDTO.getQuestionBankId();
        DtoValidationUtil.validateEntityExists(questionBankId, questionBankMapper::selectById, "题库");
        //2.根据 questionId 和 questionBankId 判断关联信息是否存在
        LambdaQueryWrapper<QuestionBankQuestion> wrapper = Wrappers.lambdaQuery(QuestionBankQuestion.class)
                                                                   .eq(QuestionBankQuestion::getQuestionId, questionId)
                                                                   .eq(QuestionBankQuestion::getQuestionBankId, questionBankId)
                                                                   .select(QuestionBankQuestion::getId);
        QuestionBankQuestion bqbFromDb = this.getOne(wrapper);
        ThrowUtils.throwIfNotNull(bqbFromDb, ErrorCode.BAD_REQUEST, "当前题目已存在于此题库");
        //3.加共享锁复核题库、题目仍然存活（两步之间可能被并发删除）
        lockBankForShare(questionBankId);
        ThrowUtils.throwIfTrue(questionMapper.lockByIdsForShare(List.of(questionId)).isEmpty(),
            ErrorCode.BAD_REQUEST, "题目不存在");
        //4.写入
        QuestionBankQuestion qbqToDb = QuestionBankQuestionConverter.INSTANCE.createDtoToEntity(createQbqDTO);
        try {
            boolean saveResult = this.save(qbqToDb);
            ThrowUtils.throwIfFalse(saveResult, ErrorCode.INTERNAL_SERVER_ERROR, "关联信息写入数据库失败");
        } catch (DuplicateKeyException e) {
            ThrowUtils.throwIfTrue(isRelationUniqueKeyViolation(e), ErrorCode.BAD_REQUEST, "当前题目已存在于此题库");
            throw e;
        }
    }
    
    /**
     * 根据 题目Id 删除 题目-题库关联信息
     *
     * @param id 题目Id
     */
    @Override
    public void deleteQbqByQuestionId(Long id) {
        //1.检查题目Id是否合法
        DtoValidationUtil.validateIdFormat(id, "题目");
        
        //2.直接按题目Id删除，没有关联记录（删除 0 行）属于正常情况
        deleteQbqByQuestionIds(id == null ? List.of() : List.of(id));
    }
    
    @Override
    public void deleteQbqByQuestionIds(List<Long> questionIds) {
        if (questionIds == null || questionIds.isEmpty()) {
            return;
        }
        getBaseMapper().deleteByQuestionIds(questionIds);
    }
    
    /**
     * 根据题库ID获取题目列表（用于题库查询）
     *
     * @param questionBankId 题库ID
     * @param current        当前页
     * @param pageSize       页面大小
     * @return 题目列表（QuestionForBankVO格式）
     */
    @Override
    public ApiResponse<Page<QuestionForBankVO>> getQuestionsForBankById(Long questionBankId, Integer current, Integer pageSize) {
        // 参数校验
        DtoValidationUtil.validatePageCurrentFormat(current);
        DtoValidationUtil.validatePageSizeFormat(pageSize);
        // 检查题库是否存在
        DtoValidationUtil.validateEntityExists(questionBankId, questionBankMapper::selectById, "题库");
        
        // 可见性过滤、排序、计数与分页在同一条 SQL 内完成
        Page<QuestionForBankVO> questionForBankVoPage =
            getBaseMapper().selectVisibleQuestionsByBankId(new Page<>(current, pageSize), questionBankId);

        return ApiResponse.success(ErrorCode.OK, questionForBankVoPage);
    }
    
    /**
     * 批量添加题目到题库
     *
     * @param questionBankId 题库ID
     * @param questionIds    题目ID列表
     * @return 添加结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public ApiResponse<Boolean> adminBatchAddQuestionsToBank(Long questionBankId, List<Long> questionIds) {
        // 通用的参数校验和去重处理
        Set<Long> existingQuestionIdSet = validateAndDeduplicateQuestionIds(questionBankId, questionIds);
        if (existingQuestionIdSet == null) {
            return ApiResponse.fail(ErrorCode.BAD_REQUEST, "题目ID列表中没有有效的题目");
        }
        
        // 1.获取当前用户Id
        Long currentUserId = currentUserProvider.currentUserId();
        
        // 3.查询已存在的关联关系
        LambdaQueryWrapper<QuestionBankQuestion> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(QuestionBankQuestion::getQuestionBankId, questionBankId)
               .in(QuestionBankQuestion::getQuestionId, existingQuestionIdSet)
               .select(QuestionBankQuestion::getQuestionId);
        List<QuestionBankQuestion> existingRelations = this.list(wrapper);
        
        // 4.使用HashSet进行O(1)查找，根据题目 Id与查出的关联 过滤 已存在的题目-题库关联表
        Set<Long> existingRelationQuestionIdSet = existingRelations.stream()
                                                                   .map(QuestionBankQuestion::getQuestionId)
                                                                   .collect(Collectors.toSet());
        List<Long> newQuestionIds = existingQuestionIdSet.stream()
                                                         .filter(id -> !existingRelationQuestionIdSet.contains(id))
                                                         .toList();
        
        if (newQuestionIds.isEmpty()) {
            log.warn("题目ID列表中没有可以添加的题目: {}", questionIds);
            return ApiResponse.fail(ErrorCode.BAD_REQUEST, "题目ID列表中没有有效的题目");
        }
        
        // 5.加共享锁复核：先题库、再题目（按 ID 升序），被并发删除的题库报“不存在”，被并发删除的题目被过滤
        lockBankForShare(questionBankId);
        List<Long> lockedQuestionIds = questionMapper.lockByIdsForShare(newQuestionIds);
        if (lockedQuestionIds.isEmpty()) {
            log.warn("题目ID列表中没有可以添加的题目: {}", questionIds);
            return ApiResponse.fail(ErrorCode.BAD_REQUEST, "题目ID列表中没有有效的题目");
        }
        
        // 6.逐条普通 INSERT，只有违反唯一键才视为已存在，整个事务回滚
        try {
            for (Long questionId : lockedQuestionIds) {
                QuestionBankQuestion qbq = new QuestionBankQuestion();
                qbq.setQuestionBankId(questionBankId);
                qbq.setQuestionId(questionId);
                qbq.setCreateUserId(currentUserId);
                qbq.setCreateTime(LocalDateTime.now());
                boolean saveResult = this.save(qbq);
                ThrowUtils.throwIfFalse(saveResult, ErrorCode.INTERNAL_SERVER_ERROR, "批量添加题目失败");
            }
        } catch (DuplicateKeyException e) {
            ThrowUtils.throwIfTrue(isRelationUniqueKeyViolation(e),
                ErrorCode.BAD_REQUEST, "题目ID列表中没有有效的题目");
            throw e;
        }
        
        log.info("用户 {} 批量添加 {} 个题目到题库 {}", currentUserId, lockedQuestionIds.size(), questionBankId);
        return ApiResponse.success(ErrorCode.OK, true);
    }
    
    /**
     * 批量从题库移除题目
     *
     * @param questionBankId 题库ID
     * @param questionIdList 题目ID列表
     * @return 移除结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public ApiResponse<Boolean> adminBatchRemoveQuestionsFromBank(Long questionBankId, List<Long> questionIdList) {
        // 通用的参数校验和去重处理
        Set<Long> questionIdsSet = validateAndDeduplicateQuestionIds(questionBankId, questionIdList);
        if (questionIdsSet == null) {
            return ApiResponse.fail(ErrorCode.BAD_REQUEST, "题目ID列表中的题目全部不存在");
        }
        
        // 1.获取当前用户Id
        Long currentUserId = currentUserProvider.currentUserId();
        
        // 2. 加共享锁复核题库仍然存活，再删除关联记录
        lockBankForShare(questionBankId);
        LambdaQueryWrapper<QuestionBankQuestion> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(QuestionBankQuestion::getQuestionBankId, questionBankId)
               .in(QuestionBankQuestion::getQuestionId, questionIdsSet);
        
        boolean removeResult = this.remove(wrapper);
        ThrowUtils.throwIfFalse(removeResult, ErrorCode.INTERNAL_SERVER_ERROR, "批量移除题目失败");
        
        log.info("用户 {} 批量从题库 {} 移除 {} 个题目", currentUserId, questionBankId, questionIdsSet.size());
        return ApiResponse.success(ErrorCode.OK, true);
    }
    
    /**
     * 对题库行加共享锁并复核仍然存活；被并发删除时与普通读校验报同样的“题库不存在”。
     */
    private void lockBankForShare(Long questionBankId) {
        ThrowUtils.throwIfNull(questionBankMapper.lockByIdForShare(questionBankId),
            ErrorCode.BAD_REQUEST, "题库不存在");
    }
    
    /**
     * 判断重复键异常是否由“题库 + 题目”唯一键引起，其他唯一键冲突不当作“已存在”。
     */
    private static boolean isRelationUniqueKeyViolation(DuplicateKeyException e) {
        String message = e.getMostSpecificCause().getMessage();
        return message != null && message.contains(RELATION_UNIQUE_KEY);
    }
    
    /**
     * 验证参数并去重题目ID列表
     *
     * @param questionBankId 题库ID
     * @param questionIds    题目ID列表
     * @return 去重后的题目ID列表
     */
    private Set<Long> validateAndDeduplicateQuestionIds(Long questionBankId, List<Long> questionIds) {
        // 参数校验
        validateQuestionIdsFormat(questionIds);
        // 1.检查题库是否存在
        DtoValidationUtil.validateEntityExists(questionBankId, questionBankMapper::selectById, "题库");
        
        // 2.去重，避免重复处理
        List<Long> uniqueQuestionIds = questionIds.stream()
                                                  .distinct()
                                                  .toList();
        // 3.检查题目是否存在
        List<Question> existingQuestions = questionMapper.selectByIds(uniqueQuestionIds);
        Set<Long> existingQuestionIdSet = existingQuestions.stream()
                                                           .map(Question::getId)
                                                           .collect(Collectors.toSet());
        // 4.如果没有有效的题目ID，直接返回null
        if (existingQuestions.isEmpty()) {
            log.warn("题目ID列表中没有有效的题目: {}", questionIds);
            return null;
        }
        // 5.如果存在题目ID在数据库中不存在，记录日志
        if (existingQuestions.size() != uniqueQuestionIds.size()) {
            List<Long> notExistingQuestionIds = questionIds.stream()
                                                           .filter(q -> !existingQuestionIdSet.contains(q))
                                                           .toList();
            log.warn("以下题目ID在数据库中不存在: {}", notExistingQuestionIds);
        }
        return existingQuestionIdSet;
    }
    
    /**
     * 检查题目Id列表是否合法（用于批量添加和批量删除）
     *
     * @param questionIds 待检查的题目Id列表
     */
    private void validateQuestionIdsFormat(List<Long> questionIds) {
        ThrowUtils.throwIfTrue(questionIds.isEmpty(), ErrorCode.BAD_REQUEST, "题目ID列表不能为空");
        ThrowUtils.throwIfTrue(questionIds.size() > 100, ErrorCode.BAD_REQUEST, "批量移除题目数量不能超过100");
    }
    
}




