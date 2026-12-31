# Code Notes / 编辑器批注功能开发记录

本文档记录 Code Notes 功能的实现方式，以及**以后如何新增/删除入口**（特别是编辑器浮动工具栏图标和 Gutter 图标）。
当前（2026-12）状态：**选中代码后的浮动工具栏图标已去掉**，保留 Gutter 悬停入口和编辑器右键菜单；
另外支持 Project 目录树多选文件/目录的**路径级 Code Note**，以及从 `idea-mcp-enhance` 迁入的
`Copy as Prompt` / `Copy Diagnostics as Prompt`（编辑器右键 `Copy / Paste Special` 子菜单）。

## 涉及文件

| 文件 | 职责 |
| --- | --- |
| `review/CodeNote.kt` | 批注数据模型：`CodeNoteScope.Lines`（文件路径/起止行/引用代码）与 `CodeNoteScope.Paths`（路径列表），评论正文、目标 session id/标题快照 |
| `review/CodeNotesService.kt` | 项目级内存存储（待发送批注列表 + 监听器），重启 IDE 会清空 |
| `review/CodeNoteText.kt` | 行号计算 + 发送给 agent 的文本格式 + 面板位置摘要（纯函数） |
| `review/CodeNoteCreator.kt` | 打开 Add Note 弹窗并创建批注（右键动作、Gutter 悬停、目录树路径批注共用） |
| `review/AddCodeNoteAction.kt` | 编辑器右键菜单动作（`EditorPopupMenu`） |
| `review/AddCodeNoteDialog.kt` | Add Note 弹窗：多行输入、`Add to ...` split button、目标 session 菜单、快捷键 |
| `review/CodeNotePreferences.kt` | 用 `PropertiesComponent` 按项目持久化“上次选中的目标” |
| `review/CodeNotesPaths.kt` | 项目内相对路径 / 绝对路径换算；目录路径统一补齐末尾 `/` |
| `review/CodeNotesEditorHighlighting.kt` | **编辑器视觉与 Gutter 交互**：待发送批注高亮、批注图标、Gutter 悬停加 note 图标 |
| `review/CodeNotesEditorListener.kt` | `EditorFactoryListener`，新打开/关闭编辑器时接入高亮与鼠标追踪 |
| `review/CodeNotesSection.kt` | OpenCode 工具窗 Sessions 页底部的 Code Notes 区域（分组、发送、UI 渲染） |
| `review/UiText.kt` | 按 `FontMetrics` 宽度省略文本 |
| `actions/OpenCodeContextAction.kt` | 上下文分发 action（`Ctrl+\`）：编辑器选区 Copy as Prompt / Project 目录树添加路径级 Code Note |
| `prompt/format/PromptFormat.kt` | 迁入的纯函数：选区 prompt 与诊断 prompt 输出契约（保留 `TRAILING_BLANK`） |
| `prompt/actions/EditorPromptContext.kt` | 迁入的平台接线：选区复制、相对路径、诊断采集 |
| `prompt/actions/CopyDiagnosticsAction.kt` | `Copy Diagnostics as Prompt` action（编辑器 `Copy / Paste Special` 子菜单） |
| `terminal/OpenCodeSessionsStore.kt` | 项目级会话列表数据源，Sessions 列表页 / Add Note 弹窗触发刷新后同步给 Code Notes |
| `terminal/OpenCodeTerminals.kt` | 记录自定义 OpenCode 工具窗里的终端 tab 与 sessionId（`TabsManager.tabs` 看不到这些 tab） |
| `toolWindow/SessionsPanel.kt` | Sessions 列表、前台 3 秒定时刷新、标题同步、与 Code Notes 的可拖动 `JBSplitter` |
| `resources/META-INF/plugin.xml` | 动作注册、右键菜单/子菜单挂载、快捷键 `Ctrl+\`、`editorFactoryListener` |

---

## 一、浮动工具栏入口（选中代码时旁边出现的图标）怎么加/删

### 现状：已删除

`plugin.xml` 中 `OpenCode.AddCodeNote` 目前只挂了右键菜单：

```xml
<action id="OpenCode.AddCodeNote"
        class="com.shenyuanlaolarou.opencodewebui.review.AddCodeNoteAction"
        icon="/icons/ocw.svg"
        text="Add Note for Agent"
        description="Add a code note for the OpenCode agent">
    <add-to-group group-id="EditorPopupMenu" anchor="last"/>
