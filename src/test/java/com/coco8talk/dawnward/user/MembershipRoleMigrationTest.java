package com.coco8talk.dawnward.user;

import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.user.internal.persistence.User;
import com.coco8talk.dawnward.user.internal.persistence.UserMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import javax.sql.DataSource;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 运行真实的迁移脚本：原会员角色用户变为普通用户，会员到期时间不变，其他角色不受影响。 */
class MembershipRoleMigrationTest extends AbstractIntegrationTest {

    /** 迁移前的会员角色值；枚举里已删除，这里只作为历史数据夹具。 */
    private static final int LEGACY_VIP_ROLE = 2;

    @Autowired
    UserMapper userMapper;
    @Autowired
    DataSource dataSource;

    @Test
    void legacyMemberRole_becomesNormalAndKeepsExpiry() {
        LocalDateTime expire = LocalDateTime.of(2031, 3, 4, 5, 6, 7);
        User legacy = insert(LEGACY_VIP_ROLE, expire);
        User admin = insert(UserRoleEnums.ADMIN.getCode(), null);
        User banned = insert(UserRoleEnums.BAN.getCode(), expire);

        new ResourceDatabasePopulator(
            new FileSystemResource("sql/migrations/0003_membership_role_to_expiry.sql")).execute(dataSource);

        User migrated = userMapper.selectById(legacy.getId());
        assertThat(migrated.getUserRole()).isEqualTo(UserRoleEnums.NORMAL.getCode());
        assertThat(migrated.getVipExpireTime()).isEqualTo(expire);
        assertThat(userMapper.selectById(admin.getId()).getUserRole()).isEqualTo(UserRoleEnums.ADMIN.getCode());
        User stillBanned = userMapper.selectById(banned.getId());
        assertThat(stillBanned.getUserRole()).isEqualTo(UserRoleEnums.BAN.getCode());
        assertThat(stillBanned.getVipExpireTime()).isEqualTo(expire);
    }

    private User insert(int role, LocalDateTime expire) {
        User user = new User();
        user.setUserAccount("mig_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10));
        user.setUserPassword("unused");
        user.setUserRole(role);
        user.setVipExpireTime(expire);
        userMapper.insert(user);
        return user;
    }
}
