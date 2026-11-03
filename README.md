# Dawnward

Dawnward 是一个面试刷题平台的后端服务：用户浏览题库与题目，提交和编辑题目，管理员审核题目，付费会员可以查看仅会员可见的答案。领域术语见 [GLOSSARY.md](GLOSSARY.md)。

## 核心功能

- 用户：注册、登录、登出、个人信息与密码维护、管理员对用户的增删改查（`user` 模块）。
- 题库与题目：题库与题目的增删改查、题目与题库的关联、批量操作、题库封面（`question` 模块）。
- 题目审核：用户提交或编辑的题目进入待审核状态，管理员审核后才对外可见，审核记录只追加不覆盖（`question` 模块）。
- 互动：题目收藏、点赞、每日签到及签到记录查询（签到数据存放在 Redis BitSet，没有对应的表）（`interaction` 模块）。
- 会员与支付：会员价格、会员订单，通过支付宝支付，支付成功后延长会员到期时间（`payment` 模块）。会员以到期时间判定，不是角色，见 [ADR 0003](docs/adr/0003-membership-is-expiry-not-role.md)。
- 文件存储：头像上传凭证获取与上传确认，存储在腾讯云 COS（`filestorage` 模块）。
- 认证与授权：基于 Sa-Token，登录态存储在 Redis（`auth` 模块）。

## 技术栈

版本以 `pom.xml` 为准。

- Java 17，Spring Boot 3.4.7（`spring-boot-starter-parent`），Maven
- Spring Modulith 1.3.4（模块边界校验与模块文档）
- MyBatis-Plus 3.5.12，MapStruct 1.6.3，Lombok
- MySQL（驱动 `mysql-connector-j`）与 Druid 1.2.24 连接池
- Redis：Spring Data Redis、Spring Session、Redisson 3.49.0；本地缓存使用 Caffeine，与 Redis 组成多级缓存
- Sa-Token 1.43.0
- springdoc-openapi 2.8.8（OpenAPI 3.1）
- 腾讯云 COS SDK 5.6.227 与 STS SDK 3.1.1，支付宝 SDK 4.40.476.ALL
- Hutool 5.8.39，fastjson 1.2.83_noneautotype，bcrypt 0.10.2
- 测试：Spring Boot Test、Testcontainers（MySQL、Redis）

## 项目结构

源码位于 `src/main/java/com/coco8talk/dawnward`，包结构以 [ADR 0004](docs/adr/0004-module-layered-packages-with-api-subpackage.md) 为准：模块内按技术层组织，跨模块使用的类型放进 `api` 子包，模块之间只能依赖对方的 `api` 子包。

```text
com.coco8talk.dawnward
├── DawnwardApplication      启动入口
├── common                   公共能力（OPEN 模块）：cache、constant、dto、exception、lock、response、util
├── config                   全局配置类：缓存、时钟、MyBatis-Plus、OpenAPI、Redisson、线程池、Web（CORS）
├── auth                     认证授权：api、config、provider、service、util
├── user                     用户：api、constant、controller、convert、mapper、model、provider、service
├── question                 题库、题目、审核：api、constant、controller、convert、mapper、model、provider、service
├── interaction              收藏、点赞、签到：controller、mapper、model、provider、service、util
├── payment                  会员价格、订单、支付宝：controller、convert、integration、mapper、model、service
└── filestorage              头像与 COS：config、controller、integration、service
```

其他目录：

- `src/main/resources/mapper/{user,question,interaction,payment}`：MyBatis XML 映射
- `src/main/resources`：`application.yml`、`application-dev.yml`、`application-prod.yml`、`application-template.properties`、`logback-spring.xml`
- `src/test`：单元测试、集成测试，以及 `ModularityTests`（模块边界校验）
- `sql/`：建表脚本 `create_table_sql.sql` 与种子数据 `init_data.sql`
- `docs/adr`：架构决策记录；`docs/api/openapi.json`：已评审的接口契约；`docs/study`：学习笔记
- [CODING_STANDARDS.md](CODING_STANDARDS.md)：编码规范

## 环境要求

- JDK 17
- Maven 3.9 或更高版本
- MySQL 8.0 与 Redis 7.2（本地运行应用时需要）
- Docker：运行集成测试时 Testcontainers 会启动 MySQL 8.0 与 Redis 7.2 容器

## 配置说明

主配置 `src/main/resources/application.yml` 通过 `${...}` 占位符引用环境相关的值。这些值写在本地配置文件 `src/main/resources/application.properties` 中，该文件被 Git 忽略，不得提交。用模板生成：

```sh
cp src/main/resources/application-template.properties src/main/resources/application.properties
```

模板只含占位符。下表只列键名与含义，真实值自行填写，切勿写入仓库。

| 键 | 含义 | 是否必填 |
| --- | --- | --- |
| `coco8talk.server.port` | 服务端口 | 必填 |
| `coco8talk.server.domain` | Cookie 域名，本地为 `localhost` | 必填 |
| `coco8talk.datasource.host` | MySQL 主机（端口固定为 3306，写在 `application.yml`） | 必填 |
| `coco8talk.datasource.database` | 数据库名，默认 `dawnward` | 必填 |
| `coco8talk.datasource.username` | MySQL 用户名 | 必填 |
| `coco8talk.datasource.password` | MySQL 密码 | 必填 |
| `coco8talk.druid.username` | Druid 监控页登录账号 | 必填 |
| `coco8talk.druid.password` | Druid 监控页登录密码 | 必填 |
| `coco8talk.redis.host` | Redis 主机 | 必填 |
| `coco8talk.redis.port` | Redis 端口 | 必填 |
| `coco8talk.redis.database` | Redis 库编号 | 必填 |
| `coco8talk.snowflake.workId` | 雪花算法机器号，同集群多实例须不同，范围 0 到 31 | 必填 |
| `coco8talk.tencent.cos.appId` | 腾讯云 COS AppId | 必填 |
| `coco8talk.tencent.cos.secretId` | 腾讯云 SecretId | 必填 |
| `coco8talk.tencent.cos.secretKey` | 腾讯云 SecretKey | 必填 |
| `coco8talk.tencent.cos.region` | COS 地域 | 必填 |
| `coco8talk.tencent.cos.bucketName` | COS 存储桶名 | 必填 |
| `coco8talk.alipay.privateKey` | 支付宝应用私钥 | `application.yml` 中默认为空串，缺失可启动，但支付不可用 |
| `coco8talk.alipay.alipayPublicKey` | 支付宝公钥 | 同上 |