</action>
```

### 以后想加回浮动工具栏

在同一个 `<action>` 里加一行 `add-to-group`，挂到平台组 `Floating.CodeToolbar.Extensions`：

```xml
<action id="OpenCode.AddCodeNote" ...>
    <add-to-group group-id="Floating.CodeToolbar.Extensions" anchor="first"/>
    <add-to-group group-id="EditorPopupMenu" anchor="last"/>
</action>
```

- `Floating.CodeToolbar.Extensions` 是选中代码时浮动工具栏（里面有灯泡、`Ask AI` 等）的扩展组，
  Air 的 `Ask AI` 图标也挂在这个组（`anchor="first"`）；多个插件都用 `anchor="first"` 时顺序由加载顺序决定。
- 如果希望和 Air 一样用一个子组包一层（平台文档推荐这种写法）：

```xml
<group id="OpenCode.EditorFloatingToolbarActions" popup="false" searchable="false">
    <reference ref="OpenCode.AddCodeNote"/>
    <add-to-group group-id="Floating.CodeToolbar.Extensions" anchor="first"/>
</group>
```

- 图标由 action 的 `icon` 属性决定，当前用 `/icons/ocw.svg`（深色主题另有 `/icons/ocw_dark.svg`；
  图标为 16×16，不要再用原来 40×40 的尺寸，否则会被认为“图标太大/太丑”）。
- 浮动工具栏里的动作只显示图标（tooltip 取 action 的 `text`/`description`），不显示长文字。
- 该入口对选中文本/`AnAction.update` 有要求：`AddCodeNoteAction` 在 `update()` 里只有存在非空选区时才 visible/enabled。

### 以后想再次删除浮动工具栏入口

只删掉 `<add-to-group group-id="Floating.CodeToolbar.Extensions" .../>`（或整个 `OpenCode.EditorFloatingToolbarActions` 组）
即可，**不要删掉 `EditorPopupMenu` 的挂载**，否则右键菜单入口也会一起消失。
`AddCodeNoteAction` 类本身可以继续保留供右键菜单和 Gutter 使用。

### 不要碰的组

- `EditorPopupMenu`：编辑器右键菜单，保留。
- 之前没有注册到 `LineMarkerProvider` 或其它扩展点，不需要清理额外扩展。

---

## 二、Gutter 图标怎么加

这里有两种 Gutter 图标，都在 `CodeNotesEditorHighlighting` 里，通过 `MarkupModel` 的 `RangeHighlighter` +
`GutterIconRenderer` 实现，而不是 `LineMarkerProvider`（因为需要随批注增删动态增删、并支持鼠标悬停临时图标）。

### 2.1 待发送 note 的常驻图标与行高亮

在 `CodeNotesEditorHighlighting.refreshEditor(editor)` 中：

1. 通过 `FileDocumentManager.getFile(editor.document)` 取文件，转成项目相对路径
   `CodeNotesPaths.projectRelativePath(project, file)`。
2. 找出 `CodeNotesService.getInstance(project).all()` 中同路径的 note。
3. 对每条 note 用 `document.getLineStartOffset(startLine-1)` / `document.getLineEndOffset(endLine-1)` 计算行范围，
   调用：

```kotlin
val attributes = TextAttributes().apply { backgroundColor = HIGHLIGHT_BACKGROUND }
val highlighter = editor.markupModel.addRangeHighlighter(
    startOffset,
    endOffset,
    HighlighterLayer.SELECTION - 1,
    attributes,
    HighlighterTargetArea.EXACT_RANGE,
)
highlighter.gutterIconRenderer = CodeNoteGutterRenderer(note)
highlighter.errorStripeTooltip = note.text
```

4. 把创建的 `RangeHighlighter` 存进 `highlighters: Map<Editor, MutableList<RangeHighlighter>>`，
   刷新前先 `editor.markupModel.removeHighlighter(...)` 清掉旧的高亮。
5. `CodeNoteGutterRenderer` 继承 `com.intellij.openapi.editor.markup.GutterIconRenderer`：
   - `getIcon()` 返回 `IconLoader.getIcon("/icons/ocw.svg", javaClass)`
   - `getClickAction()` 返回 `AnAction("Show Code Note")`，点击时 `showNoteCard(...)`：
     - 在图标正下方弹出 `JBPopup` 卡片（不覆盖图标，保证图标仍可再次点击）：
       评论正文（加粗）、位置、目标 session、引用代码（可滚动）、底部只保留 `Delete`
     - 再次点击同一图标会关闭卡片（带 150ms 的失焦关闭抑制，避免 popup 先失焦关闭后又立刻重新打开）
     - 点 `Delete` 先关闭弹窗再移除该 note，编辑器高亮/图标随之刷新消失
   - 没有悬停 tooltip（不需要悬停交互）
   - 必须正确实现 `equals`/`hashCode`（按 editor 身份 + note id/text，平台用它们去重）

刷新触发：
- `CodeNotesService` 的监听器：添加/删除/发送批注后 `invokeLater { refreshAllEditors() }`
- `CodeNotesEditorListener.editorCreated`：新编辑器打开时 `refreshEditor(editor)`
- `CodeNotesEditorListener.editorReleased`：释放时 `forgetEditor(editor)`

### 2.2 鼠标悬停 Gutter 时出现的“添加 note”图标

实现在 `CodeNotesEditorHighlighting`：

1. 每个编辑器只挂一次鼠标监听（`ensureMouseTracking(editor)`）：
   - `editor.addEditorMouseMotionListener(...)`
   - `editor.addEditorMouseListener(...)`，`mouseExited` 时清理临时图标
2. 鼠标移动时判断 `EditorMouseEvent.area` 必须属于 gutter 区域：
   - `EditorMouseEventArea.LINE_NUMBERS_AREA`
   - `EditorMouseEventArea.ANNOTATIONS_AREA`
   - `EditorMouseEventArea.LINE_MARKERS_AREA`
3. 取 `event.logicalPosition.line`，先做过滤：
   - 行号越界 → 清理
   - `hasNoteAtLine(editor, line)`：这一行已经在某条待发送 note 的 `startLine..endLine` 范围内 →
     **不显示添加图标**（已有 note 的行不再重复给入口）
4. 同一条 gutter 行不重复创建；换行或移出 gutter 时 `clearHover(editor)` 移除旧的 highlighter。
5. 创建临时高亮器（无背景色，只挂图标）：

```kotlin
val highlighter = editor.markupModel.addRangeHighlighter(
    document.getLineStartOffset(line),
    document.getLineEndOffset(line),
    HighlighterLayer.SELECTION - 2,
    TextAttributes(),
    HighlighterTargetArea.EXACT_RANGE,
)
highlighter.gutterIconRenderer = HoverAddGutterRenderer(editor, line)
```

6. `HoverAddGutterRenderer`：
   - `getIcon()`：`/icons/ocw.svg`
   - `getTooltipText()`：`Add Note for Agent`
   - `getClickAction()` 返回一个 `AnAction`，点击时调用 `addNoteForLine(editor, line)`
   - `equals`/`hashCode` 按 `editor` 身份 + `line`
7. 点击行为（`addNoteForLine`）：
   - **如果编辑器有选区且悬停行本身在选区行范围内**：使用整个选区（选区起止行 + 选中文本）
   - **否则**：只针对鼠标悬停的那一行（整行文本）
   - 然后调用 `CodeNoteCreator.createNote(...)` 打开 Add Note 弹窗并保存
   - 选区在别的行时不会错误套用选区（避免图标在第 15 行、`location` 却是 18-20 行）

### 2.3 注册编辑器监听

`plugin.xml` 的 `com.intellij` extensions 里有：

```xml
<editorFactoryListener implementation="com.shenyuanlaolarou.opencodewebui.review.CodeNotesEditorListener"/>
```

删除该扩展点会同时失去新开编辑器的批注高亮和 Gutter 悬停功能。

### 2.4 删除/关掉 Gutter 某个部分要改哪里

| 想关掉的功能 | 处理位置 |
| --- | --- |
| 待发送 note 的编辑器高亮/常驻图标 | `CodeNotesEditorHighlighting.refreshEditor` 中不再添加 `RangeHighlighter`（或只返回） |
| Gutter 悬停添加图标 | `CodeNotesEditorHighlighting.onMouseMoved` 直接 `clearHover(editor)` / 移除 `ensureMouseTracking` 里挂 `EditorMouseMotionListener` 的代码 |
| 整个编辑器监听 | 移除 `plugin.xml` 的 `editorFactoryListener` 注册，并移除 `AddCodeNoteAction` 里的 `CodeNotesEditorHighlighting.getInstance(project)` 调用 |
| 右键菜单入口 | 移除 `plugin.xml` 中 `EditorPopupMenu` 的 `add-to-group` |

注意：删掉 `editorFactoryListener` 后，`CodeNotesEditorHighlighting` 仍会在 action/弹窗创建 note 时被调用一次，
但不会自动跟踪新打开的编辑器和鼠标事件。

---

## 三、Add Note 弹窗与目标选择

### 入口

1. **Gutter 悬停图标**：见 2.2
2. **编辑器右键菜单**：`OpenCode.AddCodeNote` → `AddCodeNoteAction`（挂 `EditorPopupMenu`）
3. **Project 目录树右键菜单**：`OpenCode.ContextPrompt` 按上下文显示 `Add Note for Agent (This File / This Folder / Selected Items)`，支持单个/多个文件与目录混合选择
4. **快捷键 `Ctrl+\`**：焦点在编辑器且有选区 → Copy as Prompt；焦点在 Project 目录树且选中路径 → 创建路径级 Code Note

行/选区批注走 `CodeNoteCreator.createNote(project, filePath, startLine, endLine, quotedCode)`，
路径级批注走 `CodeNoteCreator.createPathNote(project, paths)`：

- 从 `OpenCodeSessionsStore.getInstance(project).sessions()` 取会话列表（与 Sessions 面板同一份数据）
- 打开 `AddCodeNoteDialog(project, locationLabel, locationTooltip, sessions)`
- 用户选择目标并提交后构造 `CodeNote`：
  - 行/选区：`CodeNoteScope.Lines(filePath, startLine, endLine, quotedCode)`，`startLine`/`endLine` 为 1-based
  - 路径级：`CodeNoteScope.Paths(paths)`，目录路径以 `/` 结尾（由 `CodeNotesPaths.projectRelativePath` 保证）
- 写入 `CodeNotesService.getInstance(project).add(note)` 并确保 `CodeNotesEditorHighlighting` 已创建

### 弹窗交互（`AddCodeNoteDialog`）

- `title = "Add Note for Agent"`，多行 `JBTextArea`，底部按钮：
  - `Cancel`
  - `Add Note`：先加入 Code Notes，稍后批量发送
  - `Send TUI`：立即发送到目标 session
  - 目标下拉框：放在 `Cancel` 右边、`Send TUI` 左边，显示当前 session 标题
- 快捷键（在 `noteArea` 上装 InputMap/ActionMap）：
  - `Enter`：加入 Code Notes（没有目标时先打开目标菜单）
  - `Cmd+Enter`（Windows/Linux 为 `Ctrl+Enter`）：立即发送到 TUI（等价 `Send TUI`）
  - `Shift+Enter`：换行
  - `Esc`：取消
- **下拉菜单选目标不立即提交**：`chooseTarget(choice)` 只更新 `lastChoice`、目标下拉框文字和按钮 tooltip，不关闭弹窗、不持久化
- 点 `Add to Code Notes` / `Send to TUI`（或按 Enter 执行 Add）时：
  - 内容为空 → 焦点回输入框，不提交
  - 已有目标 → 记录目标、设置 `SubmitMode`、调用 `super.doOKAction()`
  - 还没有目标 → 弹出目标菜单；选中后继续执行刚才的 Add / Send 动作
- 底部按钮行铺满对话框宽度：`Cancel` 贴左，目标下拉框占满中间剩余宽度（显示 `<session 标题> ▾`，过长时保留开头、末尾省略），`Send TUI` / `Add Note` 贴右，两个按钮共用同一个目标
- `CodeNoteCreator` 收到 `SubmitMode.SendNow` 时把 note 交给 `CodeNotesSender` 立即发送；普通 Add 只写入 Code Notes
- 目标菜单：
  - 使用 IntelliJ 原生 `JBPopupFactory.createActionGroupPopup`（`SPEEDSEARCH`，可直接打字过滤）
  - 按 `OpenCodeSessionsStore.sessions()` 顺序列出 session，末尾 `New session`
  - 当前 `lastChoice` 项显示 `AllIcons.Actions.Checked` 图标，`New session` 未选中时显示 `AllIcons.General.Add`
  - 选中某一项只更新目标（箭头菜单）；如果是按钮触发的待提交动作，则继续完成提交
- 按钮是通过 `attachActionButtons()` 在 `init()` 后插入标准按钮面板的，后续如果 IntelliJ 改了
  `DialogWrapper` 按钮布局需要复查这里。

### 记住上次目标

`CodeNotePreferences`：

- 用项目级 `PropertiesComponent` 存 key：`OpenCodeWeb.lastCodeNoteTarget`
  - 值：`session:<sessionId>` 或 `new-session`
- `lastTarget(sessions)`：
  - `new-session` 永远有效
  - `session:<id>` 在传入的会话列表里找对应 session；找不到且列表非空时清除记录
  - 会话列表为空（还没加载）时不清除，避免启动早期误删
- 只在真正提交时 `remember(choice)`，取消弹窗不改变已记住的目标

---

## 四、Code Notes 面板（Sessions 页底部）

`CodeNotesSection` 嵌在 `SessionsPanel` 的 `JBSplitter` 下半部分（上半部是 Sessions 列表）。

### 分组与发送

- `buildRows(notes)` 生成行列表：
  - **已有 session**：按 `targetSessionId` 分组，按 Sessions 列表顺序排列；组头显示标题（`session removed` 表示会话已删除不可发送）
  - **New session**：每条 note 各自独立成一个组，标签统一为 `New session`（不编号、不合并），各自 `Send`
- 组头固定宽度操作列 `ACTION_COLUMN_WIDTH = 56`：
  - 可发送：显示 `Send`，点击发送该组全部 notes
  - 会话已删除：不可发送，显示 `session removed`
- 每条 note 行：评论（加粗主色，最多 3 行）→ 位置行（弱化，1 行；路径级 note 显示路径列表）→ 引用代码（仅行/选区 note，弱化，最多 4 行）；
  行内超宽文本全部用 `UiText.ellipsize` 截断，不撑宽面板
- 双击 note 行：行/选区 note 打开对应文件行；路径级 note 打开第一个文件，或在 Project 视图定位第一个目录；每行右侧固定操作列里的删除图标删除单条
- 路径级 note 不显示 Gutter 高亮/图标；其 tooltip 列出全部路径
- 列表 `fixedCellWidth` 跟随 viewport 宽度，禁止横向滚动

### 发送过程

`sendGroup(group)`：

1. `New session` 或 `session == null` → `openNewSession()` 新建普通 `opencode` 终端
2. 已有 session：先查 `OpenCodeTerminals` 里是否已有该 sessionId 的打开终端 tab
   - 有 → 直接发
   - 没有 → `openSession(session)` 用 `opencode --session <id>` 打开后发
3. 工具窗隐藏/首次启动时，`CodeNotesSender` 先用 `show/activate` 回调等工具窗真正可见，再查找已有终端或创建新终端；
   目标 session 已有终端时幂等复用并聚焦，不会重复开 tab
4. 新打开的终端需要等待就绪（`CodeNotesSender.waitForSessionReadyAndSend`）
   - 后台线程轮询 `tab.view.sessionState.value is TerminalViewSessionState.Running`（最长 20s）
   - 再等 `NEW_SESSION_TUI_SETTLE_MS = 1500ms` 让 TUI 初始化
   - 回到 EDT 发送；`trySend` 失败会短暂重试；发送前/打开 tab 后会切到该 tab 并聚焦终端
5. 弹窗里的 `Send to TUI` 与批量 `Send` 共用 `CodeNotesSender`，直接发送失败时 note 会留在 Code Notes 里
6. 首次启动 `OpenCodeSessionsStore` 为空时，`Add Note` 会在后台解析 executable 并加载 session 列表后再弹窗，目标菜单能列出已有 session
4. 渲染并输入终端：

```kotlin
val markdown = CodeNoteText.render(notes)
val sent = tab.view.createSendTextBuilder()
    .useBracketedPasteMode()
    .shouldExecute()
    .trySend(markdown)
