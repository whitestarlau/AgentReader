# 进度记录

## 2026-12-09 修复阅读进度：退出后回到更早的位置

- [x] 反馈：在阅读器看到某一页/某一章，退出再进却回到之前的位置
- [x] 根因 1（EPUB）：`saveProgress()` 把 `KiteBookmark.Flow` 转成 `ReadingState` 时只存了章节和当前排版下的页号，丢掉了 `charOffset`；`reopenBookmark()` 也固定从章节开头恢复。EPUB 没有稳定页码，所以每次重开都退回本章第一页
- [x] 根因 2：进度只在滚动停止 600ms 后保存。翻一页立刻按返回时，`LaunchedEffect` 随阅读页一起被取消，最后这一页没有落盘
- [x] 根因 3：KMP 只读 `reading.json`；从桌面版同步来的 EPUB 只有 `reader-chapter.json` / `doc.json.chapter`，没有 `reading.json` 时被当成第 0 章
- [x] 修复：`ReadingState` 新增 `charOffset` / `fragment`（旧文件缺省为章节开头）；`saveProgress()` 写入真实章内偏移，`reopenBookmark()` 用它恢复；`ReaderScreen` 把实时 `currentBookmark()` 交给 `ReaderAppState`，`backToShelf()` / 重排 / 字号重开前先 flush，页面销毁时再兜底保存一次；`Library.readMeta()` 像 Electron 书架一样把 `reader-chapter.json` 的章节镜像进 `DocMeta`，并在 `reading.json` 与 `doc.json` 之间取更新的那个
- [x] 单测：`EpubEngineTest` 校验 `charOffset` 写入/读回；`ReaderReflowTest` 覆盖「翻页后立刻退出仍保存章内位置」与「只有桌面版进度文件时从正确章节打开」；KMP 五模块 `./run.sh test` 全部通过

## 2026-11-17 朗读段落跨页时自动翻页

- [x] 分页 EPUB 读一句跨两页的段落时，句子里后半段在下一页，播放器没有新的 segment 边界，所以不会翻页。现在构建朗读文本时按页面列宽找出页边界（两端各采样 Range），把边界作为强制断句传给 `splitSentences`；跨页段落被切成两段，读到后半段时 `revealReadRange` 会翻到对应页
- [x] `ReadAloud.load(text, startAt, breaks)` 支持强制边界；`readPageBreaks()` 按 `layout.pageWidth` / `delta` 判断列页，单双栏通用；起点索引与朗读队列使用同一组 breaks，避免 startAt 串位
- [x] 不按列边界硬切语音：每个页边界向前 48 字 / 向后 24 字内找最近的标点（优先向前，通常是逗号/句号），把切点移到标点后；找不到标点就放弃该断点，宁可让这一句跨页也不把词切断；括号/引号跟随标点
- [x] 验证：资治通鉴分页模式朗读过程中自动翻到 2190、2920；语音分段数 488，无列边界硬切；《陈老师课程合集》等不受影响
- [x] 单测 102 项通过 101（跳过 1），typecheck/build 通过

## 2026-11-17 EPUB 翻页模式滑动动画

- [x] 分页 EPUB 翻页改用滑动动画：在 `.epub-container` 上用 Web Animations 做 `translate3d`（320ms ease-out），动画结束的同一帧提交 `scrollLeft` 并清除 transform，避免白闪/回弹；动画期间忽略重复翻页
- [x] 支持工具栏上一页/下一页、方向键、空格；按 `layout.delta` 翻一屏（单/双栏通用）；section 边界退回 epub.js 换节并短暂显示阴影；尊重 `prefers-reduced-motion`
- [x] 翻页阴影：`.epub-viewport::after` 按 `turn-next` / `turn-prev` 渐变，不改变排版
- [x] 验证 Electron 实测：动画中 `scrollLeft` 不变、transform 在动；结束后 `scrollLeft` 730，上一页回到 0；快速双击只翻一页；typecheck / build 通过

## 2026-11-17 修复 EPUB 目录跳转落到文件开头 / 上一章尾部

- [x] 复现（《三国志集解》）：TOC 多个条目共享一个 spine 文件，例如「卷二」锚点在 `index_split_006.html` 末尾。侧边栏目录此前只保存 `spine.index` 并丢掉 `#fragment`，点「卷二」实际跳到该文件开头（216至220年，属于上一章尾部）；工具栏目录下拉直接使用 `href#anchor`，却能落到另一页
- [x] 根因 1：`OutlineItem` 没有保留 TOC 的精确 href，目录侧边栏只能按「spine 章节」跳转；EPUB 一个文件里放多章时，章节开头往往就是上一章结尾。朗读又按 spine 章节推进，状态栏/朗读进度会强化这种错位
- [x] 根因 2：epub.js 首次显示一个带 `#fragment` 的长章节时，在视图完成排版前计算锚点位置，会少跳数页（实测 16060 vs 19710）；再次 display 同一目标才准确。且第二次是 silent scroll，不触发 `relocated`，保存的阅读位置停在错误页
- [x] 根因 3：朗读过程中点目录，朗读队列仍念旧章节，`onEnd` 又触发 `advanceSection`，把用户从刚跳到的章节带走
- [x] 根因 4（停止后仍会复读）：章节切换的 `advanceSection()` 在 `await rendition.display()` / 320ms 等待期间不检查会话。停止恰好发生在章节边界时，等待结束后仍会 `reader.load() + reader.play()`，把朗读重新启动（实测点停止后 read-bar 重新出现，从 98/825 句继续读到 166/825）；PDF 的 `advanceRead()` 等待文字层时同样存在该窗口
- [x] 修复：`OutlineItem` 增加 `href`（保留 fragment）；新增 `toc.ts` 的 `flattenToc()` 并补单测；侧边栏按精确 href 跳转，点击行按 href 高亮（不再被同章第一条抢走）；`displayTarget()` 在锚点不可见时重试一次，并强制保存正确位置；目录/搜索/标注跳转先停止朗读；两个阅读器增加 `readSessionRef` + `stopReading()`，所有异步换章/换页在 await 边界校验会话，停止后不再复活
- [x] 验证：三国志「卷二」侧边栏与工具栏目录均落到锚点页（offset 19710），侧边栏高亮为「卷二」；朗读中/停止后点目录，`read-bar` 不再出现，3 秒后仍在目标页；在「邓芝」这种几乎空白的章节上于换章瞬间点停止，朗读保持停止（修复前 read-bar 会重新出现，并从 98/825 句继续推进到 166/825）；《陈老师课程合集》与 PDF 书签跳转回归正常
- [x] 单测 101 项通过 100（跳过 1），typecheck / build 通过

## 2026-11-17 修复朗读跟读导致的阅读区错位 / 裁切

- [x] 复现：在真实 Electron 窗口里打开《陈老师课程合集》分页 EPUB 并朗读，`.epub-container` 的 `scrollLeft` 从 0 变成 547.5（页宽 730），左右两栏都被切掉；PDF 朗读时 `window.scrollY` 变成 18，整个 `.app` 上移，标题栏与状态栏被裁切，停止朗读后也不复位
- [x] 根因：高亮跟读用 `Element.scrollIntoView({ block:"center", inline:"center" })`，它会滚动所有可滚动祖先。EPUB iframe 的 Range 会把分页容器推到非整页偏移；PDF.js 又往 `<body>` 追加了一个 0×0 的 `hiddenCanvasElement`，让文档比视口高 18px，于是 `scrollIntoView` 顺手滚动了应用文档
- [x] 修复：`readable.ts` 新增 `revealRangeIn()`，只滚调用方指定的容器，不再用 `scrollIntoView`；PDF 滚 `.pdf-stage`，连续滑动 EPUB 滚 `.epub-container`，分页 EPUB 用 `layout.delta` 对齐整页（句子已在当前屏时不动）
- [x] 加固：`html` / `body` 使用 `overflow: clip`，库或焦点引起的程序化滚动不能再移动应用外壳；`.pdf-stage` 加 `scrollbar-gutter: stable`，朗读锁定 `overflow:hidden` 时 fit-width 页宽不再跳动
- [x] 顺带修复停止朗读后的迟到 `ended` 事件：旧逻辑在 `segments` 已清空时仍会触发 `onEnd`，导致停止后偷偷翻到下一页/下一节；现在只有 `playing` 状态才推进
- [x] 单测 11 项（新增 `revealOffset` 3 项、`revealRangeIn` 只滚单容器 2 项、停止后迟到 ended 1 项），全量 97 项通过 96（跳过 1）
- [x] 回归：Electron 实测分页 EPUB 朗读推进到第 2 屏时 `scrollLeft` 为 730 的整数倍、无半页偏移；连续滑动 EPUB 只滚纵向；PDF 朗读前后 `scrollY=0`、`.app` 顶边为 0、朗读锁定期间 `.pdf-stage.clientWidth` 与页宽不变

## 2026-11-07 朗读（TTS）方案调研与抽象层

