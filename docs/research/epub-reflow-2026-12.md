# EPUB 重排（跟着窗口走）在 KMP 版里能不能做

**研究日期：** 2026-12-09 · **状态：已落地**（见 §7）· **结论先说：能。** 能力就在我们依赖的 KitePDF 里，缺的是我们没把「视口尺寸」交给它 ——`DocumentEngine.open()` 目前不传页宽页高，EPUB 一律按 KitePDF 的默认 **400×640** 排版，再由 `KiteDocView` 把整页**等比缩放**塞进窗口 —— 所以换窗口只改显示大小，不改断行、不改页码。

> 验证方式：读 KitePDF 0.14.0 的 klib/jar 签名（`javap`）确认 API 存在；用仓库里 `kmp/.run-data` 的三本真书实测排版结果；用桌面端截图入口 `--render` 出图对比；新增回归测试 [`EpubReflowTest.kt`](../../kmp/engine/src/jvmTest/kotlin/com/agentreader/mobile/engine/EpubReflowTest.kt) 把「页面尺寸影响分页、标注区间不受重排破坏」钉死。

---

## 0. 现在的样子（对照 Electron 版）

同一本书、同一页，两个窗口宽度：

| 1440×900（桌面） | 390×844（手机） |
| --- | --- |
| ![](../images/epub-reflow/before-1440x900-fixed-400x640.png) | ![](../images/epub-reflow/before-390x844-fixed-400x640.png) |

都是《三国志集解》「第 2/80 章」，首行、末行一字不差 —— 内容没变，只是被放大/缩小了。桌面上正文只占阅读区中间 ~430 px，两侧是大片留白。

同一个页面在更大的窗口里（1600×1200）—— 断行一模一样，字被放大到 1.67×：

![1600×1200 下的同一页](../images/epub-reflow/before-1600x1200-fixed-400x640.png)

也就是说现在有**两个**症状，而且第二个更难受：**断行不跟窗口走**（行宽固定 ~24 字），**字号却跟着窗口走**（窗口越高字越大，「缩放 100%」并不是 1:1）。重排做好后这两件事都会变成常数：12 pt 的字就是 12 pt，宽的窗口只是每行多放几个字。

原因链条：

1. `DocumentEngine.open()` 里 EPUB 走 `KiteDoc.open(bytes)`（[`DocumentEngine.kt:364`](../../kmp/engine/src/commonMain/kotlin/com/agentreader/mobile/engine/DocumentEngine.kt:364)），用的是 `EpubSettings` 的默认值；
2. 默认页宽页高是 **400 × 640**（`javap -c` 读 `EpubSettings` 合成构造器：`ldc2_w 400.0`、`ldc2_w 640.0`，另 12 pt 字号、36 pt 页边距）；
3. `EpubTypography`（[`DocumentEngine.kt:343`](../../kmp/engine/src/commonMain/kotlin/com/agentreader/mobile/engine/DocumentEngine.kt:343)）只带字号/行距/字体/前景色，**没有页宽页高**；
4. 三种版式都只构造 `KiteDocLayout` 的 orientation —— `Paged(Horizontal)`（[`App.kt:77`](../../kmp/ui/src/commonMain/kotlin/com/agentreader/mobile/ui/App.kt:77)、[`DesktopShell.kt:397`](../../kmp/ui/src/commonMain/kotlin/com/agentreader/mobile/ui/DesktopShell.kt:397)），`Continuous(Vertical)`；`Paged` / `Continuous` 的第四个参数 `fit` 取默认 `KitePageFit.PAGE`，语义是「整页装进视口」。`KitePageFit` 只有 `PAGE` / `WIDTH` 两个值，**都只影响缩放，不是重排**；
5. `KiteDocView`（[`ReaderScreen.kt:329`](../../kmp/ui/src/commonMain/kotlin/com/agentreader/mobile/ui/ReaderScreen.kt:329)）拿到的文档多大就画多大，它没有权限改文档的排版尺寸。

---

## 1. 库给了什么（API 事实，不是猜测）

`javap` 出来的 `io.github.yuroyami.kitepdf.epub.EpubSettings` 字段与默认值（默认值取自合成构造器的字节码，不是猜的）：

