# 手机端交互式回答：ChatGPT 使用方法与 Aether 对照

本文是公开资料调研和验收建议，不是已上线功能清单。依据 OpenAI 官方产品、帮助和工程资料的搜索结果，未用相同账号在两台真机上逐项复现。功能以实际账号、模型、客户端版本和工作区为准。下文提示词是复现用例，不是产品内部指令。

## 先试一个能区分「动画」和「交互」的问题

在新版 ChatGPT 的普通文字聊天里输入：

> 方案 A 每人每月 30 元，无初装费。方案 B 每人每月 20 元，初装费 6000 元。做一个直接在回答里可操作的比较器：人数 1–150、月数 1–36，初始 50 人 12 个月。两条费用曲线和差额跟着滑块变，标出交点。不要只给我代码。下面再解释计算方法。

- 先看 50 人、12 个月，两边都应为 18,000 元。改为 100 人时应为 36,000 和 30,000 元；改为 6 个月时又持平。若横轴为人数，交点应从 50 人移到 100 人。
- 回答仍在生成时就拖动。记录何时第一次能用，后续段落出现时会不会覆盖用户改过的数值；再滚出屏幕、滚回、切换会话、重新打开，分别记录。不要把这些测试项当成所有控件都承诺的持久化行为。
- 再追问「固定 100 人、6 个月，加入第三个每人每月 25 元的方案，保持同一坐标轴」。不要假定模型接收了每次拖动，明确传入要沿用的值；追问也可能生成新版本。

## ChatGPT 中的几种不同入口