- [x] 调研：跨平台 + 拟真两个约束下先否掉了系统语音（macOS AVSpeech / Windows SAPI / Linux espeak 音质断代）和纯端侧（M1 实测 MeloTTS RTF 0.24、Kokoro 0.83，听感仍明显低于云端）；结论是云端神经 TTS 为主、端侧/缓存为离线档。详见 `docs/tts-research.md`（含 6 种离线形态、价格与 2026 模型清单）与 `docs/research/` 下的原始笔记
- [x] 实测：本机 Electron 38 / Chromium 140 的 `speechSynthesis`（191 音色 / 21 中文 / 中文词级 `onboundary` 可用）；Edge Read Aloud（14 个中文音色、短句首字节 272ms、2310 字首字节 381ms 总耗时 10.5s、返回 WordBoundary + SentenceBoundary）；`sherpa-onnx@2.0.1` 三平台预编译包与中文模型 RTF
- [x] 关键事实：OpenAI OpenAPI spec 已标注 `tts-1` / `tts-1-hd` / `gpt-4o-mini-tts` 于 2027-01-06 关停且无时间戳；微软 Edge 鉴权已升级到 `Sec-MS-GEC v2`（手写 v1 token 403），`msedge-tts` 依赖 axios + ws + buffer/stream polyfill，与「主进程全打包」的产物形态冲突
- [x] 抽象层 `src/main/tts/`：`types.ts` 引擎契约与错误模型（`TtsError.kind` 驱动回退）、`segment.ts` 中英混排切句（引号/小数/缩写/超长句二次切分/不切断代理对，保留 charRange）、`pipeline.ts` 长文按句切分并平移边界、`registry.ts` 回退链（aborted 立即终止，其余降级到下一个引擎）、`cache.ts` 内容寻址音频缓存 + LRU、`keys.ts` cache key
- [x] 适配器：`openai-compatible`（零依赖 `fetch`，可接 Kokoro-FastAPI / Speaches / 任何 `/v1/audio/speech`；按字节嗅探真实格式，不信 `response_format`；401/403/404 → not-configured、429 → rate-limited）与 `mock`（静音 WAV，无网络也能开发播放器）
- [x] 接入：`shared/tts.ts` 跨进程 wire 类型；IPC `tts:info` / `tts:voices` / `tts:synthesize` / `tts:speak`（绕过缓存）/ `tts:cache:clear|size`，失败返回 `{ok:false,kind,message}` 而非抛异常；preload 与渲染层类型声明同步
- [x] 验证：单测 30 项（切句 9 / 管线 4 / 注册表 6 / 缓存 4 / mock 2 / OpenAI 兼容适配器 5，全量 42 项通过）；`typecheck`、`build` 通过，主进程 bundle 132KB → 151KB
- [x] 端侧引擎：接入 `sherpa-onnx-node@2.0.1`，新增 `providers/sherpa.ts`（模型目录即配置、按文件名识别 VITS/Matcha、自动收集 date/number/phone rule fsts、按 `numSpeakers` 生成音色、`generateAsync` 不阻塞主进程、单句边界精确）与 `wav.ts`（Float32 → 16-bit PCM WAV）
- [x] 端侧实测（M1 / 4 线程）：MeloTTS zh_en RTF **0.25**、Matcha zh-baker RTF **0.04**（4 线程用满 3.9 核；16s 合成期间主线程事件循环仍保持 ~84% 的 tick 率）
- [x] 两个坑写进代码：`numThreads`/`provider` 必须在 `model` 内，放顶层被静默忽略 → 单线程 RTF 0.74（3 倍差）；`model.int8.onnx` 可能是 133 字节 Git-LFS 指针（MeloTTS release 包即如此），选文件必须按大小过滤
- [x] 打包：用 `createRequire` 让原生模块保持运行时解析（不进 bundle），`electron-builder.json` 增补 `node_modules/sherpa-onnx-*/**` 与 `asarUnpack`；`npm run package:dir` 通过，`app.asar.unpacked` 内含 `sherpa-onnx.node` + 3 个 dylib，并已验证可从该布局加载
- [x] 应用内模型下载：`tts/catalog.ts`（MeloTTS / Matcha 两条目，含 URL、精确字节数、许可证与非商用标记）+ `tts/models.ts`（fetch 流式下载 → 每 250ms 推进度 → 2% 容差校验 → `tar -xjf --strip-components=1` 解包 → 附带 vocoder → 安装后验证；失败回滚、可取消、可删除）
- [x] 不做 JS 解压库：Node 无 bzip2 解码器，引入会多一个打进主进程 bundle 的依赖；`tar` 在 macOS / Linux / Windows 10+ 均由系统自带
- [x] 自动接管：`resolveSherpa()` 按「显式目录 → 用户激活的目录模型 → 首选已安装模型」解析，下载完即可用，不需要用户填路径；`ttsModelPreset` 记录用户选择
- [x] 设置页「朗读」分区：模型卡片（大小 / 许可证 / 磁盘占用 / 使用中）、下载进度条、取消 / 删除 / 切换，以及引擎能力列表；IPC `tts:models:list|download|cancel|remove|activate` + 事件 `tts:model:progress`
- [x] 端到端实测：真实拉取 Matcha（75MB + 54MB vocoder）15.3 秒完成，解包后 `isInstalled` 通过
- [x] 播放器入口：PDF 工具栏「朗读」从当前页开始、EPUB 工具栏「朗读」从当前章开始；底部浮出播放条（上一句/暂停/下一句、`3 / 17 句`、0.8–2× 语速、停止、错误直显）
- [x] `read-aloud.ts`：句子队列 + 后 2 句预取 + `generation` 防串台（跳句/停止后迟到结果丢弃）+ 失败转错误态；音频用 Blob URL 播放，与引擎无关
- [x] `readable.ts`：从**已渲染的 DOM** 取文本（PDF text layer / EPUB iframe），同时产出每个 Text 节点的偏移表，句子偏移可直接映射回 `Range`；高亮用 CSS Custom Highlight API，不改 DOM、iframe 内同样有效
- [x] 自动推进：PDF 读完当前页 → 翻页（等待文字层渲染，最多 3s）→ 继续；EPUB 读完当前节 → `next()` 跳过同节剩余屏 → 继续
- [x] 文案一致性：切句器移到 `src/shared/segment.ts`，主进程与渲染层共用同一套边界，避免「读的和高亮的不是同一句」
- [x] 单测：播放器状态机 6 项（按句推进、预取 2 句、失败转错误、暂停恢复、停止清高亮、空文本），全量 66 项通过 65、跳过 1
- [x] 修复本地合成在真实 Electron 中失败：sherpa 默认返回 external ArrayBuffer，Electron 拒绝（同步报 `External buffers are not allowed`，异步报 `TTS settlement failed`）；改为 `enableExternalBuffer: false`。纯 Node 单测发现不了这类宿主差异
- [x] 新增 `npm run test:electron`（`scripts/electron-tts-smoke.cjs`）：在真实 Electron 主进程里完成一次合成，覆盖宿主相关的回归
- [x] 设置页加固：IPC 失败不再无限转圈（8s 超时 + `Promise.allSettled` + 错误直显 + 重试），缺 preload 接口时明确提示；`tts:info` 增加版本/平台/原生 addon 可用性诊断
- [x] 音色选择：设置页新增「音色」分区，按引擎分组（本地模型按 numSpeakers 展开：AISHELL-3 174 个、MeloTTS/Matcha 各 1 个），选择按引擎分别存 `ttsVoice:<engineId>`；「试听」走 `tts:speak` 绕过缓存
- [x] 模型目录新增 `AISHELL-3 多音色`（32MB / 174 说话人 / 非商用）：换音色最划算的选项；多说话人音色名简化为「音色 N」
- [x] 朗读起点改为「视口内第一句」（`firstVisibleIndex`，同时判断水平/垂直可见，双栏分页不会选中屏幕外那一页）
- [x] 朗读期间锁定导航：滚轮、翻页键、工具栏翻页/上下章禁用，Esc 结束会话；点正文可跳读（`caretRangeFromPoint` → 句子下标 → `playFrom`）
- [x] 修复「标题和正文连读、听起来很急」：构建文本时按块级祖先（EPUB）或几何间距（PDF）插入硬断句，切句器在新断点处切句
- [x] 接入 Kokoro 多语言（82M / 103 音色 / Apache-2.0，147MB）：适配器新增 kokoro 配置分支（model + voices.bin + 中英双 lexicon），中文 8 个音色按名字排在列表最前，其余标注「其他语言」；`isInstalled` 要求 voices.bin 存在
- [x] Kokoro 实测（M1 / int8 / 4 线程）：加载 1.3s，RTF 0.71–0.89，25 字约 6.1s 音频；已设为未指定时的首选模型
- [x] 修复 Kokoro 音色映射错误：v1.1（103 音色）与 v1.0（53 音色）sid 布局不同，之前把 v1.1 的中文男声（58–102）标成了「其他语言」、把 45–52 标成了 v1.0 的名字；现按说话人总数分流，中文 100 个（55 女 + 45 男）排在最前
- [x] 新增 Kokoro fp32 高保真版（365MB）作为对比项，用于判断杂音是否来自 int8 量化
- [x] 实测 CoreML/Metal：Kokoro 在 coreml provider 下 RTF 0.88、CPU 0.82（加载更慢），动态 shape 导致节点回退 → 82M ONNX 模型上 Metal 无收益
- [x] 按体验结论收敛模型目录：只保留 MeloTTS（删除 Kokoro / Kokoro fp32 / Matcha / AISHELL-3 条目）；适配器仍支持这些家族，用户手动放 bundle 时可用
- [x] VoxCPM-0.5B 实测（M1 / PyTorch MPS）：加载 7.2s、输出 16kHz、RTF 2.39（10 步）/1.53（5 步）；llama.cpp-omni 只有 2B 的 GGUF（M4 Pro Metal RTF 1.76），没有 0.5B → 该方案不满足实时阅读
- [x] 接入 Edge 朗读（免费在线）：`edge-token.ts` 移植 Sec-MS-GEC v2（CS64 + SHA-256，BigInt 保时间戳精度）、`providers/edge.ts` 用 `ws` 完成握手/SSML/音频与字级边界解析；403 时钟偏移自动校正重试
- [x] 注册表加熔断：引擎失败后 60 秒内跳过，避免免费接口不可用时每句都等一次超时；Edge 失败自动落到本地 MeloTTS
- [x] 打包：`ws` 在 Vite 里 external、随 `node_modules/ws` 分发（与 sherpa 同一套做法）
- [x] 实测：一次中文合成 1.1s 出 3.8s 音频（含建连），8 个字/句边界，322 个音色中文优先；Electron 内 `import("ws")` 正常
- [ ] 待做：真机点击验收（朗读按钮、高亮跟随、自动翻页音画衔接）、EPUB 分页模式下的跨屏高亮、Edge 适配器（手写 WS 客户端 + 移植 v2 token）、Azure/Qwen 适配器