| 字段 | 默认值 | 备注 |
| --- | --- | --- |
| `pageWidth` / `pageHeight` | **400.0 / 640.0** | 就是现在我们看到的「固定纸张」 |
| `fontSize` | 12.0 | 单位 pt |
| `margin` | 36.0 | 四边相同，pt |
| `fontFamily` | `null` | `null` = 用出版社字体；枚举只有 `SERIF` / `SANS_SERIF` / `MONOSPACE` |
| `lineHeightScale` | 1.0 | |
| `textColor` / `backgroundColor` | `null` | 目前底色走 `KiteDocViewColors` |
| `justify` / `hyphenate` / `scrolled` | `null` | `null` = 听出版社的 / 按 spine 的 `flow` |
| `usePublisherCss` | `true` | |
| `layoutCacheBytes` | 48 MiB（50331648） | 排版缓存预算 |

`EpubDocument` 上与重排直接相关的公开方法：

| 方法 | 语义 |
| --- | --- |
| `withSettings(EpubSettings)` | 新建一个 `EpubDocument`，**复用同一份 `ParsedEpub`**（`withSettings` 字节码只是 `new EpubDocument(this.parsed, settings)`）→ 换排版不重新解析 ZIP/OPF |
| `withPageSize(w, h)` / `withFontSize(pt)` / `withMargin(pt)` | 上面那个的语法糖 |
| `pageCountIn(chapter)`、`prepareChapter(ch)`、`isChapterReady(ch)`、`keepChapters(set)` | 分页是**按章懒算**的，有 48 MiB 的 `layoutCacheBytes` 预算和 `trimToBudget()` |
| `bookmarkOf(location)`、`locate(bookmark)` | `KiteBookmark.Flow(chapter, charOffset)`：位置锚在**字符**上，不锚页码 |
| `textRangeOf(location, start, end)`、`locate(range)` | 标注/朗读用的文字区间，重排后按字找回 |
| `isScrolled(chapter)` | `settings.scrolled ?: rendition.flow`：一章 = 一条连续长栏 |
| `KiteDoc.open(bytes, password, settings)` | 打开时就定页面尺寸，省掉「先打开再 withSettings」这一步 |

还有一层：`EpubDocument` 带完整的 CSS 引擎（`css/CssParser`、`BoxLayout` 的 flex/grid/table/float、`Paginator`、`Hyphenator`、竖排 `WritingMode`、MathML），所以重排不是把文字当纯文本灌进去，出版社的样式仍然生效。

---

## 2. 实测：换页面尺寸，分页真的变

三本真书（`kmp/.run-data`），`EpubSettings(fontSize = 12, margin = 36)` 固定，只改 `pageWidth/pageHeight`，全书总页数：

| 书 | 400×640（现状） | 390×760（手机） | 790×854（桌面阅读区） | 820×1180（平板） | 1440×800（宽屏） |
| --- | ---: | ---: | ---: | ---: | ---: |
| 三国志集解（80 章） | **2959** | 2524 | **1024** | 709 | 646 |
| 资治通鉴（296 章） | **5009** | 4256 | **2176** | 1540 | 1750 |
| 陈老师课程合集（37 章） | **184** | 156 | **110** | 82 | 110 |

同一章被切成几页（三国志前六章）：

| 页面尺寸 | ch0..ch5 页数 |
| --- | --- |
| 400×640 | 1, 13, 14, 31, 52, 46 |
| 790×854 | 1, 5, 8, 11, 17, 15 |
| 820×1180 | 1, 4, 6, 8, 12, 10 |

这就是 Electron 版 epub.js 给人的那种感觉：**正文行宽跟着窗口走**，页码随之重算。1440×800 比 900×1200 页数还多，也说明宽扁纸和窄高纸的断行真的不同 —— 如果只是缩放，页数应该一样。

### 重排要多少钱

| 场景 | 耗时（JVM，Mac） |
| --- | --- |
| `withPageSize` 之后**首章**可排 | 0 ms（解析与 CSS 复用）；冷启动首次解析最差 179 ms（296 章的书） |
| 把 80 章全书排完并计数 | ~1.4–1.5 s |
| 把 296 章全书排完并计数 | ~1.4 s |
| 冷打开整本书（400×640，解析 + 排版） | 0.7–4.0 s |

结论：**重排本身不需要等整本排完**。窗口拖动结束只需要给当前章（视口内的 1–3 章）重排，量级是毫秒到几十毫秒；那 1.4 s 是我为了拿「总页数」强行把整本排完才付的。

### 位置与标注跟着走

