package com.coco8talk.dawnward.question;

import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.question.model.entity.QuestionBank;
import com.coco8talk.dawnward.question.mapper.QuestionBankMapper;
import com.coco8talk.dawnward.common.cache.MultiLevelCache;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 验证 {@code GET /question-banks/{id}} 详情读经过多级缓存:第二次读应命中缓存,
 * 不再回库({@code QuestionBankMapper.selectOne}(详情带关联计数子查询的加载查询)仅被调用一次)。
 *
 * <p>用 {@link MockitoSpyBean} 包裹 {@link QuestionBankMapper} 统计回库次数。缓存键在测试前
 * 主动 evict,保证用例隔离。题目列表({@code questionPageVO})为每请求填充、不入缓存,
 * 故用 {@code needQueryQuestionList=false} 读取基础详情即可断言回库次数。
 */
@AutoConfigureMockMvc
class QuestionBankCacheIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoSpyBean
    QuestionBankMapper questionBankMapper;

    @Autowired
    @Qualifier("questionBankDetailCache")
    MultiLevelCache questionBankDetailCache;

    @Test
    void secondReadHitsCache() throws Exception {
        Long bankId = seedQuestionBank();
        // 隔离:清掉可能残留的缓存键,确保从 DB 起算
        questionBankDetailCache.evict("questionbank:detail:" + bankId);

        // 第一次读:回库 + 写缓存
        mockMvc.perform(get("/question-banks/{id}", bankId.toString()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.id").value(bankId.toString()));

        // 第二次读:应命中缓存,不再回库
        mockMvc.perform(get("/question-banks/{id}", bankId.toString()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.id").value(bankId.toString()));

        // 详情加载查询只应被调用一次(第二次走缓存)
        verify(questionBankMapper, times(1)).selectOne(any(), anyBoolean());
    }

    /**
     * 插入一条最小化题库,作为详情读目标。
     *
     * @return 生成的题库 id
     */
    private Long seedQuestionBank() {
        QuestionBank bank = new QuestionBank();
        bank.setTitle("cache-bank-" + System.nanoTime());
        bank.setDescription("cache bank desc");
        bank.setCreateUserId(1L);
        questionBankMapper.insert(bank);
        return bank.getId();
    }
}
