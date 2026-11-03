# 模块内按技术分层，公共 API 放在 `api` 子包

业务模块原先用 `internal` 包隐藏实现，公共类型直接放在模块根包。我们决定去掉 `internal`，模块内统一按 `controller`、`service`、`mapper`、`model`、`convert` 等技术层组织；跨模块使用的接口、视图、依赖反转端口、对外常量和枚举（凡出现在这些接口签名中的类型都算）放进 `api` 子包，并用 `@NamedInterface("api")` 暴露；以实现 `api` 接口为主要职责的类放在 `provider` 子包，主要职责是业务 Service、只是顺带实现某个端口的类留在 `service/impl`，实现第三方框架扩展接口的类（如 Sa-Token 的 `StpInterface`）也不进 `provider`。`shared` 改名为 `common`；`platform` 拆分，配置类进入新的顶层 `config` 模块，全局异常处理、响应增强和 Redis 缓存实现并入 `common`，`platform` 不再存在。这样目录与团队采用的项目模板一致，且对外契约集中在一个可识别的位置；Spring Modulith 默认把子包视为内部包，边界校验能力不变。

## Considered Options

- 保留 `internal` 并把公共类型留在根包：封装意图写在包名上，但与项目模板不一致。
- 像 Snowy 那样把 `api` 拆成独立 Maven 模块：编译期隔离更强，但项目只有一个 `pom.xml`，拆分要重写构建与测试配置。
- 把题库拆成独立模块：题目与题库在创建和删除时同步联动，拆分会形成循环依赖，需要新增接口和端口来打破，收益不抵成本，因此题库并入 `question` 模块。

## Consequences

- 模块之间只能依赖对方的 `api` 子包，`allowedDependencies` 写成 `"user::api"` 形式；`common` 是例外，保持 `OPEN`、不设 `api` 子包，依赖方继续写 `"common"`。
- 新增跨模块类型必须放进 `api`，放在其他子包会让 `ModularityTests` 失败。