同一本书，`bookmarkOf(ch3, p1)` → `withPageSize(1440, 800)` → `locate(bookmark)`：

```
重排前：ch3 p1 书签=Flow(chapter=3, charOffset=149, fragment=null)
重排后：书签落点=3:0  页=3:0  repaired=false
重排后：命中文本=“孙登”等五人，误。】孙登【◎卢文弨曰：登后附谢景，今不书，是其例不一。】孙虑孙和孙霸孙奋
```

`repaired=false` 说明是按字符精确命中，不是模糊兜底。这条正是我们现有的标注模型（`Annotation.textRange`，见 `Models.kt` 与 `ReaderAnnotations.addHighlight`）已经在用的机制 —— **重排不需要迁移标注数据**。

### 连续滚动模式

`scrolled = true` 时，一章就是一条长栏（三国志第 3 章）：

| 宽度 | 页数 | 页面显示尺寸 |
| --- | ---: | --- |
| 390 | 1 | 390 × 17673 pt |
| 820 | 1 | 820 × 8080 pt |
| 1440 | 1 | 1440 × 5006 pt |

也就是说，现在「连续滚动」模式展示的还是一叠 400×640 的分页纸；若设置 `scrolled`，它能变成 epub.js 那种「一条随宽度换行的长栏」。

---

## 3. 概念验证：把视口尺寸传进去会变成什么样

临时把 `KiteDoc.open(bytes)` 改成 `KiteDoc.open(bytes, "", EpubSettings(pageWidth = 790.0, pageHeight = 854.0))`（790×854 ≈ 桌面阅读区），仍然用同一个 `--render` 入口出图：

![790×854 重排后的 1440×900 窗口](../images/epub-reflow/probe-790x854-reflowed-1440x900.png)

- 正文铺满阅读区（纸宽 774 px，之前 437 px），两侧留白消失；
- 页码从「第 2/80 章」变成「第 3/80 章」——因为每页装得下更多字，同一段内容提前了一页；
- 行宽、每页字数与窗口一致，这正是 Electron 版的行为。

这一版当时只是实验（改完回滚、没进仓库），但足以说明：**缺的那一环就是「把容器尺寸换算成 `pageWidth/pageHeight`」**，不是引擎能力不足。正式实现见 §7。

---

## 4. 落地要动的地方

### 4.1 方案 A：分页重排（跟 Electron 版对齐，推荐）

**A1. 引擎：把视口尺寸带进 `open()`**

```kotlin
data class EpubTypography(
    val fontSize: Double? = null,
    val lineHeightScale: Double? = null,
    val fontFamily: ReaderFontFamily? = null,
    val textColor: RgbColor? = null,
    val backgroundColor: RgbColor? = null,
    // 新增：排版用纸。null 保持 KitePDF 默认 400×640（PDF 忽略）。
    val pageWidth: Double? = null,
    val pageHeight: Double? = null,
    val margin: Double? = null,
)
```

打开时一次性给全，别再先 `open` 再 `withSettings`（省一次对象 + 一次分页缓存预热）：

```kotlin
val settings = if (typography == null) null else EpubSettings(
    pageWidth = typography.pageWidth ?: 400.0,
    pageHeight = typography.pageHeight ?: 640.0,
    fontSize = typography.fontSize ?: 12.0,
    margin = typography.margin ?: 36.0,
    fontFamily = typography.fontFamily,            // null = 用出版社字体
    lineHeightScale = typography.lineHeightScale ?: 1.0,
    textColor = typography.textColor,
    backgroundColor = typography.backgroundColor,
)
when (KiteDoc.formatOf(bytes)) {
    KiteDocFormat.Pdf -> /* 不变 */
    else -> if (settings == null) KiteDoc.open(bytes) else KiteDoc.open(bytes, password.orEmpty(), settings)
}
```

**A2. UI：量一次阅读区，换算成 pt**

KitePDF 的长度单位是 pt，我们的布局单位是 dp。**1 dp → 1 pt** 是最省心的映射：12 pt 的字就是 12 sp。现在桌面窗口里看到的字其实被放大到了 1.1–1.7 倍（见 §0 第三张图），所以切过去之后同样「100%」会显得小一点 —— 那正是排版跟着窗口走应有的样子，嫌小可以用现成的 A+/A- 调大。

```kotlin
BoxWithConstraints(Modifier.fillMaxSize()) {
    val stageWidth = maxWidth.value      // dp
    val stageHeight = maxHeight.value
    LaunchedEffect(stageWidth, stageHeight) { … }   // 见 A3
}
```

