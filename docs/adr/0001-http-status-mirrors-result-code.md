# HTTP 状态码与 `ApiResponse.code` 保持一致

`GlobalExceptionHandler` 原先对所有异常返回 HTTP 200，只在 `ApiResponse.code` 中携带错误码。我们决定在全局处理器中统一让 HTTP 状态码等于 `ApiResponse.code`，响应体结构不变，包括码值为 500 的 `BusinessException`。只在个别接口返回真实状态码会让同一异常在不同接口上语义不同；而 `BusinessException` 的码值本身取自 HTTP 状态码，统一映射的成本最低。

## Consequences

- 统一机制同时覆盖抛出的异常和直接返回的失败 `ApiResponse`。
- 成功响应同样保持一致，不使用 204：HTTP 204 不允许响应体，原先返回 `NO_CONTENT` 的接口改为 `OK(200)`。

- 重复点赞、重复收藏、审核版本冲突使用新增的 `CONFLICT(409)`。
- 未专门处理的请求校验与解析异常返回 400，不再归为 500。
- 测试同时断言 HTTP 状态码与 `ApiResponse.code`。

## 类名变更

本 ADR 最初使用旧类名 `Result`、`BizException`、`HttpStatusEnum`，现已改为 `ApiResponse`、`BusinessException`、`ErrorCode`，响应状态增强器同步改为 `ApiResponseStatusAdvice`。改名原因：与团队采用的项目模板保持一致（见 ADR 0004），并避免 `Result` 与 MyBatis、Spring MVC 测试等库中的 `Result*` 类型同名；决策内容不变。文件名中的 `result-code` 保留旧称，以免破坏已有链接。
