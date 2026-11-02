# HTTP 状态码与 `Result.code` 保持一致

`GlobalExceptionHandler` 原先对所有异常返回 HTTP 200，只在 `Result.code` 中携带错误码。我们决定在全局处理器中统一让 HTTP 状态码等于 `Result.code`，响应体结构不变，包括码值为 500 的 `BizException`。只在个别接口返回真实状态码会让同一异常在不同接口上语义不同；而 `BizException` 的码值本身取自 HTTP 状态码，统一映射的成本最低。

## Consequences

- 统一机制同时覆盖抛出的异常和直接返回的失败 `Result`。
- 成功响应同样保持一致，不使用 204：HTTP 204 不允许响应体，原先返回 `NO_CONTENT` 的接口改为 `OK(200)`。

- 重复点赞、重复收藏、审核版本冲突使用新增的 `CONFLICT(409)`。
- 未专门处理的请求校验与解析异常返回 400，不再归为 500。
- 测试同时断言 HTTP 状态码与 `Result.code`。
