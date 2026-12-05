/* ==========================================================================
   入口页：设备切换 + 屏幕清单 + 设计说明
   ========================================================================== */
(function () {
  const $ = (s, r = document) => r.querySelector(s);
  const $$ = (s, r = document) => Array.from(r.querySelectorAll(s));

  const DEVICES = {
    phone: { label: '手机 · 390×844', w: 390, h: 844, status: 47, border: 11, src: 'mobile.html', kind: 'mobile' },
    tablet: { label: '平板 · 834×1112', w: 834, h: 1112, status: 0, border: 13, src: 'mobile.html', kind: 'mobile' },
    desktop: { label: '桌面 · 1440×900', w: 1440, h: 900, status: 0, border: 0, src: 'desktop.html', kind: 'desktop' },
  };
  const ORDER = ['phone', 'tablet', 'desktop'];

  const STATES = {
    mobile: [
      {
        group: '书架',
        items: [
          ['shelf', '书架'],
          ['notes-tab', '标注（全书库）'],
          ['chats-tab', '对话（全书库）'],
          ['import', '导入'],
          ['sort', '排序'],
          ['book-menu', '书籍菜单'],
        ],
      },
      {
        group: '阅读',
        items: [
          ['reader', '阅读（EPUB）'],
          ['immersive', '沉浸式（收起工具栏）'],
          ['pdf', '阅读（PDF）'],
          ['toc', '目录'],
          ['notes', '标注列表'],
          ['display', '显示'],
          ['search', '全文搜索'],
          ['select', '选中工具条'],
          ['rect', '矩形框选'],
          ['layout-continuous', '连续滚动'],
          ['layout-spread', '双页对开（平板）'],
        ],
      },
      {
        group: '对话',
        items: [
          ['chat', '对话'],
          ['chat-empty', '新对话'],
          ['chat-full', '全屏对话'],
        ],
      },
      {
        group: '朗读',
        items: [
          ['mini', '朗读迷你条'],
          ['player', '朗读播放器'],
        ],
      },
      {
        group: '设置',
        items: [
          ['settings', '设置'],
          ['settings-sync', '云同步'],
          ['settings-ai', '模型与接口'],
          ['settings-tts', '朗读'],
          ['settings-look', '阅读外观'],
        ],
      },
    ],
    desktop: [
      {
        group: '书架',
        items: [
          ['library', '书架（网格）'],
          ['library-list', '书架（列表）'],
          ['library-inspector', '检查器'],
        ],
      },
      {
        group: '阅读',
        items: [
          ['reader', '阅读（EPUB）'],
          ['pdf', '阅读（PDF）'],
          ['reader-spread', '双页对开'],
          ['reader-continuous', '连续滚动'],
          ['immersive', '沉浸式（折叠侧栏）'],
          ['toc', '目录'],
          ['notes', '标注'],
          ['search', '搜索'],
          ['bookmarks', '书签'],
          ['select', '选中工具条'],
        ],
      },
      {
        group: '对话',
        items: [
          ['chat', '对话'],
          ['chat-empty', '新对话'],
          ['chat-streaming', '流式输出中'],
        ],
      },
      { group: '朗读', items: [['tts', '朗读条']] },
      {
        group: '其它',
        items: [
          ['cmdk', '命令面板 ⌘K'],
          ['sync-popover', '同步浮层'],
          ['settings', '设置 ⌘,'],
          ['settings-sync', '云同步'],
          ['settings-ai', 'AI 模型'],
          ['settings-tts', '朗读'],
          ['settings-look', '阅读外观'],
        ],
      },
    ],
  };

  const DEFAULT_STATE = { mobile: 'shelf', desktop: 'library' };
  const THEMES = [
    ['light', '白纸', '#ffffff'],
    ['sepia', '护眼', '#f4ecd8'],
    ['dark', '夜间', '#111214'],
  ];

  const state = {
    mode: 'phone',
    cur: { mobile: DEFAULT_STATE.mobile, desktop: DEFAULT_STATE.desktop },
    theme: { mobile: 'light', desktop: 'light' },
    frames: {},
  };

  /* ---------------------------------------------------------------- 舞台 */
  function buildFrame(key) {
    const d = DEVICES[key];
    const wrap = document.createElement('div');
    wrap.className = 'h-frame-wrap';
    wrap.dataset.key = key;
    const frame = document.createElement('div');
    frame.className = 'h-frame ' + key;
    frame.style.width = d.w + 'px';
    frame.style.height = d.h + 'px';
    let inner = '';
    if (d.status) {
      inner += `<div class="h-status" style="height:${d.status}px">
        <span>9:41</span><span class="island"></span>
        <span class="icons">
          <svg viewBox="0 0 24 24" fill="currentColor"><path d="M2 20h2v-3H2zM7 20h2v-6H7zM12 20h2V9h-2zM17 20h2V5h-2z"/></svg>
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M3 9.5a13 13 0 0 1 18 0M6 13a8.5 8.5 0 0 1 12 0M9 16.5a4 4 0 0 1 6 0"/><circle cx="12" cy="19" r="1" fill="currentColor"/></svg>
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5"><rect x="2.5" y="7.5" width="17" height="9" rx="2.5"/><rect x="4.5" y="9.5" width="12" height="5" rx="1" fill="currentColor" stroke="none"/><path d="M21 10.5v3" stroke-width="2" stroke-linecap="round"/></svg>
        </span></div>`;
    }
    if (key === 'tablet') inner += '<span class="h-cam"></span>';
    inner += `<iframe src="${d.src}" style="width:${d.w}px;height:${d.h - d.status}px" title="${d.label}"></iframe>`;
    if (key === 'phone') inner += '<span class="h-home"></span>';
    frame.innerHTML = inner;
    wrap.appendChild(frame);
    const label = document.createElement('div');
    label.className = 'h-label';
    label.textContent = d.label;
    wrap.appendChild(label);
    const iframe = frame.querySelector('iframe');
    state.frames[key] = { wrap, frame, iframe, loaded: false };
    iframe.addEventListener('load', () => {
      state.frames[key].loaded = true;
      push(key);
    });
    return wrap;
  }

  function renderStage() {
    const stage = $('#stage');
    const keys = state.mode === 'all' ? ORDER : [state.mode];
    if (!state.frames.phone) {
      ORDER.forEach((k) => stage.appendChild(buildFrame(k)));
    }
    ORDER.forEach((k) => {
      const f = state.frames[k];
      f.wrap.style.display = keys.includes(k) ? '' : 'none';
      f.frame.dataset.theme = state.theme[DEVICES[k].kind];
    });
    const availW = stage.clientWidth - 48 - (keys.length - 1) * 28;
    const availH = stage.clientHeight - 48 - 28;
    const outer = (d) => ({ w: d.w + d.border * 2, h: d.h + d.border * 2 });
    const totalW = keys.reduce((s, k) => s + outer(DEVICES[k]).w, 0);
    const maxH = Math.max(...keys.map((k) => outer(DEVICES[k]).h));
    const scale = Math.max(0.2, Math.min(1, availW / totalW, availH / maxH));
    keys.forEach((k) => {
      const o = outer(DEVICES[k]);
      const f = state.frames[k];
      f.wrap.style.width = o.w * scale + 'px';
      f.wrap.style.height = o.h * scale + 'px';
      f.frame.style.transform = `scale(${scale})`;
    });
    $('#open-tab').href = DEVICES[keys[keys.length - 1]].src + '#' + state.cur[DEVICES[keys[keys.length - 1]].kind];
  }

  function push(key) {
    const f = state.frames[key];
    if (!f || !f.loaded) return;
    const kind = DEVICES[key].kind;
    f.iframe.contentWindow.postMessage({ type: 'ar-go', state: state.cur[kind] }, '*');
  }

  function pushAll() {
    (state.mode === 'all' ? ORDER : [state.mode]).forEach(push);
  }

  /* ---------------------------------------------------------------- 侧栏 */
  function renderSide() {
    const kind = state.mode === 'desktop' ? 'desktop' : 'mobile';
    const groups = STATES[kind];
    const cur = state.cur[kind];
    let html = '<div class="h-side-title">屏幕与状态</div>';
    groups.forEach((g) => {
      html += `<div class="h-group"><b>${g.group}</b>`;
      g.items.forEach(([id, name]) => {
        html += `<button class="h-item ${id === cur ? 'is-on' : ''}" data-state="${id}">${name}<code>${id}</code></button>`;
      });
      html += '</div>';
    });
    html += '<div class="h-group"><b>主题（外壳跟随页面）</b><div class="h-themes">';
    THEMES.forEach(([id, name, color]) => {
      html += `<button class="h-theme ${state.theme[kind] === id ? 'is-on' : ''}" data-theme="${id}"><i style="background:${color}"></i>${name}</button>`;
    });
    html += '</div></div>';
    $('#side').innerHTML = html;
  }

  function go(id) {
    const kind = state.mode === 'desktop' ? 'desktop' : 'mobile';
    state.cur[kind] = id;
    renderSide();
    renderStage();
    pushAll();
  }

  function setTheme(id) {
    const kinds = state.mode === 'all' ? ['mobile', 'desktop'] : [state.mode === 'desktop' ? 'desktop' : 'mobile'];
    kinds.forEach((kind) => {
      state.theme[kind] = id;
      ORDER.filter((k) => DEVICES[k].kind === kind).forEach((key) => {
        const f = state.frames[key];
        if (!f || !f.loaded) return;
        const msg = kind === 'mobile' ? { type: 'ar-go', state: 'theme', arg: id } : { type: 'ar-go', state: 'theme-' + id };
        f.iframe.contentWindow.postMessage(msg, '*');
      });
    });
    renderSide();
    renderStage();
  }

  /* ---------------------------------------------------------------- 事件 */
  document.addEventListener('click', (e) => {
    const dev = e.target.closest('[data-device]');
    if (dev) {
      state.mode = dev.dataset.device;
      $$('[data-device]').forEach((b) => b.classList.toggle('is-on', b === dev));
      renderSide();
      renderStage();
      pushAll();
      return;
    }
    const item = e.target.closest('[data-state]');
    if (item) {
      go(item.dataset.state);
      return;
    }
    const th = e.target.closest('[data-theme]');
    if (th) setTheme(th.dataset.theme);
  });

  let rz;
  window.addEventListener('resize', () => {
    clearTimeout(rz);
    rz = setTimeout(renderStage, 60);
  });

  /* ---------------------------------------------------------------- 初始化 */
  AR.hydrateIcons();
  renderSide();
  renderStage();
})();
