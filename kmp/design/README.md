# AgentReader 界面重设计原型

KMP 版界面的两套 UI/UX 原型，纯静态 HTML/CSS/JS（无构建、无外部依赖）：

| 原型 | 文件 | 说明 |
| --- | --- | --- |
| 移动端 | `mobile.html` | 手机（<600px）与平板（≥600px）**同一个文件**，按宽度自动切布局 |
| 桌面端 | `desktop.html` | 三栏阅读窗口 + 书架窗口 + 命令面板 + 设置弹窗 + 快捷键 |
| 入口页 | `index.html` | 设备切换、屏幕清单、设计说明 |

## 打开

双击 `index.html`，或者：

```bash
cd kmp/design && python3 -m http.server 8080   # 然后打开 http://localhost:8080/
```

入口页左侧「屏幕与状态」点一条就切到对应界面，下方切换白纸 / 护眼 / 夜间三套主题，顶部切换设备，「三端并排」同时看三端。

手机与平板是同一个 `mobile.html`：把窗口拖到 600px 以上（或 DevTools 里选平板尺寸）就会自己切到平板布局——左侧导轨、右侧停靠面板、底部悬浮工具胶囊。

浏览器要求：`color-mix()`、容器查询单位 → Chrome / Edge 111+、Safari 16.2+、Firefox 113+。

## 目录

```
design/
├── index.html            入口：设备切换 + 屏幕清单 + 设计说明
├── mobile.html           移动端（手机 / 平板自适应）
├── desktop.html          桌面端
├── css/
│   ├── tokens.css        设计令牌（三套主题、字号、间距、圆角、阴影、动效）
│   ├── base.css          通用组件（按钮、列表行、表单、封面、书页、Markdown…）
│   ├── mobile.css        移动端布局（600px / 1000px 两个断点）
│   ├── desktop.css       桌面端布局
│   └── hub.css           入口页样式
└── js/
    ├── icons.js          110 个线性图标（AR.ic(name)）
    ├── data.js           示例数据：书架、正文、目录、标注、对话、设置
    ├── page.js           共用渲染：封面、书页、标注、Markdown、选区高亮
    ├── mobile.js         移动端交互
    ├── desktop.js        桌面端交互
    └── hub.js            入口页
```

`tokens.css` / `base.css` / `icons.js` / `data.js` / `page.js` 是两端共用的，所以同一本书在手机、平板、桌面上长得一样。

## 设计原则

1. **页面是主角**——工具栏默认收起，点一下页面才出现；页面上下预留了工具栏的位置，收起/展开时文字不重排。
2. **外壳跟随页面**——白纸 / 护眼 / 夜间三套主题下，导航、面板、状态栏一起换色，不再是「白纸配深色外壳」。
3. **拇指区优先**——手机上高频操作在底部，低频的进溢出菜单；平板与桌面换成导轨、快捷键与右键菜单。
4. **AI 是伴随，不是目的地**——手机上是底部面板（页面还在后面），平板与桌面是停靠侧栏；凡是要花钱、要等模型的动作统一用紫色。
5. **位置感优先于进度条**——目录、章节面包屑、页码、标注锚点一起回答「我在哪」。

## 与现状的主要差异

完整清单（15 条，含落点）见 `index.html` 的「与现状的差异」一节，要点：

- 外壳不再固定深色：`App.kt` 里写死的 `ShellBackground` + `darkColorScheme()` 换成按 `ReaderAppearanceTheme` 选三套配色；`viewportBackground()` 也跟随主题。
- 顶栏的四个文字按钮 → 图标按钮 + 底部导航（书架 / 标注 / 对话 / 设置）+ 溢出菜单。
- 阅读器顶栏常驻 → 沉浸式（点页面收起/展开）。
- 对话不再整屏替换阅读器 → 底部面板 / 停靠侧栏。
- 目录、搜索、标注、显示不再是清一色 `ModalBottomSheet` → 同一个面板组件按 `WindowSizeClass` 换容器。
- 朗读条的一排文字按钮 → 迷你条 + 完整播放器。
- 设置的 3 个 Tab 长表单 → 分组列表 + 子页；同步有状态卡片与冲突处理；AI 有提供商预设与「测试连接」。
- 新增（现状没有）：全书库「标注」「对话」两个目的地、标注笔记、书签。

## 设计令牌 → Compose

`css/tokens.css` 里每个语义名直接对应 Material 3 的 `ColorScheme` 角色，例如：

| CSS 变量 | 白纸 / 护眼 / 夜间 | Compose |
| --- | --- | --- |
| `--bg` | #F7F5F1 / #EFE6D2 / #101113 | `colorScheme.background` |
| `--surface` | #FFFFFF / #F6EEDD / #18191C | `colorScheme.surface` |
| `--surface-2` | #F1EEE9 / #E9DEC7 / #202226 | `colorScheme.surfaceVariant` |
| `--border` | #E4E0D8 / #DCCFB3 / #2C2F35 | `colorScheme.outline` |
| `--accent` / `--accent-soft` | #0E7C6B / #DCF0EB（白纸） | `primary` / `primaryContainer` |
| `--ai` / `--ai-soft` | #5B5BD6 / #E6E6FB（白纸） | 建议单独命名的 `Ai` 色，不要混进 `secondary` |
| `--page` / `--viewport` | #FFFFFF / #EBE8E2（白纸） | `ReaderAppearanceColors.pageBackground()` / `viewportBackground()` |
| `--hl-*` | 5 个高亮色 + 每主题透明度 | 标注色板 |

字号（11–34）、间距（4–56，4dp 基准）、圆角（6–28）、触控目标（44）同样在 `tokens.css` 里，注释写了对应的 `Typography` / `Shapes` 角色。

## 屏幕状态名

每个界面状态都有名字，可以直接写进地址栏，也可以在入口页里点：

- 移动端：`mobile.html#shelf`、`#reader`、`#immersive`、`#pdf`、`#toc`、`#notes`、`#display`、`#search`、`#select`、`#rect`、`#chat`、`#chat-empty`、`#chat-full`、`#mini`、`#player`、`#notes-tab`、`#chats-tab`、`#settings`、`#settings-sync`、`#settings-ai`、`#settings-tts`、`#settings-look`、`#import`、`#sort`、`#book-menu`、`#layout-continuous`、`#layout-spread`
- 桌面端：`desktop.html#library`、`#library-list`、`#library-inspector`、`#reader`、`#reader-spread`、`#reader-continuous`、`#immersive`、`#toc`、`#notes`、`#search`、`#bookmarks`、`#chat`、`#chat-empty`、`#chat-streaming`、`#select`、`#tts`、`#cmdk`、`#sync-popover`、`#settings`、`#settings-sync`、`#settings-ai`、`#settings-tts`、`#settings-look`、`#pdf`

## 原型里是真的 / 是假的

- **真的**：翻页、选中高亮、矩形框选、全文搜索、朗读（按句高亮并自动翻页）、对话（流式输出、工具调用、@ 引用、引用跳转）、导入进度、同步冲突处理、设置表单、三套主题。
- **假的**：书、标注、对话都是示例数据（书目为虚构，正文为原创示例文字）；PDF/EPUB 渲染、模型、语音引擎、WebDAV 都没有接。

原型只用来确认界面结构、交互与视觉方向；确认后按「与现状的差异」与「设计令牌 → Compose」两张表落到 Compose。