```

- 成功后 `CodeNotesService.removeAll(sentIds)`（只移除这次发送的，不丢等待期间新增的）
- 失败/终端未 Running 时发错误通知；成功不弹通知

### 发送文本格式（`CodeNoteText.render`）

每条批注用 `# User Request N` 作为一级标题，用户写的正文直接跟在标题下面；内部各段使用二级标题
（`## File` / `## Lines` / `## Quoted code` / `## Paths`）。不使用 `comment:` / `location:` 字段，
避免 agent 把批注误认成代码评审评论。

行/选区 note：

```text
# User Request 1

why this?

## File

src/Foo.kt

## Lines

10-20

## Quoted code

```
<选中代码 trimIndent 后的内容；不加语言标识>
```
```

路径级 note 只列路径，不带引用代码；目录路径以 `/` 结尾：

```text
# User Request 1

这些文件和目录整体检查一下

## Paths

- `src/main/kotlin/`
- `README.md`
- `config/`
```

- 多条 note 之间空行分隔，`# User Request N` 从 1 递增，每条 note 的上下文都归在自己的 `# User Request N` 下面
- `quotedCode` 保存原始选区（含缩进），渲染时 `trimIndent()` 统一去除公共缩进
- 围栏反引号数量会自动大于代码内最长反引号连续长度（`appendFencedCode`）
- 格式演进历史：早期是 Air 的 `## Code notes` Markdown 分组 → OpenCode `location/content` 风格 →
  因 `comment:` 被 agent 误当成评审评论改成 Air 的 Markdown `Code notes` → 去掉 `Code notes` 外层标题，
  改为每条 note 一个 `# User Request N`，正文直接放在标题下，内部用二级标题

