package com.coco8talk.dawnward.question;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.ListPageSupport.Login;
import com.coco8talk.dawnward.ListPageSupport.PageResult;
import com.coco8talk.dawnward.question.internal.bank.persistence.QuestionBank;
import com.coco8talk.dawnward.question.internal.bank.persistence.QuestionBankMapper;
import com.coco8talk.dawnward.question.internal.bank.persistence.QuestionBankQuestion;
import com.coco8talk.dawnward.question.internal.bank.persistence.QuestionBankQuestionMapper;
import com.coco8talk.dawnward.question.internal.persistence.Question;
import com.coco8talk.dawnward.question.internal.persistence.QuestionMapper;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static com.coco8talk.dawnward.ListPageSupport.getBody;
import static com.coco8talk.dawnward.ListPageSupport.getPage;
import static com.coco8talk.dawnward.ListPageSupport.registerAndLogin;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code GET /question-bank-relations/banks/{id}/questions} 分页:可见性过滤(已通过且未删除)、
 * 关联顺序排序、计数与分页在同一查询边界内完成。
 *
 * <p>数据直接用 mapper 写入以精确控制 {@code sort_order}/{@code id};每个用例使用唯一题库与标题,不清理共享库。
 */
@AutoConfigureMockMvc
class QuestionBankListPaginationTest extends AbstractIntegrationTest {

    private static final int PENDING = 0;
    private static final int APPROVED = 1;
    private static final int REJECTED = 2;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    QuestionMapper questionMapper;
    @Autowired
    QuestionBankMapper questionBankMapper;
    @Autowired
    QuestionBankQuestionMapper questionBankQuestionMapper;

    @Test
    void visibleQuestions_paginateBySortOrder_hiddenOnesExcludedFromTotalAndBoundaries() throws Exception {
        Login login = registerAndLogin(mockMvc);
        Long bankId = seedBank();

        // 隐藏题目的 sort_order 穿插在可见题目之间且更靠前,先分页再过滤会缺页
        List<String> expected = new ArrayList<>();
        List<Long> hiddenIds = new ArrayList<>();
        List<Long> deletedIds = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            expected.add(relate(bankId, APPROVED, i * 4 + 3).getTitle());
            hiddenIds.add(relate(bankId, PENDING, i * 4).getId());
            hiddenIds.add(relate(bankId, REJECTED, i * 4 + 1).getId());
            deletedIds.add(relate(bankId, APPROVED, i * 4 + 2).getId());
        }
        // 关联行的写入顺序与 sort_order 无关
        deletedIds.forEach(questionMapper::deleteById);

        assertPages(login, bankId, expected);