## 2026-11-03 对话导出（Markdown / HTML / JSON）

- [x] 需求：只导当前会话，支持 Markdown / HTML / JSON；默认引用开、思考关、工具调用开、工具结果关，可在导出对话框调整
- [x] `src/shared/chat-export.ts`：抽出 `parseUserPrompt()`，加导出类型、文件名/时间/围栏/转义工具；`ChatPanel` 改为复用共享解析
- [x] 主进程 `src/main/export/`：`collect` 读 `doc.json + conversations.json + chats/*.jsonl`（坏行跳过）；`markdown` / `html` / `json` 三个渲染器；`markdown-to-html` 动态加载 unified + remark-gfm + rehype-sanitize
- [x] IPC `chat:export`：校验 docId/convId、原生保存对话框、按最终扩展名决定格式、写 UTF-8；`openAfter` 用系统默认应用打开
- [x] 渲染层：ChatPanel 标题栏下载按钮 + `ExportDialog`（格式/内容开关、localStorage 记忆、错误显示、流式/空对话禁用）+ 成功 toast；文件菜单「导出对话…」`⌘⇧E`
- [x] 安全：HTML 走 `rehype-sanitize`，动态字段全部转义；实测 `javascript:` 链接被移除、`<script>`/`onerror` 不进入导出 HTML
- [x] 验证：`npm run typecheck --workspace=@agentreader/app`、`npm run build --workspace=@agentreader/app`、全 workspace typecheck 通过；用 mock 对话跑通 Markdown/HTML/JSON 渲染与开关组合
- [x] 打包：`npm run package:dir --workspace=@agentreader/app` 成功；`app.asar` 内含 `dist-electron/main.js` 与 `markdown-to-html` chunk
- [x] 单测：`chat-export.test.ts` + `export/render.test.ts`，12 项通过（解析、文件名、默认选项、扩展名、围栏、Markdown、HTML XSS、JSON）
- [x] 修复导出弹窗排版：全局 `input` / `.field input` 样式把 checkbox 撑成 100% 宽、`.field label` 把选项变成粗体；弹窗改用独立的 `.export-field` 作用域，全局输入样式排除 checkbox/radio，补上弹窗最大高度、内容区滚动和窄屏单列布局；用 Electron 离屏截图验证 900×760 与 420×700 两种尺寸
- [ ] 待补：Electron 真机点击验收（保存对话框、打开文件、系统菜单快捷键）

## 2026-11-01 修复 PDF 文本管线、切换文档后的会话串台、会话导航

- [x] 体验排查发现三个高优先级问题：PDF 全文检索始终为空（AI 的
  `read_page` / `search_document` 同样读不到 PDF）；切换文档后 AI 对话仍使用上一个
  文档的 `convId`；会话只能新建、不能切换/重命名，空会话时“新建对话”看起来没反应
- [x] PDF 文本管线：主进程打包后 pdf.js 的默认 worker 指向不存在的
  `dist-electron/pdf.worker.mjs`，`getTextContent()` 全部失败；现在按顺序解析
  `Resources/pdf.worker.mjs`（打包版，由 `extraResources` 复制）→ 主进程同目录 →
  `node_modules`（dev），并用 `pathToFileURL()` 交给 pdf.js。注：Node 不能从 asar
  内 `import()`，所以 worker 必须放在 asar 外
- [x] 文本重建：pdf.js 对中文 PDF 逐字输出，旧的 `.join(" ")` 会得到“巴 菲 特”和
  “B e r k s h i r e”；改为按 `transform`/`width` 几何拼接，只在真实水平间距处补空格，
  再清除 CJK 之间的空格和数字内的空格（保留拉丁词间距）。这同时修正了 AI 看到的
  PDF 文本质量
- [x] 切换文档：`ChatPanel` 在 `docId` 变化时清空 `convId`、消息、引用、输入框与流式
  状态；按文档从 `conversations.json` 重新载入，优先恢复上次选中的会话
  （`localStorage: chat.last.{docId}`），否则选最近活跃的一条；没有会话时自动建一条。
  `convId` 只在所属文档有效，发送/编辑/流式回调都带文档与代次守卫，避免写入新文档的
  孤儿记录
- [x] 会话导航：聊天头部标题变为可点击的下拉菜单，列出全部会话并标出当前项；支持
  切换、内联重命名（Enter/失焦提交，Esc 取消）、删除（确认后回退到其他会话或新建）；
  空会话直接显示输入区，不再出现“选择或新建对话”的拦截页；在空会话点“＋”不会
  反复创建空会话
- [x] 验证：`typecheck` / `build` 通过；dev + 打包版（离线 electronDist 打包）经 CDP：
  《巴菲特致股东的信》检索“巴菲特 / 股票 / 11.50 / Berkshire Hathaway”均命中
  （910 页，首条分别为 P5 / P683 / P114 / P105）；切到《资治通鉴》自动打开
  “魏惠王薨…”会话（4 条消息），切到《三国志》显示“对话 5”空会话，切回仍恢复原会话；
  新建空会话、重命名、删除、外部点击提交重命名均验证通过

## 2026-10-31 EPUB 连续滑动阅读（保留翻页）

- [x] 反馈：EPUB 能否像 PDF 一样滑动查看，同时保留现有翻页
- [x] 工具栏新增「翻页 / 滑动」切换：翻页沿用单/双栏；滑动使用 epub.js
  continuous manager（`manager: "continuous"` + `flow: "scrolled"`），按章预加载/裁剪分节
- [x] 阅读位置：`EpubLocation` 增加 `flow`；翻页存横向页偏移，滑动存「章节内纵向偏移」；
  模式切换只按章节恢复（两种像素偏移不互换），localStorage 与 doc.json 都带 flow
- [x] 滑动模式定位：`currentLocation().start.index` → 章节；滚动会高频触发 relocated，
  章节回调/`setReaderChapter` 只在换章时执行，本地保存 200ms 节流、IPC 800ms 节流
- [x] 键盘：滑动模式下方向键/空格/PageUp/Down/Home/End 滚动 manager 容器；翻页模式保持 next/prev
- [x] 章节按钮：滑动模式跳到上/下一章；翻页模式保持原行为
- [x] 修复 epub.js silent `scrollTo` 残留 `ignore` 标志：位置不变时不会触发 scroll 事件，
  下一次真实滚动会被忽略，导致 continuous 不填充分节 / relocated 不更新
- [x] 模式切换/加载时显示「排版中…」；重建 rendition 后不再重复执行上次 `goto` 跳转；
  切换文档时清空 `goto`
- [x] 验证：三国志（4MB / 80 章）滑动到第 2 章，localStorage 为
  `{"href":"index_split_000.html","offset":4614,"flow":"scrolled"}`；重新打开恢复到
  scrollTop 5905；切回翻页 manager=default、单/双栏正常，再切滑动仍停在第 2 章；
  滑动模式选中文本菜单为「高亮标注 / 引用提问 / 复制 / ✕」，点高亮生成 CFI 高亮；
  @ 仍为「章节 / 标注」

## 2026-10-31 PDF 与 EPUB 的选中 / 高亮 / @ 对齐

- [x] 反馈：PDF 的选中、高亮、@ 操作和 EPUB 版本不一致
- [x] 选中菜单对齐：
  - PDF「高亮」改为「高亮标注」；EPUB 补上「复制」
  - 两边菜单统一为「高亮标注 / 引用提问 / 复制 / ✕」，复制后显示「已复制」再收起
- [x] 高亮对齐：
  - 两边统一为 `#ffeb3b` 38% 黄色；PDF 旧的 `#ffeb3b88` 渲染时归一化
  - PDF 点击已有高亮不再在页面内嵌小工具栏，改为与 EPUB 相同的顶部 action bar
    （高亮摘要 + 引用 / 删除 / ✕）；`AnnotationLayer` 只负责绘制与命中，操作 UI 上移到 `PdfViewer`
- [x] @ 提及对齐：
  - PDF 的 `@` 从只有「标注」扩展为「目录 / 页码 / 标注」；EPUB 仍为「章节 / 标注」
  - 目录来自 PDF 书签（viewer 已解析 page），页码按当前页优先排序、输入数字可搜索
  - 引用块格式：`【引用目录 · P12 · 标题】` / `【引用页码 · P12】`；EPUB 保持 `【引用章节 · 第N章】`
  - 输入框占位文案按 PDF / EPUB 切换
- [x] 验证：打包版 + 临时 userData 库经 CDP：
  - PDF 三击选段后「高亮标注」生成 9 个行矩形；点击高亮出现顶部引用/删除条
  - PDF `@` 显示「目录 77 / 页码 910 / 标注 1」，页码插入 `@P1 `，目录插入 `@目录(P5·目录) `
  - EPUB `@` 仍显示「章节 80」，状态栏不再误显示 PDF 缩放；EPUB 加载正常

## 2026-10-31 PDF 阅读体验重做：连续滚动 / 选择菜单 / 目录 / 渲染管线

- [x] 反馈：PDF 阅读体验不好
- [x] 定位到的问题（按影响排序）：
  - 全局键盘处理只排除了 `<input>`，在 AI 输入框（`textarea`）里按空格/方向键会被
    `preventDefault` 并翻页 —— 空格打不出来、方向键移不动光标，输入框和阅读器抢键盘
  - 只有单页模式：上一页/下一页按钮 + 页内滚动；切页整页重绘，没有相邻页预取；
    快速拖动侧栏/缩放时同一 canvas 并发 render，pdf.js 会抛
    “Cannot use the same canvas during multiple render() operations”
  - 每个看过的页都保留 canvas backing store（A4 @2x ≈ 20MB/页），长文档内存持续上涨
  - `.document-stage` 用 `justify-content: center` + `overflow: auto`：放大后左侧被裁掉、
    滚不到；缩放只有「适应宽度 / 固定比例」，没有「适应页面」
  - PDF 自带书签目录完全没用上，长文档只能靠页码/全文检索
  - 选中任何文本都会立刻落一条高亮并打开对话（误触、只想复制的文本也会被标注）
  - 打开新 PDF 且没有保存过位置时，会沿用上一本文档的 `page`，页面串号
