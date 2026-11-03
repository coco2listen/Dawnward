package com.coco8talk.dawnward.interaction;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.ListPageSupport.Login;
import com.coco8talk.dawnward.ListPageSupport.PageResult;
import com.coco8talk.dawnward.interaction.internal.persistence.UserFavourite;
import com.coco8talk.dawnward.interaction.internal.persistence.UserFavouriteMapper;
import com.coco8talk.dawnward.question.internal.persistence.Question;
import com.coco8talk.dawnward.question.internal.persistence.QuestionMapper;
import com.coco8talk.dawnward.user.internal.persistence.User;
import com.coco8talk.dawnward.user.internal.persistence.UserMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static com.coco8talk.dawnward.ListPageSupport.getPage;
import static com.coco8talk.dawnward.ListPageSupport.registerAndLogin;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code GET /favourites/my} 分页:可见性过滤(已通过且未删除)、排序、计数与分页在同一查询边界内完成。
 *
 * <p>数据直接用 mapper 写入以精确控制 {@code create_time}/{@code id};每个用例使用唯一账号与标题,不清理共享库。
 */
@AutoConfigureMockMvc
class FavouriteListPaginationTest extends AbstractIntegrationTest {

    private static final String PATH = "/favourites/my";
    private static final int PENDING = 0;
    private static final int APPROVED = 1;
    private static final int REJECTED = 2;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    QuestionMapper questionMapper;
    @Autowired
    UserFavouriteMapper userFavouriteMapper;
    @Autowired
    UserMapper userMapper;

    @Test
    void visibleFavourites_paginateByFavouriteTimeDesc() throws Exception {
        Login login = registerAndLogin(mockMvc);
        Long userId = userId(login);
        LocalDateTime base = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);

