# Harness 2.0 / Mission Control 预案

状态：设计预案，尚未实现。目标是让 Aether 从“聊天里调用工具的 Agent”升级为“可恢复、可验收、可计量的持久任务执行器”。本文只定义边界、数据模型和实施顺序，不改变当前运行行为。

## 1. 产品目标与不变量

目标：
- 每个长任务有独立任务 ID、目标、计划、检查点、文件清单、验证结果和成本记录。
- 进程被杀、网络中断、模型限流或等待授权后，任务能从最近检查点继续，不重复执行已经成功的副作用。
- 用户可以查看、暂停、恢复、取消和重新规划任务；可以查看、修改、删除记忆。
- 完成结论必须来自验收流程；无法运行的验证明确标为未验证，不伪造成功。

不变量：
- 不把凭据、原始模型思考或敏感文件内容写进任务日志；日志与诊断使用脱敏摘要。
- 不自动扩大权限或跳过用户授权；等待授权是一个显式状态。
- 不修改已有会话/备份语义，所有新存储通过版本化迁移落地。
- Android 与 iOS 共享数据模型和状态机，平台差异只在 UI 与运行时适配层。

## 2. Mission Control 数据模型

建议在共享存储层新增以下核心实体（Room/共享仓库均可，需同时支持 Android 与 iOS 现有持久化路径）：

- `MissionTask`：id、title、goal、workspaceRoot、sessionId、status、createdAt、updatedAt、modelProfile、budget、parentTaskId。
- `MissionCheckpoint`：id、taskId、sequence、phase、summary、completedSteps、pendingSteps、artifacts、verificationState、createdAt。
- `MissionStep`：id、taskId、kind（read/edit/run/test/ask）、description、status、startedAt、finishedAt、operationReceiptId、retryCount。
- `MissionArtifact`：taskId、path、changeKind、diffSummary、size、hash；只保存相对路径和摘要，不复制用户文件。
- `MissionVerification`：taskId、step、command、exitCode、result（passed/failed/skipped/unverified）、duration、logExcerpt。
- `MissionUsage`：taskId、modelKey、inputTokens、outputTokens、cacheTokens、estimatedCost、elapsedMs、limitEvents。
- `MissionEvent`：append-only 的任务生命周期事件，用于审计、崩溃恢复和 UI 时间线；支持损坏事件隔离（复用现有 operation-recovery 思路）。

状态机：

```text
queued -> running -> verifying -> completed
             |  |       |
             |  |       +-> failed
             |  +-> awaiting_authorization
             |  +-> awaiting_input
             +-> paused / interrupted -> resuming -> running
             +-> retrying (backoff) -> running
cancelled <- queued/running/paused/awaiting_*
```

规则：
- 每次执行资源获取成功后才进入 `running`，启动失败不计为一次完成或消耗一次周期。
- 每步执行前后写入幂等操作回执；恢复时先核验回执再决定重放或跳过。
- 检查点写入必须有固定上限（建议保留最近 N 个完整检查点 + 关键里程碑），避免无限增长。
- 任务状态更新与步骤提交尽量在同一事务中完成；跨存储部分失败进入可修复状态并提示用户。

## 3. 四层上下文与记忆

| 层级 | 内容 | 生命周期 | 用户操作 |
|---|---|---|---|
| 工作上下文 | 当前任务、最近工具结果、正在编辑的文件 | 当前运行；可压缩 | 查看摘要、清理 |
| 任务记忆 | 目标、计划、验收标准、检查点、已知失败 | 任务级 | 编辑目标/计划、删除任务 |
| 项目记忆 | 架构约定、构建命令、依赖、历史决策 | 工作区级 | 查看、纠正、删除 |
| 用户记忆 | 长期偏好、明确授权范围、禁用操作 | 跨项目 | 逐条查看/编辑/删除/导出 |

实现建议：
- 记忆条目带来源、置信度、更新时间、作用域；注入上下文时按相关性 + 时间衰减排序，并限制总 token。
- 压缩前先固化检查点；压缩摘要必须保留未完成步骤、用户约束和验证结果。
- 项目记忆按 `workspaceRoot` 隔离；用户记忆不得包含凭据或临时文件路径。
- 所有记忆注入可追踪：任务详情中显示“本次使用了哪些记忆条目”。