- [x] 重写 `PdfViewer` + 新增 `PdfPage`：
  - 连续滚动（默认）/ 单页翻页；连续模式用 IntersectionObserver 维护「视口 ±900px」
    活跃页，只有活跃页持有 canvas，滚出后清空 backing store；单页模式只挂载当前页
  - 每页独立 render，`RenderTask.cancel()` + `TextLayer.cancel()` 消除并发渲染竞态；
    HiDPI 仍按 devicePixelRatio 放大 backing store
  - 当前页按「可见面积最大」实时计算；目录/检索/标注跳转走 `jumpToPage`；页内偏移按
    比例保存/恢复（`reading.pdf.{docId}`，兼容旧的 `reading.page.{docId}`）
  - 缩放支持适应宽度 / 适应页面 / 自定义；`Ctrl/⌘ + 滚轮` 以指针为锚点缩放（实测缩放
    前后指针下的页内相对坐标误差 < 0.001）；窗口/侧栏尺寸变化时保持当前页阅读锚点
  - 页码输入改为本地草稿 + Enter/失焦提交，可输入多位数；首页/末页按钮在窄宽度下由
    container query 自动隐藏，避免工具栏换行；OCR 收进下拉菜单
  - 顶部增加阅读进度条
- [x] 选择/标注交互与 EPUB 对齐：
  - 选中文本弹出「高亮 / 引用提问 / 复制」浮动菜单，不再自动落高亮
  - 已有高亮/框选点击后可「引用」或「删除」
  - `main.tsx` 的 PDF `onTextSelected` 不再建标注，只设置引用并打开对话
  - 选中效果改为自绘：把 `Range.getClientRects()` 按行合并成圆角高亮，
    隐藏 `textLayer` 的原生 `::selection`。CJK PDF 的文本层 span 经常重叠/拆碎，
    原生高亮会出现深浅不一和锯齿块；现在是每行一个干净的浅蓝色圆角条
  - 三击选中整段（双击保持浏览器原生的选词）：PDF 文本层没有可靠段落结构（实测
    《巴菲特致股东的信》一页是 1550 个逐字 span，连 `markedContent` 都没有），因此
    按几何重建：按 top 聚成行、按水平大间距切成列/单元格，再用「首行缩进 / 段落行距 /
    上一行是否短行」切段；三击 glyph 后把选区扩成整段，菜单、高亮、引用都作用在整段上
    （用 `MouseEvent.detail === 3` 计数，遵循系统双击间隔与位置）
  - 高亮标注支持 `rects`（多行逐行矩形）：三击整段后点「高亮」会得到 9 条贴合行高
    的黄色条，而不是一个覆盖整段的巨大包围盒
  - 验证：在该书第 3 页三击「这一切」，选中 363 字 / 9 行的完整段落，与用户截图
    中的选区一致；自绘高亮为 9 个干净圆角条；点「高亮」后生成 1 条标注 / 9 个行矩形
- [x] 目录（PDF 书签 + EPUB TOC）：
  - `PdfViewer` 用 `pdf.getOutline()` 递归解析，`getDestination`/`getPageIndex` 解析成页码后
    回报 shell；活动栏新增「目录」视图，侧栏列表支持缩进、当前页高亮、点击跳转
  - EPUB 复用 `book.navigation.toc`，按 spine index 映射到章节；PDF 工具栏提供目录入口
- [x] 修复：新开 PDF 使用自身持久化页（`loadReadingPage(id) ?? 1`），不再继承上一篇文档
- [x] 验证：`typecheck` / `build` / `biome check` 通过；离屏 Electron harness 验证连续↔单页、
  适应页面、滚轮缩放锚点、选择菜单→高亮落点、textarea 空格不被劫持、阅读位置恢复；
  1501 页文档跳到第 1000 页后只保留 2 个活跃 canvas；打包版 + 临时 userData 库经 CDP
  打开 PDF/EPUB，核对工具栏、目录、选择引用与状态栏

## 2026-10-19 修复：追问时历史丢失上一轮工具调用与结果

- [x] 反馈：多轮工具调用的会话里，前面的调用结果没有正确进入上下文
- [x] 定位：**同轮内没问题** —— agent-loop 逐轮累积消息，OpenAI / Anthropic 适配器
  都正确回放 `assistant(tool_calls) → tool(result)` 与 `tool_use → tool_result`
  （用真实适配器 + 本地假服务逐轮核对过请求报文）。问题在**跨轮**：`ChatPanel`
  发送时把历史压成 `msgs.map(m => ({ role, content }))`，此前各轮的工具调用与结果
  全部丢弃（只留在 UI timeline 与落盘记录里），追问时模型看不到上一轮读到的章节/
  检索结果，只能重读或凭印象回答
- [x] 新增 `renderer/history.ts: buildHistory()`：把界面消息还原成模型可用的消息序列
  —— assistant 的 timeline 拆成若干「模型轮次」还原为 `assistant(tool_calls)` +
  `tool(result)` 消息对；「工具调用之后又出现思考」视为新一轮；未完成的工具调用
  整条跳过，避免出现「有调用无结果」的非法消息对
- [x] 历史预算：单条工具结果截断 4000 字；历史中工具结果合计不超过 20000 字，
  超出时从最旧的工具轮次整轮丢弃（各轮的最终回答文本始终保留）。常量在
  `history.ts` 顶部，可调
- [x] `ChatPanel` 发送与「编辑并重新生成」都改用 `buildHistory`；上下文占用估算也
  改为基于重建后的历史（含工具结果与调用参数），更贴近真实请求
- [x] 主进程 `chat.ts`：history 类型接受 `toolCalls`/`toolCallId`/`toolName`；无工具
  兜底重试剥掉工具消息只留文本；`pushReasoning` 在工具调用后重置，落盘 timeline
  保留「思考 → 工具 → 思考」的先后（此前多轮思考会被合并成一段）
- [x] 验证：typecheck 与 build 通过；`buildHistory` 覆盖新/旧两种落盘格式、中断
  工具、空结果、预算截断；真实落盘会话（4 条记录 → 10 条消息，工具结果 9110 字）
  重建正确；重建历史经两条协议发到本地假服务，报文合法

## 2026-10-18 菜单栏修复 + Windows 端适配准备

- [x] 反馈：macOS 菜单栏完全不对。实测（System Events 读取）：菜单是 Electron
  **默认菜单** —— 应用名显示包名 `@agentreader/app`、条目全英文（File/Edit/View/
  Window/Help）、帮助指向 electronjs.org、视图里挂着开发者工具。根因：主进程从未
  调用 `Menu.setApplicationMenu()`，且从未设置 `app.name`
- [x] 新增 `main/identity.ts`：`app.setName("AgentReader")`、Windows AppUserModelID
  (`com.agentreader.app`)、关于面板内容、图标路径（统一为 `build/icon.png`）。
  同时迁移 userData：`{appData}/@agentreader/app` → `{appData}/AgentReader`
  （同盘 rename，失败则沿用旧目录），已有书库/设置/密钥无感迁移（实测 72MB、3 本书）
- [x] 新增 `main/menu.ts`：显式构建中文菜单并区分平台 —— macOS 有应用菜单
  （关于/设置/服务/隐藏/退出），Windows 把设置/退出放「文件」、关于放「帮助」，
  不出现 services/hideOthers/front 等 macOS 专有项；开发者工具只在 dev 暴露；
  帮助菜单提供「打开数据目录」
- [x] 菜单动作打通渲染层：`app:menu` 事件（preload `onMenuCommand`）驱动导入
  (⌘/Ctrl+O)、新建对话 (⌘/Ctrl+N)、设置…(⌘/Ctrl+,)、侧栏 (⌘/Ctrl+B)、
  AI 对话 (⌘/Ctrl+J)；渲染层用 ref 保存最新处理函数，避免闭包读到旧状态
- [x] Windows 适配：electron-builder 增加 win/nsis 配置（x64 安装包，icon 由
  1024px PNG 自动转 ico）；`build/icon.png` 加入打包 files（此前未打进 asar，
  Windows/Linux 窗口图标会缺失）；打包版加单实例锁（dev 不加，避免 vite 重启误退）；
  `window-all-closed` 退出与 `activate` 重开窗口补齐
- [x] 渲染层平台化：新增 `renderer/platform.ts`（⌘/Ctrl、⌥/Alt），TitleBar/
  StatusBar/ActivityBar/Welcome 的快捷键提示不再硬编码 ⌘；`selection.ts` 复用
- [x] dev 菜单栏应用名也改为 AgentReader：macOS 的名称取自 .app 包的 CFBundleName
  （实测 app.setName 与菜单首项 label 均被忽略），dev 跑在 Electron.app 里必然显示
  "Electron"。新增 `scripts/patch-dev-app-name.mjs`：把 node_modules 里 Electron.app 的
  CFBundleName/CFBundleDisplayName 改为 AgentReader 并 ad-hoc 重签名（不改 plist 会破坏
  签名，Apple Silicon 上无法启动），幂等，挂在 postinstall + predev 上，重装/升级
  electron 后自动重打；打包版由 electron-builder 写 productName，不受影响
