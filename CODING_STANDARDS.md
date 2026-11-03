# 编码规范

本文档是编写或修改代码、测试及执行 Standards 审查的依据。

## 目录规则

模块内的包结构、`api` 子包与 `provider` 子包的划分、`common` 与 `config` 的定位，一律以 [ADR 0004](docs/adr/0004-module-layered-packages-with-api-subpackage.md) 为准，本文不重复其内容。

要点索引（细节见 ADR）：

- 模块内按 `controller`、`service`、`mapper`、`model`、`convert` 等技术层组织，不使用 `internal`。
- 跨模块使用的类型必须放进 `api` 子包；放在其他子包会让 `ModularityTests` 失败。
- 模块之间只能依赖对方的 `api` 子包，`allowedDependencies` 写成 `"user::api"` 形式；`common` 例外，写 `"common"`。

## 命名规则

### `*Converter`

- 只做类型转换（Entity、DTO、VO 之间的映射），不含业务判断、不访问数据库或缓存。
- 放在 `convert` 子包。使用 MapStruct 时在接口或抽象类上声明，类名以 `Converter` 结尾。

### `*Provider`

- 以实现某个 `api` 接口为主要职责的类，命名为 `*Provider`，放在 `provider` 子包。
- 主要职责是业务 Service、只是顺带实现某个端口的类，保留在 `service/impl`，不命名为 `*Provider`。
- 实现第三方框架扩展接口的类（如 Sa-Token 的 `StpInterface`）不放进 `provider`，也不使用 `*Provider` 后缀。

## 测试命名规则

1. 单类单元测试：类名为「被测类名 + `Test`」，例如被测类 `CurrentUserService` 对应 `CurrentUserServiceTest`。一个测试类只对应一个被测类。
2. HTTP 集成测试：按行为命名，描述被验证的业务行为或契约，例如 `AdminRoleChangeRevokesSessionTest`、`HttpStatusContractTest`，不以某个 Controller 或 Service 的类名命名。
3. 测试方法名描述行为与预期结果，不描述实现步骤。
4. 测试只经由公共接口验证行为，不 mock 内部协作者，不通过直查数据库等旁路验证。

## Hutool 使用规则

1. 允许使用 Hutool 的范围：`IdUtil`/`Snowflake`（ID 生成）、`UserAgentUtil`（User-Agent 解析）、`Header`（HTTP 头常量）等 Hutool 独有能力。新增 Hutool 用法前先确认 JDK、Spring 或 Commons Lang3 没有等价实现。
2. 版本由 `pom.xml` 中的 `hutool.version` 属性统一管理，不在依赖里写死版本。
3. 字符串判空优先使用 Spring 或 Commons Lang3 的实现；使用 `StrUtil` 时必须清楚下表的差异，并在会因空白判定不同而改变行为的位置（如参数校验、用户输入清洗）统一使用同一种实现，不要在同一条校验链路混用。

### 已知的空白判定差异

在 Hutool 5.8.39、Commons Lang3 3.18.0、JDK 17 下实测 `isBlank`（单字符字符串）：

| 字符 | `StrUtil.isBlank` | `String.isBlank` / `StringUtils.isBlank` |
| --- | --- | --- |
| U+00A0 不换行空格 | true | false |
| U+2007 | true | false |
| U+202F 窄不换行空格 | true | false |
| U+FEFF 零宽不换行空格（BOM） | true | false |
| U+202A | true | false |
| U+0000 空字符 | true | false |
| U+180E、U+3164、U+2800 | true | false |
| U+200B 零宽空格 | false | false |
| 空格、制表、换行、U+3000 等常规空白 | true | true |

结论：`StrUtil.isBlank` 比 JDK 与 Commons Lang3 更宽松，会把上述字符视为空白；而 U+200B 在三者中都不被视为空白，需要拦截时应显式处理。变更判空实现前，补充覆盖这些字符的测试。
