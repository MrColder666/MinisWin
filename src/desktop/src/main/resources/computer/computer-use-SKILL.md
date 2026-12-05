---
name: computer-use
description: 用真实的鼠标、键盘和截图操作 Windows 桌面（点按钮、填表单、切换窗口、读控件树）。当用户要求操作本机 GUI 程序、而不只是文件或网页时使用。
version: 1.0.0
---

# computer-use

`minis-computer` 是一个原生 Windows 计算机操作工具：截屏、移动/点击鼠标、打字、按快捷键、
枚举和激活窗口、读取 UI Automation 控件树。它操作的是**真实桌面**（和用户手点效果完全一样），
不是无头浏览器。

命令在 `PATH` 上（`%LOCALAPPDATA%\Minis\bin\minis-computer.cmd`），所有输出都是 JSON。

## 什么时候用

- 用户让你操作**本机应用**：设置面板、Office、资源管理器、某个只有 GUI 的软件
- 网页里做不到的事（系统对话框、UAC 之后的程序、桌面客户端）
- 需要"看屏幕"确认结果（截图 → 判断 → 再操作）

**不要**用它替代有 API 或命令行的事：文件用 `file_*`，网页用 `browser_use`，命令用 `shell_execute`。

## 基本流程

1. **先看**：`minis-computer screenshot` → 返回 PNG 路径，用 `read_image` 读它确认当前画面
2. **再想**：确定目标控件位置。能用控件树就别猜坐标：
   `minis-computer uia -Depth 3` → 得到 `name/type/x/y/width/height`
3. **再动**：`click -X <x> -Y <y>`（坐标是**屏幕绝对像素**，点控件中心 = x + width/2）
4. **再验**：再截一次图，确认状态变了

## 命令

| 命令 | 说明 |
|---|---|
| `screenshot [-Window "<标题片段>"] [-Out <路径>]` | 全屏或指定窗口截图，返回 `{path,width,height}` |
| `move -X -Y` | 移动鼠标 |
| `click -X -Y [-Button left\|right\|middle] [-Count 1\|2]` | 点击（`-Count 2` 双击） |
| `drag -X1 -Y1 -X2 -Y2` | 按住左键拖拽（分步移动，兼容拖放） |
| `scroll -Direction up\|down [-Amount 3]` | 滚轮 |
| `type -Text "文本"` | 向当前焦点输入文本（支持 `+^%~` 等 SendKeys 语法） |
| `key -Keys "CTRL+S"` | 组合键（SendKeys 语法：`^`=Ctrl `%`=Alt `+`=Shift） |
| `windows` | 枚举可见顶层窗口 `{title,pid,process,x,y,width,height}` |
| `focus -Title "<片段>"` 或 `-Pid <pid>` | 恢复并前置窗口 |
| `uia [-Depth 3] [-Window "<片段>"] [-Max 200]` | UI Automation 控件树（`name/type/automationId/enabled/rect/children`） |
| `size` | 虚拟屏幕尺寸 |

## 可靠操作的做法

```powershell
# 1. 找窗口并前置
minis-computer focus -Title "记事本"
# 2. 读控件树，找到"保存"按钮的 rect
minis-computer uia -Depth 4 -Window "记事本"
# 3. 点它（用控件中心）
minis-computer click -X 812 -Y 96
# 4. 验证
minis-computer screenshot -Window "记事本"
```

- **坐标是显示器绝对坐标**，多屏时可能是负数
- 输入前必须先 `focus`，否则文本会打进别的窗口
- `type` 走 SendKeys：中文/emoji 请改用剪贴板 + `key -Keys "^v"`（先复制到剪贴板）
- 有的程序（游戏、部分 Electron）没有 UIA 树 → 退回截图 + 坐标点击
- 弹 UAC 的窗口在安全桌面上，普通权限点不到：要么用户手动确认，要么这个动作就到这里停

## 安全约定

- 破坏性操作（删除、发送、付款、关闭未保存文档）**先问用户**
- 每次批量操作前截一张图留证，用户能回看
- 不要在用户没要求的窗口里乱点；不确定时先问
