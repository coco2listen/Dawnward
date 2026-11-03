package com.coco8talk.dawnward.question;

import com.coco8talk.dawnward.common.exception.BusinessException;
import com.coco8talk.dawnward.question.model.dto.CreateQbqDTO;
import com.coco8talk.dawnward.question.service.QuestionBankQuestionService;
import com.coco8talk.dawnward.user.model.entity.User;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 题库删除与题目关联写入的错误契约：删除题库的四类错误、两条“已存在”提示，
 * 以及多项校验同时失败时报出哪一项。
 *
 * <p>这些是特征化测试，固定实现并发保护之前就已存在的外部行为；加锁、事务与计数改造都不得改变它们。
 * HTTP 状态码与 {@code ApiResponse.code} 一致（ADR 0001），两者都断言。
 */
class QuestionBankRelationErrorContractTest extends AbstractQuestionBankRelationTest {

    private static final long MISSING_ID = 9_000_000_000_000_001L;

    @Autowired
    QuestionBankQuestionService questionBankQuestionService;

    // ========== 删除题库 ==========

    @Test
    void deleteBank_withoutId_returns400WithIdMessage() throws Exception {
        Cookie admin = login(insertAdmin());

        assertThat(deleteBank(admin, "")).isEqualTo(new Outcome(400, 400, "请传入正确的题库Id"));
    }

    @Test
    void deleteBank_nonPositiveId_returns400() throws Exception {
        Cookie admin = login(insertAdmin());

        Outcome outcome = deleteBank(admin, "\"id\":\"0\"");

        assertThat(outcome.status()).isEqualTo(400);
        assertThat(outcome.code()).isEqualTo(400);
    }

    @Test
    void deleteBank_missing_returns400NotFound() throws Exception {
        Cookie admin = login(insertAdmin());

        assertThat(deleteBank(admin, MISSING_ID)).isEqualTo(new Outcome(400, 400, "题库不存在"));
    }

    @Test
    void deleteBank_withQuestions_returns400AndKeepsBankAndRelations() throws Exception {
        User admin = insertAdmin();
        Cookie cookie = login(admin);
        long bankId = seedBank(admin);
        long questionId = seedQuestion(admin);
        relate(bankId, questionId, admin.getId());

        assertThat(deleteBank(cookie, bankId)).isEqualTo(new Outcome(400, 400, "题库中有题目不允许删除题库"));

        assertThat(bankDeleted(bankId)).isZero();
        assertThat(relatedQuestionIds(bankId)).containsExactly(questionId);
    }

    @Test
    void deleteBank_empty_marksDeletedWithRowId() throws Exception {
        User admin = insertAdmin();
        long bankId = seedBank(admin);

        Outcome outcome = deleteBank(login(admin), bankId);

        assertThat(outcome.status()).isEqualTo(200);
        assertThat(outcome.code()).isEqualTo(200);
        assertThat(bankDeleted(bankId)).isEqualTo(bankId);
    }

    @Test
    void deleteBank_softDeletedBankWithLeftoverRelations_reportsNotFoundBeforeNonEmpty() throws Exception {
        User admin = insertAdmin();
        Cookie cookie = login(admin);
        long bankId = seedBank(admin);
        relate(bankId, seedQuestion(admin), admin.getId());
        jdbcTemplate.update("update question_bank set deleted = id where id = ?", bankId);

        assertThat(deleteBank(cookie, bankId)).isEqualTo(new Outcome(400, 400, "题库不存在"));
    }

    // ========== 批量添加：校验顺序与“已存在”提示 ==========

    @Test
    void addBatch_emptyListAndMissingBank_reportsListFirst() throws Exception {
        Cookie admin = login(insertAdmin());

        assertThat(addBatch(admin, MISSING_ID)).isEqualTo(new Outcome(400, 400, "题目ID列表不能为空"));
    }

    @Test
    void addBatch_overLimitAndMissingBank_reportsLimitFirst() throws Exception {
        Cookie admin = login(insertAdmin());
        long[] ids = new long[101];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = MISSING_ID + i;
        }

