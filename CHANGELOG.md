# Changelog

## [1.14.1] — 2026-12-05

### 修复
- Windows 上经本地代理时 SSE 流在 ~3 秒被中间设备重置（`StreamResetException: CANCEL`，响应头正常但收不到正文）——所有 provider 客户端默认固定为 HTTP/1.1。可在 设置 → 网络 关闭该开关以对比 HTTP/2。

### 变更
- 新增设置项「Force HTTP/1.1 for model streams」（默认开启，切换后需重启应用）。
- 新增 `NetworkProtocolTest` 回归测试，锁定协议选择行为。

## [1.14.0] — 2026-10-13

### 变更
- 基线：上游 OpenMinis v1.14（commit `b4c0661`）的 Windows 桌面移植，含 provider 层、Agent 循环、上下文压缩、备份恢复、无界面计划任务、MCP 服务端、沉浸式窗口与打包。
