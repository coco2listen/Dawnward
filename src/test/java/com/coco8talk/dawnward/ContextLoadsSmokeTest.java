package com.coco8talk.dawnward;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 全局的上下文加载测试，不属于任何单个模块，因此保留在根包（与架构测试同理）。
 */
class ContextLoadsSmokeTest extends AbstractIntegrationTest {

    @Autowired
    ApplicationContext context;

    @Test
    void contextLoads() {
        // Passes if the Spring context boots against real MySQL/Redis containers.
    }

    /** 递归 {@code @MapperScan} 不能漏扫（含未标 {@code @Mapper} 的接口），也不能多扫。 */
    @Test
    void all_mapper_beans_are_registered() {
        assertThat(context.getBeansOfType(BaseMapper.class)).hasSize(9);
    }
}