        // 收藏时间越晚下标越大;期望顺序为下标倒序
        List<String> inserted = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            inserted.add(favourite(userId, APPROVED, base.plusSeconds(i)));
        }
        List<String> expected = reversed(inserted);

        assertPages(login, expected);
        assertThat(favouriteRows(userId)).isEqualTo(25);
    }

    @Test
    void hiddenQuestionsDoNotAffectTotalOrPageBoundaries() throws Exception {
        Login login = registerAndLogin(mockMvc);
        Long userId = userId(login);
        LocalDateTime base = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);

        // 隐藏收藏穿插在可见收藏之间,且最新的几条都是隐藏的:若先分页再过滤,第一页会被挤空/缺页
        List<String> visible = new ArrayList<>();
        List<Long> hiddenQuestionIds = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            visible.add(favourite(userId, APPROVED, base.plusSeconds(i * 3L)));
            hiddenQuestionIds.add(questionIdOf(favourite(userId, PENDING, base.plusSeconds(i * 3L + 1))));
            if (i % 2 == 0) {
                hiddenQuestionIds.add(questionIdOf(favourite(userId, REJECTED, base.plusSeconds(i * 3L + 2))));
            }
        }
        List<Long> deletedQuestionIds = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            deletedQuestionIds.add(questionIdOf(favourite(userId, APPROVED, base.plusSeconds(1000 + i))));
        }
        deletedQuestionIds.forEach(questionMapper::deleteById);

        assertPages(login, reversed(visible));

        // 数据库最终状态:收藏行全部保留;隐藏题目状态未被改动;被删题目已逻辑删除
        assertThat(favouriteRows(userId)).isEqualTo(25 + hiddenQuestionIds.size() + deletedQuestionIds.size());
        hiddenQuestionIds.forEach(id -> assertThat(questionMapper.selectById(id).getReviewStatus()).isNotEqualTo(APPROVED));
        deletedQuestionIds.forEach(id -> assertThat(questionMapper.selectById(id)).isNull());
    }

    @Test
    void sameFavouriteTime_tieBrokenByFavouriteIdDesc_stableAcrossQueriesAndPages() throws Exception {
        Login login = registerAndLogin(mockMvc);
        Long userId = userId(login);
        LocalDateTime sameTime = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);

        // 显式指定收藏ID并按 ID 升序写入:写入顺序与期望顺序(ID 降序)相反,
        // 缺少 ID 决胜时不会碰巧通过
        List<Long> favouriteIds = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            favouriteIds.add(IdWorker.getId());
        }
        favouriteIds.sort(Comparator.naturalOrder());
        List<String> expected = new ArrayList<>();
        for (Long favouriteId : favouriteIds) {
            expected.add(favourite(userId, APPROVED, sameTime, favouriteId));
        }
        Collections.reverse(expected);

        // 重复查询与翻页(每页 5)顺序一致
        for (int round = 0; round < 3; round++) {
            List<String> collected = new ArrayList<>();
            for (int page = 1; page <= 3; page++) {
                PageResult result = getPage(mockMvc, login.cookie(), PATH, page, 5);
                assertThat(result.total()).isEqualTo(12);
                collected.addAll(result.titles());
            }
            assertThat(collected).isEqualTo(expected);
        }
        assertThat(favouriteRows(userId)).isEqualTo(12);
    }

    @Test
    void pageSizeOverLimit_returns400_withoutSideEffects() throws Exception {
        Login login = registerAndLogin(mockMvc);
        Long userId = userId(login);
        favourite(userId, APPROVED, LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS));

        PageResult result = getPage(mockMvc, login.cookie(), PATH, 1, 21);

        assertThat(result.status()).isEqualTo(400);
        assertThat(result.code()).isEqualTo(400);
        assertThat(favouriteRows(userId)).isEqualTo(1);
    }

    /** 以 pageSize=10 取全部三页:total=25,页大小 10/10/5,拼接后与期望完全一致(无重复、无遗漏),第四页为空。 */
    private void assertPages(Login login, List<String> expected) throws Exception {
        assertThat(expected).hasSize(25);
        List<String> collected = new ArrayList<>();
        int[] expectedSizes = {10, 10, 5};
        for (int page = 1; page <= 3; page++) {
            PageResult result = getPage(mockMvc, login.cookie(), PATH, page, 10);
            assertThat(result.status()).isEqualTo(200);
            assertThat(result.code()).isEqualTo(200);
            assertThat(result.total()).as("第 %s 页 total", page).isEqualTo(25);
            assertThat(result.titles()).as("第 %s 页大小", page).hasSize(expectedSizes[page - 1]);
            collected.addAll(result.titles());
        }
        assertThat(collected).containsExactlyElementsOf(expected);
        assertThat(collected).doesNotHaveDuplicates();

        PageResult beyond = getPage(mockMvc, login.cookie(), PATH, 4, 10);
        assertThat(beyond.total()).isEqualTo(25);
        assertThat(beyond.titles()).isEmpty();
    }

    /** 新建指定审核状态的题目并为用户创建一条指定收藏时间的收藏,返回题目标题。 */
    private String favourite(Long userId, int reviewStatus, LocalDateTime favouriteTime) {
        return favourite(userId, reviewStatus, favouriteTime, null);
    }

    private String favourite(Long userId, int reviewStatus, LocalDateTime favouriteTime, Long favouriteId) {
        Question question = seedQuestion(reviewStatus);
        UserFavourite favourite = new UserFavourite();
        favourite.setId(favouriteId);
        favourite.setUserId(userId);
        favourite.setQuestionId(question.getId());
        favourite.setCreateTime(favouriteTime);
        userFavouriteMapper.insert(favourite);
        return question.getTitle();
    }

    private Long questionIdOf(String title) {
        return questionMapper.selectOne(new LambdaQueryWrapper<Question>().eq(Question::getTitle, title)).getId();
    }

    private Question seedQuestion(int reviewStatus) {
        Question question = new Question();
        question.setTitle("fav-page-" + UUID.randomUUID());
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
        return question;
    }

    private Long userId(Login login) {
        return userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getUserAccount, login.account())).getId();
    }

    private long favouriteRows(Long userId) {
        return userFavouriteMapper.selectCount(new LambdaQueryWrapper<UserFavourite>().eq(UserFavourite::getUserId, userId));
    }

    private static List<String> reversed(List<String> list) {
        List<String> copy = new ArrayList<>(list);
        Collections.reverse(copy);
        return copy;
    }
}
