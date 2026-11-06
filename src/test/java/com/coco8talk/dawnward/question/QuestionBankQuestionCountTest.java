package com.coco8talk.dawnward.question;

import com.coco8talk.dawnward.user.model.entity.User;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 题库题目数（{@code questionCount}）在查询时由关联行数实时计算：与关联行数一致、随添加/移除变化，
 * 并支持按它排序与分页（总数不受影响）。
 *
 * <p>全程走 HTTP，期望值来自测试自己写入的关联行数，不来自被测查询。
 */
class QuestionBankQuestionCountTest extends AbstractQuestionBankRelationTest {

    @Test
    void adminSearch_questionCountEqualsRelationRows() throws Exception {
        User admin = insertAdmin();
        String token = token();
        long full = seedBankWithRelations(admin, token, "a", 3);
        long empty = seedBankWithRelations(admin, token, "b", 0);
        long single = seedBankWithRelations(admin, token, "c", 1);

        List<Record> records = adminSearch(login(admin), token, 1, 20, null, null).records();

        assertThat(records).extracting(Record::id, Record::questionCount)
            .containsExactlyInAnyOrder(
                org.assertj.core.groups.Tuple.tuple(full, 3),
                org.assertj.core.groups.Tuple.tuple(empty, 0),
                org.assertj.core.groups.Tuple.tuple(single, 1));
    }

    @Test
    void adminSearch_sortedByQuestionCount_bothDirections() throws Exception {
        User admin = insertAdmin();
        Cookie cookie = login(admin);
        String token = token();
        long three = seedBankWithRelations(admin, token, "a", 3);
        long zero = seedBankWithRelations(admin, token, "b", 0);
        long one = seedBankWithRelations(admin, token, "c", 1);
        long two = seedBankWithRelations(admin, token, "d", 2);

        assertThat(adminSearch(cookie, token, 1, 20, "questionCount", "ascend").records())
            .extracting(Record::id).containsExactly(zero, one, two, three);
        assertThat(adminSearch(cookie, token, 1, 20, "questionCount", "descend").records())
            .extracting(Record::id).containsExactly(three, two, one, zero);
    }

    @Test
    void userSearch_sortedByQuestionCount_paginatesWithCorrectTotal() throws Exception {
        User admin = insertAdmin();
        Cookie cookie = login(admin);
        String token = token();
        List<Long> ascendingIds = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ascendingIds.add(seedBankWithRelations(admin, token, "p" + i, i));
        }

        List<Long> collected = new ArrayList<>();
        for (int page = 1; page <= 3; page++) {
            Page result = userSearch(cookie, token, page, 2, "questionCount", "ascend");
            assertThat(result.total()).as("第 %s 页 total", page).isEqualTo(5);
            collected.addAll(result.records().stream().map(Record::id).toList());
        }

        assertThat(collected).isEqualTo(ascendingIds);
    }

    @Test
    void adminSearch_countFollowsAddAndRemoveThroughHttp() throws Exception {
        User admin = insertAdmin();
        Cookie cookie = login(admin);
        String token = token();
        long bankId = seedBankWithRelations(admin, token, "a", 0);
        long q1 = seedQuestion(admin);
        long q2 = seedQuestion(admin);
        long q3 = seedQuestion(admin);

        assertThat(addBatch(cookie, bankId, q1, q2, q3).code()).isEqualTo(200);
        assertThat(countOf(cookie, token, bankId)).isEqualTo(3);

        assertThat(removeBatch(cookie, bankId, q2).code()).isEqualTo(200);
        assertThat(countOf(cookie, token, bankId)).isEqualTo(2);
    }

    @Test
    void adminSearch_deletedBanksAreExcludedFromTotal() throws Exception {
        User admin = insertAdmin();
        Cookie cookie = login(admin);
        String token = token();
        seedBankWithRelations(admin, token, "a", 1);
        long removable = seedBankWithRelations(admin, token, "b", 0);
        assertThat(deleteBank(cookie, removable).code()).isEqualTo(200);

        Page page = adminSearch(cookie, token, 1, 20, "questionCount", "descend");

        assertThat(page.total()).isEqualTo(1);
        assertThat(page.records()).hasSize(1);
    }

    @Test
    void detail_stillLoadsBankWithoutQuestionCountColumn() throws Exception {
        User admin = insertAdmin();
        long bankId = seedBankWithRelations(admin, token(), "a", 2);

        Outcome outcome = getBankDetail(bankId);

        assertThat(outcome.status()).isEqualTo(200);
        assertThat(outcome.code()).isEqualTo(200);
    }

    // ========== helpers ==========

    private record Record(long id, int questionCount) {
    }

    private record Page(long total, List<Record> records) {
    }

    private static String token() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    /** 创建标题含 token 的题库，并写入给定数量的关联行；标题后缀决定不排序时的稳定归属。 */
    private long seedBankWithRelations(User owner, String token, String suffix, int relations) {
        long bankId = seedBankWithTitle(owner, "cnt-" + suffix + "-" + token);
        for (int i = 0; i < relations; i++) {
            relate(bankId, seedQuestion(owner), owner.getId());
        }
        return bankId;
    }

    private long seedBankWithTitle(User owner, String title) {
        com.coco8talk.dawnward.question.model.entity.QuestionBank bank =
            new com.coco8talk.dawnward.question.model.entity.QuestionBank();
        bank.setTitle(title);
        bank.setDescription("desc");
        bank.setCreateUserId(owner.getId());
        questionBankMapper.insert(bank);
        return bank.getId();
    }

    private int countOf(Cookie cookie, String token, long bankId) throws Exception {
        return adminSearch(cookie, token, 1, 20, null, null).records().stream()
            .filter(r -> r.id() == bankId).findFirst().orElseThrow().questionCount();
    }

    private Page adminSearch(Cookie cookie, String token, int current, int pageSize, String sortField, String sortOrder)
        throws Exception {
        return search("/question-banks/admin/search", cookie, token, current, pageSize, sortField, sortOrder);
    }

    private Page userSearch(Cookie cookie, String token, int current, int pageSize, String sortField, String sortOrder)
        throws Exception {
        return search("/question-banks/search", cookie, token, current, pageSize, sortField, sortOrder);
    }

    private Page search(String path, Cookie cookie, String token, int current, int pageSize,
                        String sortField, String sortOrder) throws Exception {
        StringBuilder body = new StringBuilder("{\"title\":\"").append(token).append("\",\"current\":").append(current)
            .append(",\"pageSize\":").append(pageSize);
        if (sortField != null) {
            body.append(",\"sortField\":\"").append(sortField).append("\",\"sortOrder\":\"").append(sortOrder).append('"');
        }
        body.append('}');
        MvcResult result = mockMvc.perform(post(path).cookie(cookie).contentType(MediaType.APPLICATION_JSON)
            .content(body.toString())).andReturn();
        String json = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getStatus()).as(json).isEqualTo(200);
        Number total = JsonPath.read(json, "$.data.total");
        List<Object> ids = JsonPath.read(json, "$.data.records[*].id");
        List<Object> counts = path.contains("admin")
            ? JsonPath.read(json, "$.data.records[*].questionCount") : null;
        List<Record> records = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            records.add(new Record(Long.parseLong(ids.get(i).toString()),
                counts == null ? -1 : ((Number) counts.get(i)).intValue()));
        }
        return new Page(total.longValue(), records);
    }
}
