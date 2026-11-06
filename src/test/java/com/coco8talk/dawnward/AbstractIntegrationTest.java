package com.coco8talk.dawnward;

import cn.dev33.satoken.SaManager;
import cn.dev33.satoken.dao.SaTokenDao;
import cn.dev33.satoken.stp.StpInterface;
import com.redis.testcontainers.RedisContainer;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Base class for Testcontainers-backed integration tests.
 *
 * <p><b>Singleton container pattern (deliberate, do not switch to {@code @Testcontainers}/{@code @Container}).</b>
 * The containers are started ONCE in a static initializer and never stopped by the test lifecycle —
 * Ryuk reaps them on JVM exit. This is required because Surefire reuses a single JVM across test
 * classes and Spring <b>caches and reuses</b> the application context (keyed on the identical
 * config of every subclass). With the JUnit {@code @Testcontainers} extension, static containers
 * are stopped after each test class and fresh ones (with NEW mapped ports) are started for the next
 * class; the cached context's Redisson/Druid beans would keep pointing at the previous, now-stopped
 * ports, so the second test class to actually use Redis/MySQL fails (e.g. register's distributed
 * lock throws and surfaces as HTTP 500). Starting the containers once and leaving them up keeps the
 * cached context valid for the entire run.
 *
 * <p>{@code @DynamicPropertySource} binds the backing-service coordinates into the Spring
 * Environment when the (single) context is built.
 *
 * <p><b>Sa-Token globals.</b> Sa-Token keeps its {@link SaTokenDao} and {@link StpInterface} in process-wide
 * statics ({@link SaManager}), set by whichever context started last. When that context is closed (e.g. a
 * {@code @DirtiesContext} class) and the next class reuses an older cached context, the statics still point at
 * the closed context's beans, and login fails with "Redisson is shutdown". Each test therefore rebinds both to
 * its own context before running.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {

    protected static final MySQLContainer<?> MYSQL =
        new MySQLContainer<>(DockerImageName.parse("mysql:8.0"))
            .withDatabaseName("dawnward")
            .withUrlParam("useSSL", "false")
            .withUrlParam("allowPublicKeyRetrieval", "true")
            .withUrlParam("serverTimezone", "Asia/Shanghai")
            .withInitScript("db/create_table_sql.sql");

    static final RedisContainer REDIS =
        new RedisContainer(DockerImageName.parse("redis:7.2"));

    static {
        // Start once per JVM; Ryuk tears them down at exit. Never stopped between test classes.
        MYSQL.start();
        REDIS.start();
    }

    @Autowired
    private ApplicationContext applicationContext;

    @BeforeEach
    protected final void bindSaTokenGlobalsToCurrentContext() {
        SaTokenDao dao = applicationContext.getBeanProvider(SaTokenDao.class).getIfAvailable();
        if (dao != null && SaManager.getSaTokenDao() != dao) {
            SaManager.setSaTokenDao(dao);
        }
        StpInterface stpInterface = applicationContext.getBeanProvider(StpInterface.class).getIfAvailable();
        if (stpInterface != null && SaManager.getStpInterface() != stpInterface) {
            SaManager.setStpInterface(stpInterface);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        // Druid datasource (raw spring.datasource.*)
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        // Surefire 复用同一 JVM，每份不同配置（如不同的 @MockitoSpyBean 组合）的缓存上下文各持有一个连接池。
        // 生产配置的初始/最小空闲连接数是 10，上下文数量多了会撑爆 MySQL 的 max_connections（Too many connections），
        // 测试里把常驻连接数压低，需要时仍可扩到 max-active。
        registry.add("spring.datasource.druid.initial-size", () -> 1);
        registry.add("spring.datasource.druid.min-idle", () -> 1);
        // Redis + Redisson (raw spring.data.redis.*)
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.data.redis.database", () -> 0);
    }
}
