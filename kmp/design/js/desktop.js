/* ==========================================================================
   桌面端原型交互（阅读窗口 + 书架窗口 + 命令面板 + 设置 + 快捷键）
   --------------------------------------------------------------------------
   结构与移动端一致：状态 S → renderXxx() → ACT 动作表 + data-act 事件委托
   → go(state, arg) 外部驱动。代码独立，不依赖 mobile.js。
   ========================================================================== */
(function () {
  const AR = window.AR;
  const $ = (s, r = document) => r.querySelector(s);
  const $$ = (s, r = document) => Array.from(r.querySelectorAll(s));
  const esc = AR.esc;
  const ic = AR.ic;

  /* ---------------------------------------------------------------- 常量 */
  const THEME_LABEL = { light: '白纸', sepia: '护眼', dark: '夜间' };
  const THEME_ORDER = ['light', 'sepia', 'dark'];
  const LAYOUT_LABEL = { paged: '单页', spread: '双页对开', continuous: '连续滚动' };
  const FONT_LABEL = { serif: '衬线', sans: '无衬线', mono: '等宽' };
  const FILTERS = [
    { id: 'all', label: '全部', icon: 'layers' },
    { id: 'reading', label: '在读', icon: 'bookOpen' },
    { id: 'new', label: '未开始', icon: 'star' },
    { id: 'done', label: '已读完', icon: 'checkCircle' },
    { id: 'cloud', label: '仅云端', icon: 'cloud' },
  ];
  const SORTS = [
    { id: 'recent', label: '最近阅读' },
    { id: 'title', label: '书名' },
    { id: 'imported', label: '导入时间' },
    { id: 'size', label: '文件大小' },
  ];
  const TTS_MODE = [
    ['auto', '自动', '先试在线，失败回退本机'],
    ['online', '在线优先', '优先在线语音'],
    ['local', '本地优先', '优先本机语音'],
    ['onlyLocal', '仅本地', '只用本机语音'],
    ['onlyOnline', '仅在线', '只用在线语音（未配置时会报错）'],
  ];
  const TTS_ENGINE = {
    auto: '本机语音 · Tingting',
    online: '在线语音 · alloy',
    local: '本机语音 · Tingting',
    onlyLocal: '本机语音 · Tingting',
    onlyOnline: '在线语音 · alloy',
  };
  const LEFT_TABS = [
    ['toc', '目录', 'tocTree'],
    ['notes', '标注', 'highlight'],
    ['search', '搜索', 'search'],
    ['marks', '书签', 'bookmark'],
  ];
  const SET_CATS = [
    ['sync', '云同步', 'cloud'],
    ['ai', 'AI 模型', 'model'],
    ['tts', '朗读', 'headphones'],
    ['look', '阅读外观', 'type'],
    ['storage', '存储', 'storage'],
    ['about', '关于', 'info'],
  ];
  const SUGGESTS = ['总结这一章', '解释我选中的这段', '作者的核心论点是什么', '把这一章和上一章对照'];

  /* ---------------------------------------------------------------- 状态 */
  const S = {
    win: 'library',
    theme: 'light',
    books: AR.books.slice(),
    lib: { filter: 'all', sort: 'recent', query: '', view: 'grid', sel: [], focus: null },
    book: null,
    page: 0,
    layout: 'paged',
    zoom: 1,
    fontScale: 1,
    lineHeight: 1.7,
    font: 'serif',
    left: { open: true, tab: 'toc', w: 280, tocQ: '' },
    right: { open: true, w: 360 },
    rect: false,
    userAnn: [],
    deletedAnn: new Set(),
    annColor: 'amber',
    notesColor: 'all',
    search: { q: '', hits: [], idx: 0 },
    bookmarks: { b1: [1, 3], b2: [1] },
    tts: { state: 'idle', i: 0, rate: 1, mode: 'auto', engine: '本机语音 · Tingting', timer: null },
    chat: {
      conv: null,
      streaming: false,
      text: '',
      tools: [],
      quote: null,
      ctx: { page: true, chapter: false, all: false },
      replyIdx: 0,
      draft: '',
      stop: null,
    },
    settings: { cat: 'sync' },
    cmdk: { open: false, q: '', idx: 0, items: [] },
    syncPop: false,
    syncLog: {
      push: 2,
      pull: 1,
      del: 0,
      conflict: { key: 'readerFontScale', local: '1.2', remote: '1.0' },
    },
    modal: null, // 'settings' | 'dialog' | null
    dialog: null,
    readMin: 24,
  };

  /* ================================================================ 小工具 */
  let toastTimer = null;
  function toast(msg, icon = 'check') {
    const el = $('#toast');
    el.innerHTML = ic(icon) + `<span>${esc(msg)}</span>`;
    el.classList.add('is-on');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => el.classList.remove('is-on'), 1900);
  }

  function bookById(id) {
    return S.books.find((b) => b.id === id) || AR.bookById(id) || null;
  }
  function pageCount(b) {
    return AR.content(b).length;
  }
  function pageWord(b) {
    return b && b.type === 'epub' ? '章' : '页';
  }
  function pageEl(i) {
    return $(`.page[data-page="${i}"]`, $('#pager'));
  }
  function sentBase() {
    let n = 0;
    for (let i = 0; i < S.page; i++) n += AR.pageSentences(S.book, i).length;
    return n;
  }
  function syncIcon(book) {
    const st = book ? book.sync : null;
    if (st === 'pending') return ic('cloudDown');
    if (st === 'cloud') return ic('cloud');
    return ic('cloudCheck');
  }
  function syncText(book) {
    const st = book ? book.sync : null;
    if (st === 'pending') return '云同步 · 本书待同步';
    if (st === 'cloud') return '云同步 · 仅云端';
    return `云同步 · ${AR.settings.sync.lastSync}`;
  }

  function bookAnnotations(bookId) {
    const b = bookById(bookId);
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
  function annLocation(a) {
    const b = bookById(a.bookId) || S.book;
    return `第 ${a.page + 1} ${pageWord(b)}`;
  }

  function setTheme(t) {
    if (!THEME_LABEL[t]) return;
    S.theme = t;
    document.documentElement.setAttribute('data-theme', t);
    AR.settings.appearance.theme = t;
    if (S.book) renderChrome();
    if (S.win === 'library') renderLibStatus();
    if (S.modal === 'settings' && S.settings.cat === 'look') renderSettingsBody();
  }

  function applyAppearance() {
    const r = $('#win-reader');
    const pdf = S.book && S.book.type === 'pdf';
    r.style.setProperty('--read-size', pdf ? '16px' : (17 * S.fontScale).toFixed(1) + 'px');
    r.style.setProperty('--read-lh', pdf ? '1.75' : String(S.lineHeight));
    r.style.setProperty(
      '--read-font',
      pdf || S.font === 'serif' ? 'var(--font-read)' : S.font === 'sans' ? 'var(--font-ui)' : 'var(--font-mono)'
    );
    r.style.setProperty('--read-zoom', String(S.zoom));
  }

  function showWin(w) {
    S.win = w;
    $('#win-library').hidden = w !== 'library';
    $('#win-reader').hidden = w !== 'reader';
  }

  /* ================================================================ 书架 */
  function libBooks() {
    let list = S.books.filter((b) => {
      if (S.lib.filter === 'reading') return b.state === 'reading';
      if (S.lib.filter === 'new') return b.state === 'new';
      if (S.lib.filter === 'done') return b.state === 'done';
      if (S.lib.filter === 'cloud') return b.sync === 'cloud';
      return true;
    });
    const q = S.lib.query.trim().toLowerCase();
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
    return list.sort(sorters[S.lib.sort] || sorters.recent);
  }

  function syncBadge(b) {
    if (b.sync === 'cloud') return { cls: 'cloud', icon: 'cloudDown', title: '仅云端：打开时下载原书' };
    if (b.sync === 'pending') return { cls: 'pending', icon: 'clock', title: '有改动待同步' };
    return null;
  }

  function bookCell(b) {
    const p = Math.round(AR.progress(b) * 100);
    const sync = syncBadge(b);
    const sel = S.lib.sel.includes(b.id);
    return `<div class="bk ${sel ? 'is-sel' : ''}" data-book="${b.id}" data-act="book-click" data-arg="${b.id}">
      <span class="bk-cover">${AR.cover(b, 'md')}
        ${p > 0 && p < 100 ? `<span class="bk-prog"><i style="width:${p}%"></i></span>` : ''}
        ${sync ? `<span class="bk-sync ${sync.cls}" title="${sync.title}">${ic(sync.icon)}</span>` : ''}
        <span class="bk-check">${ic('check')}</span>
      </span>
      <span class="bk-title">${esc(b.title)}</span>
      <span class="bk-meta"><span class="ext">${b.type.toUpperCase()}</span><span>${AR.stateLabel(b)}</span></span>
    </div>`;
  }

  function bookRow(b) {
    const p = Math.round(AR.progress(b) * 100);
    const sync = syncBadge(b);
    const sel = S.lib.sel.includes(b.id);
    return `<div class="bk-row ${sel ? 'is-sel' : ''}" data-book="${b.id}" data-act="book-click" data-arg="${b.id}">
      ${AR.cover(b, 'xs')}
      <span class="bk-row-main">
        <span class="bk-row-title">${esc(b.title)}</span>
        <span class="bk-row-sub">${esc(b.author)} · ${b.type.toUpperCase()} · ${b.annotations} 条标注</span>
      </span>
      <span class="bk-row-cell">${AR.stateLabel(b)}<span class="progress"><i style="width:${p}%"></i></span></span>
      <span class="bk-row-cell opt">${esc(b.lastRead)}</span>
      <span class="bk-row-cell num">${esc(b.size)}</span>
      <span class="bk-row-sync" title="${sync ? sync.title : '已同步'}">${ic(sync ? sync.icon : 'check')}</span>
    </div>`;
  }

  function renderLibNav() {
    const count = (id) =>
      id === 'all'
        ? S.books.length
        : S.books.filter((b) => (id === 'cloud' ? b.sync === 'cloud' : b.state === id)).length;
    $('#lib-nav').innerHTML = FILTERS.map(
      (f) =>
        `<button class="side-item ${S.lib.filter === f.id ? 'is-on' : ''}" data-act="filter" data-arg="${f.id}">
          ${ic(f.icon)}<span>${f.label}</span><em>${count(f.id)}</em></button>`
    ).join('');
  }

  function renderBooks() {
    const list = libBooks();
    const f = FILTERS.find((x) => x.id === S.lib.filter);
    const el = $('#books');
    el.className = 'books is-' + S.lib.view;
    $('#lib-count').innerHTML = `${f.label}<span>${list.length} 本</span>`;
    if (!list.length) {
      el.innerHTML = `<div class="empty" style="grid-column:1/-1">
        <div class="empty-ic">${ic('search')}</div>
        <div class="empty-title">没有匹配的书</div>
        <div class="empty-text">换个关键词，或者切换左边的筛选。</div>
      </div>`;
    } else {
      el.innerHTML = list.map(S.lib.view === 'grid' ? bookCell : bookRow).join('');
    }
    const n = S.lib.sel.length;
    $('#lib-bulk').innerHTML = n
      ? `<span>已选 ${n} 本</span>
         <button class="btn sm" data-act="bulk-read">${ic('check', 'ic-16')}标记已读</button>
         <button class="btn sm danger" data-act="bulk-del">${ic('trash', 'ic-16')}删除</button>
         <button class="btn sm ghost" data-act="bulk-clear">取消</button>`
      : `<span>⌘ / Shift 点击多选 · 双击打开</span>`;
  }

  function overviewHTML() {
    const n = (id) => S.books.filter((b) => (id === 'cloud' ? b.sync === 'cloud' : b.state === id)).length;
    const size = S.books.reduce((s, b) => s + parseFloat(b.size), 0).toFixed(1);
    const anns = [];
    S.books.forEach((b) => bookAnnotations(b.id).forEach((a) => anns.push({ a, b })));
    const recent = anns.slice(-3).reverse();
    return `
      <div class="insp-head" style="padding-bottom:10px">
        <div class="insp-main">
          <div class="insp-title">书库概览</div>
          <div class="insp-author">${S.books.length} 本书 · ${size} MB</div>
          <div class="insp-badges">
            <span class="badge ok">${ic('cloudCheck')}已同步</span>
            <span class="badge neutral">${esc(AR.settings.sync.provider)}</span>
          </div>
        </div>
      </div>
      <div class="stat-grid">
        <div class="stat"><b>${n('reading')}</b><span>在读</span></div>
        <div class="stat"><b>${n('new')}</b><span>未开始</span></div>
        <div class="stat"><b>${n('done')}</b><span>已读完</span></div>
        <div class="stat"><b>${n('cloud')}</b><span>仅云端</span></div>
      </div>
      <div class="insp-sec">
        <div class="insp-sec-h">云同步</div>
        <div class="rows">
          <div class="row"><span class="row-ic">${ic('clock')}</span>
            <span class="row-main"><span class="row-title">上次同步</span></span>
            <span class="row-value">${esc(AR.settings.sync.lastSync)}</span></div>
          <div class="row"><span class="row-ic">${ic('highlight')}</span>
            <span class="row-main"><span class="row-title">标注</span></span>
            <span class="row-value">${anns.length} 条</span></div>
          <div class="row"><span class="row-ic">${ic('chat')}</span>
            <span class="row-main"><span class="row-title">对话</span></span>
            <span class="row-value">${AR.conversations.length} 段</span></div>
        </div>
      </div>
      <div class="insp-sec">
        <div class="insp-sec-h">最近标注</div>
        ${recent
          .map(
            ({ a, b }) => `<div class="insp-note" style="--c:var(--hl-${a.color})">${esc(a.text)}
              <div style="margin-top:4px;font-family:var(--font-ui);font-size:var(--t-11);color:var(--text-3)">${esc(b.title)} · ${annLocation(a)}</div></div>`
          )
          .join('')}
      </div>
      <div class="insp-sec"><div class="field-hint">点一本书查看详情；⌘ / Shift 点击可以多选，批量标记已读或删除。</div></div>`;
  }

  function inspectorHTML(b) {
    const p = Math.round(AR.progress(b) * 100);
    const anns = bookAnnotations(b.id);
    const syncBadgeEl =
      b.sync === 'pending'
        ? `<span class="badge warn">${ic('clock')}待同步</span>`
        : b.sync === 'cloud'
        ? `<span class="badge neutral">${ic('cloudDown')}仅云端</span>`
        : `<span class="badge ok">${ic('cloudCheck')}已同步</span>`;
    return `
      <div class="insp-head">
        <div class="insp-cover">${AR.cover(b, 'md')}</div>
        <div class="insp-main">
          <div class="insp-title">${esc(b.title)}</div>
          <div class="insp-author">${esc(b.author)}</div>
          <div class="insp-badges">
            <span class="badge neutral">${b.type.toUpperCase()}</span>
            ${syncBadgeEl}
          </div>
        </div>
      </div>
      <div class="insp-actions">
        <button class="btn primary" data-act="open-book" data-arg="${b.id}">${ic('bookOpen', 'ic-16')}打开</button>
        <button class="btn" data-act="book-state" data-arg="${b.id}">${b.state === 'done' ? '标为在读' : '标记已读'}</button>
        <button class="btn danger" data-act="book-del" data-arg="${b.id}">${ic('trash', 'ic-16')}</button>
      </div>
      <div class="insp-prog">
        <div class="insp-prog-top"><span>阅读进度 · ${AR.stateLabel(b)}</span><b>${p}%</b></div>
        <div class="progress"><i style="width:${p}%"></i></div>
      </div>
      <div class="rows insp-rows">
        <div class="row"><span class="row-ic">${ic('file')}</span><span class="row-main"><span class="row-title">格式</span></span><span class="row-value">${b.type === 'epub' ? 'EPUB · 可调字号' : 'PDF · 固定版式'}</span></div>
        <div class="row"><span class="row-ic">${ic('highlight')}</span><span class="row-main"><span class="row-title">标注</span></span><span class="row-value">${anns.length} 条</span></div>
        <div class="row"><span class="row-ic">${ic('clock')}</span><span class="row-main"><span class="row-title">上次阅读</span></span><span class="row-value">${esc(b.lastRead)}</span></div>
        <div class="row"><span class="row-ic">${ic('storage')}</span><span class="row-main"><span class="row-title">文件大小</span></span><span class="row-value">${esc(b.size)}</span></div>
        <div class="row"><span class="row-ic">${ic('cloud')}</span><span class="row-main"><span class="row-title">同步状态</span></span><span class="row-value">${b.sync === 'pending' ? '有改动待同步' : b.sync === 'cloud' ? '仅云端' : '已同步'}</span></div>
      </div>
      <div class="insp-sec">
        <div class="insp-sec-h">最近标注</div>
        ${
          anns.length
            ? anns
                .slice(-3)
                .reverse()
                .map(
                  (a) => `<div class="insp-note" data-act="open-ann" data-arg="${a.id}" style="cursor:pointer">${esc(a.text)}
                    <div style="margin-top:4px;font-family:var(--font-ui);font-size:var(--t-11);color:var(--text-3)">${annLocation(a)} · ${esc(a.createdAt)}</div></div>`
                )
                .join('')
            : `<div class="field-hint">这本书还没有标注。</div>`
        }
      </div>`;
  }

  function renderInspector() {
    const b = S.lib.sel.length === 1 ? bookById(S.lib.sel[0]) : null;
    $('#lib-insp').innerHTML = b ? inspectorHTML(b) : overviewHTML();
  }

  function renderLibStatus() {
    const total = S.books.length;
    const size = S.books.reduce((s, b) => s + parseFloat(b.size), 0).toFixed(1);
    const pending = S.books.filter((b) => b.sync === 'pending').length;
    $('#lib-status').innerHTML = `
      <div class="sb-group">
        <span class="sb-item">${total} 本书 · ${size} MB</span>
        <span class="sb-sep"></span>
        <span class="sb-item">${S.lib.sel.length ? `已选 ${S.lib.sel.length} 本` : '未选择'}</span>
        <span class="sb-sep"></span>
        <span class="sb-item">${ic('cloud')}${pending ? `${pending} 本待同步` : '全部已同步'}</span>
      </div>
      <div class="sb-group">
        <button class="sb-btn ${S.syncPop ? 'is-on' : ''}" data-act="sync-pop" data-tip="同步状态">${ic('cloudCheck')}<span>云同步 · ${esc(AR.settings.sync.lastSync)}</span></button>
        <span class="sb-sep"></span>
        <span class="sb-item">${ic('model')}${esc(AR.settings.ai.model)}</span>
        <span class="sb-sep"></span>
        <span class="sb-item">${THEME_LABEL[S.theme]}</span>
      </div>`;
  }

  function renderLibTitlebar() {
    const f = FILTERS.find((x) => x.id === S.lib.filter);
    $('#lib-tb-sub').textContent = `书架 · ${f.label}`;
    const pending = S.books.filter((b) => b.sync === 'pending').length;
    $('#lib-tb-right').innerHTML = `<button class="tb-pill" data-act="sync-pop" data-tip="同步状态">
      ${pending ? ic('cloudDown') : ic('cloudCheck')}<span>${pending ? `${pending} 本待同步` : `云同步 · ${esc(AR.settings.sync.lastSync)}`}</span></button>`;
  }

  function renderLib() {
    renderLibNav();
    $('#lib-sort-label').textContent = SORTS.find((s) => s.id === S.lib.sort).label;
    $$('#lib-view button').forEach((b) => b.classList.toggle('is-on', b.dataset.arg === S.lib.view));
    renderBooks();
    renderInspector();
    renderLibStatus();
    renderLibTitlebar();
  }

  function showLib() {
    S.book = null;
    stopTts(true);
    showWin('library');
    renderLib();
  }

  function bookClick(id, e) {
    const ids = libBooks().map((b) => b.id);
    if (e && (e.metaKey || e.ctrlKey)) {
      if (S.lib.sel.includes(id)) S.lib.sel = S.lib.sel.filter((x) => x !== id);
      else S.lib.sel = S.lib.sel.concat(id);
      S.lib.focus = id;
    } else if (e && e.shiftKey && S.lib.focus && ids.includes(S.lib.focus)) {
      const a = ids.indexOf(S.lib.focus);
      const b = ids.indexOf(id);
      const [lo, hi] = a < b ? [a, b] : [b, a];
      S.lib.sel = ids.slice(lo, hi + 1);
    } else {
      S.lib.sel = [id];
      S.lib.focus = id;
    }
    renderBooks();
    renderInspector();
    renderLibStatus();
  }

  /* ================================================================ 阅读器 */
  function openBook(id) {
    const b = bookById(id);
    if (!b) return;
    stopTts(true);
    S.book = b;
    S.page = Math.min(b.page || 0, pageCount(b) - 1);
    S.rect = false;
    S.search = { q: '', hits: [], idx: 0 };
    S.chat.conv = null;
    S.chat.quote = null;
    S.chat.draft = '';
    S.chat.streaming = false;
    S.chat.stop = null;
    $('#win-reader').dataset.type = b.type;
    $('#r-canvas').dataset.type = b.type;
    $('#pager').innerHTML = AR.renderBook(b);
    $('#rect-layer').hidden = true;
    $('#rect-hint').hidden = true;
    $('#sel-bar').hidden = true;
    $('#hl-pop').hidden = true;
    $('#chat-input').value = '';
    applyAppearance();
    applyLayout();
    renderRectAnnotations();
    renderReader();
    showWin('reader');
    if (b.sync === 'cloud') {
      setTimeout(() => toast('云端书籍：正在下载原书…', 'cloudDown'), 350);
      b.sync = 'synced';
    }
  }

  function applyLayout() {
    const pager = $('#pager');
    pager.className = 'pager is-' + S.layout;
    const per = S.layout === 'spread' ? 2 : 1;
    const start = Math.floor(S.page / per) * per;
    $$('.page', pager).forEach((el) => {
      const i = +el.dataset.page;
      el.classList.toggle('is-current', S.layout === 'paged' && i === S.page);
      el.classList.toggle('is-pair', S.layout === 'spread' && (i === start || i === start + 1));
    });
    if (S.rect) layoutRectLayer();
  }

  function goto(i, opts = {}) {
    if (!S.book) return;
    const n = pageCount(S.book);
    const per = S.layout === 'spread' ? 2 : 1;
    let next = Math.max(0, Math.min(n - 1, i));
    if (S.layout === 'spread') next = Math.floor(next / per) * per;
    const changed = next !== S.page;
    S.page = next;
    S.book.page = next;
    applyLayout();
    if (changed || opts.force) {
      const canvas = $('#canvas');
      if (S.layout === 'continuous') {
        const el = pageEl(next);
        if (el) canvas.scrollTo({ top: el.offsetTop, behavior: opts.instant ? 'auto' : 'smooth' });
      } else {
        canvas.scrollTop = 0;
      }
      clearSearchMarks();
      renderRectAnnotations();
    }
    renderChrome();
    if (S.tts.state === 'playing' && !opts.keepTts) {
      S.tts.i = 0;
      markSpeaking();
      scheduleTts();
      renderTtsBar();
    }
  }

  /* 页面相关的小刷新（不重排 DOM，避免打断输入与滚动） */
  function renderChrome() {
    if (!S.book) return;
    renderTitlebar();
    renderToolbar();
    renderCanvasFoot();
    renderStatus();
    updateTocCurrent();
    renderTtsBar();
  }

  function renderReader() {
    $('#r-left').classList.toggle('is-collapsed', !S.left.open);
    $('#spl-left').classList.toggle('is-collapsed', !S.left.open);
    $('#r-right').classList.toggle('is-collapsed', !S.right.open);
    $('#spl-right').classList.toggle('is-collapsed', !S.right.open);
    $('#r-left').style.setProperty('--left-w', S.left.w + 'px');
    $('#r-right').style.setProperty('--right-w', S.right.w + 'px');
    renderTitlebar();
    renderToolbar();
    renderLeft();
    renderCanvasFoot();
    renderChat();
    renderStatus();
    renderTtsBar();
  }

  function renderTitlebar() {
    $('#r-tb-book').textContent = S.book.title;
    $('#r-tb-right').innerHTML = `<button class="tb-pill" data-act="sync-pop" data-tip="同步状态">${syncIcon(S.book)}<span>${syncText(S.book)}</span></button>`;
  }

  function renderToolbar() {
    const b = S.book;
    $('#crumb-book').textContent = b.title;
    $('#crumb-author').textContent = b.author;
    const p = AR.content(b)[S.page];
    $('#crumb-ch').textContent = p ? [p.kicker, p.title].filter(Boolean).join(' · ') : '';
    $$('#layout-seg button').forEach((el) => el.classList.toggle('is-on', el.dataset.arg === S.layout));
    $('#zoom-val').textContent = Math.round(S.zoom * 100) + '%';
    $('#tb-tts').classList.toggle('is-on', S.tts.state !== 'idle');
    $('#tb-left').classList.toggle('is-on', S.left.open);
    $('#tb-right').classList.toggle('is-on', S.right.open);
    $('#tb-theme').innerHTML = ic(S.theme === 'dark' ? 'moon' : 'sun');
  }

  function renderCanvasFoot() {
    const n = pageCount(S.book);
    const word = pageWord(S.book);
    const per = S.layout === 'spread' ? 2 : 1;
    const a = S.page + 1;
    const b = Math.min(n, S.page + per);
    const pos = n > 1 ? S.page / (n - 1) : 1;
    $('#canvas-foot').innerHTML = `
      <button class="btn sm ghost" data-act="page-prev" ${S.page <= 0 ? 'disabled' : ''} data-tip="上一页 · ←">${ic('back', 'ic-16')}上一页</button>
      <div class="cf-mid">
        <span class="cf-num">第 ${b > a ? a + '–' + b : a} / ${n} ${word}</span>
        <span class="progress"><i style="width:${pos * 100}%"></i></span>
        <span class="cf-pct">${Math.round(pos * 100)}%</span>
      </div>
      <button class="btn sm ghost" data-act="page-next" ${S.page + per >= n ? 'disabled' : ''} data-tip="下一页 · →">下一页${ic('forward', 'ic-16')}</button>`;
  }

  function renderStatus() {
    const n = pageCount(S.book);
    const word = pageWord(S.book);
    const per = S.layout === 'spread' ? 2 : 1;
    const a = S.page + 1;
    const b = Math.min(n, S.page + per);
    const pos = n > 1 ? S.page / (n - 1) : 1;
    $('#r-status').innerHTML = `
      <div class="sb-group">
        <span class="sb-item">第 ${b > a ? a + '–' + b : a} / ${n} ${word} · ${Math.round(pos * 100)}%</span>
        <span class="sb-sep"></span>
        <span class="sb-item">缩放 ${Math.round(S.zoom * 100)}%</span>
        <span class="sb-sep"></span>
        <span class="sb-item">${ic('headphones')}${esc(S.tts.engine)}</span>
        <span class="sb-sep"></span>
        <span class="sb-item">${ic('clock')}阅读 ${S.readMin} 分钟</span>
      </div>
      <div class="sb-group">
        <button class="sb-btn ${S.syncPop ? 'is-on' : ''}" data-act="sync-pop" data-tip="同步状态">${syncIcon(S.book)}<span>${syncText(S.book)}</span></button>
        <span class="sb-sep"></span>
        <span class="sb-item">${ic('model')}${esc(AR.settings.ai.model)}</span>
        <span class="sb-sep"></span>
        <span class="sb-item">${THEME_LABEL[S.theme]}</span>
      </div>`;
  }

  /* ---------------------------------------------------------------- 左栏 */
  function leftHeadHTML() {
    const t = S.left.tab;
    if (t === 'toc') {
      return `<div class="input-wrap">${ic('search')}<input class="input" id="toc-q" placeholder="筛选目录" value="${esc(S.left.tocQ)}" autocomplete="off"></div>`;
    }
    if (t === 'notes') {
      const all = bookAnnotations(S.book.id);
      return `<div class="chips"><button class="chip ${S.notesColor === 'all' ? 'is-on' : ''}" data-act="notes-color" data-arg="all">全部<span class="count">${all.length}</span></button>${AR.HL.map(
        (c) =>
          `<button class="chip ${S.notesColor === c ? 'is-on' : ''}" data-act="notes-color" data-arg="${c}"><span class="dot" style="background:var(--hl-${c})"></span>${AR.HL_LABEL[c]}</button>`
      ).join('')}</div>`;
    }
    if (t === 'search') {
      return `<div class="left-head-row">
          <div class="input-wrap">${ic('search')}<input class="input" id="search-q" placeholder="搜索全书" value="${esc(S.search.q)}" autocomplete="off"></div>
          <div class="search-nav">
            <button class="icon-btn" data-act="search-prev" data-tip="上一处" aria-label="上一处">${ic('up', 'ic-16')}</button>
            <button class="icon-btn" data-act="search-next" data-tip="下一处" aria-label="下一处">${ic('down', 'ic-16')}</button>
          </div>
        </div>
        <div class="left-head-note" id="search-count"></div>`;
    }
    const n = (S.bookmarks[S.book.id] || []).length;
    return `<div class="left-head-row">
        <span class="left-head-note" style="margin:0;flex:1">${n} 个书签</span>
        <button class="btn sm" data-act="bm-add">${ic('plus', 'ic-16')}添加当前页</button>
      </div>`;
  }

  function currentOutlineIdx(entries) {
    let cur = -1;
    entries.forEach((e, i) => {
      if (e.depth === 0 && e.page <= S.page) cur = i;
    });
    return cur;
  }

  function tocHTML() {
    const entries = AR.toc(S.book);
    const q = S.left.tocQ.trim().toLowerCase();
    const cur = currentOutlineIdx(entries);
    const list = entries
      .map((e, i) => ({ e, i }))
      .filter(
        ({ e }) => !q || e.title.toLowerCase().includes(q) || (e.kicker || '').toLowerCase().includes(q)
      );
    if (!list.length) return `<div class="empty"><div class="empty-text">没有匹配的目录项</div></div>`;
    return list
      .map(
        ({ e, i }) =>
          `<button class="toc-item d${e.depth} ${i === cur ? 'is-current' : ''}" data-act="toc-go" data-arg="${e.page}" data-ti="${i}">
            <span class="toc-idx">${esc(e.kicker || '')}</span><span class="toc-title">${esc(e.title)}</span></button>`
      )
      .join('');
  }

  function updateTocCurrent() {
    if (!S.book || S.left.tab !== 'toc') return;
    const entries = AR.toc(S.book);
    const cur = currentOutlineIdx(entries);
    $$('.toc-item', $('#left-body')).forEach((el) => {
      el.classList.toggle('is-current', +el.dataset.ti === cur);
    });
  }

  function notesHTML() {
    const all = bookAnnotations(S.book.id).filter((a) =>
      S.notesColor === 'all' ? true : a.color === S.notesColor
    );
    if (!all.length) {
      return `<div class="empty"><div class="empty-ic">${ic('highlight')}</div>
        <div class="empty-title">${S.notesColor === 'all' ? '这本书还没有标注' : '这个颜色没有标注'}</div>
        <div class="empty-text">选中文字，点工具条上的色点；或者用「更多 → 矩形框选」圈一块图。</div></div>`;
    }
    const pages = AR.content(S.book);
    const groups = new Map();
    all.forEach((a) => {
      if (!groups.has(a.page)) groups.set(a.page, []);
      groups.get(a.page).push(a);
    });
    let html = '';
    [...groups.keys()]
      .sort((a, b) => a - b)
      .forEach((pi) => {
        const p = pages[pi] || {};
        const items = groups.get(pi);
        html += `<div class="ann-group"><div class="ann-group-h"><span>${esc(p.kicker || `第 ${pi + 1} 页`)}</span><span>${esc(p.title || '')}</span><span style="margin-left:auto">${items.length}</span></div>`;
        html += items
          .map(
            (a) => `<div class="ann" data-aid="${a.id}" style="--c:var(--hl-${a.color})" data-act="ann-go" data-arg="${a.id}">
              <div class="ann-text">${a.kind === 'rect' ? `<span class="ann-rect">${ic('rect', 'ic-16')}矩形框选</span>` : esc(a.text)}</div>
              ${a.note ? `<div class="ann-note">${esc(a.note)}</div>` : ''}
              <div class="ann-meta"><span>${esc(a.createdAt)}</span>
                <span class="ann-acts">
                  <button class="mini-btn is-ai" data-act="ann-ask" data-arg="${a.id}">${ic('sparkle')}问 AI</button>
                  <button class="mini-btn" data-act="ann-note" data-arg="${a.id}">${ic('note')}笔记</button>
                  <button class="mini-btn danger" data-act="ann-del" data-arg="${a.id}">${ic('trash')}</button>
                </span>
              </div></div>`
          )
          .join('');
        html += '</div>';
      });
    return html;
  }

  function hlSnippet(s, q) {
    if (!q) return esc(s);
    return esc(s).split(esc(q)).join(`<mark>${esc(q)}</mark>`);
  }

  function searchHTML() {
    const q = S.search.q;
    const hits = S.search.hits;
    const word = pageWord(S.book);
    if (!q.trim()) {
      return `<div class="empty"><div class="empty-ic">${ic('search')}</div>
        <div class="empty-title">搜索全书</div>
        <div class="empty-text">输入就出结果，点一条跳到那一页；当前命中会在页面上标出来。</div></div>`;
    }
    if (!hits.length) {
      return `<div class="empty"><div class="empty-ic">${ic('search')}</div>
        <div class="empty-title">没有找到「${esc(q)}」</div>
        <div class="empty-text">试试更短的词，或者换个说法。</div></div>`;
    }
    return hits
      .map(
        (h, i) => `<button class="hit ${i === S.search.idx ? 'is-on' : ''}" data-act="search-hit" data-arg="${i}">
          <span class="hit-snippet">${hlSnippet(h.snippet, q)}</span>
          <span class="hit-meta">第 ${h.page + 1} ${word} · ${esc((AR.content(S.book)[h.page] || {}).title || '')}</span></button>`
      )
      .join('');
  }

  function marksHTML() {
    const list = S.bookmarks[S.book.id] || [];
    if (!list.length) {
      return `<div class="empty"><div class="empty-ic">${ic('bookmark')}</div>
        <div class="empty-title">还没有书签</div>
        <div class="empty-text">书签记的是「第几页」，目录只能跳到章节开头。</div></div>`;
    }
    const pages = AR.content(S.book);
    return list
      .map((pi) => {
        const p = pages[pi] || {};
        return `<div class="bm" data-act="bm-go" data-arg="${pi}">
          ${ic('bookmarkFill', 'ic-16')}
          <span class="bm-main">
            <span class="bm-title">${esc(p.title || `第 ${pi + 1} 页`)}</span>
            <span class="bm-sub">第 ${pi + 1} ${pageWord(S.book)} · ${esc(p.kicker || '')}</span>
          </span>
          <button class="mini-btn danger" data-act="bm-del" data-arg="${pi}" data-tip="删除书签">${ic('trash')}</button>
        </div>`;
      })
      .join('');
  }

  function renderLeftBody() {
    const body = $('#left-body');
    const t = S.left.tab;
    body.innerHTML = t === 'toc' ? tocHTML() : t === 'notes' ? notesHTML() : t === 'search' ? searchHTML() : marksHTML();
    updateSearchCount();
  }

  function updateSearchCount() {
    const el = $('#search-count');
    if (!el) return;
    const q = S.search.q.trim();
    el.textContent = q
      ? S.search.hits.length
        ? `找到 ${S.search.hits.length} 处 · 当前第 ${S.search.idx + 1} 处`
        : '没有命中'
      : '';
  }

  function renderLeft() {
    if (!S.book) return;
    $('#left-tabs').innerHTML = LEFT_TABS.map(
      ([id, label, icon]) =>
        `<button class="tab ${S.left.tab === id ? 'is-on' : ''}" role="tab" data-act="left-tab" data-arg="${id}" data-tip="${label}">${ic(icon)}<span>${label}</span></button>`
    ).join('');
    $('#left-head').innerHTML = leftHeadHTML();
    renderLeftBody();
    const tq = $('#toc-q');
    if (tq) {
      tq.addEventListener('input', () => {
        S.left.tocQ = tq.value;
        $('#left-body').innerHTML = tocHTML();
      });
    }
    const sq = $('#search-q');
    if (sq) sq.addEventListener('input', () => runSearch(sq.value));
  }

  function setLeftTab(tab) {
    S.left.tab = tab;
    S.left.open = true;
    renderReader();
  }

  function toggleLeft(force) {
    S.left.open = force == null ? !S.left.open : force;
    renderReader();
    if (S.left.open && S.left.tab === 'search') setTimeout(() => $('#search-q') && $('#search-q').focus(), 30);
  }
  function toggleRight(force) {
    S.right.open = force == null ? !S.right.open : force;
    renderReader();
    if (S.right.open) setTimeout(() => $('#chat-input').focus(), 30);
  }

  /* ---------------------------------------------------------------- 搜索 */
  function clearSearchMarks() {
    $$('.sent.is-match', $('#pager')).forEach((e) => e.classList.remove('is-match'));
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
          hits.push({
            page: i,
            at,
            snippet: text.slice(Math.max(0, at - 24), at + q.length + 40).replace(/\s+/g, ' '),
          });
          from = at + q.length;
        }
      });
    }
    S.search.hits = hits;
    S.search.idx = 0;
    if (S.left.tab === 'search') renderLeftBody();
    if (q.trim()) markHit();
    else clearSearchMarks();
  }

  function markHit() {
    clearSearchMarks();
    const h = S.search.hits[S.search.idx];
    if (h) {
      goto(h.page, { force: true, instant: true, keepTts: true });
      const text = AR.pageText(S.book, h.page);
      let pos = 0;
      for (const s of $$('.sent', pageEl(h.page))) {
        const t = s.textContent;
        const at = text.indexOf(t, pos);
        if (at < 0) continue;
        if (at <= h.at && h.at < at + t.length) {
          s.classList.add('is-match');
          s.scrollIntoView({ block: 'center' });
          break;
        }
        pos = at + t.length;
      }
    }
    $$('.hit', $('#left-body')).forEach((el, i) => el.classList.toggle('is-on', i === S.search.idx));
    updateSearchCount();
  }

  function searchStep(d) {
    const n = S.search.hits.length;
    if (!n) return;
    S.search.idx = (S.search.idx + d + n) % n;
    markHit();
  }

  /* ---------------------------------------------------------------- 标注 */
  function annGo(id) {
    const a = annById(id);
    if (!a) return;
    if (!S.book || a.bookId !== S.book.id) openBook(a.bookId);
    goto(a.page, { force: true, keepTts: true });
    const mark =
      $(`[data-aid="${a.id}"]`, $('#pager')) || $(`.rect-saved[data-aid="${a.id}"]`, $('#pager'));
    if (mark) {
      mark.classList.remove('is-flash');
      void mark.offsetWidth;
      mark.classList.add('is-flash');
      if (mark.classList.contains('sent') || mark.classList.contains('hl')) {
        mark.scrollIntoView({ block: 'center' });
      }
    }
  }

  function annDelete(id) {
    const a = annById(id);
    if (!a) return;
    S.deletedAnn.add(id);
    S.userAnn = S.userAnn.filter((x) => x.id !== id);
    $$(`[data-aid="${id}"]`, $('#pager')).forEach((m) => {
      if (m.classList.contains('rect-saved')) m.remove();
      else m.replaceWith(document.createTextNode(m.textContent));
    });
    if (S.left.tab === 'notes') renderLeft();
    toast('已删除标注', 'trash');
  }

  function annAsk(id) {
    const a = annById(id);
    if (!a) return;
    if (!S.book || S.book.id !== a.bookId) openBook(a.bookId);
    S.chat.quote = a.text;
    S.right.open = true;
    renderReader();
    const input = $('#chat-input');
    input.value = '解释这段话';
    S.chat.draft = input.value;
    renderChatFoot();
    focusChatInput();
  }

  /* ---------------------------------------------------------------- 对话 */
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
        ${m.quote ? `<div class="msg-quote"><small>引用 · ${m.quotePage ? `第 ${m.quotePage} ${pageWord(S.book)}` : '选中'}</small>${esc(m.quote)}</div>` : ''}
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
              .map((c) => `<button class="cite-chip" data-act="cite" data-arg="${c.page}">${ic('page')}${esc(c.label)}</button>`)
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
      <div class="chat-empty-sub">AI 会读你指定的上下文（当前页 / 本章 / 全书），回答里带引用，点引用跳回原文。</div>
      <div class="chat-suggest">${SUGGESTS.map(
        (s) => `<button class="suggest" data-act="chat-suggest" data-arg="${esc(s)}">${ic('sparkle')}${esc(s)}</button>`
      ).join('')}</div>
    </div>`;
  }

  function renderChatCtx() {
    const c = S.chat.ctx;
    const word = pageWord(S.book);
    $('#chat-ctx').innerHTML = `
      <button class="ctx-chip ${c.page ? 'is-on' : ''}" data-act="ctx" data-arg="page" data-tip="把当前页作为上下文">${ic('page')}第 ${S.page + 1} ${word}</button>
      <button class="ctx-chip ${c.chapter ? 'is-on' : ''}" data-act="ctx" data-arg="chapter" data-tip="把本章作为上下文">${ic('bookOpen')}本章</button>
      <button class="ctx-chip ${c.all ? 'is-on' : ''}" data-act="ctx" data-arg="all" data-tip="全书检索">${ic('layers')}全书检索</button>
      <button class="ctx-chip ${S.chat.quote ? 'is-on' : ''}" data-act="ctx" data-arg="sel" data-tip="引用页面上选中的文字">${ic('quote')}引用选中</button>`;
  }

  function renderChatBody() {
    const conv = currentConv();
    const msgs = conv ? conv.messages : [];
    const body = $('#chat-body');
    body.innerHTML = (msgs.length ? msgs.map(msgHTML).join('') : chatEmptyHTML()) + (S.chat.streaming ? streamHTML() : '');
    body.scrollTop = body.scrollHeight;
  }

  function renderChatFoot() {
    const q = $('#chat-quote');
    q.hidden = !S.chat.quote;
    $('#chat-quote-txt').textContent = S.chat.quote || '';
    const btn = $('#chat-send');
    btn.dataset.act = S.chat.streaming ? 'chat-stop' : 'chat-send';
    btn.classList.toggle('is-stop', S.chat.streaming);
    btn.disabled = !S.chat.streaming && !$('#chat-input').value.trim();
    btn.innerHTML = ic(S.chat.streaming ? 'stop' : 'arrowUp', 'ic-18');
    btn.setAttribute('aria-label', S.chat.streaming ? '停止' : '发送');
    $('#chat-model').textContent = AR.settings.ai.model;
  }

  function renderChat() {
    if (!S.book) return;
    const conv = currentConv();
    $('#chat-title').textContent = conv ? conv.title : '新对话';
    renderChatCtx();
    renderChatBody();
    renderChatFoot();
  }

  function scrollChatBottom() {
    const body = $('#chat-body');
    if (body) body.scrollTop = body.scrollHeight;
  }

  function focusChatInput() {
    setTimeout(() => $('#chat-input').focus(), 40);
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
      items.push({ icon: 'highlight', label: `标注 · ${a.text.slice(0, 14)}…`, token: `@标注${a.id} ` })
    );
    return q ? items.filter((i) => i.label.toLowerCase().includes(q.toLowerCase())) : items;
  }

  function updateMentions() {
    const box = $('#mentions');
    const v = $('#chat-input').value;
    const m = /@([^@\s]{0,16})$/.exec(v);
    if (!m) {
      box.hidden = true;
      box.innerHTML = '';
      return;
    }
    const items = mentionItems(m[1]);
    box.hidden = !items.length;
    box.innerHTML = items
      .slice(0, 10)
      .map((it) => `<button class="mention" data-act="mention" data-arg="${esc(it.token)}">${ic(it.icon)}${esc(it.label)}</button>`)
      .join('');
  }

  function sendChat(prefill) {
    const input = $('#chat-input');
    const text = (prefill != null ? prefill : input.value).trim();
    if (!text || S.chat.streaming || !S.book) return;
    let conv = currentConv();
    if (!conv) {
      conv = {
        id: 'c' + Date.now().toString(36),
        bookId: S.book.id,
        title: text.slice(0, 14),
        updated: '刚刚',
        messages: [],
      };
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
    input.value = '';
    growChatInput();
    updateMentions();
    S.chat.streaming = true;
    S.chat.text = '';
    S.chat.tools = [];
    if (!S.right.open) {
      S.right.open = true;
      renderReader();
    } else {
      renderChat();
    }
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
      if (S.book && currentConv() === conv) renderChat();
    };
    const timer = setTimeout(() => {
      S.chat.tools = reply.tools.map((t) => ({ ...t }));
      if (S.book) renderChatBody();
      let i = 0;
      const iv = setInterval(() => {
        i += 5;
        S.chat.text = reply.text.slice(0, i);
        const el = $('#stream .md');
        if (el) {
          el.innerHTML = AR.md(S.chat.text) + '<span class="stream-caret"></span>';
          scrollChatBottom();
        }
        if (i >= reply.text.length) {
          clearInterval(iv);
          setTimeout(() => done(false), 360);
        }
      }, 28);
      S.chat.stop = () => {
        clearInterval(iv);
        done(true);
      };
    }, 360);
    S.chat.stop = () => {
      clearTimeout(timer);
      done(true);
    };
  }

  function newChat() {
    if (!S.book) return;
    const conv = {
      id: 'c' + Date.now().toString(36),
      bookId: S.book.id,
      title: '新对话',
      updated: '刚刚',
      messages: [],
    };
    AR.conversations.unshift(conv);
    S.chat.conv = conv;
    S.chat.streaming = false;
    S.right.open = true;
    renderReader();
    focusChatInput();
  }

  function growChatInput() {
    const input = $('#chat-input');
    input.style.height = 'auto';
    input.style.height = Math.min(120, input.scrollHeight) + 'px';
  }

  /* ---------------------------------------------------------------- 选中 / 高亮 / 框选 */
  function paintSelDots() {
    $('#sel-dots').innerHTML = AR.HL.map(
      (c) =>
        `<button class="sel-dot ${c === S.annColor ? 'is-on' : ''}" style="--c:var(--hl-${c})" data-act="sel-hl" data-arg="${c}" data-tip="高亮 · ${AR.HL_LABEL[c]}" aria-label="高亮（${AR.HL_LABEL[c]}）"></button>`
    ).join('');
  }

  function selectedText() {
    const sel = window.getSelection();
    return sel ? sel.toString().replace(/\s+/g, ' ').trim() : '';
  }

  function updateSelection() {
    const bar = $('#sel-bar');
    const sel = window.getSelection();
    if (!S.book || S.win !== 'reader' || !sel || sel.isCollapsed || !sel.rangeCount) {
      bar.hidden = true;
      return;
    }
    const range = sel.getRangeAt(0);
    const node = range.commonAncestorContainer;
    const page = (node.nodeType === 1 ? node : node.parentElement).closest('.page');
    if (!page || !$('#pager').contains(page)) {
      bar.hidden = true;
      return;
    }
    const rect = range.getBoundingClientRect();
    if (!rect.width && !rect.height) {
      bar.hidden = true;
      return;
    }
    bar.hidden = false;
    $('#hl-pop').hidden = true;
    paintSelDots();
    const bw = bar.offsetWidth;
    const bh = bar.offsetHeight;
    let below = rect.top - bh - 12 < 0;
    if (below && rect.bottom + 12 + bh > window.innerHeight - 8) below = false;
    bar.classList.toggle('is-below', below);
    const x = Math.max(bw / 2 + 8, Math.min(window.innerWidth - bw / 2 - 8, rect.left + rect.width / 2));
    const y = below ? rect.bottom + 10 : rect.top - 10;
    bar.style.left = x + 'px';
    bar.style.top = Math.max(below ? 8 : bh + 8, y) + 'px';
  }

  function clearSelection() {
    window.getSelection().removeAllRanges();
    $('#sel-bar').hidden = true;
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
    clearSelection();
    toast(`已高亮 · ${AR.HL_LABEL[color]}`, 'highlight');
    if (S.left.tab === 'notes') renderLeft();
  }

  function quoteSelection() {
    const text = selectedText();
    if (!text) return;
    S.chat.quote = text;
    clearSelection();
    S.right.open = true;
    renderReader();
    focusChatInput();
  }

  function askSelection(kind) {
    const text = selectedText();
    if (!text) return;
    S.chat.quote = text;
    clearSelection();
    sendChat(kind === 'translate' ? '把这段翻译成中文' : '解释这段话');
  }

  function speakSelection() {
    const sel = window.getSelection();
    if (!sel || !sel.rangeCount) return startTts(0);
    const node = sel.anchorNode;
    const sent = (node.nodeType === 1 ? node : node.parentElement).closest('.sent');
    const idx = sent ? +sent.dataset.si - sentBase() : 0;
    clearSelection();
    startTts(Math.max(0, idx));
  }

  /* 点页面上已有的高亮：改色 / 问 AI / 删除 */
  function openHlPop(mark) {
    const aid = mark.dataset.aid;
    const a = annById(aid);
    if (!a) return;
    const pop = $('#hl-pop');
    pop.innerHTML = `
      <div class="sel-dots">${AR.HL.map(
        (c) =>
          `<button class="sel-dot ${c === a.color ? 'is-on' : ''}" style="--c:var(--hl-${c})" data-act="hl-color" data-arg="${c}" data-tip="${AR.HL_LABEL[c]}" aria-label="${AR.HL_LABEL[c]}"></button>`
      ).join('')}</div>
      <span class="sel-sep"></span>
      <button class="sel-btn is-ai" data-act="hl-ask">${ic('sparkle')}问 AI</button>
      <button class="sel-btn" data-act="hl-note">${ic('note')}笔记</button>
      <button class="sel-btn danger" data-act="hl-del">${ic('trash')}删除</button>`;
    pop.hidden = false;
    $('#sel-bar').hidden = true;
    const r = mark.getBoundingClientRect();
    const bw = pop.offsetWidth;
    const bh = pop.offsetHeight;
    const below = r.top - bh - 12 < 0;
    pop.classList.toggle('is-below', below);
    pop.style.left = Math.max(bw / 2 + 8, Math.min(window.innerWidth - bw / 2 - 8, r.left + r.width / 2)) + 'px';
    pop.style.top = (below ? r.bottom + 10 : r.top - 10) + 'px';
    S.hlAid = aid;
  }

  /* 矩形框选 */
  function layoutRectLayer() {
    const layer = $('#rect-layer');
    const inner = pageEl(S.page) && pageEl(S.page).querySelector('.page-inner');
    if (!inner) return;
    const pager = $('#pager');
    layer.style.left = pager.offsetLeft + inner.offsetLeft + 'px';
    layer.style.top = pager.offsetTop + inner.offsetTop + 'px';
    layer.style.width = inner.offsetWidth + 'px';
    layer.style.height = inner.offsetHeight + 'px';
  }

  function toggleRect(on) {
    S.rect = on == null ? !S.rect : on;
    const layer = $('#rect-layer');
    layer.hidden = !S.rect;
    $('#rect-hint').hidden = !S.rect;
    if (S.rect) {
      clearSelection();
      layoutRectLayer();
    }
  }

  let rs = null;
  const layer = $('#rect-layer');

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
    const inner = pageEl(S.page) && pageEl(S.page).querySelector('.page-inner');
    const pr = inner ? inner.getBoundingClientRect() : null;
    const lr = layer.getBoundingClientRect();
    if (pr && w > 14 && h > 14) {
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
    if (S.left.tab === 'notes') renderLeft();
  });

  function renderRectAnnotations() {
    $$('.rect-saved', $('#pager')).forEach((e) => e.remove());
    if (!S.book) return;
    for (const a of S.userAnn) {
      if (a.bookId !== S.book.id || a.kind !== 'rect') continue;
      const inner = pageEl(a.page) && pageEl(a.page).querySelector('.page-inner');
      if (!inner) continue;
      const el = document.createElement('div');
      el.className = 'rect-saved';
      el.dataset.aid = a.id;
      el.style.cssText = `--c:var(--hl-${a.color});left:${a.rect.x * 100}%;top:${a.rect.y * 100}%;width:${a.rect.w * 100}%;height:${a.rect.h * 100}%`;
      inner.appendChild(el);
    }
  }

  /* ---------------------------------------------------------------- 朗读 */
  function ttsList() {
    if (!S.book) return [];
    const per = S.layout === 'spread' ? 2 : 1;
    const out = [];
    for (let i = 0; i < per; i++) {
      const p = S.page + i;
      if (p < pageCount(S.book)) out.push(...AR.pageSentences(S.book, p));
    }
    return out;
  }

  function markSpeaking() {
    $$('.sent.is-speaking', $('#pager')).forEach((e) => e.classList.remove('is-speaking'));
    if (!S.book || S.tts.state === 'idle') return;
    const el = $(`.sent[data-si="${sentBase() + S.tts.i}"]`, $('#pager'));
    if (el) {
      el.classList.add('is-speaking');
      el.scrollIntoView({ block: 'center', behavior: 'smooth' });
    }
  }

  function scheduleTts() {
    clearTimeout(S.tts.timer);
    if (S.tts.state !== 'playing') return;
    const cur = ttsList()[S.tts.i] || '';
    const ms = Math.max(1100, cur.length * 105) / S.tts.rate;
    S.tts.timer = setTimeout(nextSentence, ms);
  }

  function startTts(from) {
    if (!S.book) return;
    S.tts.state = 'playing';
    const list = ttsList();
    S.tts.i = from != null ? Math.max(0, Math.min(list.length - 1, from)) : S.tts.i >= list.length ? 0 : S.tts.i;
    markSpeaking();
    scheduleTts();
    renderTtsBar();
    renderToolbar();
  }

  function pauseTts() {
    clearTimeout(S.tts.timer);
    S.tts.state = 'paused';
    renderTtsBar();
  }

  function stopTts(silent) {
    clearTimeout(S.tts.timer);
    if (S.tts.state === 'idle' && !silent) return;
    S.tts.state = 'idle';
    S.tts.i = 0;
    $$('.sent.is-speaking', $('#pager')).forEach((e) => e.classList.remove('is-speaking'));
    if (S.book) {
      renderTtsBar();
      renderToolbar();
    }
    if (!silent) toast('已停止朗读', 'stop');
  }

  function nextSentence() {
    const list = ttsList();
    const per = S.layout === 'spread' ? 2 : 1;
    if (S.tts.i + 1 < list.length) {
      S.tts.i++;
    } else if (S.page + per < pageCount(S.book)) {
      goto(S.page + per, { keepTts: true });
      S.tts.i = 0;
    } else {
      stopTts(true);
      toast('这一本读完了', 'check');
      return;
    }
    markSpeaking();
    scheduleTts();
    renderTtsBar();
  }

  function prevSentence() {
    if (S.tts.i > 0) {
      S.tts.i--;
    } else if (S.page > 0) {
      const per = S.layout === 'spread' ? 2 : 1;
      goto(Math.max(0, S.page - per), { keepTts: true });
      S.tts.i = Math.max(0, ttsList().length - 1);
    }
    markSpeaking();
    scheduleTts();
    renderTtsBar();
  }

  function renderTtsBar() {
    const bar = $('#tts-bar');
    const active = S.tts.state !== 'idle';
    bar.hidden = !active;
    if (!active || !S.book) return;
    const list = ttsList();
    bar.classList.toggle('is-paused', S.tts.state === 'paused');
    const mode = TTS_MODE.find((m) => m[0] === S.tts.mode);
    bar.innerHTML = `
      <span class="tts-wave" aria-hidden="true"><i></i><i></i><i></i></span>
      <span class="tts-count">${list.length ? S.tts.i + 1 : 0}/${list.length}</span>
      <span class="tts-sent">${esc(list[S.tts.i] || '')}</span>
      <div class="tts-ctl">
        <button class="icon-btn" data-act="tts-restart" data-tip="从头读" aria-label="从头读">${ic('sync')}</button>
        <button class="icon-btn" data-act="tts-prev" data-tip="上一句" aria-label="上一句">${ic('prev')}</button>
        <button class="icon-btn is-play" data-act="tts-toggle" data-tip="${S.tts.state === 'paused' ? '继续' : '暂停'} · 空格" aria-label="播放或暂停">${ic(S.tts.state === 'paused' ? 'play' : 'pause')}</button>
        <button class="icon-btn" data-act="tts-next" data-tip="下一句" aria-label="下一句">${ic('next')}</button>
      </div>
      <div class="tts-opts">
        <button class="btn sm ghost" data-act="tts-rate-menu" data-tip="语速">${ic('speed', 'ic-16')}${S.tts.rate}×</button>
        <button class="btn sm ghost tts-engine-btn" data-act="tts-mode-menu" data-tip="引擎策略">${ic('volume', 'ic-16')}${mode ? mode[1] : ''}</button>
        <button class="icon-btn" data-act="tts-stop" data-tip="停止朗读" aria-label="停止">${ic('close')}</button>
      </div>`;
  }

  /* ---------------------------------------------------------------- 浮层 */
  function openMenu(items, anchor, opts = {}) {
    closeMenu();
    const host = $('#menu-host');
    host.innerHTML = `<div class="menu">${items
      .map((it) => {
        if (it.sep) return '<div class="menu-sep"></div>';
        if (it.group) return `<div class="menu-label">${esc(it.group)}</div>`;
        return `<button class="menu-item ${it.danger ? 'danger' : ''} ${it.on ? 'is-on' : ''}" data-act="${it.act}" data-arg="${it.arg == null ? '' : esc(String(it.arg))}">
          ${ic(it.icon || 'dot')}<span>${esc(it.text)}</span>
          ${it.tail ? `<span class="tail">${esc(it.tail)}</span>` : ''}
          ${it.kbd ? `<span class="kbd">${esc(it.kbd)}</span>` : ''}</button>`;
      })
      .join('')}</div>`;
    const menu = host.firstChild;
    const rect = anchor.getBoundingClientRect();
    const mw = menu.offsetWidth;
    const mh = menu.offsetHeight;
    let top = rect.bottom + 6;
    if (top + mh > window.innerHeight - 8) top = Math.max(8, rect.top - 6 - mh);
    let left = opts.align === 'left' ? rect.left : rect.right - mw;
    left = Math.max(8, Math.min(window.innerWidth - mw - 8, left));
    menu.style.top = top + 'px';
    menu.style.left = left + 'px';
    menu.style.right = 'auto';
    const close = (e) => {
      if (e && e.target.closest && e.target.closest('.menu')) return;
      closeMenu();
      document.removeEventListener('pointerdown', close, true);
    };
    setTimeout(() => document.addEventListener('pointerdown', close, true), 0);
  }
  function closeMenu() {
    $('#menu-host').innerHTML = '';
  }

  /* 提示 */
  let tipHost = null;
  function hideTip() {
    if (!tipHost) return;
    $('#tip').hidden = true;
    tipHost = null;
  }
  function showTip(el) {
    const tip = $('#tip');
    tip.textContent = el.dataset.tip;
    tip.hidden = false;
    const r = el.getBoundingClientRect();
    const tw = tip.offsetWidth;
    const th = tip.offsetHeight;
    let x = r.left + r.width / 2;
    x = Math.max(tw / 2 + 6, Math.min(window.innerWidth - tw / 2 - 6, x));
    let y = r.top - 8;
    if (y - th < 6) y = r.bottom + 8 + th;
    tip.style.left = x + 'px';
    tip.style.top = y + 'px';
    tipHost = el;
  }

  /* 同步浮层 */
  function syncResultHTML() {
    const l = S.syncLog;
    if (!l) return '';
    return `<div class="sync-log">
        <div class="sync-log-row">${ic('checkCircle', 'ic-16')}推送<span class="num">${l.push} 本</span></div>
        <div class="sync-log-row">${ic('cloudDown', 'ic-16')}拉取<span class="num">${l.pull} 本</span></div>
        <div class="sync-log-row">${ic('trash', 'ic-16')}删除<span class="num">${l.del} 本</span></div>
      </div>
      ${
        l.conflict
          ? `<div class="conflict">
              <div class="conflict-key">${esc(l.conflict.key)}</div>
              <div class="conflict-vals"><div><small>本机</small>${esc(l.conflict.local)}</div><div><small>远端</small>${esc(l.conflict.remote)}</div></div>
              <div class="conflict-actions">
                <button class="btn sm block" data-act="conflict" data-arg="local">保留本机</button>
                <button class="btn sm block" data-act="conflict" data-arg="remote">保留远端</button>
              </div></div>`
          : ''
      }`;
  }

  function renderSyncPop() {
    const pending = S.books.filter((b) => b.sync === 'pending').length;
    $('#sync-pop').innerHTML = `
      <div class="pop-head"><span class="dot ok"></span>云同步已连接<span class="badge ok">${esc(AR.settings.sync.provider)}</span></div>
      <div class="pop-sub">上次同步 ${esc(AR.settings.sync.lastSync)} · ${S.books.length} 本书${pending ? ` · ${pending} 本待同步` : ''}</div>
      <div class="pop-counts">
        <div class="pop-count"><b>${S.syncLog ? S.syncLog.push : 0}</b><span>推送</span></div>
        <div class="pop-count"><b>${S.syncLog ? S.syncLog.pull : 0}</b><span>拉取</span></div>
        <div class="pop-count"><b>${S.syncLog ? S.syncLog.del : 0}</b><span>删除</span></div>
      </div>
      <button class="btn sm primary block" data-act="sync-now">${ic('sync', 'ic-16')}立即同步</button>
      <div id="sync-result">${syncResultHTML()}</div>`;
  }

  function openSyncPop() {
    S.syncPop = true;
    renderSyncPop();
    $('#sync-pop').hidden = false;
    if (S.win === 'reader') renderStatus();
    else renderLibStatus();
  }
  function closeSyncPop() {
    if (!S.syncPop) return;
    S.syncPop = false;
    $('#sync-pop').hidden = true;
    if (S.win === 'reader' && S.book) renderStatus();
    else if (S.win === 'library') renderLibStatus();
  }

  function syncNow() {
    const box = $('#sync-result');
    const btns = $$('[data-act="sync-now"]');
    btns.forEach((b) => (b.disabled = true));
    if (box) box.innerHTML = `<div class="sync-log"><div class="sync-log-row">${ic('sync', 'ic-16')}同步中…</div></div>`;
    setTimeout(() => {
      AR.settings.sync.lastSync = '刚刚';
      S.books.forEach((b) => {
        if (b.sync === 'pending') b.sync = 'synced';
      });
      S.syncLog = { push: 2, pull: 1, del: 0, conflict: { key: 'readerFontScale', local: '1.2', remote: '1.0' } };
      btns.forEach((b) => (b.disabled = false));
      if (S.syncPop) renderSyncPop();
      if (S.modal === 'settings' && S.settings.cat === 'sync') renderSettingsBody();
      if (S.win === 'reader') renderChrome();
      else renderLib();
      toast('同步完成', 'cloudCheck');
    }, 800);
  }

  /* 模态：设置 / 对话框 */
  function openModal(kind) {
    S.modal = kind;
    $('#modal').hidden = false;
    $('#scrim').classList.add('is-on');
  }
  function closeModal() {
    S.modal = null;
    S.dialog = null;
    $('#modal').hidden = true;
    $('#modal').innerHTML = '';
    $('#scrim').classList.remove('is-on');
  }

  function openDialog(dlg) {
    S.dialog = dlg;
    $('#modal').innerHTML = `<div class="modal-box ${dlg.wide ? '' : 'is-sm'}">
      <header class="modal-head"><h2>${esc(dlg.title)}</h2>
        <button class="icon-btn" data-act="dlg-close" aria-label="关闭">${ic('close', 'ic-18')}</button></header>
      <div class="dlg-body">${dlg.body}</div>
      ${
        dlg.actions
          ? `<footer class="modal-foot">${dlg.actions
              .map((a) => `<button class="btn ${a.cls || ''}" data-act="${a.act}" data-arg="${a.arg == null ? '' : esc(String(a.arg))}">${a.label}</button>`)
              .join('')}</footer>`
          : ''
      }
    </div>`;
    openModal('dialog');
    const f = $('#modal input, #modal textarea');
    if (f) setTimeout(() => f.focus(), 30);
  }

  /* ---------------------------------------------------------------- 设置 */
  function themeSwatch(t) {
    return `<button class="theme-swatch ${S.theme === t ? 'is-on' : ''}" data-act="theme" data-arg="${t}">
      <span class="theme-page" data-t="${t}"><i></i><i></i><i></i></span>${THEME_LABEL[t]}</button>`;
  }

  function setSyncHTML() {
    const st = AR.settings.sync;
    return `
      <div class="set-sec"><div class="set-sec-h">连接</div>
        <div class="set-sec-d">任何支持 WebDAV 的网盘都行（坚果云、Nextcloud、群晖…）。填应用密码，不要用登录密码。</div></div>
      <div class="set-row"><div class="set-row-l">服务器地址</div><div class="set-row-r"><input class="input mono" value="${esc(st.endpoint)}"></div></div>
      <div class="set-row"><div class="set-row-l">账号</div><div class="set-row-r"><input class="input" value="${esc(st.user)}"></div></div>
      <div class="set-row"><div class="set-row-l">应用密码</div><div class="set-row-r"><input class="input" type="password" value="••••••••••••"></div></div>
      <div class="set-row"><div class="set-row-l">同步目录</div><div class="set-row-r"><input class="input mono" value="${esc(st.root)}"></div></div>
      <div class="set-row"><div class="set-row-l">同时同步原书<small>占用云盘空间；关掉后云端只放标注与进度</small></div>
        <div class="set-row-r"><div class="set-inline"><button class="switch ${st.books ? 'is-on' : ''}" data-act="sync-books" aria-label="同时同步原书"></button><span class="field-hint">${st.books ? '已开启' : '已关闭'}</span></div></div></div>
      <div class="set-row"><div class="set-row-l">自动同步<small>打开书、退出、标注后自动同步</small></div>
        <div class="set-row-r"><div class="set-inline"><button class="switch ${st.auto ? 'is-on' : ''}" data-act="sync-auto" aria-label="自动同步"></button><span class="field-hint">${st.auto ? '已开启' : '已关闭'}</span></div></div></div>
      <div class="set-row"><div class="set-row-l">同步内容</div>
        <div class="set-row-r"><div class="rows">
          <div class="row"><span class="row-ic">${ic('highlight')}</span><span class="row-main"><span class="row-title">标注与笔记</span></span><span class="row-value">${S.books.length} 本 · ${S.books.reduce((s, b) => s + b.annotations, 0)} 条</span></div>
          <div class="row"><span class="row-ic">${ic('bookOpen')}</span><span class="row-main"><span class="row-title">阅读进度</span></span><span class="row-value">${S.books.length} 本</span></div>
          <div class="row"><span class="row-ic">${ic('sliders')}</span><span class="row-main"><span class="row-title">应用设置</span></span><span class="row-value">26 项</span></div>
          <div class="row"><span class="row-ic">${ic('chat')}</span><span class="row-main"><span class="row-title">对话记录</span></span><span class="row-value">${AR.conversations.length} 段</span></div>
        </div></div></div>
      <div class="set-row"><div class="set-row-l">立即同步<small>上次同步 ${esc(st.lastSync)}</small></div>
        <div class="set-row-r"><div class="set-inline"><button class="btn sm primary" data-act="sync-now">${ic('sync', 'ic-16')}开始同步</button></div>
        <div id="sync-result">${syncResultHTML()}</div></div></div>`;
  }

  function setAiHTML() {
    const st = AR.settings.ai;
    const presets = [
      ['openai', 'OpenAI', 'api.openai.com'],
      ['anthropic', 'Anthropic', 'api.anthropic.com'],
      ['deepseek', 'DeepSeek', 'api.deepseek.com'],
      ['local', '本机 / 自建', 'Ollama、vLLM…'],
    ];
    return `
      <div class="set-sec"><div class="set-sec-h">提供商</div>
        <div class="set-sec-d">换提供商只改接口地址与模型名；Key 存系统钥匙串，不写进 settings.json。</div></div>
      <div class="set-row"><div class="set-row-l">预设</div>
        <div class="set-row-r"><div class="preset-grid">${presets
          .map(
            ([id, name, host]) =>
              `<button class="preset ${st.preset === id ? 'is-on' : ''}" data-act="ai-preset" data-arg="${id}"><b>${name}</b><span>${host}</span></button>`
          )
          .join('')}</div></div></div>
      <div class="set-row"><div class="set-row-l">接口地址<small>填到 /v1 为止</small></div>
        <div class="set-row-r"><input class="input mono" id="ai-url" value="${esc(st.baseUrl)}"></div></div>
      <div class="set-row"><div class="set-row-l">模型</div>
        <div class="set-row-r"><input class="input mono" id="ai-model" value="${esc(st.model)}"></div></div>
      <div class="set-row"><div class="set-row-l">API Key</div>
        <div class="set-row-r"><div class="input-wrap"><input class="input" type="password" value="sk-••••••••••••••••"><span class="badge ok">${ic('lock')}钥匙串</span></div></div></div>
      <div class="set-row"><div class="set-row-l">连接测试</div>
        <div class="set-row-r"><div class="set-inline">
          <button class="btn sm" data-act="ai-test">${ic('bolt', 'ic-16')}测试连接</button>
          <button class="btn sm primary" data-act="ai-save">保存</button></div>
          <div id="ai-result"></div></div></div>
      <div class="set-sec"><div class="set-sec-h">联网搜索</div>
        <div class="set-sec-d">打开后模型可以调用 web_search；回答里会带来源。</div></div>
      <div class="set-row"><div class="set-row-l">允许 web_search</div>
        <div class="set-row-r"><div class="set-inline"><button class="switch ${st.webSearch ? 'is-on' : ''}" data-act="ai-web" aria-label="联网搜索"></button><span class="field-hint">${st.webSearch ? '已开启' : '已关闭'}</span></div></div></div>
      <div class="set-row"><div class="set-row-l">搜索后端</div>
        <div class="set-row-r"><input class="input mono" value="${esc(st.webBackend)}"></div></div>`;
  }

  function setTtsHTML() {
    return `
      <div class="set-sec"><div class="set-sec-h">语速</div>
        <div class="set-sec-d">朗读用这台设备自带的语音，不需要下载模型；能离线读，也不需要 API Key。</div></div>
      <div class="set-row"><div class="set-row-l">语速</div>
        <div class="set-row-r"><div class="rate-chips">${[0.7, 0.85, 1, 1.15, 1.3, 1.6, 2]
          .map((v) => `<button class="chip ${Math.abs(S.tts.rate - v) < 0.01 ? 'is-on' : ''}" data-act="tts-rate" data-arg="${v}">${v}×</button>`)
          .join('')}</div></div></div>
      <div class="set-row"><div class="set-row-l">引擎策略</div>
        <div class="set-row-r"><div class="radio-list">${TTS_MODE.map(
          ([id, label, desc]) =>
            `<button class="radio-row ${S.tts.mode === id ? 'is-on' : ''}" data-act="tts-mode" data-arg="${id}">
              <span class="radio-dot"></span>
              <span class="row-main"><span class="row-title">${label}</span><span class="row-sub">${desc}</span></span></button>`
        ).join('')}</div>
        <div class="player-engine">${ic('volume', 'ic-16')}<span>现在会出声：<b>${esc(S.tts.engine)}</b></span></div></div></div>
      <div class="set-sec"><div class="set-sec-h">在线语音</div>
        <div class="set-sec-d">OpenAI 兼容 /audio/speech。填了地址与 Key 就会在「自动 / 在线优先」里使用；音频按内容缓存，重复读同一页不再请求。</div></div>
      <div class="set-row"><div class="set-row-l">接口地址<small>含 /v1</small></div>
        <div class="set-row-r"><input class="input mono" placeholder="https://api.openai.com/v1" value="${esc(AR.settings.tts.online.baseUrl)}"></div></div>
      <div class="set-row"><div class="set-row-l">模型 / 音色</div>
        <div class="set-row-r"><div class="set-inline" style="align-items:stretch">
          <input class="input mono" style="flex:1" value="${esc(AR.settings.tts.online.model)}">
          <input class="input" style="flex:1" value="${esc(AR.settings.tts.online.voice)}"></div>
          <div class="set-inline"><button class="btn sm primary" data-act="ai-save">保存在线语音设置</button></div></div></div>`;
  }

  function setLookHTML() {
    const pdf = S.book && S.book.type === 'pdf';
    return `
      <div class="set-sec"><div class="set-sec-h">页面主题</div>
        <div class="set-sec-d">工具栏、面板、状态栏会跟着页面一起换色，不会出现「白纸配深色外壳」。</div></div>
      <div class="set-row"><div class="set-row-l">主题</div>
        <div class="set-row-r"><div class="theme-row">${THEME_ORDER.map(themeSwatch).join('')}</div></div></div>
      ${
        pdf
          ? `<div class="set-row"><div class="set-row-l">缩放<small>PDF 的字号是页面的一部分，改不了</small></div>
              <div class="set-row-r"><div class="set-inline">
                <button class="btn sm" data-act="zoom" data-arg="-1">${ic('zoomOut', 'ic-16')}</button>
                <span class="zoom-val">${Math.round(S.zoom * 100)}%</span>
                <button class="btn sm" data-act="zoom" data-arg="1">${ic('zoomIn', 'ic-16')}</button>
                <button class="btn sm ghost" data-act="zoom" data-arg="0">100%</button>
                <button class="btn sm ghost" data-act="zoom-fit">适应宽度</button></div></div></div>`
          : `<div class="set-row"><div class="set-row-l">字号</div>
              <div class="set-row-r"><div class="set-inline">
                <button class="btn sm" data-act="font" data-arg="-1">A−</button>
                <span class="zoom-val">${Math.round(S.fontScale * 100)}%</span>
                <button class="btn sm" data-act="font" data-arg="1">A+</button>
                <button class="btn sm ghost" data-act="font" data-arg="0">默认</button></div></div></div>
            <div class="set-row"><div class="set-row-l">行距</div>
              <div class="set-row-r"><div class="opt-row">${[1.4, 1.6, 1.8, 2.0]
                .map((v) => `<button class="chip ${Math.abs(S.lineHeight - v) < 0.01 ? 'is-on' : ''}" data-act="lh" data-arg="${v}">${v}×</button>`)
                .join('')}</div></div></div>
            <div class="set-row"><div class="set-row-l">字体</div>
              <div class="set-row-r"><div class="opt-row">${Object.keys(FONT_LABEL)
                .map((k) => `<button class="chip ${S.font === k ? 'is-on' : ''}" data-act="font-family" data-arg="${k}">${FONT_LABEL[k]}</button>`)
                .join('')}</div></div></div>`
      }
      <div class="set-row"><div class="set-row-l">版式</div>
        <div class="set-row-r"><div class="opt-row">${Object.keys(LAYOUT_LABEL)
          .map((k) => `<button class="chip ${S.layout === k ? 'is-on' : ''}" data-act="layout" data-arg="${k}">${LAYOUT_LABEL[k]}</button>`)
          .join('')}</div></div></div>
      <div class="set-row"><div class="set-row-l">侧栏<small>⌘B 左栏 · ⌘⇧B 右栏 · ⌘\ 两侧</small></div>
        <div class="set-row-r"><div class="set-inline">
          <button class="btn sm ${S.left.open ? 'primary' : ''}" data-act="left-toggle">左栏</button>
          <button class="btn sm ${S.right.open ? 'primary' : ''}" data-act="right-toggle">AI 右栏</button></div></div></div>`;
  }

  function setStorageHTML() {
    const size = S.books.reduce((s, b) => s + parseFloat(b.size), 0).toFixed(1);
    return `
      <div class="set-sec"><div class="set-sec-h">书库</div>
        <div class="set-sec-d">和移动端共用同一份书库，导入的书、标注、进度与对话都在里面。</div></div>
      <div class="set-row"><div class="set-row-l">位置</div>
        <div class="set-row-r"><input class="input mono" readonly value="~/Library/Application Support/AgentReader/library"></div></div>
      <div class="set-row"><div class="set-row-l">藏书</div>
        <div class="set-row-r"><div class="rows"><div class="row"><span class="row-ic">${ic('book')}</span><span class="row-main"><span class="row-title">全部</span></span><span class="row-value">${S.books.length} 本 · ${size} MB</span></div></div></div></div>
      <div class="set-sec"><div class="set-sec-h">缓存</div>
        <div class="set-sec-d">封面、朗读音频与渲染缓存。清掉不会丢数据。</div></div>
      <div class="set-row"><div class="set-row-l">缓存</div>
        <div class="set-row-r"><div class="set-inline"><button class="btn sm" data-act="clear-cache">${ic('trash', 'ic-16')}清除缓存（128 MB）</button></div></div></div>`;
  }

  function shortcutsHTML() {
    const rows = [
      ['命令面板', '⌘K'],
      ['设置', '⌘,'],
      ['搜索全文', '⌘F'],
      ['标注', '⌘⇧A'],
      ['AI 对话', '⌘J'],
      ['折叠两侧', '⌘\\'],
      ['左栏', '⌘B'],
      ['右栏', '⌘⇧B'],
      ['上一页 / 下一页', '← →'],
      ['缩放', '⌘+ ⌘−'],
      ['复位缩放', '⌘0'],
      ['朗读播放 / 暂停', '空格'],
      ['导入', '⌘I'],
      ['关闭浮层', 'Esc'],
    ];
    return `<div class="kbd-grid">${rows
      .map(
        ([label, keys]) =>
          `<div class="kbd-row"><span>${label}</span><span>${keys
            .split(' ')
            .map((k) => `<span class="kbd">${esc(k)}</span>`)
            .join('')}</span></div>`
      )
      .join('')}</div>`;
  }

  function setAboutHTML() {
    return `
      <div class="set-sec"><div class="set-sec-h">AgentReader</div>
        <div class="set-sec-d">桌面端 AI 文档阅读工具的 Kotlin Multiplatform 版本。这个页面是界面原型，数据都是示例。</div></div>
      <div class="set-row"><div class="set-row-l">版本</div>
        <div class="set-row-r"><div class="rows">
          <div class="row"><span class="row-ic">${ic('info')}</span><span class="row-main"><span class="row-title">版本</span></span><span class="row-value">0.9.0 (KMP)</span></div>
          <div class="row"><span class="row-ic">${ic('cloud')}</span><span class="row-main"><span class="row-title">检查更新</span></span><span class="row-value">已是最新</span></div>
          <div class="row"><span class="row-ic">${ic('shield')}</span><span class="row-main"><span class="row-title">开源许可</span></span><span class="row-value">Apache 2.0</span></div>
        </div></div></div>
      <div class="set-sec"><div class="set-sec-h">键盘快捷键</div></div>
      <div class="set-row"><div class="set-row-l">全局</div><div class="set-row-r">${shortcutsHTML()}</div></div>`;
  }

  function settingsBodyHTML() {
    const k = S.settings.cat;
    if (k === 'sync') return setSyncHTML();
    if (k === 'ai') return setAiHTML();
    if (k === 'tts') return setTtsHTML();
    if (k === 'look') return setLookHTML();
    if (k === 'storage') return setStorageHTML();
    return setAboutHTML();
  }

  function renderSettingsBody() {
    if (S.modal !== 'settings') return;
    $$('.set-nav-item', $('#modal')).forEach((b) => b.classList.toggle('is-on', b.dataset.arg === S.settings.cat));
    const el = $('#set-content');
    if (el) el.innerHTML = settingsBodyHTML();
  }

  function openSettings(cat) {
    if (cat) S.settings.cat = cat;
    $('#modal').innerHTML = `<div class="modal-box">
      <header class="modal-head"><span class="logo" aria-hidden="true">${ic('bookOpen', 'ic-18')}</span>
        <h2>设置</h2>
        <button class="icon-btn" data-act="settings-close" aria-label="关闭">${ic('close', 'ic-18')}</button></header>
      <div class="modal-body">
        <nav class="set-nav">${SET_CATS.map(
          ([id, label, icon]) =>
            `<button class="set-nav-item" data-act="set-cat" data-arg="${id}">${ic(icon)}<span>${label}</span></button>`
        ).join('')}</nav>
        <div class="set-content" id="set-content"></div>
      </div>
    </div>`;
    openModal('settings');
    renderSettingsBody();
  }

  /* ---------------------------------------------------------------- 命令面板 */
  function cmdkItems() {
    const items = [];
    S.books.forEach((b) =>
      items.push({ group: '书', icon: 'book', label: b.title, sub: `${b.author} · ${AR.stateLabel(b)}`, act: 'cmdk-open-book', arg: b.id })
    );
    [
      ['chat-new', '新建对话', 'sparkle', '⌘J'],
      ['tts', '朗读当前页', 'headphones', '空格'],
      ['search', '搜索全文', 'search', '⌘F'],
      ['theme', '切换主题', 'sun', ''],
      ['export', '导出对话 Markdown', 'share', ''],
      ['settings', '打开设置', 'settings', '⌘,'],
      ['sides', '折叠 / 展开两侧', 'split', '⌘\\'],
      ['fit', '适应宽度', 'maximize', ''],
      ['rect', '矩形框选', 'rect', ''],
      ['import', '导入文档', 'import', '⌘I'],
      ['library', '回到书架', 'home', ''],
      ['shortcuts', '键盘快捷键', 'command', ''],
    ].forEach(([id, label, icon, kbd]) => items.push({ group: '命令', icon, label, kbd, act: 'cmdk-cmd', arg: id }));
    if (S.book) {
      bookAnnotations(S.book.id).forEach((a) =>
        items.push({ group: '标注', icon: 'highlight', label: a.text, sub: annLocation(a), act: 'cmdk-ann', arg: a.id })
      );
    }
    return items;
  }

  function renderCmdkList() {
    const q = S.cmdk.q.trim().toLowerCase();
    const items = cmdkItems().filter((it) => !q || `${it.label} ${it.sub || ''}`.toLowerCase().includes(q));
    S.cmdk.items = items;
    if (S.cmdk.idx >= items.length) S.cmdk.idx = 0;
    const list = $('#cmdk-list');
    if (!items.length) {
      list.innerHTML = `<div class="empty" style="padding:28px 16px"><div class="empty-text">没有匹配的书、命令或标注</div></div>`;
      return;
    }
    let html = '';
    let group = null;
    items.forEach((it, i) => {
      if (it.group !== group) {
        group = it.group;
        html += `<div class="cmdk-group">${group}</div>`;
      }
      const label = q ? hlSnippet(it.label, S.cmdk.q.trim()) : esc(it.label);
      html += `<button class="cmdk-item ${i === S.cmdk.idx ? 'is-on' : ''}" data-act="cmdk-run" data-arg="${i}">
        ${ic(it.icon)}<span>${label}</span>${it.sub ? `<em>${esc(it.sub)}</em>` : ''}${it.kbd ? `<span class="kbd">${esc(it.kbd)}</span>` : ''}</button>`;
    });
    list.innerHTML = html;
    const on = $('.cmdk-item.is-on', list);
    if (on) on.scrollIntoView({ block: 'nearest' });
  }

  function openCmdk() {
    S.cmdk.open = true;
    S.cmdk.q = '';
    S.cmdk.idx = 0;
    $('#cmdk').innerHTML = `<div class="cmdk-box">
      <div class="cmdk-input">${ic('search', 'ic-18')}
        <input id="cmdk-q" placeholder="搜索书名、命令、标注…" autocomplete="off">
        <span class="kbd">Esc</span></div>
      <div class="cmdk-list" id="cmdk-list"></div>
      <div class="cmdk-foot"><span><span class="kbd">↑</span><span class="kbd">↓</span>选择</span><span><span class="kbd">↵</span>执行</span><span><span class="kbd">Esc</span>关闭</span></div>
    </div>`;
    $('#cmdk').hidden = false;
    $('#scrim').classList.add('is-on');
    renderCmdkList();
    const input = $('#cmdk-q');
    setTimeout(() => input.focus(), 20);
    input.addEventListener('input', () => {
      S.cmdk.q = input.value;
      S.cmdk.idx = 0;
      renderCmdkList();
    });
    input.addEventListener('keydown', (e) => {
      const n = S.cmdk.items.length;
      if (e.key === 'ArrowDown') {
        e.preventDefault();
        if (n) S.cmdk.idx = (S.cmdk.idx + 1) % n;
        renderCmdkList();
      } else if (e.key === 'ArrowUp') {
        e.preventDefault();
        if (n) S.cmdk.idx = (S.cmdk.idx - 1 + n) % n;
        renderCmdkList();
      } else if (e.key === 'Enter') {
        e.preventDefault();
        cmdkRun(S.cmdk.idx);
      }
    });
  }

  function closeCmdk() {
    if (!S.cmdk.open) return;
    S.cmdk.open = false;
    $('#cmdk').hidden = true;
    $('#cmdk').innerHTML = '';
    if (!S.modal) $('#scrim').classList.remove('is-on');
  }

  function cmdkRun(i) {
    const it = S.cmdk.items[i];
    if (!it) return;
    closeCmdk();
    if (it.act === 'cmdk-open-book') return openBook(it.arg);
    if (it.act === 'cmdk-ann') {
      if (!S.book) return;
      return annGo(it.arg);
    }
    const id = it.arg;
    if (id === 'chat-new') {
      if (!S.book) return toast('先打开一本书');
      return newChat();
    }
    if (id === 'tts') {
      if (!S.book) return toast('先打开一本书');
      return S.tts.state === 'idle' ? startTts(0) : stopTts();
    }
    if (id === 'search') {
      if (!S.book) return toast('先打开一本书');
      S.left.tab = 'search';
      return toggleLeft(true);
    }
    if (id === 'theme') return setTheme(THEME_ORDER[(THEME_ORDER.indexOf(S.theme) + 1) % 3]);
    if (id === 'export') return toast('已导出 conversation.md', 'share');
    if (id === 'settings') return openSettings();
    if (id === 'sides') {
      if (!S.book) return;
      const both = S.left.open || S.right.open;
      S.left.open = !both;
      S.right.open = !both;
      return renderReader();
    }
    if (id === 'fit') return S.book ? zoomFit() : null;
    if (id === 'rect') {
      if (!S.book) return toast('先打开一本书');
      return toggleRect(true);
    }
    if (id === 'import') return openImport();
    if (id === 'library') return showLib();
    if (id === 'shortcuts') return openShortcuts();
  }

  function openShortcuts() {
    openDialog({ title: '键盘快捷键', body: shortcutsHTML(), wide: true });
  }

  /* ---------------------------------------------------------------- 缩放 */
  function zoom(dir) {
    if (!S.book) return;
    if (dir === 0) S.zoom = 1;
    else S.zoom = Math.max(0.5, Math.min(3, +(S.zoom * (dir > 0 ? 1.2 : 1 / 1.2)).toFixed(2)));
    applyAppearance();
    renderChrome();
    if (S.rect) layoutRectLayer();
    if (S.modal === 'settings' && S.settings.cat === 'look') renderSettingsBody();
  }

  function zoomFit() {
    if (!S.book) return;
    if (S.book.type === 'epub') {
      S.zoom = 1;
    } else {
      const canvas = $('#canvas');
      const avail = canvas.clientWidth - 52;
      S.zoom = Math.max(0.5, Math.min(3, +(avail / 700).toFixed(2)));
    }
    applyAppearance();
    renderChrome();
    toast(`已适应宽度 · ${Math.round(S.zoom * 100)}%`, 'maximize');
  }

  /* ---------------------------------------------------------------- 导入 */
  function openImport() {
    openDialog({
      title: '导入文档',
      body: `<div class="preset-grid" style="grid-template-columns:repeat(3,minmax(0,1fr))">
          <button class="preset" data-act="import-pick" data-arg="files"><b>从文件导入</b><span>PDF、EPUB</span></button>
          <button class="preset" data-act="import-pick" data-arg="cloud"><b>从云端下载</b><span>同步里的原书</span></button>
          <button class="preset" data-act="import-pick" data-arg="folder"><b>导入文件夹</b><span>整目录扫描</span></button>
        </div>
        <div class="field-hint" style="margin-top:12px">导入的书会放进本机书库，和移动端共用同一份数据；标注、进度与对话都跟着书走。</div>`,
    });
  }

  function importPick(arg) {
    const body = $('.dlg-body');
    if (!body) return;
    body.innerHTML = `<div class="import-progress">
      <div class="name">${ic('file', 'ic-18')}<span>${arg === 'cloud' ? '从云端下载原书…' : '阅读的边界.epub'}</span></div>
      <div class="progress"><i id="imp-bar" style="width:0%"></i></div>
      <div class="field-hint" id="imp-hint">计算校验和…</div></div>`;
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
  }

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
    closeModal();
    showLib();
    toast(`已导入《${b.title}》`, 'check');
  }

  /* ================================================================ 动作表 */
  const ACT = {
    /* 窗口与工具栏 */
    'reader-back'() {
      showLib();
    },
    'left-toggle'() {
      toggleLeft();
    },
    'right-toggle'() {
      toggleRight();
    },
    'theme-cycle'() {
      setTheme(THEME_ORDER[(THEME_ORDER.indexOf(S.theme) + 1) % 3]);
    },
    'reader-menu'(arg, el) {
      const bm = (S.bookmarks[S.book.id] || []).includes(S.page);
      openMenu(
        [
          { icon: 'rect', label: null, text: S.rect ? '退出框选' : '矩形框选', act: 'rect-toggle', on: S.rect },
          { icon: 'bookmark', text: bm ? '移除当前页书签' : '给当前页加书签', act: 'bm-toggle' },
          { icon: 'headphones', text: S.tts.state === 'idle' ? '朗读这一页' : '停止朗读', act: 'tts-menu', kbd: '空格' },
          { sep: true },
          { icon: 'panelLeft', text: S.left.open ? '折叠左栏' : '展开左栏', act: 'left-toggle', kbd: '⌘B' },
          { icon: 'panelRight', text: S.right.open ? '折叠 AI 右栏' : '展开 AI 右栏', act: 'right-toggle', kbd: '⌘⇧B' },
          { icon: 'maximize', text: '适应宽度', act: 'zoom-fit' },
          { sep: true },
          { icon: 'share', text: '导出标注（Markdown）', act: 'export-notes' },
          { icon: 'command', text: '键盘快捷键', act: 'shortcuts' },
          { icon: 'home', text: '回到书架', act: 'reader-back' },
        ],
        el
      );
    },
    shortcuts() {
      closeMenu();
      openShortcuts();
    },
    'export-notes'() {
      closeMenu();
      toast('已导出 annotations.md', 'share');
    },
    layout(arg) {
      if (!S.book) return;
      S.layout = arg;
      applyLayout();
      goto(S.page, { force: true });
      if (S.modal === 'settings' && S.settings.cat === 'look') renderSettingsBody();
    },
    zoom(arg) {
      closeMenu();
      zoom(+arg);
    },
    'zoom-fit'() {
      closeMenu();
      zoomFit();
    },
    theme(arg) {
      setTheme(arg);
    },
    font(arg) {
      if (arg === '0') S.fontScale = 1;
      else S.fontScale = Math.max(0.8, Math.min(1.8, +(S.fontScale + +arg * 0.1).toFixed(2)));
      applyAppearance();
      if (S.modal === 'settings' && S.settings.cat === 'look') renderSettingsBody();
    },
    lh(arg) {
      S.lineHeight = +arg;
      applyAppearance();
      if (S.modal === 'settings' && S.settings.cat === 'look') renderSettingsBody();
    },
    'font-family'(arg) {
      S.font = arg;
      applyAppearance();
      if (S.modal === 'settings' && S.settings.cat === 'look') renderSettingsBody();
    },

    /* 左栏 */
    'left-tab'(arg) {
      S.left.tab = arg;
      renderLeft();
    },
    'toc-go'(arg) {
      goto(+arg);
    },
    'notes-color'(arg) {
      S.notesColor = arg;
      renderLeft();
    },
    'ann-go'(arg) {
      annGo(arg);
    },
    'ann-ask'(arg) {
      annAsk(arg);
    },
    'ann-note'(arg) {
      const a = annById(arg);
      if (!a) return;
      openDialog({
        title: '标注笔记',
        body: `<div class="insp-note" style="--c:var(--hl-${a.color})">「${esc(a.text)}」</div>
          <div class="field"><textarea class="textarea" id="note-input" placeholder="写下你的想法…">${esc(a.note || '')}</textarea></div>`,
        actions: [
          { label: '取消', act: 'dlg-close' },
          { label: '保存', act: 'note-save', arg, cls: 'primary' },
        ],
      });
    },
    'note-save'(arg) {
      const a = annById(arg);
      const v = ($('#note-input') || {}).value || '';
      if (a) a.note = v.trim();
      closeModal();
      if (S.book && S.left.tab === 'notes') renderLeft();
      toast('笔记已保存');
    },
    'ann-del'(arg) {
      annDelete(arg);
    },
    'search-hit'(arg) {
      S.search.idx = +arg;
      markHit();
    },
    'search-prev'() {
      searchStep(-1);
    },
    'search-next'() {
      searchStep(1);
    },
    'bm-add'() {
      const list = S.bookmarks[S.book.id] || (S.bookmarks[S.book.id] = []);
      if (!list.includes(S.page)) {
        list.push(S.page);
        list.sort((a, b) => a - b);
        toast('已添加书签', 'bookmark');
      } else {
        toast('这一页已经有书签了', 'bookmark');
      }
      renderLeft();
    },
    'bm-toggle'() {
      closeMenu();
      const list = S.bookmarks[S.book.id] || (S.bookmarks[S.book.id] = []);
      const i = list.indexOf(S.page);
      if (i >= 0) {
        list.splice(i, 1);
        toast('已移除书签', 'bookmark');
      } else {
        list.push(S.page);
        list.sort((a, b) => a - b);
        toast('已添加书签', 'bookmark');
      }
      if (S.left.tab === 'marks') renderLeft();
    },
    'bm-go'(arg) {
      goto(+arg, { force: true });
    },
    'bm-del'(arg) {
      const list = S.bookmarks[S.book.id] || [];
      S.bookmarks[S.book.id] = list.filter((p) => p !== +arg);
      renderLeft();
      toast('已删除书签', 'trash');
    },

    /* 画布 */
    'page-prev'() {
      goto(S.page - (S.layout === 'spread' ? 2 : 1));
    },
    'page-next'() {
      goto(S.page + (S.layout === 'spread' ? 2 : 1));
    },
    'rect-toggle'() {
      closeMenu();
      toggleRect();
    },

    /* 选中工具条 */
    'sel-hl'(arg) {
      highlightSelection(arg);
    },
    'sel-quote'() {
      quoteSelection();
    },
    'sel-explain'() {
      askSelection('explain');
    },
    'sel-translate'() {
      askSelection('translate');
    },
    'sel-copy'() {
      const text = selectedText();
      if (!text) return;
      if (navigator.clipboard) navigator.clipboard.writeText(text).catch(() => {});
      clearSelection();
      toast('已复制', 'copy');
    },
    'sel-speak'() {
      speakSelection();
    },
    'hl-color'(arg) {
      const a = annById(S.hlAid);
      if (!a) return;
      a.color = arg;
      $$(`[data-aid="${a.id}"]`, $('#pager')).forEach((m) => {
        if (m.classList.contains('rect-saved')) return;
        m.className = m.className.replace(/hl-\w+/, 'hl-' + arg);
      });
      renderRectAnnotations();
      $('#hl-pop').hidden = true;
      if (S.left.tab === 'notes') renderLeft();
      toast(`已改为${AR.HL_LABEL[arg]}`, 'highlight');
    },
    'hl-ask'() {
      const id = S.hlAid;
      $('#hl-pop').hidden = true;
      annAsk(id);
    },
    'hl-note'() {
      const id = S.hlAid;
      $('#hl-pop').hidden = true;
      ACT['ann-note'](id);
    },
    'hl-del'() {
      const id = S.hlAid;
      $('#hl-pop').hidden = true;
      annDelete(id);
    },

    /* 对话 */
    ctx(arg) {
      if (arg === 'sel') {
        const text = selectedText();
        if (!text) {
          toast('先在页面上选中一段文字', 'quote');
          return;
        }
        S.chat.quote = text;
        clearSelection();
      } else {
        S.chat.ctx[arg] = !S.chat.ctx[arg];
      }
      renderChatCtx();
      renderChatFoot();
      focusChatInput();
    },
    'quote-clear'() {
      S.chat.quote = null;
      renderChatFoot();
    },
    mention(arg) {
      const input = $('#chat-input');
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
      closeMenu();
      newChat();
    },
    'chat-history'(arg, el) {
      const conv = currentConv();
      const list = AR.conversations.filter((c) => c.bookId === S.book.id);
      openMenu(
        [
          { icon: 'plus', text: '新建对话', act: 'chat-new' },
          { sep: true },
          ...list.map((c) => ({
            icon: 'chat',
            text: c.title,
            tail: c.updated,
            act: 'chat-select',
            arg: c.id,
            on: c === conv,
          })),
        ],
        el
      );
    },
    'chat-select'(arg) {
      closeMenu();
      S.chat.conv = AR.conversations.find((c) => c.id === arg) || null;
      S.chat.streaming = false;
      renderChat();
    },
    'chat-menu'(arg, el) {
      openMenu(
        [
          { group: '导出' },
          { icon: 'file', text: 'Markdown', act: 'chat-export', arg: 'md' },
          { icon: 'file', text: '单文件 HTML', act: 'chat-export', arg: 'html' },
          { icon: 'file', text: 'JSON', act: 'chat-export', arg: 'json' },
          { sep: true },
          { icon: 'edit', text: '重命名', act: 'chat-rename' },
          { icon: 'trash', text: '删除这段对话', act: 'chat-del', danger: true },
        ],
        el
      );
    },
    'chat-export'(arg) {
      closeMenu();
      toast(`已导出 conversation.${arg}`, 'share');
    },
    'chat-rename'() {
      closeMenu();
      const conv = currentConv();
      openDialog({
        title: '重命名对话',
        body: `<div class="field"><input class="input" id="rename-input" value="${esc(conv ? conv.title : '')}" placeholder="对话标题"></div>`,
        actions: [
          { label: '取消', act: 'dlg-close' },
          { label: '保存', act: 'chat-rename-save', cls: 'primary' },
        ],
      });
    },
    'chat-rename-save'() {
      const conv = currentConv();
      const v = ($('#rename-input') || {}).value || '';
      if (conv && v.trim()) conv.title = v.trim();
      closeModal();
      renderChat();
      toast('已重命名');
    },
    'chat-del'() {
      closeMenu();
      const conv = currentConv();
      if (conv) AR.conversations = AR.conversations.filter((c) => c !== conv);
      S.chat.conv = null;
      S.chat.streaming = false;
      renderChat();
      toast('已删除对话', 'trash');
    },
    cite(arg) {
      goto(+arg, { force: true, keepTts: true });
      toast('已跳到引用位置', 'page');
    },

    /* 朗读 */
    'tts-menu'() {
      closeMenu();
      if (S.tts.state === 'idle') startTts(0);
      else stopTts();
    },
    'tts-toggle'() {
      if (S.tts.state === 'playing') pauseTts();
      else if (S.tts.state === 'paused') startTts();
      else startTts(0);
    },
    'tts-prev'() {
      prevSentence();
    },
    'tts-next'() {
      nextSentence();
    },
    'tts-stop'() {
      stopTts();
    },
    'tts-restart'() {
      S.tts.i = 0;
      startTts(0);
    },
    'tts-rate'(arg) {
      S.tts.rate = +arg;
      closeMenu();
      scheduleTts();
      renderTtsBar();
      if (S.modal === 'settings' && S.settings.cat === 'tts') renderSettingsBody();
    },
    'tts-mode'(arg) {
      S.tts.mode = arg;
      S.tts.engine = TTS_ENGINE[arg];
      closeMenu();
      if (arg === 'onlyOnline' && !AR.settings.tts.online.baseUrl) {
        toast('还没配置在线语音，会直接报错', 'alert');
      }
      renderTtsBar();
      if (S.modal === 'settings' && S.settings.cat === 'tts') renderSettingsBody();
    },
    'tts-rate-menu'(arg, el) {
      openMenu(
        [0.7, 0.85, 1, 1.15, 1.3, 1.6, 2].map((v) => ({
          icon: 'speed',
          text: `${v}×`,
          act: 'tts-rate',
          arg: v,
          on: Math.abs(S.tts.rate - v) < 0.01,
        })),
        el
      );
    },
    'tts-mode-menu'(arg, el) {
      openMenu(
        TTS_MODE.map(([id, label]) => ({ icon: 'volume', text: label, act: 'tts-mode', arg: id, on: S.tts.mode === id })),
        el
      );
    },

    /* 书架 */
    filter(arg) {
      S.lib.filter = arg;
      S.lib.sel = [];
      renderLib();
    },
    sort(arg) {
      S.lib.sort = arg;
      closeMenu();
      renderLib();
    },
    'sort-menu'(arg, el) {
      openMenu(
        SORTS.map((s) => ({ icon: 'sort', text: s.label, act: 'sort', arg: s.id, on: S.lib.sort === s.id })),
        el
      );
    },
    view(arg) {
      S.lib.view = arg;
      renderLib();
    },
    'book-click'(arg, el, e) {
      bookClick(arg, e);
    },
    'open-book'(arg) {
      closeMenu();
      openBook(arg);
    },
    'open-ann'(arg) {
      const a = annById(arg);
      if (!a) return;
      openBook(a.bookId);
      S.left.tab = 'notes';
      renderReader();
      annGo(arg);
    },
    'open-ann-book'(arg) {
      closeMenu();
      openBook(arg);
      S.left.tab = 'notes';
      renderReader();
    },
    'book-state'(arg) {
      const b = bookById(arg);
      if (!b) return;
      b.state = b.state === 'done' ? 'reading' : 'done';
      closeMenu();
      renderLib();
      toast(b.state === 'done' ? '已标记为读完' : '已标记为在读');
    },
    'book-del'(arg) {
      closeMenu();
      const b = bookById(arg);
      if (!b) return;
      openDialog({
        title: '删除这本书？',
        body: `会连同《${esc(b.title)}》的标注、进度与对话一起删除；云端副本下次同步再处理。`,
        actions: [
          { label: '取消', act: 'dlg-close' },
          { label: '删除', act: 'book-del-confirm', arg, cls: 'danger' },
        ],
      });
    },
    'book-del-confirm'(arg) {
      S.books = S.books.filter((b) => b.id !== arg);
      S.userAnn = S.userAnn.filter((a) => a.bookId !== arg);
      S.lib.sel = S.lib.sel.filter((id) => id !== arg);
      if (S.lib.focus === arg) S.lib.focus = null;
      closeModal();
      renderLib();
      toast('已删除', 'trash');
    },
    'bulk-read'() {
      S.lib.sel.forEach((id) => {
        const b = bookById(id);
        if (b) b.state = 'done';
      });
      renderLib();
      toast(`已标记 ${S.lib.sel.length} 本为读完`);
    },
    'bulk-del'() {
      const n = S.lib.sel.length;
      openDialog({
        title: `删除选中的 ${n} 本书？`,
        body: '会连同标注、进度与对话一起删除；云端副本下次同步再处理。',
        actions: [
          { label: '取消', act: 'dlg-close' },
          { label: '删除', act: 'bulk-del-confirm', cls: 'danger' },
        ],
      });
    },
    'bulk-del-confirm'() {
      const n = S.lib.sel.length;
      S.books = S.books.filter((b) => !S.lib.sel.includes(b.id));
      S.userAnn = S.userAnn.filter((a) => !S.lib.sel.includes(a.bookId));
      S.lib.sel = [];
      S.lib.focus = null;
      closeModal();
      renderLib();
      toast(`已删除 ${n} 本`, 'trash');
    },
    'bulk-clear'() {
      S.lib.sel = [];
      renderLib();
    },
    import() {
      openImport();
    },
    'import-pick'(arg) {
      importPick(arg);
    },

    /* 同步 */
    'sync-pop'() {
      if (S.syncPop) closeSyncPop();
      else openSyncPop();
    },
    'sync-now'() {
      syncNow();
    },
    conflict(arg) {
      if (S.syncLog) S.syncLog.conflict = null;
      if (S.syncPop) renderSyncPop();
      if (S.modal === 'settings' && S.settings.cat === 'sync') renderSettingsBody();
      toast(arg === 'local' ? '已保留本机的值' : '已保留远端的值');
    },
    'sync-books'() {
      AR.settings.sync.books = !AR.settings.sync.books;
      renderSettingsBody();
    },
    'sync-auto'() {
      AR.settings.sync.auto = !AR.settings.sync.auto;
      renderSettingsBody();
    },

    /* 设置 */
    'settings-open'() {
      closeMenu();
      openSettings();
    },
    'settings-close'() {
      closeModal();
    },
    'set-cat'(arg) {
      S.settings.cat = arg;
      renderSettingsBody();
      const el = $('#set-content');
      if (el) el.scrollTop = 0;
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
      renderSettingsBody();
      if (S.book) renderChrome();
      else renderLibStatus();
    },
    'ai-web'() {
      AR.settings.ai.webSearch = !AR.settings.ai.webSearch;
      renderSettingsBody();
    },
    'ai-test'() {
      const box = $('#ai-result');
      if (!box) return;
      box.innerHTML = `<div class="sync-log"><div class="sync-log-row">${ic('sync', 'ic-16')}正在连接…</div></div>`;
      setTimeout(() => {
        const el = $('#ai-result');
        if (el) el.innerHTML = `<div class="sync-log"><div class="sync-log-row">${ic('checkCircle', 'ic-16')}连接成功<span class="num">412 ms</span></div></div>`;
      }, 600);
    },
    'ai-save'() {
      const url = $('#ai-url');
      const model = $('#ai-model');
      if (url) AR.settings.ai.baseUrl = url.value;
      if (model) AR.settings.ai.model = model.value;
      if (S.book) renderChrome();
      else renderLibStatus();
      toast('已保存');
    },
    'clear-cache'() {
      toast('缓存已清除', 'trash');
    },

    /* 浮层 */
    'scrim-close'() {
      if (S.cmdk.open) closeCmdk();
      else if (S.modal) closeModal();
      else if (S.syncPop) closeSyncPop();
    },
    'dlg-close'() {
      closeModal();
    },
    'cmdk-run'(arg) {
      cmdkRun(+arg);
    },
    'cmdk-cmd'(arg) {
      closeCmdk();
      cmdkRun(S.cmdk.items.findIndex((it) => it.arg === arg));
    },
  };

  /* ================================================================ 事件 */
  document.addEventListener('click', (e) => {
    const t = e.target.closest('[data-act]');
    if (!t) return;
    const fn = ACT[t.dataset.act];
    if (!fn) return;
    fn(t.dataset.arg, t, e);
  });

  /* 页面上已有的高亮：点一下弹出改色 / 问 AI / 删除 */
  $('#canvas').addEventListener('click', (e) => {
    const hl = e.target.closest('.hl[data-aid]');
    if (hl && !S.rect) {
      openHlPop(hl);
      return;
    }
    if (!$('#hl-pop').hidden && !e.target.closest('#hl-pop')) $('#hl-pop').hidden = true;
  });

  document.addEventListener('selectionchange', () => requestAnimationFrame(updateSelection));
  document.addEventListener('pointerdown', (e) => {
    hideTip();
    if (S.syncPop && !e.target.closest('#sync-pop, [data-act="sync-pop"]')) closeSyncPop();
    if (!$('#hl-pop').hidden && !e.target.closest('#hl-pop, .hl')) $('#hl-pop').hidden = true;
  });

  /* 工具提示 */
  document.addEventListener('pointerover', (e) => {
    const el = e.target.closest && e.target.closest('[data-tip]');
    if (!el) {
      hideTip();
      return;
    }
    if (el === tipHost) return;
    showTip(el);
  });
  document.addEventListener('scroll', hideTip, true);

  /* 连续滚动：滚动时更新当前页 */
  $('#canvas').addEventListener('scroll', () => {
    hideTip();
    if (!S.book || S.layout !== 'continuous') return;
    const pages = $$('.page', $('#pager'));
    let cur = 0;
    for (let i = 0; i < pages.length; i++) {
      if (pages[i].offsetTop <= $('#canvas').scrollTop + 140) cur = i;
    }
    if (cur !== S.page) {
      S.page = cur;
      S.book.page = cur;
      renderChrome();
    }
  });

  /* 书架：搜索、双击打开、右键菜单 */
  $('#lib-q').addEventListener('input', (e) => {
    S.lib.query = e.target.value;
    renderBooks();
    renderInspector();
  });
  document.addEventListener('dblclick', (e) => {
    const cell = e.target.closest('.bk[data-book]');
    if (cell) openBook(cell.dataset.book);
  });
  document.addEventListener('contextmenu', (e) => {
    const cell = e.target.closest('.bk[data-book]');
    const point = {
      getBoundingClientRect: () => ({ left: e.clientX, right: e.clientX, top: e.clientY, bottom: e.clientY, width: 0, height: 0 }),
    };
    if (cell) {
      e.preventDefault();
      const id = cell.dataset.book;
      if (!S.lib.sel.includes(id)) {
        S.lib.sel = [id];
        S.lib.focus = id;
        renderBooks();
        renderInspector();
        renderLibStatus();
      }
      const b = bookById(id);
      openMenu(
        [
          { icon: 'bookOpen', text: '打开', act: 'open-book', arg: id, tail: AR.stateLabel(b) },
          { icon: 'check', text: b.state === 'done' ? '标为在读' : '标记已读', act: 'book-state', arg: id },
          { icon: 'highlight', text: '查看标注', act: 'open-ann-book', arg: id, tail: `${b.annotations} 条` },
          { sep: true },
          { icon: 'trash', text: '删除', act: 'book-del', arg: id, danger: true },
        ],
        point,
        { align: 'left' }
      );
      return;
    }
    const ann = e.target.closest('.ann[data-aid]');
    if (ann) {
      e.preventDefault();
      const id = ann.dataset.aid;
      openMenu(
        [
          { icon: 'target', text: '跳到原文', act: 'ann-go', arg: id },
          { icon: 'sparkle', text: '问 AI', act: 'ann-ask', arg: id },
          { icon: 'note', text: '笔记', act: 'ann-note', arg: id },
          { sep: true },
          { icon: 'trash', text: '删除', act: 'ann-del', arg: id, danger: true },
        ],
        point,
        { align: 'left' }
      );
    }
  });

  /* 分隔条拖拽 */
  function bindSplitter(el, side) {
    el.addEventListener('pointerdown', (e) => {
      e.preventDefault();
      el.setPointerCapture(e.pointerId);
      el.classList.add('is-drag');
      const startX = e.clientX;
      const startW = side === 'left' ? S.left.w : S.right.w;
      const min = side === 'left' ? 220 : 300;
      const max = side === 'left' ? 420 : 560;
      const move = (ev) => {
        const dx = ev.clientX - startX;
        const w = Math.max(min, Math.min(max, side === 'left' ? startW + dx : startW - dx));
        if (side === 'left') {
          S.left.w = w;
          $('#r-left').style.setProperty('--left-w', w + 'px');
        } else {
          S.right.w = w;
          $('#r-right').style.setProperty('--right-w', w + 'px');
        }
      };
      const up = () => {
        el.classList.remove('is-drag');
        el.removeEventListener('pointermove', move);
        el.removeEventListener('pointerup', up);
        el.removeEventListener('pointercancel', up);
        if (S.rect) layoutRectLayer();
      };
      el.addEventListener('pointermove', move);
      el.addEventListener('pointerup', up);
      el.addEventListener('pointercancel', up);
    });
  }
  bindSplitter($('#spl-left'), 'left');
  bindSplitter($('#spl-right'), 'right');

  /* 对话输入框 */
  const chatInput = $('#chat-input');
  chatInput.addEventListener('input', () => {
    S.chat.draft = chatInput.value;
    growChatInput();
    updateMentions();
    const btn = $('#chat-send');
    if (btn && !S.chat.streaming) btn.disabled = !chatInput.value.trim();
  });
  chatInput.addEventListener('keydown', (e) => {
    if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
      e.preventDefault();
      sendChat();
    }
  });

  /* 键盘快捷键 */
  function escTop() {
    if (S.cmdk.open) return closeCmdk();
    if (S.modal) return closeModal();
    if ($('#menu-host').innerHTML) return closeMenu();
    if (S.syncPop) return closeSyncPop();
    if (!$('#hl-pop').hidden) return ($('#hl-pop').hidden = true);
    if (!$('#sel-bar').hidden) return clearSelection();
    if (S.rect) return toggleRect(false);
    if (S.book && S.search.q) {
      S.search = { q: '', hits: [], idx: 0 };
      clearSearchMarks();
      if (S.left.tab === 'search') renderLeft();
    }
  }

  document.addEventListener('keydown', (e) => {
    const mod = e.metaKey || e.ctrlKey;
    const k = e.key.toLowerCase();
    if (e.key === 'Escape') {
      e.preventDefault();
      escTop();
      return;
    }
    if (S.cmdk.open) return;
    if (mod && k === 'k') {
      e.preventDefault();
      S.cmdk.open ? closeCmdk() : openCmdk();
      return;
    }
    if (mod && k === ',') {
      e.preventDefault();
      openSettings();
      return;
    }
    if (mod && k === 'i') {
      e.preventDefault();
      openImport();
      return;
    }
    if (mod && k === 'f') {
      e.preventDefault();
      if (S.book) {
        S.left.tab = 'search';
        toggleLeft(true);
      } else {
        $('#lib-q').focus();
      }
      return;
    }
    if (mod && e.shiftKey && k === 'a') {
      e.preventDefault();
      if (S.book) setLeftTab('notes');
      return;
    }
    if (mod && k === 'j') {
      e.preventDefault();
      if (S.book) toggleRight(true);
      return;
    }
    if (mod && k === '\\') {
      e.preventDefault();
      if (!S.book) return;
      const both = S.left.open || S.right.open;
      S.left.open = !both;
      S.right.open = !both;
      renderReader();
      return;
    }
    if (mod && k === 'b') {
      e.preventDefault();
      if (!S.book) return;
      if (e.shiftKey) toggleRight();
      else toggleLeft();
      return;
    }
    if (mod && (k === '=' || k === '+')) {
      e.preventDefault();
      zoom(1);
      return;
    }
    if (mod && k === '-') {
      e.preventDefault();
      zoom(-1);
      return;
    }
    if (mod && k === '0') {
      e.preventDefault();
      zoom(0);
      return;
    }
    const inField = e.target.matches && e.target.matches('input, textarea');
    if (inField || !S.book || mod) return;
    if (e.key === 'ArrowLeft') {
      e.preventDefault();
      goto(S.page - (S.layout === 'spread' ? 2 : 1));
    } else if (e.key === 'ArrowRight') {
      e.preventDefault();
      goto(S.page + (S.layout === 'spread' ? 2 : 1));
    } else if (e.key === ' ') {
      e.preventDefault();
      ACT['tts-toggle']();
    }
  });

  window.addEventListener('resize', () => {
    if (S.rect) layoutRectLayer();
  });

  /* ================================================================ 外部驱动 */
  function closeAllOverlays() {
    closeMenu();
    closeCmdk();
    if (S.modal) closeModal();
    closeSyncPop();
    $('#hl-pop').hidden = true;
    $('#sel-bar').hidden = true;
    if (S.rect) toggleRect(false);
  }

  function demoSelection() {
    const page = pageEl(S.page);
    const sent = page ? $$('.sent', page)[1] : null;
    if (!sent) return;
    sent.scrollIntoView({ block: 'center' });
    const r = document.createRange();
    r.selectNodeContents(sent);
    const sel = window.getSelection();
    sel.removeAllRanges();
    sel.addRange(r);
    updateSelection();
  }

  function go(state, arg) {
    if (!state) return;
    const book = arg || 'b1';
    const m = /^theme-(light|sepia|dark)$/.exec(state);
    if (m) {
      setTheme(m[1]);
      return;
    }
    closeAllOverlays();
    if (state !== 'tts') stopTts(true);
    switch (state) {
      case 'library':
        S.lib.view = 'grid';
        showLib();
        break;
      case 'library-list':
        S.lib.view = 'list';
        showLib();
        break;
      case 'library-inspector':
        S.lib.view = 'grid';
        S.lib.sel = [book];
        S.lib.focus = book;
        showLib();
        break;
      case 'reader':
        S.left.open = true;
        S.right.open = true;
        S.layout = 'paged';
        openBook(book);
        break;
      case 'reader-spread':
        S.left.open = true;
        S.right.open = false;
        S.layout = 'spread';
        openBook('b2');
        break;
      case 'reader-continuous':
        S.left.open = true;
        S.right.open = true;
        S.layout = 'continuous';
        openBook(book);
        break;
      case 'immersive':
        S.left.open = false;
        S.right.open = false;
        S.layout = 'paged';
        openBook(book);
        break;
      case 'toc':
        S.left.tab = 'toc';
        S.left.open = true;
        S.right.open = true;
        openBook(book);
        break;
      case 'notes':
        S.left.tab = 'notes';
        S.left.open = true;
        S.right.open = true;
        openBook(book);
        break;
      case 'bookmarks':
        S.left.tab = 'marks';
        S.left.open = true;
        S.right.open = true;
        openBook(book);
        break;
      case 'search':
        S.left.tab = 'search';
        S.left.open = true;
        S.right.open = true;
        openBook(book);
        $('#search-q').value = '阅读';
        runSearch('阅读');
        break;
      case 'chat':
        S.right.open = true;
        S.left.open = true;
        openBook(book);
        break;
      case 'chat-empty':
        S.right.open = true;
        S.left.open = true;
        openBook(book);
        newChat();
        break;
      case 'chat-streaming':
        S.right.open = true;
        S.left.open = true;
        openBook(book);
        sendChat('这一章作者的核心论点是什么？');
        break;
      case 'select':
        S.left.open = true;
        S.right.open = true;
        openBook(book);
        demoSelection();
        break;
      case 'tts':
        S.left.open = true;
        S.right.open = true;
        openBook(book);
        startTts(0);
        break;
      case 'cmdk':
        if (!S.book) showLib();
        openCmdk();
        break;
      case 'sync-popover':
        if (!S.book) showLib();
        openSyncPop();
        break;
      case 'settings':
        openSettings('sync');
        break;
      case 'settings-sync':
        openSettings('sync');
        break;
      case 'settings-ai':
        openSettings('ai');
        break;
      case 'settings-tts':
        openSettings('tts');
        break;
      case 'settings-look':
        openSettings('look');
        break;
      case 'pdf':
        S.left.open = true;
        S.right.open = true;
        S.layout = 'paged';
        openBook('b2');
        break;
      default:
        break;
    }
  }

  window.addEventListener('message', (e) => {
    const m = e.data || {};
    if (m.type === 'ar-go') go(m.state, m.arg);
  });

  /* ================================================================ 初始化 */
  AR.books.forEach((b) => (b.annotations = AR.annotationsFor(b).length));
  AR.hydrateIcons();
  paintSelDots();
  renderLib();
  const hash = location.hash.replace('#', '');
  go(hash || 'library');
  window.AR_GO = go;
})();