支付宝的网关、应用 ID 与回调地址在 `application.yml` 中通过环境变量 `ALIPAY_GATEWAY_URL`、`ALIPAY_APP_ID`、`ALIPAY_PUBLIC_KEY`、`ALIPAY_PRIVATE_KEY`、`ALIPAY_NOTIFY_URL`、`ALIPAY_RETURN_URL` 提供，且带有默认值（默认指向支付宝沙箱）。部署时按需覆盖，回调地址须能被支付宝访问。

其他固定配置（`application.yml`）：

- 上下文路径 `server.servlet.context-path` 为 `/api`。
- 认证 Token 名称与 Cookie 名称为 `dawnward`。
- `prod` profile（`application-prod.yml`）关闭 springdoc 的 `api-docs` 与 `swagger-ui`，并将 MyBatis 的 SQL 日志降为 INFO。
- Druid 监控页路径为 `/druid/*`，加上下文路径后为 `/api/druid/`，仅允许 `127.0.0.1` 与 `localhost` 访问。

## 启动步骤

1. 启动 MySQL 8.0 与 Redis 7.2。使用 Docker 的示例：

   ```sh
   docker run -d --name dawnward-mysql -p 3306:3306 \
     -e MYSQL_ROOT_PASSWORD=<your_mysql_password> mysql:8.0
   docker run -d --name dawnward-redis -p 6379:6379 redis:7.2
   ```

2. 导入建表脚本。脚本以 `CREATE SCHEMA IF NOT EXISTS dawnward` 开头，会自行创建库：

   ```sh
   mysql -h 127.0.0.1 -u root -p < sql/create_table_sql.sql
   ```

3. 可选：导入种子数据。脚本不含 `user` 表数据，并假定 `create_user_id = 1` 为默认管理员；种子数据中的题库、题目、审核记录、收藏、点赞、会员价格与订单会引用该用户 ID。

   ```sh
   mysql -h 127.0.0.1 -u root -p < sql/init_data.sql
   ```

4. 按「配置说明」生成并填写 `application.properties`。
5. 启动应用：

   ```sh
   mvn spring-boot:run
   ```

   默认端口 8080（由 `coco8talk.server.port` 决定），所有接口以 `/api` 为前缀。

打包产物为 `target/dawnward-0.0.1-SNAPSHOT.jar`，可用 `mvn clean package` 生成。

## 测试

```sh
mvn clean verify
```

- 运行单元测试与集成测试。集成测试使用 `test` profile 与 `src/test/resources/application-test.yml`（仅占位值），Testcontainers 启动 MySQL 与 Redis 容器并覆盖数据源和 Redis 地址，所以不需要本地 `application.properties`，也不需要已运行的 MySQL 和 Redis，只需要可用的 Docker。
- `pom.xml` 中 surefire 固定了 `api.version=1.43`，以兼容较新的 Docker 守护进程。
- 只跑模块边界校验：`mvn -Dtest=ModularityTests test`。

## 接口文档

应用使用 springdoc 默认路径，未在配置中自定义。以下路径均需加上 `/api` 上下文路径，且仅在未激活 `prod` profile 时可用：

- OpenAPI JSON：`http://localhost:8080/api/v3/api-docs`
- Swagger UI：`http://localhost:8080/api/swagger-ui.html`（跳转到 `/api/swagger-ui/index.html`）

`docs/api/openapi.json` 是已评审的接口契约，可导入 Apifox 等工具。OpenAPI 元数据与接口说明维护在 Java 注解中，`OpenApiConfig` 注册共享的错误响应，并把 `OpenApiDocumentation` 中的说明应用到第三方分页类型，这些文档类型不改变 HTTP 载荷。

`OpenApiDocsExportTest` 会把运行时的 `/v3/api-docs` 与该契约比对，并检查所有本地引用；测试运行时把运行时文档导出到 `target/openapi/openapi.json`，不会覆盖已评审的契约。接口契约有意变更时：

1. 运行 `mvn -Dtest=OpenApiDocsExportTest test`。契约不一致会让测试失败并给出 JSON Pointer。
2. 评审差异：`git diff --no-index -- docs/api/openapi.json target/openapi/openapi.json`。
3. 确认无误后执行 `cp target/openapi/openapi.json docs/api/openapi.json`。
4. 重新运行测试，并把注解改动与更新后的契约一起提交。

## 已有部署升级

项目更名只改动了源码、配置模板和 SQL 脚本，不迁移已有数据库。把 `coco8talk.datasource.database` 指向实际存放数据的库；若要改用新库名，先备份并迁移数据。初始化脚本只适用于新库。

客户端须使用 `dawnward` 作为认证请求头或 Cookie 名称，并在升级后重新登录。部署命令和 IDE 运行配置要改用新的产物名与入口类 `com.coco8talk.dawnward.DawnwardApplication`。日志文件名跟随 `spring.application.name`，前缀为 `dawnward`。
