# 云端对话同步 · 设计（Windows 移植的后续阶段）

目标：Windows 版与 iPad 版（官方 Minis，闭源）之间同步对话与配置；Windows 多台设备之间同步。
限制：iOS 端是私有仓 + TestFlight 构建，**不能改它的代码**，所以与 iPad 的互通只能走它已经支持的通道。

## 两条通道

### 通道 A（与官方 iPad 互通）：备份目的地
官方 Minis 支持把 `.minisbak`（ZIP 包）推到 WebDAV / SMB / SFTP / S3(R2) / FTP，
并且它的恢复逻辑已经实现了合并语义：**同一个会话取更新时间较新的那份**。

因此 Windows 端只要做同一件事——把自己的数据库/会话导出成同格式的 `.minisbak`，
推到同一个 WebDAV/R2 目录——iPad 端零改动即可互通。

- 复用上游 `backup/BackupFormat.kt`（已在编译清单内），不另造格式
- 导出范围与官方一致：Chats / Shared Files / Skills / Memory & Soul / Providers / MCP / EnvVars
- 密钥不随包明文走：官方格式本来就含凭据，Windows 端默认**加密**（口令派生 AES-GCM），
  iPad 端恢复时需要口令——这一步只能和官方对齐后再决定是否默认开启

### 通道 B（Windows ↔ Windows，实时）：自建后端
Cloudflare Workers + D1 + Durable Object，秒级同步。

| 表 | 说明 |
|---|---|
| `devices(id, name, created_at, last_seen)` | 设备配对记录 |
| `sessions(id, title, group_id, updated_at, deleted_at, rev, device_id)` | 会话元数据，冲突用 LWW（updated_at + device_id 决胜） |
| `messages(id, session_id, seq, role, parts_json, created_at, device_id)` | 消息 **append-only**，天然无冲突 |
| `blobs(sha256, size, r2_key)` | 附件/大输出，内容寻址去重 |
| `prefs(key, value, rev)` | 记忆（GLOBAL.md / 日记）、SOUL、配置 |

- 增量协议：客户端本地 SQLite 维护 `sync_cursor`；拉取 `WHERE seq > cursor`，推送本地 outbox
- 实时推送：Durable Object 持有 WebSocket，按 device 广播“有新版本”
- 离线队列：未认证/断网时写本地 outbox，恢复后补传；不丢消息
- 附件走 R2 预签名 URL，避免 D1 存 blob

## 实施顺序
1. 导出/导入 `.minisbak`（Windows 端，通道 A）——先把 iPad 互通做通
2. D1 schema + 设备配对（配对码换 token，不做账号系统）
3. 消息级增量同步 + 冲突策略
4. Durable Object 实时通道
5. 记忆/配置同步（SOUL、GLOBAL.md、providers）

## 前置
- 通道 A 依赖 `backup/**` 编译通过；rclone 依赖在桌面端用 Windows 原生实现
  （SMB/SFTP/FTP 用 rclone.exe，WebDAV/S3 用 rclone.exe 或 HTTP 直连）
- 通道 B 需要一个 Cloudflare 账号与一个域名