| 入口 | 怎样用 | 关注的交互 |
| --- | --- | --- |
| [Intelligent UI](https://help.openai.com/en/articles/20001598-intelligent-ui-in-chatgpt) | 普通 Chat 直接提问，明确要调的量和联动结果。无需特殊命令，也不保证每次都出控件。 | 自适应排版、对比、按钮、清单、表单、图解、图表、计算器。简单问题仍可只回答文字。 |
| [交互式学习](https://openai.com/index/new-ways-to-learn-math-and-science-in-chatgpt/) | 询问受支持的概念，如「让我拖动直角三角形两条直角边，观察斜边和三个正方形面积」。 | 改变量，比较图形、数值、公式；最初发布时覆盖 70 多个数学与科学主题，不等于任意仿真都预装。 |
| [交互图表与数据分析](https://help.openai.com/en/articles/8437071-data-analysis-with-chatgpt) | 粘贴数据或上传 CSV，指定列、单位、分组、图种，要求附原表。 | [发布说明](https://help.openai.com/en/articles/6825453-chatgpt-release-notes)明确列出 Web、iOS 和 Android 的柱状、折线、饼状和散点图。不能推断其他图种也都能交互。 |
| [Visualizations](https://learn.chatgpt.com/docs/visualizations) | 输入 `@Visualize`，若有建议则选中，再描述模拟目标、参数和控制方式。没有建议时先检查账号和版本，或用普通聊天尝试。 | 旋轮线绘制、波干涉、逐步解释、带输入的工具。移动端分批开放；播放、暂停、重置、导出取决于具体生成结果。 |
| [写作与代码块](https://help.openai.com/en/articles/20001246-working-with-writing-blocks-and-code-blocks-in-chatgpt) | 要求生成可编辑草稿或可预览的 HTML、React、SVG、Mermaid、Vega 内容；在支持的块上选预览。 | 编辑源码、改文案、复制、预览或运行是不同的操作。不能把每个代码块等同于原生控件，也不假定所有手机都有运行按钮。 |
| [搜索](https://help.openai.com/en/articles/9237897-searching-the-web-with-chatgpt)与[连接的应用](https://developers.openai.com/plugins/concepts/ui-guidelines) | 询问地点、路线或带来源的比较，或使用支持交互的应用。 | 地图、图片来源、卡片、轮播和应用操作可能来自检索或外部应用，不能只靠绘制数据模拟实时查询。 |

更新至最新版 iOS/Android，优先在普通文字 Chat 中测试。官方帮助页区分 Pro **推理选项**与 Pro **订阅**，并说明独立 Work、Voice 等模式的限制。若网页端有「设置 → 个性化 → Visual answers → Simple」，它会减少视觉回答。部分清单能在同一会话刷新后保留状态，并非任意组件永久保存或跨会话共享。没有证据表明每次点击都会回传模型。不要把生成时的数据快照称作实时看板。

### 其他可复现的提示词

1. **分层图解**：「画自行车传动系统。点击前齿盘、链条、飞轮时，只突出相关零件并解释。切换档位后标出每踩一圈后轮转几圈。」
2. **实验与动画**：「做一个理想抛体实验，忽略空气阻力。给初速度和角度滑块，轨迹逐步画出，可暂停、单步和重置。叠加上次轨迹，显示射程和最高点。」
3. **数据探索**：「横轴是日期，纵轴是耗时。两条线分别表示两台设备。允许隐藏某条线，点数据点看原值，缺失值留空，不要当成 0。」
4. **表单与计算**：「生成分账工具。输入账单和服务费、增减人数，逐人勾选是否参加，显示每人金额和尾差。无需提交。」
5. **分步练习**：「给我 3 道电路题，每次一题。先让我点选，再显示电流方向和解析；最后只复习错题。」
6. **渐进揭示**：「先给一张结论卡，下面可切换按价格或时间比较；把计算过程、假设和来源折叠起来。」
7. **卡片练习**：「用 aether-ui 做三张学习卡片：两道带解析的选择题，一张翻转卡。显示答对数和完成进度。」

这些例子描述目标体验；生成布局、控件和导出能力不是固定菜单。检验时分别记录有无交互、是否仅展示代码、能否脱离额外模型调用完成本地操作。

## 工程边界

[官方工程说明](https://openai.com/index/how-we-built-intelligent-ui/)介绍的是 ChatGPT 内部系统：类 MDX 的文本、组件和行为描述，增量编译、隔离运行时、保留组件身份与局部状态，再由移动端原生视图渲染。图片等异步结果可稍后补入。特殊场景可用隔离 HTML；多个 WebView 不是普通回答的默认实现。公开资料没有提供可直接接入 Aether 的完整组件表或运行时。选择同名模型并不会安装这套系统。

公开集成路线不同：[Structured Outputs](https://developers.openai.com/api/docs/guides/structured-outputs) 或工具调用可给自有渲染器提供数据；[ChatKit](https://developers.openai.com/api/docs/guides/chatkit) 提供可嵌入的聊天与组件机制；[Apps SDK / MCP Apps](https://developers.openai.com/plugins/build/app-quickstart) 面向支持对应宿主的应用组件。不能把其中任一项当成 ChatGPT 端内 Intelligent UI 的完整原生接口。

## Aether 已接入的安全交互回答（自有格式）

参考 APK 的只读解包结果用于理解能力形态：其通用交互由类 MDX 的界面树、流式 JSON 补丁（add/append/remove/replace）、按控件路径持久化的状态和平台原生渲染组成；公开可见的组件清单包含数百个专用小组件（计算器、学习、体育、财务等），不是单个聊天 Markdown 渲染器。Aether 没有复制其代码、资源、内部协议或使用其沙箱；下面是对等能力的独立、受约束实现。

- **主动可视化。** 提示词要求模型在数学、物理、数据分析、对比、算法、时间线和学习概念等场景中，默认优先附带 `aether-ui` 可视化，而不是等待用户明确要求图表。Android `PiAgentPrompt.kt` 与 iOS `SharedPiAgentInstructions.kt` 共用同一段提示词。模型在需要交互时输出 ```` ```aether-ui ```` JSON 围栏，并继续输出正常文字解释；为兼容模型偏差，渲染器也会识别未加围栏的合法 JSON 段落、`json`/空语言围栏以及 `aether_ui`/`aetherui` 写法，只有通过结构校验的内容才进入组件渲染；`@Visualize` 之类的请求也会触发它。不支持该格式的模型或无效块自然退回普通代码围栏，不破坏答案。
- **结构校验与安全计算。** `InteractiveAnswer.kt` 限制对象为 64 KB、嵌套深度约 12 层；最多 6 个控件、6 个指标、4 条数据系列、120 点、40 行表格和 20 个图解节点。`AnswerExpression.kt` 只解释声明的输入、常量 `pi`、基础运算符和有限的数学函数，不使用 `eval`，不执行 JavaScript，不调用工具、文件、网络或宿主桥。`plot` 的 `x` 与 `time` 变量只在对应上下文中开放；控制项可以命名为 `t`，此时表达式引用控件值，只有未声明 `t` 控件且 `animate:true` 时 `t` 才表示时间变量；缺失的序列值保留为空点，`area/column/doughnut` 等常见图种别名会被归一化；同图多条序列允许长度不同（例如从后期开始计算的 12/24/60 月均线），绘图、悬停读数、播放与摘要都会按各自序列长度安全取值。
- **在回答生成中提前可用。** `parsePartialAnswerSpec` 在流式生成时尝试闭合完整 JSON 前缀；一旦控件和结果区合法就显示。`AnswerState` 按「回答作用域 + widget id」保留状态：用户已操作的输入在更多 JSON 或后续段落到达时不被重置，未操作输入仍可随模型补充默认值更新；最终消息与流式阶段使用同一响应组键。
- **组件与主题。** `InteractiveAnswerUi.kt` / `InteractivePlot.kt` 实现滑块、精确数字输入框、选项条、实时指标卡、折线与散点图、柱状图、饼图、数据表（点表头升降序）、节点关系图、清单、选择题和翻转卡片。图表改用独立的 `VisualizationTheme.kt` 明暗主题（不继承聊天主题强调色），提供更好的网格、坐标轴、图例和留白；序列支持 `color`（red/green/blue/orange/purple/gray/black、中文色名或 `#RGB/#RRGGBB/#AARRGGBB`、`rgb()/rgba()`），数据序列还支持与 `values` 等长的 `colors` 实现逐点着色；折线图新增与 `values.size - 1` 等长的 `segmentColors`，可给任意相邻点之间的线段单独着色（如股票上涨绿、下跌红），也兼容用长度少一的 `colors` 数组表示逐段颜色。另支持 ChatGPT 常见布局的通用等价物：标签页、折叠说明、卡片轮播、可勾选步骤、时间线、事实清单、星级评分和正计时/倒计时。卡片组支持 `question/choices/answer/explanation` 选择题与 `front/back`（或 `question/explanation`）翻转卡，带进度条、答对数、错题重试、答案锁定、逐张切换和整套重新开始；卡片内容在流式更新中变化时只重置对应卡片的答案。图表支持系列隐藏、点按/图例读数、完整展开、重置、源码查看和「加入草稿」。`plot.animate` 可逐步揭示曲线；带 `time:[从,到]` 并在公式中使用 `t` 时按帧重算同一图（播放、暂停、单步、拖动、循环）；离屏、窗口失焦或减少动态效果时停止动画。
- **画布联动。** `ConversationCanvas.kt` 的画布可在「编辑 / 预览 / 原文」间切换；预览里同样能运行 `aether-ui` 组件，编辑后的围栏可再次解析。当前参数、表格和结果可由组件写入聊天草稿，不会自动发送，也不等于让模型自动获知每次操作。
- **双端接线。** Android `MarkdownParser.kt`、`MarkdownRenderer.kt`、`ConversationUi.kt`、`AetherApp.kt` 与 iOS `SharedMarkdownRenderer.kt`、`SharedConversationMessages.kt`、`IosComposeApp.kt` 都已接入围栏识别、作用域、画布和动作栏。普通 Markdown、代码、Mermaid、图片仍沿用原有路径并保持淡入效果。
- **函数解析式可视化。** 图表支持在界面内编辑函数解析式（`f(x)`/`y=...`）、添加最多 4 条函数曲线以及修改 `x` 取值范围；解析器支持 `sin/cos/tan/asin/acos/atan/sinh/cosh/tanh`、`sqrt/abs/exp/ln/log/log10/floor/ceil/round/sign`、`min/max/pow`、常数 `pi/e` 和普通四则/幂运算。这与 ChatGPT/Visualizations 的“模型生成结构化图表配置 + 客户端本地计算表达式 + 用户可调输入”思路一致；Aether 不执行模型生成的脚本，而是在受控解析器中计算并即时重绘。
- **LaTeX/Markdown 与整体性能。** 流式回答中的数学段落暂缓创建 WebView，完成后只渲染一次；KaTeX 显示公式增加上下留白、修正行高并在字体加载完成后重新测量高度，避免分式/根号下半部分被裁切；为数学标记解析增加快速排除和无数学跳过路径，避免逐字符扫描；Android WebView 使用缓存策略；iOS 会话可见消息列表改用 `derivedStateOf`，减少无关重绘。图表手势检测不再随动画帧重启。Android 为每个对话缓存未发送草稿（文本及待发送附件），iOS 在会话状态中保留草稿并在新建对话时恢复，发送后清理对应缓存。
- **验证。** `InteractiveAnswerTest.kt`、`ConversationCanvasTest.kt`、`StreamingRevealTest.kt` 等 31 项独立 JVM 测试通过（Compose Desktop 依赖和资源桩，非完整 Android/iOS 构建）；覆盖表达式边界、非法脚本拒绝、分片状态保留、`t` 动画、表格排序、数字/选项控件、卡片组答题锁定/计分/翻转/内容更新、曲线逐条/逐点/逐线段颜色解析、t 参数控件与时间变量歧义解析、函数解析式编辑与扩展函数解析、原始/`json` 围栏识别、64 KB 与缺失值边界、不同长度多序列均线、标签页/步骤/评分/计时器等专用布局、流式状态更新、画布撤销重做和目录解析。当前环境没有 Android SDK、Xcode，真机安装与视觉验收仍需在设备上完成。

### 与 ChatGPT 仍有差距的部分

- ChatGPT 的数百个专用小组件（例如计算器按键、体育比分、天气、股票、地图、购物等）没有被逐个复制。本轮增加了通用等价布局和数字输入/评分/计时器等专用交互类型，模型可以用 `controls + metrics + plot/table/facts/tabs/steps/timeline/carousel/cards` 组合出多数教学和计算器场景，但外部实时数据和领域专用应用不在本实现。
- 目前没有通用 HTML/JS 沙箱和任意代码执行。Mermaid、Math 仍走原有渲染路径；复杂 3D、音频和网页应用无法用本格式表达。
- 交互状态只在当前聊天会话/画布进程中保留，不写入数据库、不跨重启或跨分支同步；需要持久的状态由用户显式加入草稿/画布或另行保存。
- 动画使用 Compose 帧循环，尚未在低端真机上测量首个可操作控件延迟、掉帧或峰值内存；没有依据声称达到 ChatGPT 的性能数字。