        long relationRows = questionBankQuestionMapper.selectCount(
            new LambdaQueryWrapper<QuestionBankQuestion>().eq(QuestionBankQuestion::getQuestionBankId, bankId));
        assertThat(relationRows).isEqualTo(100);
        hiddenIds.forEach(id -> assertThat(questionMapper.selectById(id).getReviewStatus()).isNotEqualTo(APPROVED));
        deletedIds.forEach(id -> assertThat(questionMapper.selectById(id)).isNull());
    }

    @Test
    void sameSortOrder_tieBrokenByRelationIdAsc_stableAcrossQueriesAndPages() throws Exception {
        Login login = registerAndLogin(mockMvc);
        Long bankId = seedBank();
        // 显式指定关联ID并按 ID 降序写入:写入顺序与期望顺序(ID 升序)相反,
        // 缺少 ID 决胜时不会碰巧通过
        List<Long> relationIds = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            relationIds.add(IdWorker.getId());
        }
        relationIds.sort(Comparator.reverseOrder());
        List<String> insertedTitles = new ArrayList<>();
        for (Long relationId : relationIds) {
            insertedTitles.add(relate(bankId, APPROVED, 7, relationId).getTitle());
        }
        List<String> expected = new ArrayList<>(insertedTitles);
        Collections.reverse(expected);

        for (int round = 0; round < 3; round++) {
            List<String> collected = new ArrayList<>();
            for (int page = 1; page <= 3; page++) {
                PageResult result = getPage(mockMvc, login.cookie(), path(bankId), page, 5);
                assertThat(result.total()).isEqualTo(12);
                collected.addAll(result.titles());
            }
            assertThat(collected).isEqualTo(expected);
        }
        assertThat(questionBankQuestionMapper.selectCount(
            new LambdaQueryWrapper<QuestionBankQuestion>().eq(QuestionBankQuestion::getQuestionBankId, bankId)))
            .isEqualTo(12);
    }

    @Test
    void responseRecord_keepsQuestionForBankFields() throws Exception {
        Login login = registerAndLogin(mockMvc);
        Long bankId = seedBank();
        Question question = relate(bankId, APPROVED, 1);

        String body = getBody(mockMvc, login.cookie(), path(bankId), 1, 10);

        assertThat(JsonPath.<String>read(body, "$.data.records[0].id")).isEqualTo(String.valueOf(question.getId()));
        assertThat(JsonPath.<String>read(body, "$.data.records[0].title")).isEqualTo(question.getTitle());
        assertThat(JsonPath.<List<String>>read(body, "$.data.records[0].tags")).containsExactly("page");
        assertThat(JsonPath.<Integer>read(body, "$.data.records[0].difficulty")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(body, "$.data.records[0].needVip")).isZero();
        assertThat(JsonPath.<Integer>read(body, "$.data.records[0].favourNum")).isZero();
        assertThat(JsonPath.<Integer>read(body, "$.data.records[0].viewNum")).isZero();
        assertThat(JsonPath.<Integer>read(body, "$.data.records[0].thumbNum")).isZero();
    }

    @Test
    void pageSizeOverLimit_returns400_withoutSideEffects() throws Exception {
        Login login = registerAndLogin(mockMvc);
        Long bankId = seedBank();
        relate(bankId, APPROVED, 1);

        PageResult result = getPage(mockMvc, login.cookie(), path(bankId), 1, 21);

        assertThat(result.status()).isEqualTo(400);
        assertThat(result.code()).isEqualTo(400);
        assertThat(questionBankQuestionMapper.selectCount(
            new LambdaQueryWrapper<QuestionBankQuestion>().eq(QuestionBankQuestion::getQuestionBankId, bankId)))
            .isEqualTo(1);
    }

    @Test
    void missingBank_returns400() throws Exception {
        Login login = registerAndLogin(mockMvc);
        Long missingId = seedBank();
        questionBankMapper.deleteById(missingId);

        PageResult result = getPage(mockMvc, login.cookie(), path(missingId), 1, 10);

        assertThat(result.status()).isEqualTo(400);
        assertThat(result.code()).isEqualTo(400);
    }

    private void assertPages(Login login, Long bankId, List<String> expected) throws Exception {
        assertThat(expected).hasSize(25);
        List<String> collected = new ArrayList<>();
        int[] expectedSizes = {10, 10, 5};
        for (int page = 1; page <= 3; page++) {
            PageResult result = getPage(mockMvc, login.cookie(), path(bankId), page, 10);
            assertThat(result.status()).isEqualTo(200);
            assertThat(result.code()).isEqualTo(200);
            assertThat(result.total()).as("第 %s 页 total", page).isEqualTo(25);
            assertThat(result.titles()).as("第 %s 页大小", page).hasSize(expectedSizes[page - 1]);
            collected.addAll(result.titles());
        }
        assertThat(collected).containsExactlyElementsOf(expected);
        assertThat(collected).doesNotHaveDuplicates();

        PageResult beyond = getPage(mockMvc, login.cookie(), path(bankId), 4, 10);
        assertThat(beyond.total()).isEqualTo(25);
        assertThat(beyond.titles()).isEmpty();
    }

    private static String path(Long bankId) {
        return "/question-bank-relations/banks/" + bankId + "/questions";
    }

    private Long seedBank() {
        QuestionBank bank = new QuestionBank();
        bank.setTitle("bank-page-" + UUID.randomUUID());
        bank.setCreateUserId(1L);
        bank.setQuestionCount(0);
        questionBankMapper.insert(bank);
        return bank.getId();
    }

    private Question relate(Long bankId, int reviewStatus, int sortOrder) {
        return relate(bankId, reviewStatus, sortOrder, null);
    }

    /** 新建指定审核状态的题目并以给定 sort_order(及可选的关联ID)加入题库。 */
    private Question relate(Long bankId, int reviewStatus, int sortOrder, Long relationId) {
        Question question = new Question();
        question.setTitle("bank-page-q-" + UUID.randomUUID());
        question.setContent("content");
        question.setAnswer("answer");
        question.setCreateUserId(1L);
        question.setTags(List.of("page"));
        question.setDifficulty(1);
        question.setViewNum(0);
        question.setThumbNum(0);
        question.setFavourNum(0);
        question.setNeedVip(0);
        question.setReviewStatus(reviewStatus);
        questionMapper.insert(question);

        QuestionBankQuestion relation = new QuestionBankQuestion();
        relation.setId(relationId);
        relation.setQuestionBankId(bankId);
        relation.setQuestionId(question.getId());
        relation.setCreateUserId(1L);
        relation.setSortOrder(sortOrder);
        relation.setCreateTime(LocalDateTime.now());
        questionBankQuestionMapper.insert(relation);
        return question;
    }
}