注意 `KiteDocView` 外面还有悬浮的顶/底栏，但它们是覆盖在页面之上的（不占高度），所以高度直接用 stage 高度即可；左右没有悬浮栏。

**A3. 去抖 + 位置保持 + 换文档**

`KiteDocView` 在窗口变化时只会重新缩放：`KiteDocViewKt` 里有 `RESIZE_SETTLE_DEBOUNCE_MS`（去抖重算布局尺寸），但整个 viewer jar 里**没有任何一处调用 `withPageSize` / `withSettings`** —— 页面尺寸是打开文档那一刻定死的，viewer 改不了。所以真正的重排要我们自己换文档：

```kotlin
LaunchedEffect(stageWidth, stageHeight, doc.isEpub) {
    if (!doc.isEpub) return@LaunchedEffect
    delay(350)                                   // 拖动窗口时不要每一帧都重排
    val bookmark = view.currentBookmark()         // ← 关键：用实时位置，不用 reading.json
    state.reflow(doc.meta.id, stageWidth, stageHeight, bookmark)
}
```

`ReaderAppState` 侧（现有 `reopen()` 的加强版，[`ReaderAppState.kt:131`](../../kmp/ui/src/commonMain/kotlin/com/agentreader/mobile/ui/ReaderAppState.kt:131)）：

```kotlin
suspend fun reflow(id: String, w: Float, h: Float, at: KiteBookmark) {
    val next = withContext(Dispatchers.Default) {
        engine.open(id, null, typography.copy(pageWidth = w.toDouble(), pageHeight = h.toDouble()))
    }
    val previous = opened
    restoreBookmark = at            // ReaderScreen 建 view state 时用它，而不是 reader-chapter.json
    opened = next
    withContext(Dispatchers.Default) { previous?.close() }   // 旧对象要关，否则 layoutCache 泄漏
}
```

`ReaderScreen` 只需把 `rememberKiteDocViewState(doc.kite, initial)`（[`ReaderScreen.kt:126`](../../kmp/ui/src/commonMain/kotlin/com/agentreader/mobile/ui/ReaderScreen.kt:126)）的 `initial` 换成「有 restoreBookmark 就用它，否则按 `reader-chapter.json`」。`rememberKiteDocViewState` 内部以 `document` 为 key，换了文档自然重建；重建后调 `view.resetZoom()`，避免上一份文档的缩放比例带过来。

**A4. 双页对开**：`Spread` 是两页并排，重排时 `pageWidth = stageWidth / 2`（再减书脊间隙），否则每页仍按整幅宽度排，翻页会横着滚。

**A5. 页边距随宽度走**：36 pt 在 390 pt 宽的纸上是每边 9%，在 1200 pt 上是 3%。建议 `margin = (width * 0.055).coerceIn(18.0, 72.0)`，窄屏不至于把正文挤没，宽屏不会贴边。

### 4.2 方案 B：连续滚动重排（epub.js 的 continuous 手感）

`EpubSettings(scrolled = true)` + `KiteDocLayout.Continuous(....., fit = KitePageFit.WIDTH)`：每章一条随宽度换行的长栏（3 节实测）。好处是没有「页」的概念、窗口宽度变化时只需重排当前章、翻页手感自然；代价是滚动位置要靠 `KiteScrollPosition` 存、和现有「按章 + offsetPx」的进度模型要对齐，且分页模式的「第 x 页」在连续模式下没有对应物。

两个方案不是互斥的：`单页` / `双页对开` 走 A，`连续滚动` 走 B，正好对上我们已有的三种 `KiteDocLayout`。

### 4.3 不建议的路线

- **只把 `fit` 改成 `KitePageFit.WIDTH`**：那是「按宽度放大整页」，窄屏会把一页裁成两屏，宽屏会把字撑大，断行一点没变。不能替代重排。
- **退回 WebView + epub.js**：等于放弃「四端一套标注/引擎」，而且 PDF 还得另找；KitePDF 的 CSS 引擎已经覆盖 flex/grid/table/float/竖排/MathML，差的只是少数边缘特性。

---

## 5. 风险与待验证

