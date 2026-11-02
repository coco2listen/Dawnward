package com.coco8talk.dawnward.platform;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.assertj.core.api.Assertions.assertThat;

/** 注册、登录、修改密码时，密码与确认密码明文不得进入日志。 */
@ExtendWith(OutputCaptureExtension.class)
class PasswordLogRedactionTest extends PasswordLogScenarios {

    @Test
    void registerLoginChangePassword_neverLogsPasswords(CapturedOutput output) throws Exception {
        Secrets s = new Secrets();

        runRegisterLoginChangePassword(s);

        // 请求日志仍然记录（账号可见），证明捕获有效而不是日志被整体关闭
        assertThat(output.getAll()).contains(s.account);
        assertThat(output.getAll())
            .doesNotContain(s.password)
            .doesNotContain(s.newPassword)
            .doesNotContain("New" + s.tag);
    }

    @Test
    void mismatchedPasswordChange_returns400_andNeverLogsPasswords(CapturedOutput output) throws Exception {
        Secrets s = new Secrets();

        runMismatchedPasswordRejected(s);

        assertThat(output.getAll()).contains(s.account);
        assertThat(output.getAll()).doesNotContain("Old" + s.tag).doesNotContain("New" + s.tag);
    }

    @Test
    void shortRegisterPassword_returns400_andNeverLogsRejectedValues(CapturedOutput output) throws Exception {
        Secrets s = new Secrets();

        runShortRegisterRejected(s);

        // 校验失败日志仍保留字段名，证明捕获有效而不是日志被整体关闭
        assertThat(output.getAll()).contains("userPassword").contains("checkPassword");
        assertThat(output.getAll()).doesNotContain(s.shortPassword).doesNotContain(s.shortCheckPassword);
    }

    @Test
    void shortPasswordChange_returns400_andNeverLogsRejectedValues(CapturedOutput output) throws Exception {
        Secrets s = new Secrets();

        runShortPasswordChangeRejected(s);

        assertThat(output.getAll()).contains(s.account).contains("checkPassword");
        assertThat(output.getAll())
            .doesNotContain(s.shortPassword)
            .doesNotContain(s.shortCheckPassword)
            .doesNotContain(s.password);
    }
}
