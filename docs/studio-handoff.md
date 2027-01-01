# Studio 分支交接

仅在 `studio/harness-20261229` 本地开发，勿推送或修改上游。先看 `git status`、`git log` 和 `AGENTS.md`，勿重做已完成的提交。不要把用户的备份、会话导出、密钥或签名配置加进仓库。

## 已接续

- `2137ca7` 已区分供应商用量与本机余额备注，提供 Codex 官方入口。
- 双端恢复入口使用严格校验，保留迁移读取器的容错能力。Android 增加覆盖警告，捕获写入阶段异常。调度任务不再强行选择后台会话；iOS 队列和调度跳过编辑器草稿。

- `84ec88e` 在 Responses 请求序列化后检查工具结果。中断时原报错已用本地 HTTP 合成会话复现；修复后两次请求均只包含唯一有效结果，不改原始历史。没有调用真实付费模型。
- 已实现冷启动备份：无活跃会话时按完整 ID、实际时间查找 Pi 文件，只导出当前分支。完整备份遇桥接异常不再静默丢历史，单会话导出保留离线降级。JSONL 导入前逐行检查，临时文件写完落盘再改名。
- `pi-bridge` 的 `npm run check`、`npm run build` 及 9 个相关集成测试通过。复测使用隔离临时 HOME 和 USERPROFILE，在 `pi-bridge` 执行 `node --test --test-name-pattern='cold backups|imports validated Pi JSONL|bridge restart accepts|retry and edit fork|service tier|Responses recovery|cache mode|reconnects a failed provider' tests/bridge.test.mjs`。Android 和 iOS 未编译，需 SDK 环境。当前磁盘空间紧张。

- 已复现并修复时间回拨误选旧版本、单条损坏回执掩盖其他中断。新导入通过 `.aether-current` 原子切换版本；无索引的旧记录仍按时间查找。损坏回执隔离为 `.corrupt`，桥接事件 `operation_journal_warning` 仅提供计数。`npm run check`、`npm run build` 和 7 项隔离测试通过（`cold backups|old recovery commands|imports validated Pi JSONL|bridge restart accepts|retry and edit fork|Responses recovery|pins Android project`）。尚未完成双端安装。

- 已修复双端数据库中的旧 `session_file` 绕过恢复索引的问题。重启续聊、导航、冷导出和冷删除优先采用已提交版本；无索引的旧会话只在文件路径和头部 ID 匹配时允许删除，不推测删除目标。隔离目录中 `tsc --noEmit` 通过，`--listFilesOnly` 确认覆盖仓库全部 14 个桥接源文件及 `packages/extension-api/src/index.ts`。旧路径三项回归已通过；后续补测目录迁移后的跨进程导出、删除与无索引误删保护等 5 项通过。以上为 Node 桥接验证，不替代双端安装。

- 本轮补齐：设置页 Codex 额度卡片（Android 额度页与 iOS 提供商编辑页）；变更页暂存/未暂存分组、总计、前后文件跳转和发送给 Agent 审查；工作区主页最近文件持久化、分支与干净/脏状态、刷新和只读目录切换；Git 提交搜索、分支/标签筛选、复制 ID、提交增删统计和长提交展开；标签长按固定/移动/重命名/关闭其他标签；文件页筛选、排序、隐藏文件和长按复制路径/加入草稿；终端独立命名与重命名、Ctrl+C/D/L 预设、Termux 到 Alpine 的一键切换。`docs/harness-mission-control-plan.md` 已准备下一阶段 Mission Control 预案。尚未编译或真机验证（环境无 JDK/SDK/ADB/Xcode）。

- 已接入 Codex 只读额度显示：共享 Compose 额度按钮同时用于 Android 和 iOS 输入框，读取官方 `wham/usage` 的 5 小时/每周窗口，显示剩余百分比、重置时间、失败保留旧值与官方用量页入口；内存缓存按账号与凭据哈希隔离，不持久化令牌或原始响应。Android 工作区完成一轮 UI 改造：新标签页改为顶部项目概览加两列快捷入口，标签栏仅当前标签显示关闭，文件页改为可点击面包屑和类型图标，Git 增加作者/日期与提交搜索并移除重复刷新，变更空状态增加历史/文件入口，网页与终端合并为单行紧凑工具栏并移除终端重复关闭按钮，Termux 与 Alpine 工作区路径不一致时显示提示。相关静态括号检查与 XML 校验通过；当前环境仍无 JDK、Android SDK、ADB 或 Xcode，未编译或真机验证。iOS 暂无 Android 这套 ProjectViewer 工作区实现，额度按钮已共享接入。

## 待办（每轮选一项，按证据调整）

1. Android 跨存储恢复还不是原子操作。检查技能目录、扩展、Pi 记录、设置、Room 的失败回滚及并发开聊；用故障注入覆盖部分写入，注意空间不足。iOS 有回滚但需验证回滚失败时的状态。
2. 设计旧版本和隔离回执的保留策略；不要直接删用户历史。双端可将 `operation_journal_warning` 接入诊断页面。在隔离环境验证大批量备份性能与中断后的临时文件清理。对无有效工具结果的中断不要自动再执行操作；勿用真实聊天作夹具。
3. 检查 Android 和 iOS 聊天滚动、输入状态、工作区可访问性。优先有复现步骤和自动化验证的改动。
4. 在具备 SDK 的环境编译并真机核对本轮 Codex 额度、设置页卡片与 Android 工作区改动。iOS 目前只有共享额度按钮和提供商编辑页额度卡片，没有对应的 ProjectViewer 多标签工作区，如需双端一致需单独移植。
5. 下一阶段按 `docs/harness-mission-control-plan.md` 实施 Mission Control：先做任务存储/状态机/检查点/只读任务详情的闭环，再接四层记忆、验收流水线和模型预算。

## 验收

按 `AGENTS.md` 在有 SDK 的环境分别测试、构建、安装并核对包名。重点手测：选错单会话文件后本机记录不变；从有效空历史恢复；任务在编辑另一会话时触发，前台草稿、消息分支和重启后的当前会话保持不变。夜间任务只按授权窗口运行，不继续创建定时任务。
