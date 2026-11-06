package com.coco8talk.dawnward;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.question.mapper.QuestionBankMapper;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import com.coco8talk.dawnward.question.model.entity.Question;
import com.coco8talk.dawnward.question.model.entity.QuestionBank;
import com.coco8talk.dawnward.user.mapper.UserMapper;
import com.coco8talk.dawnward.user.model.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 建表脚本采用 utf8mb4_0900_ai_ci（NO PAD）后，文本比较与唯一键的行为。 */
class TextCollationBehaviorTest extends AbstractIntegrationTest {

    @Autowired
    UserMapper userMapper;
    @Autowired
    QuestionBankMapper questionBankMapper;
    @Autowired
    QuestionMapper questionMapper;

    @Test
    void accountWithTrailingSpace_isDistinctFromTrimmedAccount() {
        insertUser("pad_acct");

        insertUser("pad_acct ");

        assertThat(countUsers("pad_acct")).isEqualTo(1);
        assertThat(countUsers("pad_acct ")).isEqualTo(1);
    }

    @Test
    void bankTitleWithTrailingSpace_isDistinctFromTrimmedTitle() {
        insertBank("pad_bank_title");

        insertBank("pad_bank_title ");

        assertThat(questionBankMapper.selectCount(
            new LambdaQueryWrapper<QuestionBank>().eq(QuestionBank::getTitle, "pad_bank_title"))).isEqualTo(1);
    }

    @Test
    void questionTitleWithTrailingSpace_isDistinctFromTrimmedTitle() {
        insertQuestion("pad_question_title");

        insertQuestion("pad_question_title ");

        assertThat(questionMapper.selectCount(
            new LambdaQueryWrapper<Question>().eq(Question::getTitle, "pad_question_title"))).isEqualTo(1);
    }

    @Test
    void sharpSAndCapitalSharpS_matchEachOtherAndConflictOnUniqueKey() {
        insertUser("straße_case");

        assertThat(countUsers("straẞe_case")).isEqualTo(1);
        assertThatThrownBy(() -> insertUser("straẞe_case")).isInstanceOf(DuplicateKeyException.class);
    }

    private long countUsers(String account) {
        return userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getUserAccount, account));
    }

    private void insertUser(String account) {
        User user = new User();
        user.setUserAccount(account);
        user.setUserPassword("unused");
        userMapper.insert(user);
    }

    private void insertBank(String title) {
        QuestionBank bank = new QuestionBank();
        bank.setTitle(title);
        bank.setCreateUserId(1L);
        questionBankMapper.insert(bank);
    }

    private void insertQuestion(String title) {
        Question question = new Question();
        question.setTitle(title);
        question.setCreateUserId(1L);
        questionMapper.insert(question);
    }
}
