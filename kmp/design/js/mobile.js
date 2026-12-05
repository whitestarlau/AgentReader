/* ==========================================================================
   移动端原型交互（手机 / 平板共用）
   ========================================================================== */
(function () {
  const AR = window.AR;
  const $ = (s, r = document) => r.querySelector(s);
  const $$ = (s, r = document) => Array.from(r.querySelectorAll(s));
  const esc = AR.esc;
  const ic = AR.ic;

  /* ---------------------------------------------------------------- 状态 */
  const S = {
    tab: 'shelf',
    theme: 'light',
    books: AR.books.slice(),
    filter: 'all',
    sort: 'recent',
    query: '',
    notesQuery: '',
    notesColor: 'all',
    chatsQuery: '',
    book: null,
    page: 0,
    chrome: true,
    layout: 'paged',
    zoom: 1,
    fontScale: 1,
    lineHeight: 1.7,
    font: 'serif',
    panel: null,
    panelFull: false,
    rect: false,
    userAnn: [],
    deletedAnn: new Set(),
    annColor: 'amber',
    search: { q: '', hits: [], idx: 0, open: false },
    tts: { state: 'idle', i: 0, rate: 1, mode: 'auto', engine: '本机语音 · Tingting', timer: null, stop: null },
    chat: { conv: null, streaming: false, text: '', tools: [], quote: null, ctx: { page: true, chapter: false, all: false }, replyIdx: 0, draft: '' },
    sheet: null,
    sheetArg: null,
    sub: null,
  };

  const FILTERS = [
    { id: 'all', label: '全部' },
    { id: 'reading', label: '在读' },
    { id: 'new', label: '未开始' },
    { id: 'done', label: '已读完' },
    { id: 'cloud', label: '仅云端' },
  ];
  const SORTS = [
    { id: 'recent', label: '最近阅读' },
    { id: 'title', label: '书名' },
    { id: 'imported', label: '导入时间' },
    { id: 'size', label: '文件大小' },
  ];
  const THEME_LABEL = { light: '白纸', sepia: '护眼', dark: '夜间' };
  const LAYOUT_LABEL = { paged: '单页', spread: '双页对开', continuous: '连续滚动' };
  const FONT_LABEL = { serif: '衬线', sans: '无衬线', mono: '等宽' };
  const TTS_MODE = [
    ['auto', '自动'],
    ['online', '在线优先'],
    ['local', '本地优先'],
    ['onlyLocal', '仅本地'],
    ['onlyOnline', '仅在线'],
  ];
  const TTS_ENGINE = {
    auto: '本机语音 · Tingting',
    online: '在线语音 · alloy',
    local: '本机语音 · Tingting',
    onlyLocal: '本机语音 · Tingting',
    onlyOnline: '在线语音 · alloy',
  };

  /* ---------------------------------------------------------------- 小工具 */
  let toastTimer = null;
  function toast(msg, icon = 'check') {
    const el = $('#toast');
    el.innerHTML = ic(icon) + `<span>${esc(msg)}</span>`;
    el.classList.add('is-on');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => el.classList.remove('is-on'), 1900);
  }

  function setTheme(t) {
    if (!THEME_LABEL[t]) return;
    S.theme = t;
    document.documentElement.setAttribute('data-theme', t);
    AR.settings.appearance.theme = t;
    if (S.panel === 'display') renderPanel();
    if (S.sub === 'look') renderSub();
    if (S.tab === 'settings') renderSettings();
  }

  function applyAppearance() {
    const r = $('#reader');
    r.style.setProperty('--read-size', (17 * S.fontScale).toFixed(1) + 'px');
    r.style.setProperty('--read-lh', String(S.lineHeight));
    r.style.setProperty(
      '--read-font',
      S.font === 'sans' ? 'var(--font-ui)' : S.font === 'mono' ? 'var(--font-mono)' : 'var(--font-read)'
    );
    r.style.setProperty('--read-zoom', String(S.zoom));
  }

  function bookAnnotations(bookId) {
    const b = AR.bookById(bookId) || S.books.find((x) => x.id === bookId);
    if (!b) return [];
    return AR.annotationsFor(b)
      .filter((a) => !S.deletedAnn.has(a.id))
      .concat(S.userAnn.filter((a) => a.bookId === bookId));
  }

  function annById(id) {
    for (const b of S.books) {
      const hit = bookAnnotations(b.id).find((a) => a.id === id);
      if (hit) return hit;
    }
    return null;
  }

  function pageWord(book) {
    return book && book.type === 'epub' ? '章' : '页';
  }

  function annLocation(a) {
    const b = AR.bookById(a.bookId) || S.book;
    return `第 ${a.page + 1} ${pageWord(b)}`;
  }

  function isCompact() {
    return window.innerWidth < 600;
  }

  /** 手机上不给「双页对开」。 */
  function layoutOptions() {
    return Object.keys(LAYOUT_LABEL).filter((k) => k !== 'spread' || !isCompact());
  }

  /* ================================================================ 书架 */
  function shelfBooks() {
    let list = S.books.filter((b) => {
      if (S.filter === 'reading') return b.state === 'reading';
      if (S.filter === 'new') return b.state === 'new';
      if (S.filter === 'done') return b.state === 'done';
      if (S.filter === 'cloud') return b.sync === 'cloud';
      return true;
    });
    const q = S.query.trim().toLowerCase();
    if (q) {
      list = list.filter(
        (b) => b.title.toLowerCase().includes(q) || b.author.toLowerCase().includes(q)
      );
    }
    const sorters = {
      recent: (a, b) => b.lastReadTs - a.lastReadTs,
      title: (a, b) => a.title.localeCompare(b.title, 'zh'),
      imported: (a, b) => b.added.localeCompare(a.added),
      size: (a, b) => parseFloat(b.size) - parseFloat(a.size),
    };
    return list.sort(sorters[S.sort] || sorters.recent);
  }

  function renderHero() {
    const el = $('#hero');
    const b = S.books
      .filter((x) => x.state === 'reading')
      .sort((a, c) => c.lastReadTs - a.lastReadTs)[0];
    if (!b || S.query.trim() || S.filter !== 'all') {
      el.hidden = true;
      return;
    }
    el.hidden = false;
    el.dataset.act = 'open-book';
    el.dataset.arg = b.id;
    const p = Math.round(AR.progress(b) * 100);
    el.innerHTML =
      AR.cover(b, 'sm') +
      `<div class="hero-body">
        <div class="hero-kicker">继续阅读</div>
        <div class="hero-title">${esc(b.title)}</div>
        <div class="hero-author">${esc(b.author)} · ${b.lastRead}</div>
        <div class="hero-meta"><span>${AR.stateLabel(b)}</span>
          <span class="progress"><i style="width:${p}%"></i></span><span>${p}%</span></div>
        <span class="btn primary sm hero-cta">${ic('play', 'ic-16')}继续</span>
      </div>`;
  }

  function renderChips() {
    const count = (id) =>
      id === 'all'
        ? S.books.length
        : S.books.filter((b) =>
            id === 'cloud' ? b.sync === 'cloud' : b.state === id
          ).length;
    $('#shelf-chips').innerHTML = FILTERS.map(
      (f) =>
        `<button class="chip ${S.filter === f.id ? 'is-on' : ''}" data-act="filter" data-arg="${f.id}">${f.label}<span class="count">${count(f.id)}</span></button>`
    ).join('');
  }

  function bookCell(b) {
    const p = Math.round(AR.progress(b) * 100);
    const sync =
      b.sync === 'cloud'
        ? { cls: 'cloud', icon: 'cloudDown', title: '仅云端：打开时下载原书' }
        : b.sync === 'pending'
        ? { cls: 'pending', icon: 'clock', title: '有改动待同步' }
        : null;
    return `<div class="book" role="button" tabindex="0" data-act="open-book" data-arg="${b.id}" data-book="${b.id}">
      <span class="book-cover">${AR.cover(b, 'md')}
        ${p > 0 && p < 100 ? `<span class="book-progress"><i style="width:${p}%"></i></span>` : ''}
        ${sync ? `<span class="book-sync ${sync.cls}" title="${sync.title}">${ic(sync.icon)}</span>` : ''}
        <button class="book-more" data-act="book-menu" data-arg="${b.id}" aria-label="更多">${ic('moreV')}</button>
      </span>
      <span class="book-title">${esc(b.title)}</span>
      <span class="book-meta"><span class="ext">${b.type.toUpperCase()}</span>${AR.stateLabel(b)}</span>
    </div>`;
  }

  function renderShelf() {
    renderHero();
    renderChips();
    const list = shelfBooks();
    const f = FILTERS.find((x) => x.id === S.filter);
    $('#shelf-count').innerHTML = `${f.label}<span>${list.length} 本</span>`;
    $('#shelf-sort-label').textContent = SORTS.find((s) => s.id === S.sort).label;
    const grid = $('#book-grid');
    if (!list.length) {
      grid.innerHTML = `<div class="empty" style="grid-column:1/-1">
        <div class="empty-ic">${ic('search')}</div>
        <div class="empty-title">没有匹配的书</div>
        <div class="empty-text">换个关键词，或者切换上面的筛选。</div>
      </div>`;
      return;
    }
    grid.innerHTML = list.map(bookCell).join('');
  }

  /* ================================================================ 标注标签页 */
  function allAnnotations() {
    const out = [];
    for (const b of S.books) out.push(...bookAnnotations(b.id));
    return out;
  }

  function renderNotes() {
    const q = S.notesQuery.trim().toLowerCase();
    const list = allAnnotations()
      .filter((a) => (S.notesColor === 'all' ? true : a.color === S.notesColor))
      .filter((a) => !q || a.text.toLowerCase().includes(q) || (a.note || '').toLowerCase().includes(q))
      .reverse();
    $('#notes-chips').innerHTML =
      `<button class="chip ${S.notesColor === 'all' ? 'is-on' : ''}" data-act="notes-color" data-arg="all">全部<span class="count">${allAnnotations().length}</span></button>` +
      AR.HL.map(
        (c) =>
          `<button class="chip ${S.notesColor === c ? 'is-on' : ''}" data-act="notes-color" data-arg="${c}"><span class="dot" style="background:var(--hl-${c})"></span>${AR.HL_LABEL[c]}</button>`
      ).join('');
    const el = $('#note-list');
    if (!list.length) {
      el.innerHTML = `<div class="empty"><div class="empty-ic">${ic('highlight')}</div>
        <div class="empty-title">还没有标注</div>
        <div class="empty-text">在阅读器里选中文字，点色点就能高亮；标注会汇总到这里。</div></div>`;
      return;
    }
    el.innerHTML = list
      .map((a) => {
        const b = AR.bookById(a.bookId);
        return `<div class="note-card" style="--c:var(--hl-${a.color})" data-act="open-ann" data-arg="${a.id}" role="button" tabindex="0">
          ${a.kind === 'rect' ? `<div class="note-rect">${ic('rect', 'ic-16')}矩形框选</div>` : ''}
          <div class="note-text">${esc(a.text)}</div>
          ${a.note ? `<div class="note-text" style="font-family:var(--font-ui);font-size:var(--t-13);color:var(--text-2)">${esc(a.note)}</div>` : ''}
          <div class="note-meta"><b>${esc(b ? b.title : '')}</b><span>·</span><span>${annLocation(a)}</span><span>·</span><span>${esc(a.createdAt)}</span></div>
          <div class="note-actions">
            <button class="btn ghost" data-act="ann-ask" data-arg="${a.id}">${ic('sparkle', 'ic-16')}问 AI</button>
            <button class="btn ghost" data-act="ann-note" data-arg="${a.id}">${ic('note', 'ic-16')}${a.note ? '改笔记' : '加笔记'}</button>
            <span class="spacer"></span>
            <button class="btn ghost" data-act="ann-del" data-arg="${a.id}">${ic('trash', 'ic-16')}</button>
          </div>
        </div>`;
      })
      .join('');
  }

  /* ================================================================ 对话标签页 */
  function renderChats() {
    const q = S.chatsQuery.trim().toLowerCase();
    const list = AR.conversations.filter((c) => {
      const b = AR.bookById(c.bookId);
      return !q || c.title.toLowerCase().includes(q) || (b && b.title.toLowerCase().includes(q));
    });
    const el = $('#chat-list');
    if (!list.length) {
      el.innerHTML = `<div class="empty"><div class="empty-ic">${ic('sparkle')}</div>
        <div class="empty-title">还没有对话</div>
        <div class="empty-text">打开一本书，点「对话」开始提问。</div></div>`;
      return;
    }
    el.innerHTML = list
      .map((c) => {
        const b = AR.bookById(c.bookId);
        const last = c.messages[c.messages.length - 1];
        return `<div class="chat-row" role="button" tabindex="0" data-act="open-chat" data-arg="${c.id}">
          ${b ? AR.cover(b, 'xs') : ''}
          <span class="chat-row-main">
            <span class="chat-row-title"><span>${esc(c.title)}</span><time>${esc(c.updated)}</time></span>
            <span class="chat-row-sub">${esc(b ? b.title : '')}</span>
            <span class="chat-row-prev">${esc(last ? last.text.replace(/\n+/g, ' ') : '（空）')}</span>
          </span>
        </div>`;
      })
      .join('');
  }

  /* ================================================================ 设置 */
  function row(icon, title, value, arg) {
    return `<button class="row" data-act="sub" data-arg="${arg}">
      <span class="row-ic">${ic(icon)}</span>
      <span class="row-main"><span class="row-title">${title}</span></span>
      <span class="row-value">${esc(value)}</span>${ic('forward', 'row-chev ic-16')}
    </button>`;
  }

  function group(label, rows) {
    return `<div class="set-group"><div class="group-label">${label}</div><div class="rows">${rows.join('')}</div></div>`;
  }

  function renderSettings() {
    const st = AR.settings;
    const mode = TTS_MODE.find((m) => m[0] === S.tts.mode)[1];
    $('#settings-body').innerHTML = `
      <div class="sync-card">
        <div class="sync-card-top">
          <span class="sync-card-ic">${ic('cloudCheck', 'ic-22')}</span>
          <span class="sync-card-main">
            <span class="sync-card-title">云同步已连接<span class="badge ok">${esc(st.sync.provider)}</span></span>
            <span class="sync-card-sub">上次同步 ${esc(st.sync.lastSync)} · ${S.books.length} 本书</span>
          </span>
        </div>
        <div class="sync-card-foot">
          <span class="dot ok"></span><span class="row-sub">标注、进度、设置与会话都同步</span>
          <span class="spacer"></span>
          <button class="btn sm" data-act="sync-now">${ic('sync', 'ic-16')}立即同步</button>
        </div>
      </div>
      ${group('账号与同步', [
        row('cloud', '云同步', `${st.sync.provider} · ${st.sync.root}`, 'sync'),
        row('book', '原书上传', st.sync.books ? '已开启' : '已关闭', 'sync'),
      ])}
      ${group('AI', [
        row('model', '模型与接口', st.ai.model, 'ai'),
        row('web', '联网搜索', st.ai.webSearch ? `已开启 · ${st.ai.webBackend}` : '已关闭', 'ai'),
      ])}
      ${group('朗读', [
        row('headphones', '引擎与语速', `${mode} · ${S.tts.rate}×`, 'tts'),
        row('volume', '在线语音', st.tts.online.baseUrl ? '已配置' : '未配置', 'tts'),
      ])}
      ${group('阅读', [
        row('type', '外观', `${THEME_LABEL[S.theme]} · 字号 ${Math.round(S.fontScale * 100)}%`, 'look'),
        row('layoutScroll', '翻页方式', LAYOUT_LABEL[S.layout], 'look'),
      ])}
      ${group('存储', [
        row('folder', '书库位置', '与桌面版共用', 'storage'),
        row('storage', '缓存', '128 MB', 'storage'),
      ])}
      ${group('关于', [row('info', '版本', '0.9.0 · KMP', 'about')])}
    `;
  }

  function openSub(kind) {
    S.sub = kind;
    const titles = { sync: '云同步', ai: '模型与接口', tts: '朗读', look: '阅读外观', storage: '存储', about: '关于' };
    $('#sub-title').textContent = titles[kind] || '';
    $('#subpage').classList.add('is-open');
    renderSub();
  }

  function closeSub() {
    S.sub = null;
    $('#subpage').classList.remove('is-open');
  }

  function renderSub() {
    const k = S.sub;
    const body = $('#sub-body');
    const st = AR.settings;
    if (k === 'sync') {
      body.innerHTML = `
        <div class="form-card">
          <div class="card-title">连接</div>
          <div class="card-desc">任何支持 WebDAV 的网盘都行（坚果云、Nextcloud、群晖…）。填应用密码，不要用登录密码。</div>
          <div class="field"><label class="field-label">服务器地址</label><input class="input mono" value="${esc(st.sync.endpoint)}"></div>
          <div class="field"><label class="field-label">账号</label><input class="input" value="${esc(st.sync.user)}"></div>
          <div class="field"><label class="field-label">应用密码</label><input class="input" type="password" value="••••••••••••"></div>
          <div class="field"><label class="field-label">同步目录</label><input class="input mono" value="${esc(st.sync.root)}"></div>
          <div class="row" style="padding:0;min-height:40px">
            <span class="row-main"><span class="row-title" style="font-size:var(--t-14)">同时同步原书</span><span class="row-sub">占用云盘空间；关掉后云端只放标注与进度</span></span>
            <button class="switch ${st.sync.books ? 'is-on' : ''}" data-act="sync-books" aria-label="同时同步原书"></button>
          </div>
          <button class="btn primary block" data-act="sync-now">${ic('sync', 'ic-18')}开始同步</button>
          <div id="sync-result"></div>
        </div>
        <div class="form-card">
          <div class="card-title">同步内容</div>
          <div class="rows" style="border:0">
            ${row('highlight', '标注与笔记', '12 本 · 148 条', 'sync')}
            ${row('bookOpen', '阅读进度', '12 本', 'sync')}
            ${row('sliders', '应用设置', '26 项', 'sync')}
            ${row('chat', '对话记录', '4 段', 'sync')}
          </div>
        </div>`;
    } else if (k === 'ai') {
      const presets = [
        ['openai', 'OpenAI', 'api.openai.com'],
        ['anthropic', 'Anthropic', 'api.anthropic.com'],
        ['deepseek', 'DeepSeek', 'api.deepseek.com'],
        ['local', '本机 / 自建', 'Ollama、vLLM…'],
      ];
      body.innerHTML = `
        <div class="form-card">
          <div class="card-title">提供商</div>
          <div class="preset-grid">${presets
            .map(
              ([id, name, host]) =>
                `<button class="preset ${st.ai.preset === id ? 'is-on' : ''}" data-act="ai-preset" data-arg="${id}"><b>${name}</b><span>${host}</span></button>`
            )
            .join('')}</div>
          <div class="field"><label class="field-label">接口地址（填到 /v1 为止）</label><input class="input mono" id="ai-url" value="${esc(st.ai.baseUrl)}"></div>
          <div class="field"><label class="field-label">模型</label><input class="input mono" id="ai-model" value="${esc(st.ai.model)}"></div>
          <div class="field"><label class="field-label">API Key</label>
            <div class="input-wrap"><input class="input" type="password" value="sk-••••••••••••••••"><span class="badge ok" style="position:absolute;right:10px">${ic('lock')}钥匙串</span></div>
            <div class="field-hint">Key 存系统钥匙串，不写进 settings.json。</div>
          </div>
          <div style="display:flex;gap:8px">
            <button class="btn block" data-act="ai-test">${ic('bolt', 'ic-16')}测试连接</button>
            <button class="btn primary block" data-act="ai-save">保存</button>
          </div>
          <div id="ai-result"></div>
        </div>
        <div class="form-card">
          <div class="card-title">联网搜索</div>
          <div class="row" style="padding:0;min-height:40px">
            <span class="row-main"><span class="row-title" style="font-size:var(--t-14)">允许模型调用 web_search</span></span>
            <button class="switch ${st.ai.webSearch ? 'is-on' : ''}" data-act="ai-web" aria-label="联网搜索"></button>
          </div>
          <div class="field"><label class="field-label">搜索后端</label><input class="input mono" value="${esc(st.ai.webBackend)}"></div>
        </div>`;
    } else if (k === 'tts') {
      body.innerHTML = `
        <div class="form-card">
          <div class="card-title">语速</div>
          <div class="rate-chips">${[0.7, 0.85, 1, 1.15, 1.3, 1.6, 2]
            .map(
              (v) =>
                `<button class="chip ${Math.abs(S.tts.rate - v) < 0.01 ? 'is-on' : ''}" data-act="tts-rate" data-arg="${v}">${v}×</button>`
            )
            .join('')}</div>
          <div class="card-desc">朗读用这台设备自带的语音，不需要下载模型；能离线读，也不需要 API Key。</div>
        </div>
        <div class="form-card">
          <div class="card-title">引擎策略</div>
          ${TTS_MODE.map(
            ([id, label]) =>
              `<button class="radio-row ${S.tts.mode === id ? 'is-on' : ''}" data-act="tts-mode" data-arg="${id}">
                <span class="radio-dot"></span>
                <span class="row-main"><span class="row-title" style="font-size:var(--t-14)">${label}</span>
                <span class="row-sub">${id === 'auto' ? '先试在线，失败回退本机' : id === 'online' ? '优先在线语音' : id === 'local' ? '优先本机语音' : id === 'onlyLocal' ? '只用本机语音' : '只用在线语音（未配置时会报错）'}</span></span>
              </button>`
          ).join('')}
          <div class="player-engine">${ic('volume', 'ic-16')}<span>现在会出声：<b>${esc(S.tts.engine)}</b></span></div>
        </div>
        <div class="form-card">
          <div class="card-title">在线语音（OpenAI 兼容 /audio/speech）</div>
          <div class="card-desc">填了地址与 Key 就会在「自动 / 在线优先」里使用；音频按内容缓存，重复读同一页不再请求。</div>
          <div class="field"><label class="field-label">接口地址（含 /v1）</label><input class="input mono" placeholder="https://api.openai.com/v1"></div>
          <div class="field"><label class="field-label">模型</label><input class="input mono" value="tts-1"></div>
          <div class="field"><label class="field-label">音色</label><input class="input" value="alloy"></div>
          <button class="btn primary block" data-act="ai-save">保存在线语音设置</button>
        </div>`;
    } else if (k === 'look') {
      body.innerHTML = `<div class="display-body" style="padding:0">${displayHTML()}</div>`;
    } else if (k === 'storage') {
      body.innerHTML = `
        <div class="form-card">
          <div class="card-title">书库</div>
          <div class="card-desc">和桌面版共用同一份书库，导入的书、标注、进度与对话都在里面。</div>
          <div class="field"><label class="field-label">位置</label><input class="input mono" readonly value="~/Library/Application Support/AgentReader/library"></div>
          <div class="rows" style="border:0">${row('book', '藏书', `${S.books.length} 本 · 96 MB`, 'storage')}</div>
        </div>
        <div class="form-card">
          <div class="card-title">缓存</div>
          <div class="card-desc">封面、朗读音频与渲染缓存。清掉不会丢数据。</div>
          <button class="btn block" data-act="clear-cache">${ic('trash', 'ic-16')}清除缓存（128 MB）</button>
        </div>`;
    } else if (k === 'about') {
      body.innerHTML = `
        <div class="form-card">
          <div class="card-title">AgentReader</div>
          <div class="card-desc">桌面端 AI 文档阅读工具的 Kotlin Multiplatform 版本。</div>
          <div class="rows" style="border:0">
            ${row('info', '版本', '0.9.0 (KMP)', 'about')}
            ${row('cloud', '检查更新', '已是最新', 'about')}
            ${row('shield', '开源许可', 'Apache 2.0', 'about')}
          </div>
        </div>`;
    }
  }

  /* ================================================================ 阅读器 */
  function openBook(id) {
    const b = AR.bookById(id) || S.books.find((x) => x.id === id);
    if (!b) return;
    S.book = b;
    S.page = Math.min(b.page || 0, AR.content(b).length - 1);
    S.chrome = true;
    S.panel = null;
    S.rect = false;
    S.search = { q: '', hits: [], idx: 0, open: false };
    S.chat.conv = null;
    S.chat.quote = null;
    S.chat.draft = '';
    stopTts(true);
    closeSub();
    closeSheet();
    const r = $('#reader');
    r.dataset.type = b.type;
    $('#pager').innerHTML = AR.renderBook(b);
    $('#r-searchbar').hidden = true;
    $('#r-top').style.visibility = '';
    $('#panel').classList.remove('is-open');
    $('#scrim').classList.remove('is-on');
    $('#rect-layer').hidden = true;
    $('#rect-hint').hidden = true;
    applyAppearance();
    layoutPager();
    renderRectAnnotations();
    renderReaderChrome();
    r.classList.add('is-open');
    if (b.sync === 'cloud') {
      setTimeout(() => toast('云端书籍：正在下载原书…', 'cloudDown'), 350);
      b.sync = 'synced';
    }
  }

  function closeReader() {
    stopTts(true);
    closePanel();
    $('#reader').classList.remove('is-open');
    S.book = null;
    renderShelf();
  }

  function renderReaderChrome() {
    const b = S.book;
    if (!b) return;
    const pages = AR.content(b);
    // 双页对开时，左页才是这一屏的「当前页」
    const cur = S.layout === 'spread' ? Math.floor(S.page / 2) * 2 : S.page;
    const p = pages[cur];
    $('#r-title').textContent = b.title;
    $('#r-sub').textContent = [p.kicker, p.title].filter(Boolean).join(' · ');
    $('#scrub-cur').textContent = cur + 1;
    $('#scrub-total').textContent = pages.length;
    const pct = pages.length > 1 ? cur / (pages.length - 1) : 1;
    $('#scrub-fill').style.width = pct * 100 + '%';
    $('#scrub-thumb').style.left = pct * 100 + '%';
    $('#scrub-ticks').innerHTML = pages
      .map((_, i) => (i > 0 ? `<i style="left:${(i / (pages.length - 1)) * 100}%"></i>` : ''))
      .join('');
    $$('.tool').forEach((t) => {
      const k = t.dataset.tool;
      t.classList.toggle('is-on', k === S.panel || (k === 'tts' && S.tts.state !== 'idle'));
    });
    $('#reader').classList.toggle('is-immersive', !S.chrome);
  }

  function setChrome(v) {
    S.chrome = v;
    renderReaderChrome();
  }

  function applyPageTransform() {
    const per = S.layout === 'spread' ? 2 : 1;
    const idx = Math.floor(S.page / per) * per;
    $('#pager').style.transform = `translateX(-${(idx / per) * 100}%)`;
  }

  function layoutPager() {
    const pager = $('#pager');
    const stage = $('#r-stage');
    pager.className = 'pager is-' + S.layout;
    stage.classList.toggle('is-continuous', S.layout === 'continuous');
    if (S.layout === 'continuous') {
      pager.style.transform = '';
      const el = $$('.page', pager)[S.page];
      if (el) stage.scrollTop = el.offsetTop;
    } else {
      applyPageTransform();
    }
  }

  function goto(i, opts = {}) {
    if (!S.book) return;
    const pages = AR.content(S.book).length;
    const next = Math.max(0, Math.min(pages - 1, i));
    const changed = next !== S.page;
    S.page = next;
    S.book.page = next;
    if (changed || opts.force) {
      if (S.layout === 'continuous') {
        const el = $$('.page', $('#pager'))[next];
        if (el) $('#r-stage').scrollTo({ top: el.offsetTop, behavior: opts.instant ? 'auto' : 'smooth' });
      } else {
        applyPageTransform();
        $$('.page', $('#pager')).forEach((p) => (p.scrollTop = 0));
      }
      clearSearchMarks();
      renderRectAnnotations();
    }
    renderReaderChrome();
    if (S.panel === 'toc') renderPanel();
    if (S.tts.state === 'playing') {
      S.tts.i = 0;
      markSpeaking();
      scheduleTts();
      renderTts();
    }
  }

  /* 页面手势：左右拖翻页，点一下收起/展开工具栏 */
  let ptr = null;
  const stage = $('#r-stage');
  stage.addEventListener('pointerdown', (e) => {
    if (S.rect || e.button) return;
    if (e.target.closest('.sel-bar, .rect-hint, .rect-layer')) return;
    ptr = { x: e.clientX, y: e.clientY, t: Date.now() };
  });
  stage.addEventListener('pointerup', (e) => {
    if (!ptr) return;
    const dx = e.clientX - ptr.x;
    const dy = e.clientY - ptr.y;
    const dt = Date.now() - ptr.t;
    ptr = null;
    if (Math.hypot(dx, dy) < 8 && dt < 450) {
      onStageTap(e);
      return;
    }
    if (S.layout === 'continuous') return;
    if (Math.abs(dx) > 56 && Math.abs(dx) > Math.abs(dy) * 1.4) goto(S.page + (dx < 0 ? 1 : -1));
  });
  stage.addEventListener('pointercancel', () => (ptr = null));

  function onStageTap(e) {
    const sel = window.getSelection();
    if (sel && !sel.isCollapsed) return;
    const hl = e.target.closest('.hl');
    if (hl) {
      setChrome(true);
      openPanel('notes', { flash: hl.dataset.aid, force: true });
      return;
    }
    setChrome(!S.chrome);
  }

  stage.addEventListener('scroll', () => {
    if (!S.book || S.layout !== 'continuous') return;
    const pages = $$('.page', $('#pager'));
    let cur = 0;
    for (let i = 0; i < pages.length; i++) if (pages[i].offsetTop <= stage.scrollTop + 140) cur = i;
    if (cur !== S.page) {
      S.page = cur;
      S.book.page = cur;
      renderReaderChrome();
    }
  });

  /* 进度条拖动 */
  const track = $('#scrub-track');
  function scrubAt(clientX) {
    const r = track.getBoundingClientRect();
    const pct = Math.max(0, Math.min(1, (clientX - r.left) / r.width));
    const n = AR.content(S.book).length;
    goto(Math.round(pct * (n - 1)));
    const bubble = $('#scrub-bubble');
    if (bubble) {
      bubble.style.left = pct * 100 + '%';
      const p = AR.content(S.book)[S.page];
      bubble.textContent = `${S.page + 1} · ${p.title || ''}`;
    }
  }
  track.addEventListener('pointerdown', (e) => {
    if (!S.book) return;
    track.setPointerCapture(e.pointerId);
    track.classList.add('is-drag');
    track.insertAdjacentHTML('beforeend', '<span class="scrub-bubble" id="scrub-bubble"></span>');
    scrubAt(e.clientX);
  });
  track.addEventListener('pointermove', (e) => {
    if (track.classList.contains('is-drag')) scrubAt(e.clientX);
  });
  const endScrub = () => {
    track.classList.remove('is-drag');
    const b = $('#scrub-bubble');
    if (b) b.remove();
  };
  track.addEventListener('pointerup', endScrub);
  track.addEventListener('pointercancel', endScrub);

  /* ================================================================ 面板 */
  const PANEL_TITLE = { toc: '目录', notes: '标注', display: '显示', chat: 'AI 对话', search: '搜索结果' };

  function openPanel(kind, opts = {}) {
    if (!S.book) return;
    if (S.panel === kind && !opts.force) {
      closePanel();
      return;
    }
    S.panel = kind;
    const panel = $('#panel');
    panel.dataset.kind = kind;
    panel.classList.add('is-open');
    panel.classList.toggle('is-full', kind === 'chat' && S.panelFull);
    $('#scrim').classList.add('is-on');
    renderPanel(opts);
    renderReaderChrome();
  }

  function closePanel() {
    if (!S.panel) return;
    S.panel = null;
    $('#panel').classList.remove('is-open');
    $('#scrim').classList.remove('is-on');
    renderReaderChrome();
  }

  function renderPanel(opts = {}) {
    const kind = S.panel;
    if (!kind || !S.book) return;
    $('#panel-title').textContent = PANEL_TITLE[kind];
    $$('#panel-tabs button').forEach((b) => b.classList.toggle('is-on', b.dataset.kind === kind));
    $('#panel-actions').innerHTML = '';
    $('#panel-foot').innerHTML = '';
    const body = $('#panel-body');
    body.className = 'panel-body';
    body.scrollTop = 0;
    if (kind === 'toc') renderTocPanel(body);
    else if (kind === 'notes') renderNotesPanel(body, opts);
    else if (kind === 'display') renderDisplayPanel(body);
    else if (kind === 'chat') renderChatPanel(body);
    else if (kind === 'search') renderSearchPanel(body);
  }

  /* 目录 */
  function currentOutline(entries) {
    let cur = null;
    for (const e of entries) if (e.depth === 0 && e.page <= S.page) cur = e;
    return cur;
  }

  function renderTocPanel(body) {
    const entries = AR.toc(S.book);
    body.innerHTML = `
      <div class="toc-search"><div class="input-wrap">${ic('search')}<input class="input" id="toc-q" placeholder="筛选目录" autocomplete="off"></div></div>
      <div class="toc-list" id="toc-list"></div>`;
    const draw = (q) => {
      const cur = currentOutline(entries);
      const list = entries.filter(
        (e) => !q || e.title.toLowerCase().includes(q) || (e.kicker || '').toLowerCase().includes(q)
      );
      $('#toc-list').innerHTML = list.length
        ? list
            .map(
              (e) => `<button class="toc-item d${e.depth} ${e === cur ? 'is-current' : ''}" data-act="toc-go" data-arg="${e.page}">
                <span class="toc-idx">${esc(e.kicker || '')}</span><span class="toc-title">${esc(e.title)}</span>
              </button>`
            )
            .join('')
        : `<div class="empty"><div class="empty-text">没有匹配的目录项</div></div>`;
    };
    draw('');
    $('#toc-q').addEventListener('input', (e) => draw(e.target.value.trim().toLowerCase()));
  }

  /* 标注 */
  function renderNotesPanel(body, opts = {}) {
    const list = bookAnnotations(S.book.id);
    if (!list.length) {
      body.innerHTML = `<div class="empty"><div class="empty-ic">${ic('highlight')}</div>
        <div class="empty-title">这本书还没有标注</div>
        <div class="empty-text">选中文字，点工具条上的色点；或者用「框选」圈一块图。</div></div>`;
      return;
    }
    body.innerHTML = list
      .map(
        (a) => `<div class="p-note" data-aid="${a.id}" style="--c:var(--hl-${a.color})">
          <div class="p-note-text" data-act="ann-go" data-arg="${a.id}">${a.kind === 'rect' ? '<span class="note-rect">' + ic('rect', 'ic-16') + '矩形框选</span>' : esc(a.text)}</div>
          ${a.note ? `<div class="p-note-text" style="font-family:var(--font-ui);font-size:var(--t-13);color:var(--text-2)">${esc(a.note)}</div>` : ''}
          <div class="p-note-meta"><span>${annLocation(a)}</span><span>·</span><span>${esc(a.createdAt)}</span><span class="spacer"></span>
            <button class="act" data-act="ann-ask" data-arg="${a.id}">问 AI</button>
            <button class="act" data-act="ann-note" data-arg="${a.id}">笔记</button>
            <button class="act danger" data-act="ann-del" data-arg="${a.id}">删除</button>
          </div>
        </div>`
      )
      .join('');
    if (opts.flash) {
      const el = body.querySelector(`[data-aid="${opts.flash}"]`);
      if (el) {
        el.classList.add('is-flash');
        el.scrollIntoView({ block: 'center' });
      }
    }
  }

  /* 显示 */
  function themeSwatch(t) {
    const page = { light: '#ffffff', sepia: '#f4ecd8', dark: '#111214' }[t];
    const ink = { light: '#1c1b19', sepia: '#3a3124', dark: '#d6d6d6' }[t];
    return `<button class="theme-swatch ${S.theme === t ? 'is-on' : ''}" data-act="theme" data-arg="${t}">
      <span class="theme-page" style="background:${page};color:${ink}"><i></i><i></i><i></i></span>${THEME_LABEL[t]}</button>`;
  }

  function displayHTML() {
    const reflow = S.book ? S.book.type === 'epub' : true;
    return `
      <div class="d-group"><div class="d-label">页面主题</div>
        <div class="theme-row">${['light', 'sepia', 'dark'].map(themeSwatch).join('')}</div>
        <div class="d-note">工具栏、面板与导航会跟着页面一起换色，不会出现「白纸配深色外壳」。</div>
      </div>
      ${
        reflow
          ? `
      <div class="d-group"><div class="d-label">字号 <span>${Math.round(S.fontScale * 100)}%</span></div>
        <div class="stepper">
          <button class="btn" data-act="font" data-arg="-1">A−</button>
          <span class="val">${Math.round(S.fontScale * 100)}%</span>
          <button class="btn" data-act="font" data-arg="1">A+</button>
          <button class="btn ghost" data-act="font" data-arg="0">默认</button>
        </div>
      </div>
      <div class="d-group"><div class="d-label">行距</div>
        <div class="opt-row">${[1.4, 1.6, 1.8, 2.0]
          .map(
            (v) =>
              `<button class="chip ${Math.abs(S.lineHeight - v) < 0.01 ? 'is-on' : ''}" data-act="lh" data-arg="${v}">${v}×</button>`
          )
          .join('')}</div>
      </div>
      <div class="d-group"><div class="d-label">字体</div>
        <div class="opt-row">${Object.keys(FONT_LABEL)
          .map(
            (k) =>
              `<button class="chip ${S.font === k ? 'is-on' : ''}" data-act="font-family" data-arg="${k}">${FONT_LABEL[k]}</button>`
          )
          .join('')}</div>
      </div>`
          : `
      <div class="d-group"><div class="d-label">缩放 <span>${Math.round(S.zoom * 100)}%</span></div>
        <div class="stepper">
          <button class="btn" data-act="zoom" data-arg="-1">${ic('zoomOut', 'ic-18')}</button>
          <span class="val">${Math.round(S.zoom * 100)}%</span>
          <button class="btn" data-act="zoom" data-arg="1">${ic('zoomIn', 'ic-18')}</button>
          <button class="btn ghost" data-act="zoom" data-arg="0">100%</button>
        </div>
        <div class="d-note">PDF 的字号是页面的一部分，改不了；这里缩放整页。双指捏合与双击同样有效。</div>
      </div>`
      }
      <div class="d-group"><div class="d-label">翻页方式</div>
        <div class="opt-row">${layoutOptions()
          .map(
            (k) =>
              `<button class="chip ${S.layout === k ? 'is-on' : ''}" data-act="layout" data-arg="${k}">${LAYOUT_LABEL[k]}</button>`
          )
          .join('')}</div>
        ${isCompact() ? '<div class="d-note">双页对开只在平板与桌面上提供：手机上两页并排会小到读不了。</div>' : ''}
      </div>
      <div class="d-group"><div class="d-label">亮度</div>
        <input class="range" type="range" min="40" max="100" value="100" id="brightness" aria-label="亮度">
      </div>`;
  }

  function renderDisplayPanel(body) {
    body.innerHTML = `<div class="display-body">${displayHTML()}</div>`;
    const br = $('#brightness');
    if (br) {
      br.addEventListener('input', () => {
        $('#app').style.filter = `brightness(${br.value}%)`;
      });
    }
  }

  /* ================================================================ 对话 */
  function currentConv() {
    if (!S.book) return null;
    if (!S.chat.conv || S.chat.conv.bookId !== S.book.id) {
      S.chat.conv = AR.conversations.find((c) => c.bookId === S.book.id) || null;
    }
    return S.chat.conv;
  }

  function toolChip(t) {
    const running = t.state === 'running';
    return `<span class="tool-chip ${running ? 'is-running' : ''}">${ic(running ? 'sync' : 'check')}${esc(t.name)}<span class="arg">${esc(t.arg || '')}</span></span>`;
  }

  function msgHTML(m) {
    if (m.role === 'user') {
      return `<div class="msg user">
        ${m.quote ? `<div class="msg-quote"><small>引用 · ${m.quotePage ? `第 ${m.quotePage} 页` : '选中'}</small>${esc(m.quote)}</div>` : ''}
        <div class="msg-bubble">${esc(m.text)}</div>
      </div>`;
    }
    return `<div class="msg ai">
      <div class="msg-role">${ic('sparkleFill')}AI</div>
      ${m.tools && m.tools.length ? `<div class="msg-tools">${m.tools.map(toolChip).join('')}</div>` : ''}
      <div class="msg-bubble"><div class="md">${AR.md(m.text)}</div></div>
      ${
        m.cites && m.cites.length
          ? `<div class="msg-cites">${m.cites
              .map(
                (c) =>
                  `<button class="cite-chip" data-act="cite" data-arg="${c.page}">${ic('page')}${esc(c.label)}</button>`
              )
              .join('')}</div>`
          : ''
      }
    </div>`;
  }

  function streamHTML() {
    const tools = S.chat.tools.length
      ? S.chat.tools.map((t) => toolChip({ ...t, state: 'running' })).join('')
      : `<span class="tool-chip is-running">${ic('sync')}思考中…</span>`;
    return `<div class="msg ai" id="stream">
      <div class="msg-role">${ic('sparkleFill')}AI</div>
      <div class="msg-tools">${tools}</div>
      <div class="msg-bubble"><div class="md">${S.chat.text ? AR.md(S.chat.text) : ''}<span class="stream-caret"></span></div></div>
    </div>`;
  }

  function chatEmptyHTML() {
    return `<div class="chat-empty">
      <div class="chat-empty-title">${ic('sparkle')}问点什么</div>
      <div class="chat-suggest">
        ${['总结这一章', '解释我选中的这段', '作者的核心论点是什么', '把这一章和上一章对照']
          .map((s) => `<button class="suggest" data-act="chat-suggest" data-arg="${esc(s)}">${s}</button>`)
          .join('')}
      </div>
    </div>`;
  }

  function chatFootHTML() {
    const c = S.chat.ctx;
    const word = pageWord(S.book);
    return `<div class="chat-foot">
      <div class="chat-ctx">
        <button class="ctx-chip ${c.page ? 'is-on' : ''}" data-act="ctx" data-arg="page">${ic('page')}第 ${S.page + 1} ${word}</button>
        <button class="ctx-chip ${c.chapter ? 'is-on' : ''}" data-act="ctx" data-arg="chapter">${ic('bookOpen')}本${word}</button>
        <button class="ctx-chip ${c.all ? 'is-on' : ''}" data-act="ctx" data-arg="all">${ic('layers')}全书检索</button>
        ${S.chat.quote ? '' : `<button class="ctx-chip" data-act="ctx" data-arg="sel">${ic('quote')}引用选中</button>`}
      </div>
      ${S.chat.quote ? `<div class="chat-quote"><span class="txt">${esc(S.chat.quote)}</span><button class="icon-btn" data-act="quote-clear" aria-label="去掉引用">${ic('close')}</button></div>` : ''}
      <div class="mentions" id="mentions" hidden></div>
      <div class="chat-row2">
        <textarea class="chat-input" id="chat-input" rows="1" placeholder="问这本书…（@ 引用）">${esc(S.chat.draft)}</textarea>
        <button class="chat-send ${S.chat.streaming ? 'is-stop' : ''}" id="chat-send" data-act="${S.chat.streaming ? 'chat-stop' : 'chat-send'}" ${!S.chat.streaming && !S.chat.draft.trim() ? 'disabled' : ''} aria-label="${S.chat.streaming ? '停止' : '发送'}">${ic(S.chat.streaming ? 'stop' : 'arrowUp')}</button>
      </div>
    </div>`;
  }

  function renderChatPanel(body) {
    const conv = currentConv();
    const msgs = conv ? conv.messages : [];
    body.innerHTML = `<div class="chat-body">${msgs.length ? msgs.map(msgHTML).join('') : chatEmptyHTML()}${
      S.chat.streaming ? streamHTML() : ''
    }</div>`;
    $('#panel-foot').innerHTML = chatFootHTML();
    $('#panel-actions').innerHTML = `
      <button class="icon-btn" data-act="chat-new" aria-label="新建对话">${ic('plus')}</button>
      <button class="icon-btn" data-act="sheet" data-arg="chat-menu" aria-label="更多">${ic('more')}</button>
      <button class="icon-btn" data-act="panel-full" aria-label="${S.panelFull ? '收起' : '展开'}">${ic(S.panelFull ? 'collapse' : 'expand')}</button>`;
    bindChatInput();
    body.scrollTop = body.scrollHeight;
  }

  function mentionItems(q) {
    const items = [];
    AR.toc(S.book)
      .filter((e) => e.depth === 0)
      .forEach((e) => items.push({ icon: 'bookOpen', label: `第 ${e.page + 1} 章 · ${e.title}`, token: `@第${e.page + 1}章 ` }));
    AR.content(S.book).forEach((_, i) =>
      items.push({ icon: 'page', label: `第 ${i + 1} ${pageWord(S.book)}`, token: `@第${i + 1}${pageWord(S.book)} ` })
    );
    bookAnnotations(S.book.id).forEach((a) =>
      items.push({ icon: 'highlight', label: `标注 · ${a.text.slice(0, 16)}…`, token: `@标注${a.id} ` })
    );
    return q ? items.filter((i) => i.label.toLowerCase().includes(q.toLowerCase())) : items;
  }

  function bindChatInput() {
    const input = $('#chat-input');
    if (!input) return;
    const grow = () => {
      input.style.height = 'auto';
      input.style.height = Math.min(110, input.scrollHeight) + 'px';
    };
    const sync = () => {
      S.chat.draft = input.value;
      const btn = $('#chat-send');
      if (btn && !S.chat.streaming) btn.disabled = !input.value.trim();
      const m = /@([^@\s]{0,16})$/.exec(input.value);
      const box = $('#mentions');
      if (!box) return;
      if (!m) {
        box.hidden = true;
        box.innerHTML = '';
        return;
      }
      const items = mentionItems(m[1]);
      box.hidden = !items.length;
      box.innerHTML = items
        .map(
          (it) =>
            `<button class="mention" data-act="mention" data-arg="${esc(it.token)}">${ic(it.icon)}${esc(it.label)}</button>`
        )
        .join('');
      box._range = m;
    };
    input.addEventListener('input', () => {
      grow();
      sync();
    });
    input.addEventListener('keydown', (e) => {
      if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
        e.preventDefault();
        sendChat();
      }
    });
    grow();
    sync();
  }

  function focusChatInput() {
    const input = $('#chat-input');
    if (input) setTimeout(() => input.focus(), 60);
  }

  function scrollChatBottom() {
    const body = $('#panel-body');
    if (body) body.scrollTop = body.scrollHeight;
  }

  function sendChat(prefill) {
    const input = $('#chat-input');
    const text = (prefill != null ? prefill : input ? input.value : '').trim();
    if (!text || S.chat.streaming || !S.book) return;
    let conv = currentConv();
    if (!conv) {
      conv = { id: 'c' + Date.now().toString(36), bookId: S.book.id, title: text.slice(0, 16), updated: '刚刚', messages: [] };
      AR.conversations.unshift(conv);
      S.chat.conv = conv;
    }
    conv.messages.push({
      role: 'user',
      text,
      quote: S.chat.quote || undefined,
      quotePage: S.chat.quote ? S.page + 1 : undefined,
    });
    conv.updated = '刚刚';
    S.chat.quote = null;
    S.chat.draft = '';
    S.chat.streaming = true;
    S.chat.text = '';
    S.chat.tools = [];
    if (S.panel !== 'chat') openPanel('chat', { force: true });
    else renderChatPanel($('#panel-body'));
    focusChatInput();
    const reply = AR.replies[S.chat.replyIdx++ % AR.replies.length];
    streamReply(reply, conv);
  }

  function streamReply(reply, conv) {
    const done = (stopped) => {
      conv.messages.push({
        role: 'assistant',
        text: S.chat.text + (stopped ? '\n\n*（已停止）*' : ''),
        tools: reply.tools,
        cites: reply.cites,
      });
      conv.updated = '刚刚';
      S.chat.streaming = false;
      S.chat.text = '';
      S.chat.tools = [];
      S.chat.stop = null;
      if (S.panel === 'chat') renderChatPanel($('#panel-body'));
      if (S.tab === 'chats') renderChats();
    };
    setTimeout(() => {
      S.chat.tools = reply.tools.map((t) => ({ ...t }));
      if (S.panel === 'chat') {
        renderChatPanel($('#panel-body'));
        focusChatInput();
      }
      let i = 0;
      const iv = setInterval(() => {
        i += 6;
        S.chat.text = reply.text.slice(0, i);
        const el = $('#stream .md');
        if (el) {
          el.innerHTML = AR.md(S.chat.text) + '<span class="stream-caret"></span>';
          scrollChatBottom();
        }
        if (i >= reply.text.length) {
          clearInterval(iv);
          setTimeout(() => done(false), 420);
        }
      }, 26);
      S.chat.stop = () => {
        clearInterval(iv);
        done(true);
      };
    }, 560);
  }

  /* ================================================================ 朗读 */
  function sentBase(book, page) {
    let n = 0;
    for (let i = 0; i < page; i++) n += AR.pageSentences(book, i).length;
    return n;
  }

  function ttsList() {
    return S.book ? AR.pageSentences(S.book, S.page) : [];
  }

  function markSpeaking() {
    $$('.sent.is-speaking').forEach((e) => e.classList.remove('is-speaking'));
    if (!S.book || S.tts.state === 'idle') return;
    const el = $(`.sent[data-si="${sentBase(S.book, S.page) + S.tts.i}"]`);
    if (el) {
      el.classList.add('is-speaking');
      el.scrollIntoView({ block: 'center', behavior: 'smooth' });
      stage.scrollLeft = 0;
    }
  }

  function scheduleTts() {
    clearTimeout(S.tts.timer);
    if (S.tts.state !== 'playing') return;
    const list = ttsList();
    const cur = list[S.tts.i] || '';
    const ms = Math.max(1100, cur.length * 105) / S.tts.rate;
    S.tts.timer = setTimeout(() => nextSentence(), ms);
  }

  function startTts(from) {
    if (!S.book) return;
    S.tts.state = 'playing';
    const list = ttsList();
    S.tts.i = from != null ? Math.max(0, Math.min(list.length - 1, from)) : S.tts.i >= list.length ? 0 : S.tts.i;
    setChrome(true);
    markSpeaking();
    scheduleTts();
    renderTts();
  }

  function pauseTts() {
    clearTimeout(S.tts.timer);
    S.tts.state = 'paused';
    renderTts();
  }

  function stopTts(silent) {
    clearTimeout(S.tts.timer);
    S.tts.state = 'idle';
    S.tts.i = 0;
    $$('.sent.is-speaking').forEach((e) => e.classList.remove('is-speaking'));
    renderTts();
    if (!silent) toast('已停止朗读', 'stop');
  }

  function nextSentence() {
    const list = ttsList();
    if (S.tts.i + 1 < list.length) {
      S.tts.i++;
    } else if (S.page + 1 < AR.content(S.book).length) {
      goto(S.page + 1);
      S.tts.i = 0;
    } else {
      stopTts(true);
      toast('这一本读完了', 'check');
      return;
    }
    markSpeaking();
    scheduleTts();
    renderTts();
  }

  function prevSentence() {
    if (S.tts.i > 0) {
      S.tts.i--;
    } else if (S.page > 0) {
      goto(S.page - 1);
      S.tts.i = Math.max(0, ttsList().length - 1);
    }
    markSpeaking();
    scheduleTts();
    renderTts();
  }

  function renderTts() {
    const mini = $('#mini');
    const active = S.tts.state !== 'idle';
    mini.hidden = !active;
    mini.classList.toggle('is-paused', S.tts.state === 'paused');
    if (active) {
      const list = ttsList();
      $('#mini-title').textContent = `朗读 ${S.tts.i + 1}/${list.length} · ${S.tts.engine.split(' · ')[0]}`;
      $('#mini-sent').textContent = list[S.tts.i] || '';
      $('#mini-play').innerHTML = ic(S.tts.state === 'paused' ? 'play' : 'pause', 'ic-18');
    }
    renderReaderChrome();
    if (S.sheet === 'player' && S.book) renderSheet();
  }

  function renderPlayerSheet() {
    const b = S.book;
    const list = ttsList();
    $('#sheet-title').textContent = '朗读';
    $('#sheet-body').innerHTML = `
      <div class="player">
        <div class="player-top">${AR.cover(b, 'sm')}<div><div class="player-title">${esc(b.title)}</div>
          <div class="player-sub">${esc(b.author)} · ${AR.stateLabel(b)}</div></div></div>
        <div class="player-sent">${esc(list[S.tts.i] || '…')}</div>
        <div class="player-prog"><span>${list.length ? S.tts.i + 1 : 0}</span>
          <span class="progress"><i style="width:${list.length ? ((S.tts.i + 1) / list.length) * 100 : 0}%"></i></span>
          <span>${list.length}</span></div>
        <div class="player-ctl">
          <button class="icon-btn" data-act="tts-restart" aria-label="从头读">${ic('sync')}</button>
          <button class="icon-btn" data-act="tts-prev" aria-label="上一句">${ic('prev', 'ic-22')}</button>
          <button class="icon-btn play" data-act="tts-toggle" aria-label="播放或暂停">${ic(S.tts.state === 'paused' ? 'play' : 'pause')}</button>
          <button class="icon-btn" data-act="tts-next" aria-label="下一句">${ic('next', 'ic-22')}</button>
          <button class="icon-btn" data-act="tts-stop" aria-label="停止">${ic('stop')}</button>
        </div>
        <div class="d-group"><div class="d-label">语速 <span>${S.tts.rate}×</span></div>
          <div class="rate-chips">${[0.7, 0.85, 1, 1.15, 1.3, 1.6, 2]
            .map(
              (v) =>
                `<button class="chip ${Math.abs(S.tts.rate - v) < 0.01 ? 'is-on' : ''}" data-act="tts-rate" data-arg="${v}">${v}×</button>`
            )
            .join('')}</div>
        </div>
        <div class="d-group"><div class="d-label">引擎策略</div>
          <div class="opt-row">${TTS_MODE.map(
            ([id, label]) =>
              `<button class="chip ${S.tts.mode === id ? 'is-on' : ''}" data-act="tts-mode" data-arg="${id}">${label}</button>`
          ).join('')}</div>
        </div>
        <div class="player-engine">${ic('volume', 'ic-16')}<span>正在出声：<b>${esc(S.tts.engine)}</b></span></div>
      </div>`;
  }

  /* ================================================================ 选中 / 高亮 / 框选 */
  function paintSelDots() {
    $('#sel-dots').innerHTML = AR.HL.map(
      (c) =>
        `<button class="sel-dot ${c === S.annColor ? 'is-on' : ''}" style="--c:var(--hl-${c})" data-act="sel-hl" data-arg="${c}" aria-label="高亮（${AR.HL_LABEL[c]}）"></button>`
    ).join('');
  }

  function updateSelection() {
    const bar = $('#sel-bar');
    const sel = window.getSelection();
    if (!S.book || !sel || sel.isCollapsed || !sel.rangeCount) {
      bar.hidden = true;
      return;
    }
    const range = sel.getRangeAt(0);
    const node = range.commonAncestorContainer;
    const page = (node.nodeType === 1 ? node : node.parentElement).closest('.page');
    if (!page || !$('#reader').contains(page)) {
      bar.hidden = true;
      return;
    }
    const rect = range.getBoundingClientRect();
    const host = stage.getBoundingClientRect();
    if (!rect.width && !rect.height) {
      bar.hidden = true;
      return;
    }
    bar.hidden = false;
    paintSelDots();
    const bw = bar.offsetWidth;
    const below = rect.top - host.top < 60;
    bar.classList.toggle('is-below', below);
    const x = Math.max(bw / 2 + 8, Math.min(host.width - bw / 2 - 8, rect.left + rect.width / 2 - host.left));
    bar.style.left = x + 'px';
    bar.style.top = (below ? rect.bottom - host.top + 12 : rect.top - host.top - 12) + 'px';
  }
  document.addEventListener('selectionchange', () => requestAnimationFrame(updateSelection));

  function selectedText() {
    const sel = window.getSelection();
    return sel ? sel.toString().replace(/\s+/g, ' ').trim() : '';
  }

  function highlightSelection(color) {
    const sel = window.getSelection();
    if (!sel || !sel.rangeCount) return;
    const range = sel.getRangeAt(0);
    const node = range.commonAncestorContainer;
    const pageEl = (node.nodeType === 1 ? node : node.parentElement).closest('.page');
    const text = selectedText();
    if (!pageEl || !text) return;
    const id = 'u' + Date.now().toString(36);
    const marks = AR.wrapSelection(range, `hl hl-${color}`, { 'data-aid': id });
    if (!marks.length) {
      toast('选区跨了太多段落，选短一点', 'alert');
      return;
    }
    S.userAnn.push({
      id,
      bookId: S.book.id,
      page: +pageEl.dataset.page,
      color,
      kind: 'text',
      text,
      createdAt: '刚刚',
    });
    S.annColor = color;
    sel.removeAllRanges();
    $('#sel-bar').hidden = true;
    toast(`已高亮 · ${AR.HL_LABEL[color]}`, 'highlight');
    if (S.panel === 'notes') renderPanel({ flash: id });
  }

  function quoteSelection() {
    const text = selectedText();
    if (!text) return;
    S.chat.quote = text;
    window.getSelection().removeAllRanges();
    $('#sel-bar').hidden = true;
    openPanel('chat', { force: true });
    focusChatInput();
  }

  function speakSelection() {
    const sel = window.getSelection();
    if (!sel || !sel.rangeCount) return;
    const node = sel.anchorNode;
    const sent = (node.nodeType === 1 ? node : node.parentElement).closest('.sent');
    sel.removeAllRanges();
    $('#sel-bar').hidden = true;
    if (!sent) return startTts(0);
    startTts(+sent.dataset.si - sentBase(S.book, S.page));
  }

  /* 矩形框选 */
  const layer = $('#rect-layer');
  let rs = null;

  function toggleRect(on) {
    S.rect = on == null ? !S.rect : on;
    layer.hidden = !S.rect;
    $('#rect-hint').hidden = !S.rect;
    if (S.rect) {
      closePanel();
      setChrome(true);
    }
  }

  function drawRect() {
    let box = layer.querySelector('.rect-box');
    if (!box) {
      box = document.createElement('div');
      box.className = 'rect-box';
      layer.appendChild(box);
    }
    box.style.left = Math.min(rs.x0, rs.x1) + 'px';
    box.style.top = Math.min(rs.y0, rs.y1) + 'px';
    box.style.width = Math.abs(rs.x1 - rs.x0) + 'px';
    box.style.height = Math.abs(rs.y1 - rs.y0) + 'px';
  }

  layer.addEventListener('pointerdown', (e) => {
    const r = layer.getBoundingClientRect();
    layer.setPointerCapture(e.pointerId);
    rs = { x0: e.clientX - r.left, y0: e.clientY - r.top, x1: e.clientX - r.left, y1: e.clientY - r.top };
    drawRect();
  });
  layer.addEventListener('pointermove', (e) => {
    if (!rs) return;
    const r = layer.getBoundingClientRect();
    rs.x1 = e.clientX - r.left;
    rs.y1 = e.clientY - r.top;
    drawRect();
  });
  layer.addEventListener('pointerup', () => {
    if (!rs) return;
    const w = Math.abs(rs.x1 - rs.x0);
    const h = Math.abs(rs.y1 - rs.y0);
    const pageEl = $$('.page', $('#pager'))[S.page];
    const inner = pageEl.querySelector('.page-inner');
    const pr = inner.getBoundingClientRect();
    const lr = layer.getBoundingClientRect();
    if (w > 14 && h > 14) {
      S.userAnn.push({
        id: 'r' + Date.now().toString(36),
        bookId: S.book.id,
        page: S.page,
        color: 'amber',
        kind: 'rect',
        text: '（矩形框选）',
        createdAt: '刚刚',
        rect: {
          x: (Math.min(rs.x0, rs.x1) + lr.left - pr.left) / pr.width,
          y: (Math.min(rs.y0, rs.y1) + lr.top - pr.top) / pr.height,
          w: w / pr.width,
          h: h / pr.height,
        },
      });
      toast('已添加框选标注', 'rect');
    }
    rs = null;
    layer.innerHTML = '';
    toggleRect(false);
    renderRectAnnotations();
  });

  function renderRectAnnotations() {
    $$('.rect-saved', $('#pager')).forEach((e) => e.remove());
    if (!S.book) return;
    for (const a of S.userAnn) {
      if (a.bookId !== S.book.id || a.kind !== 'rect') continue;
      const inner = $$('.page', $('#pager'))[a.page]?.querySelector('.page-inner');
      if (!inner) continue;
      const el = document.createElement('div');
      el.className = 'rect-saved';
      el.style.cssText = `--c:var(--hl-${a.color});left:${a.rect.x * 100}%;top:${a.rect.y * 100}%;width:${a.rect.w * 100}%;height:${a.rect.h * 100}%`;
      inner.appendChild(el);
    }
  }

  /* ================================================================ 搜索 */
  function openSearch() {
    if (!S.book) return;
    closePanel();
    S.search.open = true;
    $('#r-searchbar').hidden = false;
    $('#r-top').style.visibility = 'hidden';
    setChrome(true);
    const input = $('#r-search-input');
    input.value = S.search.q;
    setTimeout(() => input.focus(), 40);
  }

  function closeSearch() {
    S.search.open = false;
    $('#r-searchbar').hidden = true;
    $('#r-top').style.visibility = '';
    clearSearchMarks();
    S.search.hits = [];
    S.search.q = '';
    $('#r-search-count').textContent = '';
    if (S.panel === 'search') closePanel();
  }

  function clearSearchMarks() {
    $$('.sent.is-match').forEach((e) => e.classList.remove('is-match'));
  }

  function runSearch(q) {
    S.search.q = q;
    const hits = [];
    if (q.trim()) {
      AR.content(S.book).forEach((_, i) => {
        const text = AR.pageText(S.book, i);
        let from = 0;
        for (;;) {
          const at = text.indexOf(q, from);
          if (at < 0) break;
          hits.push({ page: i, at, snippet: text.slice(Math.max(0, at - 26), at + q.length + 44) });
          from = at + q.length;
        }
      });
    }
    S.search.hits = hits;
    S.search.idx = 0;
    $('#r-search-count').textContent = q.trim() ? `${hits.length ? 1 : 0}/${hits.length}` : '';
    if (q.trim()) openPanel('search', { force: true });
    else closePanel();
    markHit();
  }

  function markHit() {
    clearSearchMarks();
    const h = S.search.hits[S.search.idx];
    if (!h) return;
    goto(h.page, { force: true, instant: true });
    const text = AR.pageText(S.book, h.page);
    let pos = 0;
    for (const s of $$('.sent', $$('.page', $('#pager'))[h.page])) {
      const t = s.textContent;
      const at = text.indexOf(t, pos);
      if (at < 0) continue;
      if (at <= h.at && h.at < at + t.length) {
        s.classList.add('is-match');
        s.scrollIntoView({ block: 'center' });
        stage.scrollLeft = 0;
        break;
      }
      pos = at + t.length;
    }
  }

  function renderSearchPanel(body) {
    const q = S.search.q;
    const hits = S.search.hits;
    const word = pageWord(S.book);
    if (!hits.length) {
      body.innerHTML = `<div class="empty"><div class="empty-ic">${ic('search')}</div>
        <div class="empty-title">没有找到「${esc(q)}」</div>
        <div class="empty-text">试试更短的词，或者换个说法。</div></div>`;
      return;
    }
    const hl = (s) => esc(s).split(esc(q)).join(`<mark>${esc(q)}</mark>`);
    body.innerHTML =
      `<div class="search-head">找到 ${hits.length} 处 · 点一条跳转</div>` +
      hits
        .map(
          (h, i) => `<button class="hit ${i === S.search.idx ? 'is-on' : ''}" data-act="search-hit" data-arg="${i}">
            <span class="hit-snippet">${hl(h.snippet)}</span>
            <span class="hit-meta">第 ${h.page + 1} ${word}</span>
          </button>`
        )
        .join('');
  }

  /* ================================================================ 通用浮层 */
  function openSheet(kind, arg) {
    S.sheet = kind;
    S.sheetArg = arg;
    $('#sheet').classList.add('is-open');
    $('#scrim-app').classList.add('is-on');
    renderSheet();
  }

  function closeSheet() {
    S.sheet = null;
    $('#sheet').classList.remove('is-open');
    $('#scrim-app').classList.remove('is-on');
  }

  function renderSheet() {
    const k = S.sheet;
    const arg = S.sheetArg;
    const title = $('#sheet-title');
    const body = $('#sheet-body');
    if (k === 'sort') {
      title.textContent = '排序';
      body.innerHTML = `<div class="sheet-list">${SORTS.map(
        (s) =>
          `<button class="sheet-opt ${S.sort === s.id ? 'is-on' : ''}" data-act="sort" data-arg="${s.id}">${ic('sort')}${s.label}${
            S.sort === s.id ? ic('check', 'tail ic-16') : ''
          }</button>`
      ).join('')}</div>`;
    } else if (k === 'import') {
      title.textContent = '导入文档';
      body.innerHTML = `<div class="import-grid">
        <button class="import-opt" data-act="import-pick" data-arg="files">${ic('folder')}<b>从文件导入</b><span>PDF、EPUB</span></button>
        <button class="import-opt" data-act="import-pick" data-arg="share">${ic('share')}<b>从其它应用打开</b><span>系统分享菜单</span></button>
        <button class="import-opt" data-act="import-pick" data-arg="cloud">${ic('cloudDown')}<b>从云端下载</b><span>同步里的原书</span></button>
      </div>
      <div class="sheet-desc">导入的书会放进本机书库，和桌面版共用同一份数据；标注、进度与对话都跟着书走。</div>`;
    } else if (k === 'book') {
      const b = AR.bookById(arg) || S.books.find((x) => x.id === arg);
      if (!b) return;
      title.textContent = b.title;
      body.innerHTML = `<div class="sheet-list">
        <button class="sheet-opt" data-act="open-book" data-arg="${b.id}">${ic('bookOpen')}打开<span class="tail">${AR.stateLabel(b)}</span></button>
        <button class="sheet-opt" data-act="book-state" data-arg="${b.id}">${ic('check')}标记为${b.state === 'done' ? '未读完' : '已读完'}</button>
        <button class="sheet-opt" data-act="book-notes" data-arg="${b.id}">${ic('highlight')}查看标注<span class="tail">${bookAnnotations(b.id).length} 条</span></button>
        <button class="sheet-opt danger" data-act="book-del" data-arg="${b.id}">${ic('trash')}删除</button>
      </div>`;
    } else if (k === 'confirm') {
      title.textContent = '删除这本书？';
      body.innerHTML = `<div class="sheet-desc">会连同标注、进度与对话一起删除；云端副本下次同步再处理。</div>
        <div class="sheet-list">
          <button class="sheet-opt danger" data-act="book-del-confirm" data-arg="${arg}">${ic('trash')}删除</button>
          <button class="sheet-opt" data-act="close-overlays">取消</button>
        </div>`;
    } else if (k === 'player') {
      renderPlayerSheet();
    } else if (k === 'note') {
      const a = annById(arg);
      title.textContent = '标注笔记';
      body.innerHTML = `<div class="form-card">
        <div class="card-desc" style="font-family:var(--font-read)">「${esc(a ? a.text : '')}」</div>
        <textarea class="textarea" id="note-input" placeholder="写下你的想法…">${esc(a && a.note ? a.note : '')}</textarea>
        <div style="display:flex;gap:8px">
          <button class="btn block" data-act="close-overlays">取消</button>
          <button class="btn primary block" data-act="note-save" data-arg="${arg}">保存</button>
        </div>
      </div>`;
    } else if (k === 'chat-history') {
      const conv = currentConv();
      const list = AR.conversations.filter((c) => c.bookId === S.book.id);
      title.textContent = '会话';
      body.innerHTML = `<div class="sheet-list">
        <button class="sheet-opt" data-act="chat-new">${ic('plus')}新建对话</button>
        <button class="sheet-opt" data-act="chat-rename">${ic('edit')}重命名当前对话</button>
        ${list
          .map(
            (c) => `<button class="sheet-opt ${c === conv ? 'is-on' : ''}" data-act="chat-select" data-arg="${c.id}">${ic('chat')}${esc(c.title)}<span class="tail">${esc(c.updated)}</span></button>`
          )
          .join('')}
      </div>`;
    } else if (k === 'rename') {
      const conv = currentConv();
      title.textContent = '重命名对话';
      body.innerHTML = `<div class="form-card">
        <input class="input" id="rename-input" value="${esc(conv ? conv.title : '')}" placeholder="对话标题">
        <div style="display:flex;gap:8px">
          <button class="btn block" data-act="close-overlays">取消</button>
          <button class="btn primary block" data-act="chat-rename-save">保存</button>
        </div>
      </div>`;
    } else if (k === 'chat-menu') {
      title.textContent = '对话';
      body.innerHTML = `<div class="sheet-list">
        <button class="sheet-opt" data-act="chat-export" data-arg="md">${ic('share')}导出 Markdown</button>
        <button class="sheet-opt" data-act="chat-export" data-arg="html">${ic('share')}导出单文件 HTML</button>
        <button class="sheet-opt" data-act="chat-export" data-arg="json">${ic('share')}导出 JSON</button>
        <button class="sheet-opt danger" data-act="chat-del">${ic('trash')}删除这段对话</button>
      </div>`;
    }
  }

  function openMenu(items, anchor) {
    const host = $('#menu-host');
    const rect = anchor.getBoundingClientRect();
    host.innerHTML = `<div class="menu" style="top:${rect.bottom + 6}px;right:${Math.max(8, window.innerWidth - rect.right)}px">
      ${items
        .map((it) =>
          it.sep
            ? '<div class="menu-sep"></div>'
            : `<button class="menu-item ${it.danger ? 'danger' : ''} ${it.on ? 'is-on' : ''}" data-act="${it.act}" data-arg="${it.arg == null ? '' : it.arg}">${ic(it.icon)}<span>${it.label}</span>${it.tail ? `<span class="tail">${it.tail}</span>` : ''}</button>`
        )
        .join('')}
    </div>`;
    const close = (e) => {
      if (e && e.target.closest && e.target.closest('.menu')) return;
      host.innerHTML = '';
      document.removeEventListener('pointerdown', close, true);
    };
    setTimeout(() => document.addEventListener('pointerdown', close, true), 0);
  }

  function closeMenu() {
    $('#menu-host').innerHTML = '';
  }

  /* ================================================================ 动作表 */
  const ACT = {
    tab(arg) {
      setTab(arg);
    },
    filter(arg) {
      S.filter = arg;
      renderShelf();
    },
    sort(arg) {
      S.sort = arg;
      closeSheet();
      renderShelf();
    },
    sheet(arg) {
      openSheet(arg);
    },
    'close-overlays'() {
      closeSheet();
      closeMenu();
    },
    'open-book'(arg) {
      openBook(arg);
    },
    'reader-back'() {
      closeReader();
    },
    'reader-menu'(arg, el) {
      openMenu(
        [
          { icon: 'tocTree', label: '目录', act: 'tool', arg: 'toc' },
          { icon: 'search', label: '搜索全文', act: 'search-open' },
          { icon: 'highlight', label: '标注列表', act: 'tool', arg: 'notes' },
          { icon: 'rect', label: S.rect ? '退出框选' : '矩形框选', act: 'rect-toggle', on: S.rect },
          { icon: 'headphones', label: S.tts.state === 'idle' ? '朗读这一页' : '停止朗读', act: 'tts-menu' },
          { icon: 'type', label: '显示…', act: 'tool', arg: 'display' },
          { sep: true },
          { icon: 'zoomIn', label: '放大', act: 'zoom', arg: '1' },
          { icon: 'zoomOut', label: '缩小', act: 'zoom', arg: '-1' },
          { icon: 'maximize', label: `重置缩放（${Math.round(S.zoom * 100)}%）`, act: 'zoom', arg: '0' },
          { sep: true },
          { icon: 'layoutSingle', label: '单页翻页', act: 'layout', arg: 'paged', on: S.layout === 'paged' },
          ...(isCompact()
            ? []
            : [{ icon: 'layoutSpread', label: '双页对开', act: 'layout', arg: 'spread', on: S.layout === 'spread' }]),
          { icon: 'layoutScroll', label: '连续滚动', act: 'layout', arg: 'continuous', on: S.layout === 'continuous' },
        ],
        el
      );
    },
    'book-menu'(arg) {
      openSheet('book', arg);
    },
    'book-state'(arg) {
      const b = AR.bookById(arg) || S.books.find((x) => x.id === arg);
      if (!b) return;
      b.state = b.state === 'done' ? 'reading' : 'done';
      closeSheet();
      renderShelf();
      toast(b.state === 'done' ? '已标记为读完' : '已标记为在读');
    },
    'book-notes'(arg) {
      openBook(arg);
      openPanel('notes', { force: true });
    },
    'book-del'(arg) {
      openSheet('confirm', arg);
    },
    'book-del-confirm'(arg) {
      S.books = S.books.filter((b) => b.id !== arg);
      S.userAnn = S.userAnn.filter((a) => a.bookId !== arg);
      closeSheet();
      renderShelf();
      renderNotes();
      toast('已删除', 'trash');
    },
    tool(arg, el) {
      const k = el.dataset.tool || arg;
      closeMenu();
      if (k === 'tts') {
        if (S.tts.state === 'idle') startTts(0);
        else openSheet('player');
        return;
      }
      openPanel(k);
    },
    'panel-tab'(arg, el) {
      openPanel(el.dataset.kind, { force: true });
    },
    'panel-close'() {
      closePanel();
    },
    'panel-full'() {
      S.panelFull = !S.panelFull;
      $('#panel').classList.toggle('is-full', S.panelFull);
      renderChatPanel($('#panel-body'));
    },
    'toc-go'(arg) {
      goto(+arg);
      if (isCompact()) closePanel();
    },
    'ann-go'(arg) {
      const a = annById(arg);
      if (!a) return;
      if (a.bookId !== S.book.id) openBook(a.bookId);
      goto(a.page, { force: true });
      if (isCompact()) closePanel();
      const mark = $(`[data-aid="${a.id}"]`, $('#pager'));
      if (mark) {
        mark.classList.remove('is-flash');
        void mark.offsetWidth;
        mark.classList.add('is-flash');
        mark.scrollIntoView({ block: 'center' });
        stage.scrollLeft = 0;
      }
    },
    'open-ann'(arg) {
      const a = annById(arg);
      if (!a) return;
      openBook(a.bookId);
      goto(a.page, { force: true });
      const mark = $(`[data-aid="${a.id}"]`, $('#pager'));
      if (mark) {
        mark.classList.add('is-flash');
        mark.scrollIntoView({ block: 'center' });
        stage.scrollLeft = 0;
      }
    },
    'ann-ask'(arg) {
      const a = annById(arg);
      if (!a) return;
      if (!S.book || S.book.id !== a.bookId) openBook(a.bookId);
      S.chat.quote = a.text;
      S.chat.draft = '解释这段话';
      openPanel('chat', { force: true });
      focusChatInput();
    },
    'ann-note'(arg) {
      openSheet('note', arg);
    },
    'note-save'(arg) {
      const a = annById(arg);
      const v = ($('#note-input') || {}).value || '';
      if (a) a.note = v.trim();
      closeSheet();
      if (S.panel === 'notes') renderPanel({ flash: arg });
      if (S.tab === 'notes') renderNotes();
      toast('笔记已保存');
    },
    'ann-del'(arg) {
      const a = annById(arg);
      if (!a) return;
      S.deletedAnn.add(arg);
      S.userAnn = S.userAnn.filter((x) => x.id !== arg);
      $$(`[data-aid="${arg}"]`, $('#pager')).forEach((m) => {
        const t = document.createTextNode(m.textContent);
        m.replaceWith(t);
      });
      renderRectAnnotations();
      if (S.panel === 'notes') renderPanel();
      if (S.tab === 'notes') renderNotes();
      toast('已删除标注', 'trash');
    },
    theme(arg) {
      setTheme(arg);
    },
    font(arg) {
      if (arg === '0') S.fontScale = 1;
      else S.fontScale = Math.max(0.8, Math.min(1.8, +(S.fontScale + +arg * 0.1).toFixed(2)));
      applyAppearance();
      if (S.panel === 'display') renderPanel();
      if (S.sub === 'look') renderSub();
    },
    lh(arg) {
      S.lineHeight = +arg;
      applyAppearance();
      if (S.panel === 'display') renderPanel();
      if (S.sub === 'look') renderSub();
    },
    'font-family'(arg) {
      S.font = arg;
      applyAppearance();
      if (S.panel === 'display') renderPanel();
      if (S.sub === 'look') renderSub();
    },
    zoom(arg) {
      closeMenu();
      if (arg === '0') S.zoom = 1;
      else S.zoom = Math.max(0.5, Math.min(3, +(S.zoom * (arg === '1' ? 1.2 : 1 / 1.2)).toFixed(2)));
      applyAppearance();
      if (S.panel === 'display') renderPanel();
    },
    layout(arg) {
      closeMenu();
      if (arg === 'spread' && isCompact()) {
        toast('双页对开只在平板与桌面上提供', 'alert');
        return;
      }
      S.layout = arg;
      layoutPager();
      renderReaderChrome();
      if (S.panel === 'display') renderPanel();
      if (S.sub === 'look') renderSub();
    },
    ctx(arg) {
      if (arg === 'sel') {
        const text = selectedText();
        if (!text) {
          toast('先在页面上选中一段文字', 'quote');
          return;
        }
        S.chat.quote = text;
      } else {
        S.chat.ctx[arg] = !S.chat.ctx[arg];
      }
      renderChatPanel($('#panel-body'));
      focusChatInput();
    },
    'quote-clear'() {
      S.chat.quote = null;
      renderChatPanel($('#panel-body'));
    },
    mention(arg) {
      const input = $('#chat-input');
      if (!input) return;
      const m = /@([^@\s]{0,16})$/.exec(input.value);
      if (m) input.value = input.value.slice(0, m.index) + arg;
      input.dispatchEvent(new Event('input'));
      input.focus();
    },
    'chat-suggest'(arg) {
      sendChat(arg);
    },
    'chat-send'() {
      sendChat();
    },
    'chat-stop'() {
      if (S.chat.stop) S.chat.stop();
    },
    'chat-new'() {
      closeSheet();
      S.chat.conv = { id: 'c' + Date.now().toString(36), bookId: S.book.id, title: '新对话', updated: '刚刚', messages: [] };
      AR.conversations.unshift(S.chat.conv);
      openPanel('chat', { force: true });
      focusChatInput();
    },
    'chat-select'(arg) {
      closeSheet();
      S.chat.conv = AR.conversations.find((c) => c.id === arg) || null;
      openPanel('chat', { force: true });
    },
    'chat-rename'() {
      openSheet('rename');
    },
    'chat-rename-save'() {
      const conv = currentConv();
      const v = ($('#rename-input') || {}).value || '';
      if (conv && v.trim()) conv.title = v.trim();
      closeSheet();
      if (S.panel === 'chat') renderChatPanel($('#panel-body'));
      renderChats();
      toast('已重命名');
    },
    'chat-export'(arg) {
      closeSheet();
      toast(`已导出 conversation.${arg}`, 'share');
    },
    'chat-del'() {
      const conv = currentConv();
      if (conv) AR.conversations = AR.conversations.filter((c) => c !== conv);
      S.chat.conv = null;
      closeSheet();
      openPanel('chat', { force: true });
      renderChats();
      toast('已删除对话', 'trash');
    },
    cite(arg) {
      goto(+arg, { force: true });
      if (isCompact()) closePanel();
      toast('已跳到引用位置', 'page');
    },
    'tts-toggle'() {
      if (S.tts.state === 'playing') pauseTts();
      else if (S.tts.state === 'paused') startTts();
      else startTts(0);
    },
    'tts-menu'() {
      closeMenu();
      if (S.tts.state === 'idle') startTts(0);
      else stopTts();
    },
    'tts-prev'() {
      prevSentence();
    },
    'tts-next'() {
      nextSentence();
    },
    'tts-stop'() {
      stopTts();
      closeSheet();
    },
    'tts-restart'() {
      S.tts.i = 0;
      startTts(0);
    },
    'tts-rate'(arg) {
      S.tts.rate = +arg;
      scheduleTts();
      if (S.sheet === 'player') renderSheet();
      if (S.sub === 'tts') renderSub();
      if (S.tab === 'settings') renderSettings();
    },
    'tts-mode'(arg) {
      S.tts.mode = arg;
      if (arg === 'onlyOnline' && !AR.settings.tts.online.baseUrl) {
        toast('还没配置在线语音，会直接报错', 'alert');
      }
      S.tts.engine = TTS_ENGINE[arg];
      if (S.sheet === 'player') renderSheet();
      if (S.sub === 'tts') renderSub();
      if (S.tab === 'settings') renderSettings();
      renderTts();
    },
    'sel-hl'(arg) {
      highlightSelection(arg);
    },
    'sel-quote'() {
      quoteSelection();
    },
    'sel-copy'() {
      const text = selectedText();
      if (!text) return;
      if (navigator.clipboard) navigator.clipboard.writeText(text).catch(() => {});
      window.getSelection().removeAllRanges();
      $('#sel-bar').hidden = true;
      toast('已复制', 'copy');
    },
    'sel-speak'() {
      speakSelection();
    },
    'rect-toggle'() {
      closeMenu();
      toggleRect();
    },
    'search-open'() {
      closeMenu();
      openSearch();
    },
    'search-close'() {
      closeSearch();
    },
    'search-prev'() {
      if (!S.search.hits.length) return;
      S.search.idx = (S.search.idx - 1 + S.search.hits.length) % S.search.hits.length;
      $('#r-search-count').textContent = `${S.search.idx + 1}/${S.search.hits.length}`;
      if (S.panel === 'search') renderSearchPanel($('#panel-body'));
      markHit();
    },
    'search-next'() {
      if (!S.search.hits.length) return;
      S.search.idx = (S.search.idx + 1) % S.search.hits.length;
      $('#r-search-count').textContent = `${S.search.idx + 1}/${S.search.hits.length}`;
      if (S.panel === 'search') renderSearchPanel($('#panel-body'));
      markHit();
    },
    'search-hit'(arg) {
      S.search.idx = +arg;
      $('#r-search-count').textContent = `${S.search.idx + 1}/${S.search.hits.length}`;
      renderSearchPanel($('#panel-body'));
      markHit();
      if (isCompact()) closePanel();
    },
    sub(arg) {
      openSub(arg);
    },
    'sub-back'() {
      closeSub();
      if (S.tab === 'settings') renderSettings();
    },
    'sync-now'() {
      const box = $('#sync-result');
      if (box) {
        box.innerHTML = `<div class="sync-log"><div class="sync-log-row">${ic('sync', 'ic-16')}同步中…</div></div>`;
      }
      const btns = $$('[data-act="sync-now"]');
      btns.forEach((b) => (b.disabled = true));
      setTimeout(() => {
        AR.settings.sync.lastSync = '刚刚';
        S.books.forEach((b) => {
          if (b.sync === 'pending') b.sync = 'synced';
        });
        if (box) {
          box.innerHTML = `<div class="sync-log">
            <div class="sync-log-row">${ic('checkCircle', 'ic-16')}推送<span class="num">2 本</span></div>
            <div class="sync-log-row">${ic('cloudDown', 'ic-16')}拉取<span class="num">1 本</span></div>
            <div class="sync-log-row">${ic('trash', 'ic-16')}删除<span class="num">0 本</span></div>
            <div class="sync-log-row">${ic('sliders', 'ic-16')}设置冲突<span class="num">1 项</span></div>
          </div>
          <div class="conflict" style="margin-top:10px">
            <div class="conflict-key">readerFontScale</div>
            <div class="conflict-vals"><div><small>本机</small>1.2</div><div><small>远端</small>1.0</div></div>
            <div class="conflict-actions">
              <button class="btn sm block" data-act="conflict" data-arg="local">保留本机</button>
              <button class="btn sm block" data-act="conflict" data-arg="remote">保留远端</button>
            </div>
          </div>`;
        }
        btns.forEach((b) => (b.disabled = false));
        if (S.tab === 'settings') renderSettings();
        renderShelf();
        toast('同步完成', 'cloudCheck');
      }, 900);
    },
    conflict(arg) {
      const c = $('.conflict');
      if (c) c.remove();
      toast(arg === 'local' ? '已保留本机的值' : '已保留远端的值');
    },
    'sync-books'(arg, el) {
      AR.settings.sync.books = !AR.settings.sync.books;
      el.classList.toggle('is-on', AR.settings.sync.books);
    },
    'ai-preset'(arg) {
      const map = {
        openai: ['https://api.openai.com/v1', 'gpt-4o-mini'],
        anthropic: ['https://api.anthropic.com', 'claude-3-5-sonnet-latest'],
        deepseek: ['https://api.deepseek.com/v1', 'deepseek-chat'],
        local: ['http://127.0.0.1:11434/v1', 'qwen2.5:7b'],
      };
      AR.settings.ai.preset = arg;
      AR.settings.ai.baseUrl = map[arg][0];
      AR.settings.ai.model = map[arg][1];
      renderSub();
    },
    'ai-web'(arg, el) {
      AR.settings.ai.webSearch = !AR.settings.ai.webSearch;
      el.classList.toggle('is-on', AR.settings.ai.webSearch);
    },
    'ai-test'() {
      const box = $('#ai-result');
      if (!box) return;
      box.innerHTML = `<div class="sync-log"><div class="sync-log-row">${ic('sync', 'ic-16')}正在连接…</div></div>`;
      setTimeout(() => {
        box.innerHTML = `<div class="sync-log"><div class="sync-log-row">${ic('checkCircle', 'ic-16')}连接成功<span class="num">412 ms</span></div></div>`;
      }, 650);
    },
    'ai-save'() {
      const url = $('#ai-url');
      const model = $('#ai-model');
      if (url) AR.settings.ai.baseUrl = url.value;
      if (model) AR.settings.ai.model = model.value;
      renderSettings();
      toast('已保存');
    },
    'clear-cache'() {
      toast('缓存已清除', 'trash');
    },
    'import-pick'(arg) {
      const body = $('#sheet-body');
      body.innerHTML = `<div class="import-progress">
        <div class="name">${ic('file', 'ic-18')}<span>${arg === 'cloud' ? '从云端下载原书…' : '阅读的边界.epub'}</span></div>
        <div class="progress"><i id="imp-bar" style="width:0%"></i></div>
        <div class="field-hint" id="imp-hint">计算校验和…</div>
      </div>`;
      let p = 0;
      const iv = setInterval(() => {
        p += 16 + Math.random() * 12;
        const bar = $('#imp-bar');
        const hint = $('#imp-hint');
        if (!bar) {
          clearInterval(iv);
          return;
        }
        if (p >= 100) {
          clearInterval(iv);
          finishImport();
        } else {
          bar.style.width = p + '%';
          hint.textContent = p < 45 ? '计算校验和…' : '写入书库…';
        }
      }, 170);
    },
    'export-notes'() {
      toast('已导出 annotations.md', 'share');
    },
    'new-chat'() {
      const b = S.books.find((x) => x.state === 'reading') || S.books[0];
      openBook(b.id);
      S.chat.conv = { id: 'c' + Date.now().toString(36), bookId: b.id, title: '新对话', updated: '刚刚', messages: [] };
      AR.conversations.unshift(S.chat.conv);
      openPanel('chat', { force: true });
    },
    'open-chat'(arg) {
      const c = AR.conversations.find((x) => x.id === arg);
      if (!c) return;
      openBook(c.bookId);
      S.chat.conv = c;
      openPanel('chat', { force: true });
    },
    'notes-color'(arg) {
      S.notesColor = arg;
      renderNotes();
    },
  };

  function finishImport() {
    const b = {
      id: 'b' + Date.now().toString(36),
      title: '阅读的边界',
      author: '许知微',
      type: 'epub',
      state: 'new',
      page: 0,
      sync: 'pending',
      annotations: 0,
      lastRead: '未开始',
      lastReadTs: 99,
      added: '今天',
      size: '1.3 MB',
      cover: { a: '#5b2a2a', b: '#a54a44', motif: 'waves', ink: '#fdeeed' },
    };
    S.books.unshift(b);
    closeSheet();
    setTab('shelf');
    toast(`已导入《${b.title}》`, 'check');
  }

  /* ================================================================ 标签页切换 */
  function setTab(tab) {
    S.tab = tab;
    closeSub();
    $$('.tab').forEach((t) => t.classList.toggle('is-active', t.id === 'tab-' + tab));
    $$('.nav-item').forEach((n) => n.classList.toggle('is-active', n.dataset.arg === tab));
    $('.nav-fab').classList.toggle('is-hidden', tab !== 'shelf');
    if (tab === 'shelf') renderShelf();
    else if (tab === 'notes') renderNotes();
    else if (tab === 'chats') renderChats();
    else if (tab === 'settings') renderSettings();
  }

  /* ================================================================ 事件绑定 */
  document.addEventListener('click', (e) => {
    const t = e.target.closest('[data-act]');
    if (!t) return;
    if (lpFired) {
      lpFired = false;
      return;
    }
    const fn = ACT[t.dataset.act];
    if (!fn) return;
    if (t.closest('.book-more, .note-actions, .p-note-meta, .chat-ctx, .mentions, .sel-bar, .menu')) e.stopPropagation();
    fn(t.dataset.arg, t, e);
  });

  $('#shelf-search').addEventListener('input', (e) => {
    S.query = e.target.value;
    renderShelf();
  });
  $('#notes-search').addEventListener('input', (e) => {
    S.notesQuery = e.target.value;
    renderNotes();
  });
  $('#chats-search').addEventListener('input', (e) => {
    S.chatsQuery = e.target.value;
    renderChats();
  });
  $('#r-search-input').addEventListener('input', (e) => runSearch(e.target.value));

  /* 长按书架条目：打开书籍菜单 */
  let lp = null;
  let lpStart = null;
  let lpFired = false;
  const grid = $('#book-grid');
  grid.addEventListener('pointerdown', (e) => {
    const cell = e.target.closest('.book');
    if (!cell) return;
    lpStart = { x: e.clientX, y: e.clientY };
    lp = setTimeout(() => {
      lp = null;
      lpFired = true;
      openSheet('book', cell.dataset.book);
    }, 520);
  });
  const cancelLp = (e) => {
    if (e.type === 'pointermove' && lpStart && Math.hypot(e.clientX - lpStart.x, e.clientY - lpStart.y) < 10) return;
    clearTimeout(lp);
    lp = null;
  };
  ['pointerup', 'pointermove', 'pointercancel', 'pointerleave'].forEach((ev) => grid.addEventListener(ev, cancelLp));
  grid.addEventListener('contextmenu', (e) => e.preventDefault());

  /* 面板把手：上拖展开、下拖收起/关闭（手机） */
  const grab = $('#panel-grab');
  let gp = null;
  grab.addEventListener('pointerdown', (e) => {
    grab.setPointerCapture(e.pointerId);
    gp = { y: e.clientY, full: S.panelFull };
  });
  grab.addEventListener('pointerup', (e) => {
    if (!gp) return;
    const dy = e.clientY - gp.y;
    gp = null;
    if (S.panel !== 'chat') return;
    if (dy < -40) S.panelFull = true;
    else if (dy > 40) S.panelFull = false;
    else S.panelFull = !gp;
    $('#panel').classList.toggle('is-full', S.panelFull);
    if (S.panel === 'chat') renderChatPanel($('#panel-body'));
  });

  /* 窗口变宽变窄：跨断点时重排 */
  let lastCompact = isCompact();
  window.addEventListener('resize', () => {
    const c = isCompact();
    if (c !== lastCompact) {
      lastCompact = c;
      if (S.panel && !c) $('#scrim').classList.remove('is-on');
      if (S.panel && c) $('#scrim').classList.add('is-on');
      if (c && S.layout === 'spread' && S.book) {
        S.layout = 'paged';
        layoutPager();
      }
      if (S.panel === 'display') renderPanel();
    }
  });

  /* ================================================================ 外部驱动（入口页 / 调试） */
  function go(state, arg) {
    const book = arg || 'b1';
    switch (state) {
      case 'shelf':
        closeReader();
        setTab('shelf');
        break;
      case 'notes-tab':
        closeReader();
        setTab('notes');
        break;
      case 'chats-tab':
        closeReader();
        setTab('chats');
        break;
      case 'settings':
        closeReader();
        setTab('settings');
        break;
      case 'settings-sync':
        closeReader();
        setTab('settings');
        openSub('sync');
        break;
      case 'settings-ai':
        closeReader();
        setTab('settings');
        openSub('ai');
        break;
      case 'settings-tts':
        closeReader();
        setTab('settings');
        openSub('tts');
        break;
      case 'settings-look':
        closeReader();
        setTab('settings');
        openSub('look');
        break;
      case 'import':
        closeReader();
        setTab('shelf');
        openSheet('import');
        break;
      case 'sort':
        closeReader();
        setTab('shelf');
        openSheet('sort');
        break;
      case 'book-menu':
        closeReader();
        setTab('shelf');
        openSheet('book', book);
        break;
      case 'reader':
        openBook(book);
        break;
      case 'immersive':
        openBook(book);
        setChrome(false);
        break;
      case 'pdf':
        openBook('b2');
        break;
      case 'toc':
        openBook(book);
        openPanel('toc', { force: true });
        break;
      case 'notes':
        openBook(book);
        openPanel('notes', { force: true });
        break;
      case 'display':
        openBook(book);
        openPanel('display', { force: true });
        break;
      case 'chat':
        openBook(book);
        openPanel('chat', { force: true });
        break;
      case 'chat-empty':
        openBook(book);
        S.chat.conv = { id: 'cx', bookId: book, title: '新对话', updated: '刚刚', messages: [] };
        openPanel('chat', { force: true });
        break;
      case 'chat-full':
        openBook(book);
        S.panelFull = true;
        openPanel('chat', { force: true });
        break;
      case 'mini':
        openBook(book);
        startTts(0);
        break;
      case 'player':
        openBook(book);
        startTts(0);
        openSheet('player');
        break;
      case 'search':
        openBook(book);
        openSearch();
        $('#r-search-input').value = '阅读';
        runSearch('阅读');
        break;
      case 'rect':
        openBook(book);
        toggleRect(true);
        break;
      case 'select':
        openBook(book);
        demoSelection();
        break;
      case 'theme':
        setTheme(arg || 'dark');
        break;
      case 'layout-continuous':
        openBook(book);
        S.layout = 'continuous';
        layoutPager();
        break;
      case 'layout-spread':
        openBook('b2');
        if (isCompact()) {
          toast('双页对开只在平板与桌面上提供', 'alert');
          break;
        }
        S.layout = 'spread';
        layoutPager();
        break;
      default:
        break;
    }
  }

  function demoSelection() {
    const sent = $$('.sent', $$('.page', $('#pager'))[S.page])[1];
    if (!sent) return;
    const r = document.createRange();
    r.selectNodeContents(sent);
    const sel = window.getSelection();
    sel.removeAllRanges();
    sel.addRange(r);
    updateSelection();
  }

  window.addEventListener('message', (e) => {
    const m = e.data || {};
    if (m.type === 'ar-go') go(m.state, m.arg);
  });

  /* ================================================================ 初始化 */
  AR.books.forEach((b) => (b.annotations = AR.annotationsFor(b).length));
  AR.hydrateIcons();
  paintSelDots();
  renderShelf();
  renderNotes();
  renderChats();
  renderSettings();
  const hash = location.hash.replace('#', '');
  if (hash) go(hash);
  window.AR_GO = go;
})();