- [x] 验证：typecheck 与 build 通过；dev 与打包版菜单经 System Events 逐一核对
  （dev 与打包版首项均为「AgentReader」、无开发者工具项）；模拟 `process.platform=win32`
  加载构建产物核对 Windows 菜单结构；CDP 端到端验证菜单点击 → 主进程 → 渲染层
  （切侧栏/新建对话/打开设置均生效）；打包产物 asar 内含 `build/icon.png`

## 2026-10-18 对话：思考/工具调用按回合合并折叠（Codex 风格，两级折叠）

- [x] 反馈：右侧 chat 里一个回合的思考与工具调用逐条平铺（思考、read_chapter、思考、
  search_document…），多轮之后对话非常长，想要「可折叠且默认折叠，像 Codex」
- [x] 新增 `TimelineGroup`（第一级）：把一个助手回合的全部思考段与工具调用合并为**一个**
  折叠块，默认收起只占一行；收起时显示摘要（`思考 2 段 · 工具 2 次` + 工具名提示），
  流式时显示实时状态（`正在思考…` / `正在调用 read_chapter…`，带脉冲小圆点），
  回答开始输出后切回摘要
- [x] 新增 `TimelineStep` + `Disclosure`（第二级）：展开工作日志后，每个思考段 / 工具调用
  仍是独立折叠项（默认收起）——思考行带前 60 字预览，工具行带参数摘要与「进行中」标记；
  点开单步才显示思考正文 / 工具参数与结果
- [x] 二级步骤用左侧竖线串联、无边框行样式（hover 高亮），思考/结果仍限高内部滚动
- [x] 移除流式期「生成中…」状态行（已由组头实时状态取代）
- [x] 验证：typecheck 与 build 通过；离屏 Electron（web 入口 + 打桩 API）截图确认
  折叠 / 展开 / 流式三种状态

## 2026-10-11 修复 EPUB 单栏在开合侧栏后又变双栏 / 内容被遮挡

- [x] 反馈：选「单栏」后打开左/右侧栏，阅读区变窄却仍像双栏，且右侧被裁掉
- [x] 根因：epub.js 的 `Rendition.spread()` 只改「当前 layout 的 `_spread` 标志」，
  而 layout 自身捕获的 `settings.spread`（来自 `globalLayoutProperties`，渲染时确定）
  没有被更新。容器宽度变化会触发 view 的 AXIS 事件 → `manager.updateAxis()` →
  `layout.spread(layout.settings.spread)` 把 `_spread` 重新设回原始的 `"auto"`；
  叠加我们之前 `minSpreadWidth=0`，`calculate()` 恒判 `divisor=2` → 单栏变双栏、
  右半被容器裁掉
- [x] 新增 `setSpread(rendition, mode)`：同时写入 `globalLayoutProperties` 的
  `spread`/`minSpreadWidth`（单栏设 `minSpreadWidth=+∞`，即使回落到 `auto` 也只能单栏），
  再调 `rendition.spread()`；`applySpread`/初始化/就绪确认/ResizeObserver 全部改用它
- [x] ResizeObserver 重排前再兜底 `setSpread` 一次
- [x] 重排改为按「章节 href + 偏移」重新 `applyLocation`（不再用 `rendition.resize()`
  的 CFI 重定位），并同时观察 `.editor-area`，以覆盖右侧 chat 栏开合等容器尺寸变化
- [x] 新增 `layoutSignal` 属性（`sidebarOpen:chatOpen:sidebarWidth:chatWidth`）：
  chrome 变化时显式触发 `reflow`，不再依赖 ResizeObserver 是否命中，保证左右
  侧栏/chat 任意开合都重排
- [x] 验证：typecheck 与 build 通过（逻辑上单栏在任意宽度变化后恒为 1 栏）

## 2026-10-11 文档内搜索：把 AI 的全文检索开放给用户

- [x] 反馈：左侧「搜索」只能按标题过滤文档；文档内全文检索此前只作为 AI 工具
- [x] 抽出可复用检索内核 `packages/app/src/main/doc-search.ts` 的 `searchDocText`：
  大小写不敏感，多词时回退「全部命中」，按命中次数排序，返回
  `{ locator(page/chapter), label, count, snippets }`；chat-tools 的 `search_document`
  改为调用它（行为不变，AI 默认仍返回 5 条）
- [x] 新增 IPC `doc:search`（注册在 doc-text.ts，复用缓存好的 `getDocText`）
- [x] `SideBar` 搜索视图新增范围切换「当前文档 / 文档标题」：当前文档模式下 180ms
  防抖全文检索，结果卡片显示 章/页 + 章节名 + 命中次数，**片段默认折叠**，
  点击行头展开、右侧「跳转」按钮跳转
- [x] EPUB 跳转：`EpubViewer` 新增 `goto` 属性（章节 + token），按 spine section href
  `rendition.display`；PDF 复用 `page`；顺带让标注卡片点击也能跳转 EPUB 章节
- [x] 验证：app typecheck 与 build 通过；`searchDocText` 用样例文档跑通排序与命中

## 2026-10-11 界面小问题：设置图标、标题栏 logo、关闭按钮

- [x] 反馈：设置入口图标像太阳不像设置；窗口标题栏图标错；关闭按钮没有「×」
- [x] `settings` 图标替换为描边齿轮（原为「圆 + 8 条射线」像太阳/亮度）
- [x] 标题栏品牌：原 `<span class="logo">Agent</span>Reader` 把「Agent」文字塞进 18px
  色块里溢出，改为色块内放书本图标 + 「AgentReader」双色品牌
- [x] 修复关闭按钮不显示「×」的根因：`.tab-close` / `.conv-item-del` 未覆盖全局
  `button { padding: 4px 12px }`，配合 `box-sizing: border-box` 的 18px 尺寸把内容盒
  压成负值，图标被压没 → 补 `padding:0; background:transparent; border:none`，
  并让标签关闭按钮常态可见（opacity 0.55，hover 1）
- [x] 验证：app typecheck 与 build 通过；齿轮/关闭图标经本地渲染确认

## 2026-10-11 模型上下文：内置参考表自动识别，免手动配置

- [x] 反馈：逐模型上下文窗口需要手动配置过于繁琐
- [x] 新增 `packages/ai/src/config/model-metadata.ts`：按模型 id 模式匹配的上下文窗口 /
  输出上限参考表（OpenAI / Anthropic / Google / DeepSeek / Qwen / GLM / Kimi / MiniMax /
  xAI / Llama / Mistral / Cohere / Phi / Nemotron 等，数值参考公开模型卡片与 models.dev）
- [x] `runtime.asModel` 优先级改为 用户覆盖 > 目录定义 > **自动识别** > 128000 默认；
  `BuiltinModel.contextWindow` 新增 `contextWindowSource`（override/catalog/inferred/default）
  并透传到 `AiConfig` 载荷
- [x] `fromIds` 不再硬编码 128000，opencode / opencode-go 及 `/models` 缓存模型改由自动识别填充
- [x] `Settings → 模型上下文` 折叠为 `<details>`（默认收起），逐行标注识别来源，输入框仅在
  覆盖时显示值、占位符显示自动值；留空即用自动值