## 4. 自动化验收流水线

统一验收器按项目能力执行：

```text
变更收集 -> 静态检查 -> 构建 -> 单元测试 -> 集成测试 -> 变更审查 -> 验收报告
```

- 每一步返回 `passed / failed / skipped / unverified` 与原因、命令、耗时、日志摘要。
- 环境缺少工具链（例如无 JDK/Xcode/ADB）时标记 `unverified`，不把任务标成完全通过。
- 失败后允许任务进入 `verifying` 失败态并保留现场，不自动回滚用户文件；回滚必须是显式操作。
- 验收报告进入任务检查点和任务详情，聊天最终回复只做摘要并引用报告。

## 5. 模型调度与成本控制

- 任务级模型配置：前台聊天、后台任务、验证/总结可分别指定模型；无可用模型时请求用户授权降级，不静默切换。
- 预算：单任务 token 上限、费用上限、最大运行时长；达到阈值先预警，继续需要用户确认。
- 限流/超时：指数退避并记录 `retryAfter`；超过重试上限进入 `failed` 或等待用户决定。
- 上下文压力：达到窗口比例阈值时触发检查点 + 结构化压缩，并记录压缩前后 token。
- 费用仅使用供应商返回的真实用量；无法获取时显示未知，不用本地估算冒充账单。

## 6. UI 入口

- 新增 **任务中心（Mission Control）**：运行中 / 等待授权 / 中断 / 已完成 / 失败分组；每个卡片显示阶段、进度摘要、文件数、验证结果、下次运行时间。
- 任务详情：目标/计划/验收标准、检查点时间线、步骤列表、文件变更、验证报告、模型与用量、暂停/恢复/取消/重新规划。
- 定时任务页接入：展示每次运行历史、失败原因、重试、任务模板与下次触发。
- 聊天页顶部显示当前任务阶段和上下文占用；输入框草稿保持会话独立。
- 设置页加入“记忆管理”和“任务默认预算/模型”。

## 7. 分阶段落地

**Phase 0：规格与测试夹具**
- 固化状态机、存储 schema、迁移策略、隐私脱敏规则。
- 为崩溃恢复、重复回执、部分写入、取消/恢复建立隔离测试。

**Phase 1：持久任务引擎**
- 实现 `MissionTask/MissionStep/MissionCheckpoint/MissionEvent` 存储与状态机。
- 接入现有工具执行层与 operation-recovery；实现进程重启恢复、暂停/恢复/取消。
- 先不改变聊天 UI，仅用调试入口验证。

**Phase 2：上下文与记忆**
- 建立四层记忆存储、检索、注入追踪、用户管理界面接口。
- 实现检查点触发的压缩策略与 token 上限。

**Phase 3：自动化验收**
- 抽象验证器与项目能力探测；接入 Android/iOS 真实构建/测试命令（在具备工具链环境执行）。
- 验收报告、未验证状态与失败现场保留。

**Phase 4：模型调度与成本**
- 任务级模型配置、后台模型、预算、限流退避与真实用量统计。
- 与现有 provider/quota 展示统一数据来源。

**Phase 5：Mission Control UI 与双端验证**
- 实现任务中心、详情页、定时任务历史、记忆管理。
- 按 AGENTS.md 在 Android 与 iOS 分别编译、安装、真机验收。

## 8. 风险与待确认问题

- 存储容量：检查点/日志需要配额与清理策略，避免重演磁盘不足。
- 隐私：任务日志、记忆和诊断导出需要统一脱敏与用户删除入口。
- 并发：同一工作区多任务并行写文件需要锁或冲突检测，建议默认单写者并显式声明冲突。
- iOS 后台限制：远程推理可继续，但依赖手机的工具/授权仍可能挂起；需在任务状态中区分“推理中”和“等待设备”。
- 与现有会话格式的兼容：任务可以关联会话，但不应把任务状态塞进聊天消息文本；需要独立版本化迁移。

## 9. 首批实施建议

先做 Phase 1 的最小闭环：任务存储 + 状态机 + 检查点 + 任务详情只读 UI（调试入口），用合成工具步骤验证崩溃后不重复执行。通过后再做记忆和验收，不要同时改动聊天主界面与后台调度，降低回归范围。
