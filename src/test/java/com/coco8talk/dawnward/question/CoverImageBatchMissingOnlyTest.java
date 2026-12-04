package com.coco8talk.dawnward.question;

import at.favre.lib.crypto.bcrypt.BCrypt;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.question.model.entity.QuestionBank;
import com.coco8talk.dawnward.question.mapper.QuestionBankMapper;
import com.coco8talk.dawnward.common.constant.CommonConstant;
import com.coco8talk.dawnward.user.model.entity.User;
import com.coco8talk.dawnward.user.mapper.UserMapper;
import com.jayway.jsonpath.JsonPath;
import com.qcloud.cos.COSClient;
import com.qcloud.cos.model.PutObjectRequest;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 批量生成封面只处理没有封面(null 或空串)的题库,不覆盖已有封面,也不碰已逻辑删除的题库;
 * 对象存储客户端被替换为 Mock,不触发真实上传。题库表跨测试类共享,断言仅限本用例自造数据。
 */
@AutoConfigureMockMvc
// COS 客户端 Mock 会产生独立缓存上下文；用完即关闭，避免共享 MySQL 的连接池累积到上限
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CoverImageBatchMissingOnlyTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String TOKEN_NAME = "dawnward";
    private static final String PASSWORD = "Passw0rd123";
    private static final String CUSTOM_COVER = "https://img.test/custom-cover.png";

    @MockitoBean
    COSClient cosClient;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    UserMapper userMapper;
    @MockitoSpyBean
    QuestionBankMapper questionBankMapper;
    @Autowired
    JdbcTemplate jdbcTemplate;

    @Value("${coco8talk.tencent.cos.bucketName}")
    String bucketName;
    @Value("${coco8talk.tencent.cos.region}")
    String region;

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);

    @Test
    void batch_onlyFillsMissingCovers_keepsExistingAndDeleted() throws Exception {
        Cookie admin = login(insertUser("adm", UserRoleEnums.ADMIN));
        QuestionBank custom = insertBank("custom", CUSTOM_COVER);
        QuestionBank nullCover = insertBank("null", null);
        QuestionBank blankCover = insertBank("blank", "");
        QuestionBank deleted = insertBank("deleted", null);
        questionBankMapper.deleteById(deleted.getId());
        QuestionBank failed = insertBank("failed", null);
        readCover(nullCover).andExpect(jsonPath("$.data.picture").doesNotExist());
        readCover(blankCover).andExpect(jsonPath("$.data.picture").value(""));
        readCover(failed).andExpect(jsonPath("$.data.picture").doesNotExist());
        doReturn(0).when(questionBankMapper).updateById(argThat(
            (QuestionBank bank) -> bank != null && failed.getId().equals(bank.getId())));

        int missingBefore = countMissingCovers();
        assertThat(missingBefore).isGreaterThanOrEqualTo(2);

        MvcResult result = mockMvc.perform(post("/covers/question-bank/batch")
                .cookie(admin).header(HttpHeaders.USER_AGENT, USER_AGENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
        int processed = JsonPath.read(result.getResponse().getContentAsString(), "$.data");
        assertThat(processed).isEqualTo(missingBefore - 1);

        readCover(nullCover).andExpect(jsonPath("$.data.picture").value(coverUrl(nullCover)));
        readCover(blankCover).andExpect(jsonPath("$.data.picture").value(coverUrl(blankCover)));
        readCover(failed).andExpect(jsonPath("$.data.picture").doesNotExist());
        verify(questionBankMapper, times(2)).selectById(failed.getId());

        assertThat(questionBankMapper.selectById(custom.getId()).getPicture()).isEqualTo(CUSTOM_COVER);
        assertThat(questionBankMapper.selectById(nullCover.getId()).getPicture()).isEqualTo(coverUrl(nullCover));
        assertThat(questionBankMapper.selectById(blankCover.getId()).getPicture()).isEqualTo(coverUrl(blankCover));
        assertThat(rawPicture(deleted.getId())).isNull();

        ArgumentCaptor<PutObjectRequest> captor = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(cosClient, atLeastOnce()).putObject(captor.capture());
        List<String> keys = captor.getAllValues().stream().map(PutObjectRequest::getKey).toList();
        assertThat(keys).contains(key(nullCover), key(blankCover))
            .doesNotContain(key(custom), key(deleted));
    }

    @Test
    void singleCoverIsRefreshedOnlyAfterASuccessfulSave() throws Exception {
        Cookie admin = login(insertUser("adm", UserRoleEnums.ADMIN));
        QuestionBank bank = insertBank("single", CUSTOM_COVER);
        readCover(bank).andExpect(jsonPath("$.data.picture").value(CUSTOM_COVER));

        doReturn(0).when(questionBankMapper).updateById(argThat(
            (QuestionBank update) -> update != null && bank.getId().equals(update.getId())));
        mockMvc.perform(post("/covers/question-bank/{id}", bank.getId()).cookie(admin))
            .andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.code").value(500));
        readCover(bank).andExpect(jsonPath("$.data.picture").value(CUSTOM_COVER));
        verify(questionBankMapper, times(2)).selectById(bank.getId());

        QuestionBank updatedBank = insertBank("single-success", CUSTOM_COVER);
        readCover(updatedBank).andExpect(jsonPath("$.data.picture").value(CUSTOM_COVER));
        mockMvc.perform(post("/covers/question-bank/{id}", updatedBank.getId()).cookie(admin))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data").value(coverUrl(updatedBank)));
        readCover(updatedBank).andExpect(jsonPath("$.data.picture").value(coverUrl(updatedBank)));
    }

    private ResultActions readCover(QuestionBank bank) throws Exception {
        return mockMvc.perform(get("/question-banks/{id}", bank.getId())).andExpect(status().isOk());
    }

    @Test
    void batch_asNormalUser_isForbiddenAndChangesNothing() throws Exception {
        Cookie normal = login(insertUser("nrm", UserRoleEnums.NORMAL));
        QuestionBank missing = insertBank("forbidden", null);
        QuestionBank custom = insertBank("forbidden-custom", CUSTOM_COVER);

        mockMvc.perform(post("/covers/question-bank/batch")
                .cookie(normal).header(HttpHeaders.USER_AGENT, USER_AGENT))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value(403));

        verify(cosClient, never()).putObject(any(PutObjectRequest.class));
        assertThat(questionBankMapper.selectById(missing.getId()).getPicture()).isNull();
        assertThat(questionBankMapper.selectById(custom.getId()).getPicture()).isEqualTo(CUSTOM_COVER);
    }

    private int countMissingCovers() {
        Integer count = jdbcTemplate.queryForObject(
            "select count(*) from question_bank where deleted = 0 and (picture is null or picture = '')",
            Integer.class);
        return count == null ? 0 : count;
    }

    private String rawPicture(Long id) {
        return jdbcTemplate.queryForObject("select picture from question_bank where id = ?", String.class, id);
    }

    private String key(QuestionBank bank) {
        return "bank_" + bank.getId() + ".png";
    }

    private String coverUrl(QuestionBank bank) {
        return "https://%s.cos.%s.myqcloud.com/%s".formatted(bucketName, region, key(bank));
    }

    private QuestionBank insertBank(String name, String picture) {
        QuestionBank bank = new QuestionBank();
        bank.setTitle("cover-" + name + "-" + suffix);
        bank.setPicture(picture);
        bank.setCreateUserId(1L);
        questionBankMapper.insert(bank);
        return bank;
    }

    private User insertUser(String prefix, UserRoleEnums role) {
        User user = new User();
        user.setUserAccount(prefix + "_" + suffix);
        user.setUserPassword(BCrypt.withDefaults().hashToString(CommonConstant.BCRYPT_ROUNDS, PASSWORD.toCharArray()));
        user.setUserRole(role.getCode());
        user.setUserName(prefix + " " + suffix);
        userMapper.insert(user);
        return user;
    }

    private Cookie login(User user) throws Exception {
        String body = """
            {"userAccount":"%s","userPassword":"%s"}
            """.formatted(user.getUserAccount(), PASSWORD);
        MvcResult result = mockMvc.perform(post("/user/login")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(jsonPath("$.code").value(200))
            .andReturn();
        Cookie cookie = result.getResponse().getCookie(TOKEN_NAME);
        assertThat(cookie).as("登录应下发 Sa-Token cookie").isNotNull();
        return cookie;
    }
}