| 风险 | 现状 / 应对 |
| --- | --- |
| 出版社 CSS 写死宽度（如 `width: 600px`）的书不跟着放宽 | 未验证。做法：拿三本真书在 390 / 790 / 1440 三个宽度各截一页对比；必要时 `usePublisherCss = false` 或加 reader 规则覆盖（KitePDF 有 `readerRules` 通道） |
| 重排后标注位置 | 已验证：`locate(textRange)` 精确命中，`repaired=false`；`Annotation.textRange` 已有，无需迁移 |
| 重排后朗读跟随 | 朗读按句子切分（`tts` 模块），跟随靠 `view.scrollTo(location)`；重排发生在朗读中会重建 view state，需要在 `reflow` 前暂停或重算当前句位置 |
| 页码变化与跨端进度 | 「第 x 页」不再跨设备有意义。现有的 `reading.json` 存 `chapter` + `offsetPx`、`doc.json` 存 `chapter`，本身就不依赖页码，兼容 |
| 内存 | 每次 `withPageSize` 新建 `EpubDocument`，旧的必须 `close()`；`layoutCacheBytes` 默认 48 MiB/本，反复重排要确认 `trimToBudget()` 生效（用 Android profiler 看一章重排 20 次后的堆） |
| 真机耗时 | 表里的 ms 都是 JVM（桌面 CPU）数字。Android ARM64 / iOS 要实测：去抖之后「重排一章 + 重绘一页」应压在 200 ms 左右，超了就把去抖从 350 ms 拉到 500–600 ms |
| 图片/表格比纸宽 | CSS 引擎怎么处理溢出未验证（可能被裁或缩小）。挑一本图文混排的书验证 |
| 缩放手势与重排的交互 | 重排后必须 `resetZoom()`；否则「100%」的含义变了 |

---

## 6. 已进仓库的东西

- [`kmp/engine/src/jvmTest/.../EpubReflowTest.kt`](../../kmp/engine/src/jvmTest/kotlin/com/agentreader/mobile/engine/EpubReflowTest.kt)：3 个用例，`./gradlew :engine:jvmTest` 通过 ——
  `pageSizeChangesPagination`（窄纸页数更多、第二页内容不同、窄页文字更少）、`textRangeSurvivesAReflow`（重排后区间精确落回同一句话、`repaired=false`）、`scrolledFlowIsOneChapterPerColumn`（`scrolled` 一章一栏）。
  这三个用例同时是「KitePDF 这条路走得通」的可执行证据，也是未来做这件事时的回归网。
- 截图：[`docs/images/epub-reflow/`](../images/epub-reflow/)（`before-*` 是修改前，`after-*` 是 §7 落地后的同一本书）。

复现截图：

```bash
cd kmp
AGENTREADER_DATA_DIR=$PWD/.run-data \
  ./gradlew :app-desktop:run --args="--render /tmp/wide.png --doc <索引> \
  --device desktop --width 1440 --height 900 --density 1 --pages 8 --settle 1500"
# <索引> 用 --self-check 打印的书库顺序（会随「最近打开」变）
```

---

## 7. 落地记录（2026-12-09）

方案 A 已实现，按窗口尺寸分页重排：

| 文件 | 改动 |
| --- | --- |
| [`engine/…/DocumentEngine.kt`](../../kmp/engine/src/commonMain/kotlin/com/agentreader/mobile/engine/DocumentEngine.kt) | `EpubTypography` 增加 `pageWidth` / `pageHeight` / `margin`；`open()` 把尺寸作为 `EpubSettings` 一次性交给 `KiteDoc.open(bytes, password, settings)`，不再「先打开再 `withSettings`」 |
| [`ui/…/ReaderAppState.kt`](../../kmp/ui/src/commonMain/kotlin/com/agentreader/mobile/ui/ReaderAppState.kt) | 新增 `ReaderPageSize`、`pageSize`（本会话记住的阅读区）、`reflow(width, height, at)`（带实时书签重开，成功后关掉旧文档）；`openNow` / `reopen` 也套用已知尺寸与排版设置；`ReaderPageSize` 的页边距按宽度 5.5% 推导并夹在 18–72 pt |
| [`ui/…/ReaderScreen.kt`](../../kmp/ui/src/commonMain/kotlin/com/agentreader/mobile/ui/ReaderScreen.kt) | 在阅读区上 `onSizeChanged` 量尺寸 → dp 换算成 pt（双页对开取半宽）→ 去抖 350 ms 后 `state.reflow(...)`；`initial` 优先取 `takeRestoreBookmark`；朗读、命令总线、进度保存、高亮等 effect 的 key 补上 `view`，重排后重建的 view state 才会被重新接管 |

