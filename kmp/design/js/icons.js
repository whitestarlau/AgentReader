/* ==========================================================================
   图标集：24×24 线性图标，stroke 1.75，圆头圆角。
   用法：<i data-ic="search"></i>  →  AR.hydrateIcons() 替换成 <svg class="ic">
        或直接 AR.ic('search', '附加类名')
   ========================================================================== */
(function () {
  const AR = (window.AR = window.AR || {});

  const S = (d) => `<path d="${d}"/>`;
  const SA = (d, a) => `<path d="${d}" ${a}/>`;
  const F = (d) => `<path d="${d}" fill="currentColor" stroke="none"/>`;
  const C = (cx, cy, r) => `<circle cx="${cx}" cy="${cy}" r="${r}"/>`;
  const DOT = (x, y) =>
    `<path d="M${x} ${y}h.01" stroke-width="2.8"/>`;
  const T = (txt, size = 13, y = 16.5) =>
    `<text x="12" y="${y}" text-anchor="middle" font-size="${size}" font-weight="650" fill="currentColor" stroke="none" font-family="-apple-system, 'SF Pro Text', 'Helvetica Neue', Arial, sans-serif">${txt}</text>`;

  const ICONS = {
    /* 方向 */
    back: S('M15 5l-7 7 7 7'),
    forward: S('M9 5l7 7-7 7'),
    up: S('M5 15l7-7 7 7'),
    down: S('M5 9l7 7 7-7'),
    back2: S('M11 6l-6 6 6 6M19 6l-6 6 6 6'),
    fwd2: S('M13 6l6 6-6 6M5 6l6 6-6 6'),
    arrowRight: S('M5 12h14M13 6l6 6-6 6'),
    arrowUp: S('M12 20V5M6 11l6-6 6 6'),
    enter: S('M19 5v8a2 2 0 0 1-2 2H6M9 11l-4 4 4 4'),
    expand: S('M8 9l4-4 4 4M8 15l4 4 4-4'),
    collapse: S('M8 5l4 4 4-4M8 19l4-4 4 4'),

    /* 通用 */
    search: S('M11 4.5a6.5 6.5 0 1 0 0 13 6.5 6.5 0 0 0 0-13zM16 16l4.5 4.5'),
    close: S('M6 6l12 12M18 6L6 18'),
    plus: S('M12 5v14M5 12h14'),
    minus: S('M5 12h14'),
    check: S('M4.5 12.5l5 5 10-11'),
    more: DOT(5, 12) + DOT(12, 12) + DOT(19, 12),
    moreV: DOT(12, 5) + DOT(12, 12) + DOT(12, 19),
    menu: S('M4 7h16M4 12h16M4 17h16'),
    grab: S('M6 9.5h12M6 14.5h12'),
    filter: S('M4 6h16l-6.5 7.5V19l-3 1.5v-7z'),
    sort: S('M7 4v16M4 17l3 3 3-3M17 20V4M14 7l3-3 3 3'),
    settings: S('M4 7h9M17 7h3M4 17h3M11 17h9') + C(15.5, 7, 2) + C(8.5, 17, 2),
    sliders: S('M4 7h9M17 7h3M4 17h3M11 17h9') + C(15.5, 7, 2) + C(8.5, 17, 2),
    info: C(12, 12, 8) + S('M12 11v5.5') + DOT(12, 7.6),
    alert: S('M12 4L2.5 20h19zM12 10v4.5') + DOT(12, 17.4),
    help: C(12, 12, 8) + S('M9.6 9.6a2.5 2.5 0 1 1 3.4 2.3c-.7.3-1 1-1 1.8') + DOT(12, 16.8),
    clock: C(12, 12, 8) + S('M12 7.5V12l3 1.8'),
    history: S('M4 12a8 8 0 1 0 2.6-5.9M4 4v5h5') + S('M12 8v4.2l2.8 1.6'),
    eye: S('M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12z') + C(12, 12, 3),
    star: S('M12 3.5l2.6 5.6 6 .7-4.5 4.1 1.2 6-5.3-3-5.3 3 1.2-6L3.4 9.8l6-.7z'),
    bolt: S('M13 3L5 13.5h6L10 21l8-10.5h-6z'),
    shield: S('M12 3.5l7 2.5v5.5c0 4.2-2.9 7.6-7 9-4.1-1.4-7-4.8-7-9V6z'),
    link: S('M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1'),
    external: S('M14 4h6v6M20 4l-9 9M18 14v5a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V8a1 1 0 0 1 1-1h5'),
    attach: S('M20 11.5l-8 8a5 5 0 0 1-7-7l8.5-8.5a3.5 3.5 0 0 1 5 5L10 17.5a1.8 1.8 0 0 1-2.5-2.5l7.5-7.5'),
    at: C(12, 12, 3.5) + S('M15.5 8.5v4.2a2.3 2.3 0 0 0 4.5-.7V12a8 8 0 1 0-3.2 6.4'),
    copy: S('M9 9h10.5v11H9zM5 15V4h10'),
    share: S('M12 15V4M8 8l4-4 4 4M5 13v6h14v-6'),
    trash: S('M4 7h16M9 7V4.5h6V7M6.5 7l1 12.5h9l1-12.5'),
    edit: S('M4 20l.8-3.8L16 5a2 2 0 0 1 2.8 2.8L7.6 19zM14.5 6.5l3 3'),
    user: C(12, 8, 4) + S('M4.5 20a7.5 7.5 0 0 1 15 0'),
    lock: S('M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 7 0v3'),
    key: C(8, 12, 3.5) + S('M11.5 12H20v3M16 12v2.5'),
    wifi: S('M3 9.5a13 13 0 0 1 18 0M6 13a8.5 8.5 0 0 1 12 0M9 16.5a4 4 0 0 1 6 0') + DOT(12, 19.4),
    folder: S('M3.5 7a2 2 0 0 1 2-2h4l2 2.5h7a2 2 0 0 1 2 2V17a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2z'),
    file: S('M7 3.5h7l4 4V20a.5.5 0 0 1-.5.5H7a.5.5 0 0 1-.5-.5V4a.5.5 0 0 1 .5-.5zM14 3.5V8h4'),
    page: S('M7 3.5h7l4 4V20a.5.5 0 0 1-.5.5H7a.5.5 0 0 1-.5-.5V4a.5.5 0 0 1 .5-.5zM14 3.5V8h4M9.5 12.5h6M9.5 16h4'),
    storage: S('M12 4c4 0 7 1.3 7 3s-3 3-7 3-7-1.3-7-3 3-3 7-3zM5 7v5c0 1.7 3 3 7 3s7-1.3 7-3V7M5 12v5c0 1.7 3 3 7 3s7-1.3 7-3v-5'),
    layers: S('M12 3.5l8.5 4.5L12 12.5 3.5 8zM3.5 12l8.5 4.5 8.5-4.5M3.5 16l8.5 4.5 8.5-4.5'),
    home: S('M4 11l8-7 8 7v8.5a.5.5 0 0 1-.5.5H14v-6h-4v6H4.5a.5.5 0 0 1-.5-.5z'),
    target: C(12, 12, 8) + C(12, 12, 3) + DOT(12, 12),
    maximize: S('M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5'),
    minimize: S('M9 4v5H4M15 4v5h5M9 20v-5H4M15 20v-5h5'),

    /* 书籍与阅读 */
    book: S('M6 3.5h11a2 2 0 0 1 2 2V20H8a2 2 0 0 1-2-2zM6 18a2 2 0 0 1 2-2h11'),
    bookOpen: S('M12 6.5c-2-1.4-4.5-1.8-8-1.5v13c3.5-.3 6 .1 8 1.5 2-1.4 4.5-1.8 8-1.5V5c-3.5-.3-6 .1-8 1.5zM12 6.5v13'),
    toc: S('M4 6h16M4 12h16M4 18h10'),
    tocTree: S('M4 6h16M8 12h12M8 18h12'),
    bookmark: S('M6.5 3.5h11v17l-5.5-4-5.5 4z'),
    bookmarkFill: F('M6.5 3.5h11v17l-5.5-4-5.5 4z'),
    highlight: S('M4 20l1-4L16.5 4.5a2.1 2.1 0 0 1 3 3L8 19zM14 7l3 3M4 20h16'),
    rect: S('M4 8V5a1 1 0 0 1 1-1h3M16 4h3a1 1 0 0 1 1 1v3M20 16v3a1 1 0 0 1-1 1h-3M8 20H5a1 1 0 0 1-1-1v-3'),
    note: S('M5 4h14v10l-5 5H5zM19 14h-5v5'),
    quote: S('M9.5 7H6.5a2 2 0 0 0-2 2v2.5a2 2 0 0 0 2 2h1.5v.5a2 2 0 0 1-2 2M20 7h-3a2 2 0 0 0-2 2v2.5a2 2 0 0 0 2 2h1.5v.5a2 2 0 0 1-2 2'),
    type: T('Aa', 13, 16.6),
    text: T('A', 15, 17.5),
    lineHeight: S('M9 6h11M9 12h11M9 18h11M5 4v16M3 6.5L5 4l2 2.5M3 17.5L5 20l2-2.5'),
    sun: C(12, 12, 4) + S('M12 2.5v2M12 19.5v2M4.2 4.2l1.4 1.4M18.4 18.4l1.4 1.4M2.5 12h2M19.5 12h2M4.2 19.8l1.4-1.4M18.4 5.6l1.4-1.4'),
    moon: S('M20 14.5A8.5 8.5 0 0 1 9.5 4a8.5 8.5 0 1 0 10.5 10.5z'),
    zoomIn: S('M11 4.5a6.5 6.5 0 1 0 0 13 6.5 6.5 0 0 0 0-13zM16 16l4.5 4.5M8.5 11h5M11 8.5v5'),
    zoomOut: S('M11 4.5a6.5 6.5 0 1 0 0 13 6.5 6.5 0 0 0 0-13zM16 16l4.5 4.5M8.5 11h5'),
    layoutSingle: S('M7 3.5h10v17H7z'),
    layoutSpread: S('M3.5 5h8v14h-8zM12.5 5h8v14h-8z'),
    layoutScroll: S('M6 3h12v6H6zM6 10.5h12v4.5H6zM6 17h12v4H6z'),
    grid: S('M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z'),
    list: S('M4 6h16M4 12h16M4 18h16'),
    panelLeft: S('M4 5h16v14H4zM9.5 5v14'),
    panelRight: S('M4 5h16v14H4zM14.5 5v14'),
    split: S('M4 5h16v14H4zM12 5v14'),
    download: S('M12 4v11M7.5 10.5L12 15l4.5-4.5M5 19h14'),
    upload: S('M12 15V4M7.5 8.5L12 4l4.5 4.5M5 19h14'),
    import: S('M12 4v10M8 10.5l4 4 4-4M4.5 15.5v3a1.5 1.5 0 0 0 1.5 1.5h12a1.5 1.5 0 0 0 1.5-1.5v-3'),

    /* AI */
    sparkle: S('M10.5 2.5l2.2 5.8 5.8 2.2-5.8 2.2-2.2 5.8-2.2-5.8L2.5 10.5l5.8-2.2zM18.6 14.6l.8 2.2 2.2.8-2.2.8-.8 2.2-.8-2.2-2.2-.8 2.2-.8z'),
    sparkleFill: F('M10.5 2.5l2.2 5.8 5.8 2.2-5.8 2.2-2.2 5.8-2.2-5.8L2.5 10.5l5.8-2.2zM18.6 14.6l.8 2.2 2.2.8-2.2.8-.8 2.2-.8-2.2-2.2-.8 2.2-.8z'),
    chat: S('M4 6.5a2.5 2.5 0 0 1 2.5-2.5h11A2.5 2.5 0 0 1 20 6.5v7a2.5 2.5 0 0 1-2.5 2.5H10l-4.5 3.5v-3.5A2.5 2.5 0 0 1 4 13.5z'),
    send: S('M12 20V5M6 11l6-6 6 6'),
    stop: F('M7 7h10v10H7z'),
    model: S('M7.5 7.5h9v9h-9zM10 4v3.5M14 4v3.5M10 16.5V20M14 16.5V20M4 10h3.5M4 14h3.5M16.5 10H20M16.5 14H20'),
    explain: S('M9.5 17.5h5M10.5 20.5h3M12 3.5a6 6 0 0 0-3.6 10.8c.6.5 1 1.2 1 2h5.2c0-.8.4-1.5 1-2A6 6 0 0 0 12 3.5z'),
    translate: S('M4 6h9M8.5 4v2M6 6c.5 3 2.5 5.5 5.5 6.5M11 6c-.5 3-2.5 5.5-5.5 6.5M13.5 20l3.5-9 3.5 9M14.8 17h5.4'),
    summarize: S('M4 6h16M4 10.5h16M4 15h11M4 19.5h7'),
    web: C(12, 12, 8) + S('M4 12h16M12 4c2.4 2.4 3.6 5 3.6 8s-1.2 5.6-3.6 8c-2.4-2.4-3.6-5-3.6-8s1.2-5.6 3.6-8z'),
    tool: S('M14.5 5.5a4 4 0 0 0-5.3 5.2L4 15.9V20h4.1l5.2-5.2a4 4 0 0 0 5.2-5.3l-2.6 2.6-2.3-.6-.6-2.3z'),

    /* 朗读 */
    headphones: S('M4 14v-2a8 8 0 0 1 16 0v2M4 14h2.5a1 1 0 0 1 1 1v3.5a1 1 0 0 1-1 1H5.5A1.5 1.5 0 0 1 4 18zM20 14h-2.5a1 1 0 0 0-1 1v3.5a1 1 0 0 0 1 1h1a1.5 1.5 0 0 0 1.5-1.5z'),
    play: F('M7.5 4.6v14.8L19.5 12z'),
    pause: SA('M8.5 5v14M15.5 5v14', 'stroke-width="2.6"'),
    prev: S('M18 5v14L8 12zM6 5v14'),
    next: S('M6 5v14l10-7zM18 5v14'),
    volume: S('M4 9.5v5h3.5l4.5 4v-13l-4.5 4zM16 9a4 4 0 0 1 0 6M18.5 6.5a7.5 7.5 0 0 1 0 11'),
    mute: S('M4 9.5v5h3.5l4.5 4v-13l-4.5 4zM16.5 9.5l4.5 5M21 9.5l-4.5 5'),
    speed: S('M4.5 17.5a8.5 8.5 0 1 1 15 0M12 13.5l4-4.5') + DOT(12, 13.5),
    timer: C(12, 13, 7.5) + S('M12 9v4M9.5 3h5'),
    mic: S('M12 4a3 3 0 0 0-3 3v5a3 3 0 0 0 6 0V7a3 3 0 0 0-3-3zM5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v3'),

    /* 同步与状态 */
    cloud: S('M7 18.5a4 4 0 0 1-.4-8A5.5 5.5 0 0 1 17.3 9.2 4.6 4.6 0 0 1 17 18.5z'),
    cloudCheck: S('M7 18.5a4 4 0 0 1-.4-8A5.5 5.5 0 0 1 17.3 9.2 4.6 4.6 0 0 1 17 18.5zM9.5 14l2 2 3.5-3.8'),
    cloudDown: S('M7 18.5a4 4 0 0 1-.4-8A5.5 5.5 0 0 1 17.3 9.2 4.6 4.6 0 0 1 17 18.5zM12 12v5M9.8 15l2.2 2.2 2.2-2.2'),
    cloudOff: S('M7 18.5a4 4 0 0 1-.4-8A5.5 5.5 0 0 1 17.3 9.2 4.6 4.6 0 0 1 17 18.5zM4 4l16 16'),
    sync: S('M4.5 12a7.5 7.5 0 0 1 13-5.1L20 9M20 4v5h-5M19.5 12a7.5 7.5 0 0 1-13 5.1L4 15M4 20v-5h5'),
    checkCircle: C(12, 12, 8) + S('M8.5 12.3l2.4 2.4 4.6-5'),
    xCircle: C(12, 12, 8) + S('M9.5 9.5l5 5M14.5 9.5l-5 5'),
    dot: F('M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8z'),
    ring: C(12, 12, 8),

    /* 桌面 */
    command: T('⌘', 15, 17),
    sidebar: S('M4 5h16v14H4zM9.5 5v14'),
    inspector: S('M4 5h16v14H4zM14.5 5v14M17 9h1M17 12h1'),
    window: S('M4 5h16v14H4zM4 9h16'),
    caret: F('M7 9.5h10L12 15z'),
  };

  AR.ICONS = ICONS;

  /** 返回一个图标的 SVG 字符串。 */
  AR.ic = function (name, cls) {
    const body = ICONS[name];
    if (!body) {
      console.warn('[icons] 未定义图标:', name);
      return `<svg class="ic ${cls || ''}" viewBox="0 0 24 24"></svg>`;
    }
    return (
      `<svg class="ic ${cls || ''}" viewBox="0 0 24 24" fill="none" stroke="currentColor" ` +
      `stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${body}</svg>`
    );
  };

  /** 把文档里所有 <i data-ic="name"> 换成 SVG。 */
  AR.hydrateIcons = function (root) {
    (root || document).querySelectorAll('[data-ic]').forEach((el) => {
      const name = el.getAttribute('data-ic');
      const cls = el.getAttribute('data-ic-class') || '';
      const tmp = document.createElement('span');
      tmp.innerHTML = AR.ic(name, cls);
      const svg = tmp.firstChild;
      if (el.className) svg.setAttribute('class', svg.getAttribute('class') + ' ' + el.className);
      el.replaceWith(svg);
    });
  };
})();
