package com.coco8talk.dawnward.platform;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code test + prod} 配置下，真实执行注册、登录、修改密码涉及的数据库读写，
 * 日志不得出现 {@code ==> Parameters:}、密码哈希或密码明文。
 */
@ActiveProfiles("prod")
@ExtendWith(OutputCaptureExtension.class)
class SqlLogHardeningInProdTest extends PasswordLogScenarios {

    @Test
    void databaseRequests_doNotLogSqlParametersOrPasswordHashes(CapturedOutput output) throws Exception {
        Secrets s = new Secrets();

        runRegisterLoginChangePassword(s);

        assertThat(s.hashes).hasSize(2);
        assertThat(output.getAll()).doesNotContain("==> Parameters:").doesNotContain("<== Row");
        s.hashes.forEach(hash -> assertThat(output.getAll()).doesNotContain(hash));
        assertThat(output.getAll()).doesNotContain("Old" + s.tag).doesNotContain("New" + s.tag);
    }
}