- [x] 接入 [models.dev](https://models.dev) 权威目录：新增 `ai:metadata:sync` IPC 拉取
  `api.json`（2000+ 模型）压缩缓存到 `model-metadata.json`，作为优于内置表的来源
  （来源标签 `目录`）；启动时缺失/陈旧（>14 天）自动后台同步，设置内提供手动「同步」按钮
- [x] `createModelRuntime` 新增 `modelMetadata` 选项，模型解析优先级：
  用户覆盖 > models.json/内置目录 > models.dev 目录 > 内置模式表 > 128000 默认
- [x] 目录匹配做 id 归一化（`qwen3.6-plus` ≈ `qwen3-6-plus`），先精确 provider+model，
  再全局精确、再归一化匹配，兼容 models.dev 的连字符风格与各家的点号风格
- [x] 文档：`docs/config-schema.md` 补充 models.dev 同步说明
- [x] 文档：`docs/config-schema.md` 增加「模型元数据自动识别」说明
- [x] 验证：ai / agent / app typecheck 与 app build 通过

## 2026-10-11 模型上下文：可逐模型配置 + 对话上下文占用显示

- [x] 逐模型上下文配置：`Settings → 模型与提供商` 新增「模型上下文」列表，可为当前提供商的每个
  模型覆盖上下文窗口 / 最大输出。写入新文件 `model-overrides.json`（providerId → modelId），
  运行时作为 `modelOverrides` 合并，不改写 models.json；留空/重置回退内置或默认值
- [x] 新增 IPC `ai:model:override:set` / `ai:model:override:clear`，`AiConfig` 载荷附带
  `modelOverrides` 与每个模型的 `maxTokens`
- [x] Token 用量采集：OpenAI 协议请求带 `stream_options.include_usage`，解析最终 usage chunk；
  Anthropic 解析 `message_start`（输入）与 `message_delta`（输出）用量
- [x] `AssistantMessageEvent`/`AgentEvent` 新增 `usage` 事件，agent-loop 透传
- [x] `chat:send` 结束前通过 `chat:usage` 事件上报 `used/max/estimated`；无用量时按
  CJK=1 token、拉丁≈4 字符/token 估算（系统提示 + 消息 + 工具额度）
- [x] `ChatPanel` 在输入框上方显示上下文占用进度条与 `已用 / 上限`，≥80% 变黄；加载已有对话时
  先显示估算值（`≈`），发送后以服务商返回的真实用量为准
- [x] 文档：`docs/config-schema.md` 补充 model-overrides.json 与 contextWindow 说明
- [x] 验证：ai / agent / app typecheck 与 app build 通过

## 2026-10-11 引用提问：发送前可见、可编辑、可移除

- [x] 问题：选区引用只在点击发送时从 `selection` prop 读取，发送前对话框里看不到
  （旧只读预览仅在已有消息时显示），用户划错也无法调整或移除
- [x] `ChatPanel` 新增 `quote` 待引用状态：监听 `selection` 变化（按对象身份判定新的选区）
  捕获为可编辑引用，展示在输入框上方；提供「编辑」（就地修改引用文本）与「移除」按钮
- [x] 发送时改用 `quote` 生成 `【引用文本 …】`，发送后清空；切换文档时一并清空
- [x] 快捷动作（解释/总结/翻译/提问）改为依据 `quote` 是否为空决定是否追加「以上内容」
- [x] 验证：app typecheck 通过

## 2026-10-09 对话滚动：仅在贴底时自动跟随

- [x] 问题：`ChatPanel` 每当 `msgs` 变化（流式每个 delta）都强制滚到底部，用户向上
  翻阅历史时会被反复拽回底部
- [x] 改为「贴底跟随」：用 `stickRef` 记录是否贴底；`onScroll` 距底 < 48px 视为贴底。
  仅当贴底时才跟随新输出，且用瞬时滚动（非 smooth）避免流式抖动
- [x] 发送消息 / 切换会话时重置为贴底并滚到底部
- [x] 非贴底时右下角显示「回到最新」按钮（`scroll-down-btn`），点击平滑回底并恢复跟随
- [x] 验证：app typecheck 与 build 通过

## 2026-10-09 重构：拆分 main 进程 god-file `index.ts`

- [x] 背景：`packages/app/src/main/index.ts` 已膨胀到 1779 行，单个 `chat:send` 处理器
  就占约 620 行。按职责拆成多个模块，`index.ts` 收敛为组合根（83 行）
- [x] 新增模块（行为不变，纯搬移）：
  - `paths.ts`：`LIBRARY_ROOT` / `getDocDir` / `ensureLibrary`
  - `doc-text.ts`：`DocText`、`getDocText`（EPUB/PDF 解析）、OCR 缓存、页/章缓存、
    `doc:ocr:*` / `doc:outline` / `doc:path` / `doc:read`、`clearDocCaches`
  - `doc-state.ts`：标注、当前章、阅读位置（`doc:annotations:*` / `doc:chapter:*` /
    `reading:*`）
  - `conversations.ts`：会话索引与 JSONL 读写（`conversations:*` / `chat:list` /
    `chat:append` / `chat:edit`）
  - `ai.ts`：模型运行时/配置载荷/联网配置/标题生成（`ai:*` 与 `settings:*`）
  - `skills-ipc.ts`：技能相关 IPC
  - `library.ts`：导入/列出/删除
  - `permissions.ts`：脚本执行确认（`requestPermission` + `permission:reply`）
  - `chat-tools.ts`：一次对话的 agent 工具集（文档读写/搜索/联网/技能）
  - `chat.ts`：`chat:send` / `chat:stop`（模型解析、agent 循环、流式与落盘）
- [x] 验证：IPC 通道与 webContents 事件名与重构前逐一比对一致；`biome lint` 无告警；
  app typecheck 与 build 通过

## 2026-10-09 输入框 @ 引用 + EPUB 高亮标注

- [x] EPUB 选中文本不再「直接进入引用」：`EpubViewer` 的 `selected` 事件改为弹出浮动菜单
  （高亮标注 / 引用提问 / ✕），由用户选择；点击页面空白处自动收起
- [x] EPUB 高亮持久化：`Annotation` 增加可选 `cfi` 字段，高亮以 epub.js CFI range
  落盘到 `annotations.json`；`EpubViewer` 用 `rendition.annotations.highlight()` 渲染，
  新增/删除标注时增量增删（`appliedRef` 去重），翻页/分栏重排由 epub.js 自动重挂
- [x] 点击已有高亮显示「引用 / 删除」操作条；侧栏标注卡片对 EPUB 显示「第 N 章」，
  空态提示区分 EPUB / PDF
- [x] 输入框 `@` 联想引用：新增 `doc:outline` IPC（复用 `getDocText`，EPUB 返回
  `chapterLabels`），`ChatPanel` 内 `@` 触发弹层，支持章节（显示章节名）与用户标注，
  方向键/回车选择、Esc 关闭；选中项以 token 插入输入框，发送时展开为
  `【引用章节 · 第N章 · 名称】` / `【引用标注 · 位置 · 类型】+文本` 注入提示词
- [x] `@` 弹层改为两级：未输入时先列分类（章节 / 标注，带数量），选中分类再列具体条目；
  输入时跨分类搜索；Backspace 清空查询回到分类；Esc 先退分类再关闭
- [x] 修复 EPUB 章节名解析（此前引用的章节名是 `index_split_XXX` 文件名）：
  - 根因一：`<item>` 属性顺序不定，原 NCX 探测正则要求 `media-type` 在 `href` **之前**，
    calibre/EPUB2 常见 `href` 在前 → 探测失败，TOC 为空，回退文件名
  - 根因二：原实现把 NCX 全部 `<text>` 按序号与 spine 对齐，但 NCX 含 `docTitle`、
    深层嵌套 navPoint（本书 507 条 vs spine 80 个文件），序号根本对不上
  - 修复：按 id 解析 manifest（属性顺序无关）；优先 `spine@toc`，再 NCX `media-type`，
    再 EPUB3 `properties="nav"`；解析 navPoint（navLabel + 最近 content src）或 nav 文档
    的 `<a>`，按「文件名」映射到 spine，取落入该文件的**首个**导航项作为章节名；
    无导航时回退 XHTML 的 `<h1..3>` / `<title>`，最后才是文件名。实测两本真实书
    章节名正确（三国志集解 / 陈老师课程合集）
- [x] 对话中引用过长：用户消息解析为「引用块 + 问题」，引用块默认折叠成一行（标题 +
  前 48 字预览），点击展开正文（限高滚动）；普通消息照旧。完整文本仍原样发送给模型、
  仍落盘，仅展示层压缩
- [x] 验证：app typecheck 与 build（renderer + main + preload）通过

## 2026-10-04 EPUB 定位改为「章节锚点」：彻底废弃页码/页表

- [x] 结论：EPUB 是可重排文本，**不存在稳定页码**。epub.js 有两套互不相干的分页
  （屏幕按像素列分页 vs `locations.generate(1600)` 按字符分页），两者边界不对齐，
  任何「状态栏页码 = 工具页码」的尝试都会 ±1 漂移。先后尝试「渲染层生成页表」
  「全局字符偏移」均因跨 DOM/空白归一化差异而不可靠，且需遍历全书渲染，太慢
- [x] 最终方案：以**章节**为唯一位置锚点。渲染层用 `section.index + 1` 上报当前章
  （与主进程 spine 顺序天然一致，已实测验证），主进程存 `reader-chapter.json`
- [x] 删除：`page-map.json` 生成与 `doc:pages:*`、全局字符偏移与 `doc:offset:*`、
  `read_text`、`read_page`（EPUB）、页表相关类型/缓存
- [x] 工具（EPUB）：`read_chapter(章号)` / `search_document`（按章返回命中）/
  `locate_text(原文片段 → 章)`；PDF 仍用 `read_page`（物理页）
- [x] 提示词：明确「EPUB 无固定页码，勿用页码定位」，当前位置改为「第 N 章」+
  该章原文开头；`chapterLabels` 附章节名
- [x] 状态栏：EPUB 显示「第 N 章」（不再显示假页码）；引用标签/对话提示词对 EPUB
  用「第 N 章」，PDF 用「第 N 页」
- [x] 验证：epub.js `book.spine`(20) 与主进程 `<itemref>`(20) 顺序一致；
  typecheck（agent+app）与 build 通过

## 2026-10-04 read_page 支持真实页码 + 新增 read_chapter（已废弃，见上）

- [x] 背景：上一步采用章节口径后，AI 遇到「读第 1046 页」只能回复「工具按章读取」，
  read_page 形同废物。改为由渲染层生成真实页映射喂给主进程
- [x] 渲染层 `EpubViewer`：`locations.generate(1600)` 完成后，用 epub.js 的
  CFI 边界（`cfiFromLocation` + `book.getRange`）逐页抽取「第 N 页实际显示的文本」，
  连同章节归属（CFI 解析 spinePos）落盘 `page-map.json`；分块 yield，不阻塞渲染；
  已存在且 chars/total 一致则跳过重建
- [x] 主进程：新增 `doc:pages:get/save` IPC；`DocText` 增加 `pageTexts`/`pageToChapter`；
  `read_page` 有页映射时按**用户看到的页码**读取（返回 `【第 N 页（属第 X 章·名）】`），
  无映射时回退章节序号
- [x] 新增 `read_chapter` 工具（仅 EPUB）：按章节读整段，语义明确
- [x] `search_document` 命中项附 `readerPage`（该章在阅读器中的起始页）
- [x] 系统提示：有页映射时说明 read_page 用用户页码、read_chapter 用章号；
  否则维持「按章计数」提示
- [x] 验证：真实书生成 151 页映射、全部非空、均 ~1429 字；章节索引正确递增
  （cover→1、正文→2…）；agent/app typecheck + build 通过

## 2026-10-04 修复 EPUB 「引用 PXX」与 read_page 页码对不上

- [x] 修复选区引用页码恒为「第 1 页」：`EpubViewer` 主 effect 依赖 `[docId]`，
  `rendition.on("selected")` 只绑一次，闭包捕获了 mount 时的 `page`（=1）。
  改为 `pageRef` 同步最新页码，`onTextSelected(text, page)` 传实时值，
  `main.tsx` 用回调传入的 `p`（对齐 PdfViewer 的既有做法）

- [x] 定位根因：EPUB 存在两套互不相关的「页」坐标系——阅读器 UI 的 `PXX`
  来自 epub.js `locations.generate(1600)`（按渲染宽度/字符数动态分页），
  而主进程 `getDocText()` 的 `read_page(n)` 实际是 **spine 第 n 个 XHTML 章节**。
  同一本书一套约 135 页、一套 28 章，无法直接映射（UI 分页依赖渲染宽度，
  JSZip 静态解析复刻不出精确页码）
- [x] 采用「章节口径」：`DocText` 增加 `unit: "page" | "chapter"` 与
  `chapterLabels`；EPUB 走 `chapter`，PDF 仍走 `page`
- [x] 顺带修 EPUB 解析的两个真 bug：原先用宽松正则把所有 `<item>`（含 CSS/图片）
  当章节，且要求 `id` 在 `href` 前（`href` 在前的 OPF 直接解析出 0 章）。
  改为按 `<itemref idref>` 的真实 spine 顺序 + 任意属性顺序解析
- [x] `get_document_info`/`search_document`/`read_page`：描述与返回带 `unit`/`label`；
  `read_page` 对 EPUB 返回前缀 `【第 N 章 · <章节名>】`
- [x] `prompt.ts`：系统提示区分「页/章」，EPUB 列出章节清单，并明确提示
  「read_page 按章计数，与阅读器页码不是同一套编号」
- [x] 验证：四本真实 EPUB spine 章节数 = 28/62/49/37（与阅读顺序一致），
  三体系列 NCX 章节名正确映射；agent/app typecheck 通过

## 2026-10-04 修复 EPUB 双栏翻页跳内容 / 回翻翻两页

- [x] 定位根因：`EpubViewer` 同时注册了两条 keydown 通道——`rendition.on("keydown")`
  （epubjs 内部已在每个 iframe 文档上监听 keydown 并转发）与 `rendered` 里的
  `doc.addEventListener("keydown")`。焦点在 iframe 内时一次按键触发两次
  `next()`/`prev()`：双栏一次前进两屏（4 页）=「跳内容」，回翻同理=「翻两页」。
  - 复现：离屏 Electron + epubjs 加载真实书，装两条通道后单次 ArrowRight
    scrollLeft 步进 2400（2×delta）；只留一条则 1200（1×delta）
- [x] 修复：合并为单一通道，只保留 iframe 文档监听（非 passive，`preventDefault`
  生效）并用 `__arKeys` 标记去重；`rendered` 时给新建 view 绑定，初始 view 的
  `rendered` 在监听注册前已触发，用 `rendition.getContents()` 补绑。父窗口的
  window 监听继续负责焦点在 iframe 外的情况（两者互斥，不会叠加）
- [x] 顺带修复分栏切换对齐：`applySpread` 原来用 `layout.pageWidth` 对齐（双栏只有
  一屏的一半），会把位置卡到屏中间导致左右半屏拼接。改用 `layout.delta`（一屏步进）
- [x] 验证：typecheck 通过；双栏/单栏各 4 次前进 + 4 次回退，每次步进均为 ±delta
  且页码逐次变化，无跳屏

## 2026-10-03 对话编辑 + 停止生成（打断）

- [x] 修复：用户消息此前**没有落盘**（`chat:append` 存在但无人调用，`chat:send` 只写 assistant），
  重载会话只剩回答。现在 `chat:send` 落盘用户消息并回传 `id`，历史会话完整
- [x] 编辑历史用户消息：新增 `main/transcript.ts`（`editTranscript`）把 chats JSONL 截断到该条并替换内容；
  IPC `chat:edit`；UI 用户气泡悬停出现编辑按钮，行内编辑后「保存并重新生成」，以该条为界重跑，后续对话丢弃
- [x] 停止/打断：`chat:send` 用 `AbortController` 注册在途对话（`activeChats`），IPC `chat:stop` 触发 abort，
  信号透传给 AgentLoop 与流式适配器；保留已输出部分
- [x] UI：流式时发送按钮变「停止」（Esc 也可触发），停止后末条显示「已停止」；编辑流不重复落盘（`persistUser=false`）
- [x] 验证：typecheck/build；`transcript.editTranscript` 截断+替换冒烟（含非法消息拒绝）

## 2026-10-03 M4 打磨（首轮）

- [x] 抽出系统提示：新增 `packages/agent/src/prompt.ts` 的纯函数 `buildDocumentSystemPrompt`，
  把 `chat:send` 里内联的书籍上下文/目录/当前页/OCR/工具/联网/技能提示统一收拢，行为不变
- [x] `maxTurns` 可配置：`settings.json` 的 `agentMaxTurns`（默认 8，范围 1–20），
  设置新增「对话」分区可改，取代原先「有联网/技能就写死 8」的逻辑
- [x] 设置导航新增「对话」分区
- [x] 文档：`docs/plan-v0.2.md` §9 与里程碑进度更新
- [x] 验证：typecheck/build 通过；`buildDocumentSystemPrompt` 输出与迁移前一致（含技能/联网标注）

> 仍待做：容器/网络隔离、同名技能覆盖更新、旧 `settings.json` 中 legacy 字段清理。

## 2026-10-03 M3.5 脚本技能（host 执行）

- [x] `main/skills.ts` 增加 `runSkillCommand`：`/bin/sh -c` 在技能目录内运行（cwd 锁定），
  超时（默认 30s，上限 120s）杀进程组，stdout/stderr 各截断 20k 字符
- [x] 运行时：生成 `{userData}/bin/node` shim（`ELECTRON_RUN_AS_NODE=1` + Electron 自带 Node，
  无需系统 node）；`detectRuntimes()` 检测系统 `python3`/`python`
- [x] 信任存储 `{userData}/skills-trust.json`（`readTrusted`/`writeTrusted`）；
  总开关 `settings.json` 的 `skillsExecutionEnabled`（默认关）
- [x] **执行时逐条确认**：主进程执行前发 `permission:request`（技能名 + 完整命令 + cwd），
  弹窗选「允许一次 / 始终允许此技能 / 拒绝」；「始终允许」写入信任表，之后免确认
- [x] 工具 `run_skill_script`：仅当总开关开启且技能「本书启用」时才注入；
  参数 `{skill, command, timeoutMs}`，返回 exit/stdout/stderr
- [x] 系统提示：标注技能是「免确认」还是「执行时需用户确认」
- [x] 设置「技能」分区：总开关（执行前确认）+ 每技能「免确认」勾选 + 显示检测到的 Python/Node
- [x] 安全边界：无沙箱、以当前用户权限运行；网络隔离与 Docker 容器留待后续
- [x] 验证：typecheck/build 通过；真实主进程模块验证 node 脚本执行（cwd/参数/workdir 正确）、
  超时被杀、信任存储、运行时检测

## 2026-10-03 M3 技能（提示词版）

- [x] `packages/app/src/main/skills.ts`：技能库 `{userData}/skills/{name}/SKILL.md`，frontmatter
  解析（name/description）+ 名称规范化（`a-z0-9-`）；加载、正文读取、删除
- [x] 导入 `skills:import`：支持包含 `SKILL.md` 的文件夹 / 单个 `.md` / `.zip`（JSZip 解压保留资源），
  校验后写入技能库；同名拒绝；校验失败自动回滚
- [x] 按书启用：`library/{docId}/skills.json` 存 `{enabled:[]}`，IPC `skills:doc:get` / `skills:doc:set`
- [x] 对话注入：只把启用技能的 name+description 放进系统提示，正文由 `read_skill` 按需加载；
  启用技能时 maxTurns 提到 8；系统提示声明当前不执行脚本
- [x] 设置新增「技能」分区：导入 / 列表 / 删除 + 按当前书勾选启用（`docId` 由 main 传入）
- [x] 范围：仅提示词技能，不执行任何脚本；脚本型技能单列 M3.5（见 `docs/plan-v0.2.md` §14）
- [x] 验证：typecheck/build 通过；用真实主进程模块验证加载 / 正文 / 按书启用 / 目录导入 / 非法导入回滚

## 2026-10-03 M2 联网搜索（Web Search）

- [x] `packages/ai` / `packages/agent`：`ToolDefinition`/`AgentTool` 增加 `native` 标记，
  `AgentConfig` 增加 `maxTurns`；`agent-loop` 默认 5、可按配置提升
- [x] 适配器：Anthropic 把 `native` 工具映射为服务端 `web_search_20250305`；
  openai-completions 过滤掉 native 工具（该协议无服务端搜索）
- [x] 后端（`app/src/main/web-search.ts`）：默认 `auto` —— 免 key 调用 Exa/Parallel 的公开 MCP
  端点（`mcp.exa.ai/mcp`、`search.parallel.ai/mcp`，与 OpenCode 内置 websearch 同源），按会话稳定
  选择并失败互相切换；另支持 brave / tavily / exa（自带 key）与 duckduckgo 兜底；
  MCP 文本截断到 12k 字符；DuckDuckGo HTML 解析抽为 `parseDuckDuckGoHtml` 便于测试
- [x] 修复（实测反馈）：`settings:save` 原本整份覆盖 `settings.json`，点「完成」保存 ocrLang 时
  会把 `webSearchEnabled` 和当前 `model` 一起冲掉，导致「勾选启用搜索下次又变回未勾选」。现改为
  主进程 `updateSettings()` 合并写入，`ai:model:set` / `ai:websearch:set` 也统一走合并
- [x] 工具：`web_search` 注入系统提示；结果用 `<untrusted_web_result>` 边界包裹并声明不可信，
  snippet 截断、条数受限；启用时 `maxTurns` 提升到 8
- [x] 配置：启用/后端/条数存 `settings.json`（不重写 models.json），Key 存 `auth.json`
  （`websearch:<backend>`），并支持 models.json 的 `tools.webSearch` 与默认环境变量
- [x] IPC：`ai:websearch:set` / `ai:websearch:test`；`ai:config` 返回 webSearch 状态
- [x] 设置界面新增「联网搜索」分区：启用、后端、Key、测试搜索（显示前几条结果）
- [x] 验证：typecheck/build 通过；原生工具在 openai（过滤）与 anthropic（映射）两条协议验证；
  DuckDuckGo HTML 解析用样本验证；DDG 在当前网络不可达（预期内的兜底）

## 2026-10-03 M1 提供商预设 + 配置文件 + 全局模型切换

- [x] `packages/ai` 重构：`Model` 增加 `api`/`baseUrl`/`maxTokens`/`reasoning`；新增 `ApiType`，`StreamOptions` 携带 `apiKey`/`baseUrl`/`headers`/`sessionId`
- [x] 适配器拆分：`api/openai-completions.ts`（原 `providers/openai-compatible.ts`）+
  `api/anthropic-messages.ts`（新增，含文本/思考/工具流与 tool_result 合并）
- [x] 内置预设与目录：`config/builtin.ts`（openai/anthropic/deepseek/opencode/opencode-go），
  opencode 两个提供商的目录用脚本从公开 `/models` 生成到 `config/catalog-opencode.ts`
- [x] `config/schema.ts`：JSONC（注释/尾逗号）解析 + 字段级校验错误定位 + 起始模板
- [x] `runtime.ts`：`createModelRuntime` 合并「内置 → 用户 models → 覆盖/禁用 → /models 缓存」，
  按 `model.api` 分发；配置清洗保证坏配置不崩，`getModel`/`resolveApiKey`/`stream`
- [x] 主进程新增 `ai-config.ts`（models.json 读写/迁移/缓存）、`ai-auth.ts`（auth.json +
  safeStorage）、`settings.ts`；旧 `settings.json` 首次启动自动迁移为 `legacy` 提供商并转移密钥
- [x] IPC：`ai:config` / `ai:config:save` / `ai:config:open` / `ai:model:set` / `ai:key:set` /
  `ai:models:refresh`（拉取 `/models` 缓存到 `models-cache.json`，不污染 models.json）
- [x] 设置界面重做：提供商/当前模型/API Key/刷新模型列表/models.json 编辑器（含错误定位）；
  状态栏新增模型快速切换弹层
- [x] 文档：`docs/config-schema.md`、`docs/prompts/config-editor.md`
- [x] 验证：`npm run check` 通过、`vite build` 通过；本地 SSE 冒烟验证 openai/anthropic
  两条流的文本/思考/工具解析；畸形配置不崩溃
- [x] 修复（实测反馈）：模型下拉未按所选提供商过滤，导致把 5 个提供商的模型混在一起显示，
  且当前模型可能落在别的提供商上而显示「未配置 Key」。现改为：
  「当前模型」只列所选提供商的模型；保存 Key / 切换模型立即通知外层刷新；
  状态栏只列已配置提供商的模型；Key 输入框回车或点「完成」也会保存
- [x] 新增「OpenAI 兼容」手动配置：设置里填 ID/名称/Base URL/模型 ID/Key 即可，
  写入独立的 `custom-providers.json`（不重写带注释的 models.json，冲突时 models.json 优先）；
  支持编辑/删除，保存后自动切到该提供商的第一个模型
- [x] 设置弹窗改版（参考 VS Code）：左侧分类导航 + 右侧可滚动内容区 + 固定底栏，
  展开内容不再被裁切；弹窗垂直居中并自适应小屏；`.setting` 行「左标签 + 右控件」布局

## 2026-10-03 修复 EPUB 页码不显示

- [x] 根因：`EpubViewer` 从不向上报告页码；`main.tsx` 又用
  `total={isEpub ? 0 : total}` 强制清零，`page` 停留在上一个文档的值，
  于是状态栏对 EPUB 永远显示 `1 / – 页`
- [x] `EpubViewer`：后台 `book.locations.generate(1600)` 生成分页映射，
  `relocated` 时用 `locationFromCfi(start.cfi) + 1` 报告页码，
  生成完成后 `length()` 报告总页数；用 ref 保存回调避免重复订阅
- [x] `main.tsx`：`StatusBar` 直接透传 `total`；新增 `selected` 变化时重置
  页码/总页数的 effect（EPUB 置 1 / 0，等 viewer 上报）；EPUB 划词引用
  用当前页码而非硬编码 1
- [x] `StatusBar`：EPUB 尚未生成完 location 时显示「页码生成中…」
- [x] 验证：离屏 Electron + epubjs 对两本书生成 location，
  `length()` = 65 / 581，`locationFromCfi` 返回 0..total，
  页码 1..length 与总页数一致

## 2026-10-03 修复 EPUB「翻页对不上 / 丢内容」

- [x] 定位根因：epub.js 在 paginated 双栏下，`currentLocation().start.cfi`
  再用 `rendition.display()` 重定位会**错位一页**（报告 page 5/7/9，实际落到
  page 3/5/7）。代码在「恢复阅读位置 / 切换分栏 / 初始化确认分栏 / 容器 resize」
  四处都用 `clear()+display(cfi)`，于是恢复/重排时跳回上一页 → 用户看到"接不上"。
  - 复现：Electron 离屏窗口 + epubjs，`display(startCfi)` 前后 scrollLeft
    由 3600 变成 2400（差一页）
- [x] 改为按「章节 href + 章节内 scroll 偏移」保存/恢复（`reading.ts`
  新增 `EpubLocation` / `loadReadingLoc` / `saveReadingLoc` / `parseEpubLocation` /
  `serializeEpubLocation`），`lastLocation` 存 JSON `{t:"epub",href,offset}`，
  旧 CFI 值仍可回退解析
- [x] `EpubViewer`：恢复用 `display(href)` + `manager.scrollTo(offset)`；
  `applySpread` / 初始化确认 / ResizeObserver 重排后都按偏移校正，不再用
  CFI 重定位（`spread()` 自身会重排，无需额外 `resize()`）
- [x] 验证：三本书（三体 / 巴菲特 / 周期）恢复位置 **drift=0**；
  分栏切换、单栏 9 页翻页均完整（逐字符扫描无缺失）

## 2026-08-30 Phase 0-1

- [x] monorepo 初始化 (ai/agent/app)
- [x] packages/ai StreamFn + OpenAI兼容
- [x] packages/agent AgentLoop + SessionManager(jsonl)
- [x] Electron 图书馆导入 `library/{hash}/`
- [x] PdfViewer (canvas+textLayer, 翻页/缩放/文本选择)
- [x] AnnotationLayer (高亮/矩形框选 Alt+拖拽, 归一化坐标)
- [x] ChatPanel (选中注入 + 快捷按钮 + mock chat)

## 2026-10-01 框选取词 + OCR 双轨

- [x] 修复 pdfjs v5 文本层：`renderTextLayer` 已移除，改用 `TextLayer` 类 + `.textLayer` CSS
  - 此前 textLayer 从未生成 span → 划词拿不到文本，框选也取不到词（静默失败）
- [x] 框选（修饰键拖拽，Mac ⌥ / 其它 Alt）从 `.textLayer` span 按矩形相交抽取文本 → 注入 `selectedText`
- [x] AnnotationLayer 覆盖层改为 `pointer-events: none`（按住修饰键时才捕获），不再挡原生划词
- [x] 选区带元数据 `Selection { text, page, kind }`，prompt 注入「引用文本 · 第N页 · 框选/选中/OCR」
- [x] OCR 双轨：`packages/app/src/renderer/ocr.ts`（tesseract.js）
  - 框选无文本时按矩形区域 OCR（`rectangle` 参数，快速）
  - 工具栏「OCR 本页 / OCR 全书」，逐页缓存到 `library/{hash}/ocr.json`
- [x] 主进程 `getDocText` 合并 OCR 缓存（文本层优先，空页回退 OCR），并检测扫描版
- [x] 系统提示注入当前页文本 + 扫描版/OCR 状态提示
- [x] 设置项新增 `ocrLang`（默认 `chi_sim+eng`，首次使用从 CDN 下载语言包）

## 2026-10-01 工具调用链路 + 搜索工具修复

- [x] 修复 AgentLoop 丢字段：`currentMessages.map` 之前只保留 `{role, content}`，导致
  assistant 的 `toolCalls` 和 tool 的 `toolCallId` 丢失 → 工具回合后请求非法（400），
  一直被主进程"无工具重试"兜底吞掉；现透传完整消息，`AgentMessage` 补 `toolCalls`
- [x] `getDocText` 改为按页懒加载：`getPage(n)` 任意页按需抽取并缓存，`numPages` 为真实页数
  - 去掉原来的 `Math.min(numPages, 80)` 上限（前 80 页仍预先抽取供系统提示用）
- [x] `search_document` 重写：trim、多词容错、每页统计全部命中次数并保留最多 3 条片段、
  按命中次数排序、修掉 `[] || hint` 死代码、覆盖全书；`read_page` 走 `getPage`
- [x] `get_document_info` / 系统提示改用真实 `numPages`

## 2026-10-01 删除文档

- [x] 新增 `library:remove` IPC：`rmSync(dir, { recursive: true, force: true })` 删除
  `library/{hash}/`（含 original 副本、标注、对话、OCR），并释放内存缓存
  （`pdfDocCache` 关闭 pdfjs 文档、`docTextCache`/`rawPageCache`/`ocrCache` 清除）
- [x] preload 暴露 `removeDoc`；侧栏文档项加删除按钮（二次确认）
- [x] 删除当前打开的文档时重置选中态/标注/选区

## 待做

- [ ] 真实流式 chat (接 packages/ai)
- [ ] chats.jsonl 持久化到 doc 文件夹
- [ ] 标注精确 rect (基于 Range 坐标, 非全宽)
- [ ] EPUB 支持
- [ ] 向量 RAG（当前为子串检索）；OCR 结果目前按页缓存，可增量入向量库
- [ ] OCR worker/core 本地打包（离线可用，当前依赖 jsDelivr CDN）
- [ ] 搜索按词频/相关度之外，可考虑中文分词与 BM25