配套行为：

- **朗读在重排前停止**。朗读按字符偏移记住「念到哪一句」，重排会重写整页文字，偏移就失效了；与其让高亮漂移，不如停下让用户重按。
- **缩放重置**。新文档继承旧文档的缩放比例没有意义。
- **浮动的标题栏与工具条自己退场**（重排之后补的）：页按整个阅读区排版，字会顶到上下两端，而手机/
  平板的这两条是浮在页面上的。停手 4 秒自动收起、点页面或翻页重新计时、面板/菜单/框选期间不收起；
  没有改成「阅读区高度减掉两条栏再排版」，因为那样每次收起都要重排、而且白丢两成屏高。**点一下页面**
  唤出 / 收起：用 `KiteDocView(onTap = …)`（库的 `kiteStrayTaps`，单页/双页有）+ 自己的 Final 阶段
  轻点检测（连续滚动也有，库在该版式里从不调 `onTap`），两者按 250 ms 去重。
- **朗读迷你条反过来是预留的**：它常驻（不受 `barsVisible` 管），所以手机/平板的页按「阅读区 − 52 dp」
  排版（条 44 dp + 上下 4 dp 外边距，高度固定），条就落在留白里。桌面不预留 —— 那边的页边距本来就
  比条高。
- **双页对开**：`pageWidth = 阅读区宽度 / 2`，翻页时整幅翻两页。注意 KitePDF 0.14.0 的 `Spread` 对
  可重排文档本来就画不出来（空白页，改动前后一致、PDF 正常），所以这一支的尺寸取半还没有被实际验证。
- **页边距跟着页宽走**：固定 36 pt 在手机上占近一成、在桌面上只占百分之几。注意页边距是四边同时生效的，所以窄屏上边距变小会多出几行正文 —— 分页方向因此不单调（窄页有时反而装得多），这属正常。

### 实测（落地后）

![](../images/epub-reflow/after-1440x900-reflowed.png)

1440×900：正文铺满阅读区，约 40 字一行，「第 22/80 章」；同一页在 390×844 的手机上是：

![](../images/epub-reflow/after-390x844-reflowed.png)

390×844：约 24 字一行，「第 23/80 章」。两边的字号都是 12 pt，只是每行字数不同 —— 这就是重排。

### 测试

- [`engine/…/EpubReflowTest.kt`](../../kmp/engine/src/jvmTest/kotlin/com/agentreader/mobile/engine/EpubReflowTest.kt)：页面尺寸 → 分页、文字区间跨重排、`scrolled` 一章一栏（3 个用例）。
- [`ui/…/ReaderReflowTest.kt`](../../kmp/ui/src/jvmTest/kotlin/com/agentreader/mobile/ui/ReaderReflowTest.kt)：`ReaderAppState.reflow` 把尺寸真的交到了 KitePDF（`EpubDocument.settings`）、重排后书签只交出一次、同一尺寸不会重排两次、书签只属于它自己的书（3 个用例）。

已知限制（照 §5 的清单）：出版社 CSS 写死宽度的书不会跟着放宽（三本样书都正常）；真机（Android/iOS）的重排耗时还没实测；连续滚动模式仍是分页纸堆叠，要走 `scrolled` 那条路（§4.2）才能变成 epub.js 那种长栏。

---

## 8. 一句话回答

**可以做到，而且不用换库**：`EpubSettings.pageWidth/pageHeight`（默认 400×640，就是现在的固定纸张）加上 `EpubDocument.withPageSize()` / `KiteDoc.open(bytes, password, settings)` 就是这件事的 API；重排复用同一份解析结果、按章懒算，首章毫秒级；位置和标注用 `bookmarkOf` / `textRangeOf` 接住，实测重排后精确命中（`repaired=false`）。

改动集中在 3 个文件：engine 的 `DocumentEngine.kt`（`EpubTypography` 加页宽页高、打开时传给 KitePDF），ui 的 `ReaderAppState.kt`（`reflow`：带实时书签重开），ui 的 `ReaderScreen.kt`（量阅读区、去抖、用实时书签建 view state）。双页对开（`pageWidth = 阅读区 / 2`）与「记住上次的窗口尺寸」各再加一处小改。剩下的真风险只有两条：少数把宽度写死在 CSS 里的书，以及真机上的重排耗时。