---

## 四之二、Copy as Prompt / Copy Diagnostics as Prompt（迁入自 idea-mcp-enhance）

- 快捷键 `Ctrl+\` 由 `OpenCodeContextAction` 按焦点分发：
  - 编辑器有非空选区 → `copySelectionAsPrompt`，输出 `location:<相对路径>:<行号>\ncontent:\n` + 带语言标识围栏 + `\n  `（`TRAILING_BLANK`），复制后清空选区
  - Project 目录树有选中文件/目录 → `CodeNoteCreator.createPathNote`
  - 编辑器无选区时 Copy as Prompt 禁用；目录树里不会显示 Copy as Prompt
- 两个 prompt 动作只挂在编辑器右键 `Copy / Paste Special` 子菜单（**不占顶层菜单**）：
  - `Copy as Prompt`（同一上下文分发 action）
  - `Copy Diagnostics as Prompt`（`CopyDiagnosticsAction`，当前文件 ERROR/WARNING 列表，无快捷键）
- 输出格式契约在 `prompt/format/PromptFormat.kt`，迁移时保持与 enhance 原实现逐字节一致。

---

## 五、会话列表同步与标题

`OpenCodeSessionsStore`（项目级）是 Sessions 面板与 Add Note 弹窗/Code Notes 共用的会话数据源：

- `store.refreshNow(onReady)` 后台执行 `opencode session list -n 100000 --format json`，成功后比较 `executable` 和列表，
  有变化才通知监听器；失败/超时保留旧列表
- 刷新入口，共用同一份内存数据：
  - `SessionsPanel`：面板在前台（`component.isShowing` 且工具窗可见，即 Sessions tab 选中）时立刻刷新一次，并启动每 3 秒的 `Timer`；离开前台停止定时
  - `CodeNoteCreator`：打开 Add Note 弹窗时先用缓存立即展示，同时 `refreshNow` 一次并在完成后更新弹窗的会话列表
  - 打开 New session 终端（`SessionsPanel.openTerminal(null)` / `CodeNotesSender` 发送到 New session）直接用当前
    `store.sessions()` 快照，不等待刷新；选中的 New session 终端 tab 尚未绑定会话时保持 3 秒定时刷新，最多 20 次后停止
  - New session tab 仅在「唯一未绑定 tab + 唯一未见过的候选会话」时自动绑定，多候选不绑
- Code Notes 监听 store 变化重新分组/刷新
- 删除会话成功后通过 `store.removeSession(id)` 从列表移除

### 定时刷新与终端标题同步

`SessionsPanel`：

- `refreshTimer` 仅当 Sessions 列表在前台时每 `3000ms` 刷新列表（用于跟进新会话自动生成的标题）
- `OpenCodeTerminals` 需要自己登记终端 tab：`TerminalToolWindowTabsManager.tabs` 只扫描 Terminal 插件自己的
  工具窗 ContentManager，看不到我们挂在 `OpenCodeWeb` 工具窗里的终端 tab
- `syncTerminalTitles(sessions)`：
  - 已绑定 sessionId 的 tab：会话标题变化时更新 `Content.displayName`（截断 20 字符）
  - 未绑定的 `New session` tab：用 `knownSessionIds`（创建时列表里的 session id）排除旧会话后，仅在唯一未绑定 tab
    且唯一候选会话时自动绑定；多候选时不绑定
  - 多个 New session tab 或外部并发新会话时可能保持未绑定，发送时直接新开 `--session` 终端

---

## 六、已知限制 / 注意点

1. **Code Notes 只在内存**：重启 IDE 会清空（`lastCodeNoteTarget` 会持久化，但 note 不持久化）
2. **没有 diff 侧别/版本锚点**：在历史 diff 里加 note 按当前文件路径记录，未区分 Before/After；
   文件大改后高亮行号可能偏移（编辑过程中 `RangeHighlighter` 会自动跟随偏移）
3. **3 秒轮询**：仅 Sessions 列表在前台，或选中的 New session 终端 tab 尚未绑定会话时每 3 秒跑一次 CLI 列表；其余情况停止
4. **New session 绑定启发式**：见第五节
5. **弹窗箭头按钮**：手动插入 `DialogWrapper` 按钮面板，平台 UI 大改时需要复查
6. **待发送 note 和 Gutter 悬停图标都在 `CodeNotesEditorHighlighting`**：后续改动先看 `refreshEditor`（常驻高亮）
   与 `onMouseMoved`/`addNoteForLine`（悬停添加）两条路径