        assertThat(addBatch(admin, MISSING_ID, ids)).isEqualTo(new Outcome(400, 400, "批量移除题目数量不能超过100"));
    }

    @Test
    void addBatch_missingBankAndMissingQuestions_reportsBankFirst() throws Exception {
        Cookie admin = login(insertAdmin());

        assertThat(addBatch(admin, MISSING_ID, MISSING_ID + 1)).isEqualTo(new Outcome(400, 400, "题库不存在"));
    }

    @Test
    void addBatch_noValidQuestions_returns400() throws Exception {
        User admin = insertAdmin();
        long bankId = seedBank(admin);

        assertThat(addBatch(login(admin), bankId, MISSING_ID))
            .isEqualTo(new Outcome(400, 400, "题目ID列表中没有有效的题目"));
        assertThat(relationCount(bankId)).isZero();
    }

    @Test
    void addBatch_allAlreadyInBank_returns400AndKeepsRelations() throws Exception {
        User admin = insertAdmin();
        long bankId = seedBank(admin);
        long q1 = seedQuestion(admin);
        long q2 = seedQuestion(admin);
        relate(bankId, q1, admin.getId());
        relate(bankId, q2, admin.getId());

        assertThat(addBatch(login(admin), bankId, q1, q2))
            .isEqualTo(new Outcome(400, 400, "题目ID列表中没有有效的题目"));
        assertThat(relatedQuestionIds(bankId)).containsExactly(q1, q2);
    }

    @Test
    void addBatch_mixOfNewExistingAndInvalid_addsOnlyNewValidOnes() throws Exception {
        User admin = insertAdmin();
        long bankId = seedBank(admin);
        long existing = seedQuestion(admin);
        long fresh = seedQuestion(admin);
        relate(bankId, existing, admin.getId());

        Outcome outcome = addBatch(login(admin), bankId, existing, fresh, MISSING_ID);

        assertThat(outcome.status()).isEqualTo(200);
        assertThat(outcome.code()).isEqualTo(200);
        assertThat(relatedQuestionIds(bankId)).containsExactly(existing, fresh);
    }

    @Test
    void addBatch_sameRequestTwice_secondIsRejectedAndNoDuplicateRows() throws Exception {
        User admin = insertAdmin();
        Cookie cookie = login(admin);
        long bankId = seedBank(admin);
        long q1 = seedQuestion(admin);
        long q2 = seedQuestion(admin);

        assertThat(addBatch(cookie, bankId, q1, q2).code()).isEqualTo(200);
        assertThat(addBatch(cookie, bankId, q1, q2)).isEqualTo(new Outcome(400, 400, "题目ID列表中没有有效的题目"));

        assertThat(relatedQuestionIds(bankId)).containsExactly(q1, q2);
    }

    @Test
    void batchDeleteQuestions_acrossBanks_removesOnlyDeletedQuestionsRelations() throws Exception {
        User admin = insertAdmin();
        Cookie cookie = login(admin);
        long bankA = seedBank(admin);
        long bankB = seedBank(admin);
        long gone1 = seedQuestion(admin);
        long gone2 = seedQuestion(admin);
        long kept = seedQuestion(admin);
        relate(bankA, gone1, admin.getId());
        relate(bankA, kept, admin.getId());
        relate(bankB, gone1, admin.getId());
        relate(bankB, gone2, admin.getId());

        Outcome outcome = batchDeleteQuestions(cookie, gone1, gone2);

        assertThat(outcome.status()).isEqualTo(200);
        assertThat(relatedQuestionIds(bankA)).containsExactly(kept);
        assertThat(relatedQuestionIds(bankB)).isEmpty();
        assertThat(questionDeleted(gone1)).isEqualTo(gone1);
        assertThat(questionDeleted(gone2)).isEqualTo(gone2);
    }

    @Test
    void deleteQuestion_inSeveralBanks_removesEveryRelation() throws Exception {
        User admin = insertAdmin();
        Cookie cookie = login(admin);
        long bankA = seedBank(admin);
        long bankB = seedBank(admin);
        long questionId = seedQuestion(admin);
        relate(bankA, questionId, admin.getId());
        relate(bankB, questionId, admin.getId());

        Outcome outcome = deleteQuestion(cookie, questionId);

        assertThat(outcome.status()).isEqualTo(200);
        assertThat(relationCount(bankA) + relationCount(bankB)).isZero();
        assertThat(deleteQuestion(cookie, questionId)).isEqualTo(new Outcome(400, 400, "题目不存在"));
    }

    // ========== 单条添加（题目创建时建立关联）：校验顺序与“已存在”提示 ==========

    @Test
    void createRelation_everythingMissing_reportsQuestionFirst() {
        assertBusinessError(dto(MISSING_ID, MISSING_ID, MISSING_ID), 400, "题目不存在");
    }

    @Test
    void createRelation_userAndBankMissing_reportsUserBeforeBank() {
        User admin = insertAdmin();
        long questionId = seedQuestion(admin);

        assertBusinessError(dto(questionId, MISSING_ID, MISSING_ID), 400, "用户不存在");
    }

    @Test
    void createRelation_bankMissing_reportsBank() {
        User admin = insertAdmin();
        long questionId = seedQuestion(admin);

        assertBusinessError(dto(questionId, admin.getId(), MISSING_ID), 400, "题库不存在");
        assertThat(relatedQuestionIdsOf(questionId)).isEmpty();
    }

    @Test
    void createRelation_alreadyInBank_reportsExists() {
        User admin = insertAdmin();
        long bankId = seedBank(admin);
        long questionId = seedQuestion(admin);
        relate(bankId, questionId, admin.getId());

        assertBusinessError(dto(questionId, admin.getId(), bankId), 400, "当前题目已存在于此题库");
        assertThat(relationCount(bankId)).isEqualTo(1);
    }

    @Test
    void createRelation_valid_insertsRelation() {
        User admin = insertAdmin();
        long bankId = seedBank(admin);
        long questionId = seedQuestion(admin);

        questionBankQuestionService.adminCreateQbq(dto(questionId, admin.getId(), bankId));

        assertThat(relatedQuestionIds(bankId)).containsExactly(questionId);
    }

    // ========== 批量移除 ==========

    @Test
    void removeBatch_missingBank_returns400() throws Exception {
        User admin = insertAdmin();
        long questionId = seedQuestion(admin);

        assertThat(removeBatch(login(admin), MISSING_ID, questionId)).isEqualTo(new Outcome(400, 400, "题库不存在"));
    }

    @Test
    void removeBatch_noValidQuestions_returns400() throws Exception {
        User admin = insertAdmin();
        long bankId = seedBank(admin);

        assertThat(removeBatch(login(admin), bankId, MISSING_ID))
            .isEqualTo(new Outcome(400, 400, "题目ID列表中的题目全部不存在"));
    }

    @Test
    void removeBatch_relatedQuestions_deletesRelations() throws Exception {
        User admin = insertAdmin();
        long bankId = seedBank(admin);
        long q1 = seedQuestion(admin);
        long q2 = seedQuestion(admin);
        relate(bankId, q1, admin.getId());
        relate(bankId, q2, admin.getId());

        Outcome outcome = removeBatch(login(admin), bankId, q1);

        assertThat(outcome.status()).isEqualTo(200);
        assertThat(relatedQuestionIds(bankId)).containsExactly(q2);
    }

    @Test
    void removeBatch_noneRelated_returns500() throws Exception {
        User admin = insertAdmin();
        long bankId = seedBank(admin);
        long questionId = seedQuestion(admin);

        assertThat(removeBatch(login(admin), bankId, questionId))
            .isEqualTo(new Outcome(500, 500, "批量移除题目失败"));
    }

    // ========== helpers ==========

    private CreateQbqDTO dto(long questionId, long createUserId, long bankId) {
        CreateQbqDTO dto = new CreateQbqDTO();
        dto.setQuestionId(questionId);
        dto.setCreateUserId(createUserId);
        dto.setQuestionBankId(bankId);
        return dto;
    }

    private void assertBusinessError(CreateQbqDTO dto, int code, String message) {
        assertThatThrownBy(() -> questionBankQuestionService.adminCreateQbq(dto))
            .isInstanceOfSatisfying(BusinessException.class, e -> {
                assertThat(e.getCode()).isEqualTo(code);
                assertThat(e.getMessage()).isEqualTo(message);
            });
    }

    private List<Long> relatedQuestionIdsOf(long questionId) {
        return new ArrayList<>(jdbcTemplate.queryForList(
            "select question_bank_id from question_bank_question where question_id = ?", Long.class, questionId));
    }
}
