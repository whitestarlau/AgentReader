/* ==========================================================================
   共用渲染：封面、书页、标注、Markdown。
   移动端与桌面端共用这一份，保证「同一本书在两端长得一样」。
   ========================================================================== */
(function () {
  const AR = (window.AR = window.AR || {});
  const esc = AR.esc;

  /* ---------------------------------------------------------------- 封面 */
  const MOTIF = {
    waves: `<g fill="none" stroke="currentColor" stroke-width="1.2" opacity=".5">
      <path d="M-10 92c14-8 26-8 40 0s26 8 40 0 26-8 40 0"/>
      <path d="M-10 104c14-8 26-8 40 0s26 8 40 0 26-8 40 0"/>
      <path d="M-10 116c14-8 26-8 40 0s26 8 40 0 26-8 40 0"/>
      <path d="M-10 128c14-8 26-8 40 0s26 8 40 0 26-8 40 0"/></g>`,
    grid: `<g stroke="currentColor" stroke-width=".7" opacity=".32">
      <path d="M0 20h100M0 40h100M0 60h100M0 80h100M0 100h100M0 120h100M20 0v140M40 0v140M60 0v140M80 0v140"/></g>`,
    arc: `<g fill="none" stroke="currentColor" stroke-width="1.2" opacity=".45">
      <circle cx="100" cy="140" r="38"/><circle cx="100" cy="140" r="56"/>
      <circle cx="100" cy="140" r="74"/><circle cx="100" cy="140" r="92"/></g>`,
    lines: `<g stroke="currentColor" stroke-width="1" opacity=".34">
      <path d="M-20 30L30-20M-20 50L50-20M-20 70L70-20M-20 90L90-20M-20 110L110-20M-20 130L130-20M-20 150L150-20"/></g>`,
    circles: `<g fill="none" stroke="currentColor" stroke-width="1.2" opacity=".45">
      <circle cx="50" cy="96" r="12"/><circle cx="50" cy="96" r="24"/>
      <circle cx="50" cy="96" r="36"/><circle cx="50" cy="96" r="48"/></g>`,
    blocks: `<g fill="currentColor" opacity=".2">
      <rect x="8" y="70" width="26" height="26"/><rect x="38" y="70" width="26" height="26"/>
      <rect x="68" y="70" width="24" height="26"/><rect x="8" y="100" width="26" height="26"/>
      <rect x="38" y="100" width="54" height="26"/></g>`,
    sun: `<g fill="none" stroke="currentColor" stroke-width="1.2" opacity=".5">
      <circle cx="50" cy="96" r="18"/>
      <path d="M50 66v10M50 116v10M20 96h10M70 96h10M29 75l7 7M64 110l7 7M29 117l7-7M64 82l7-7"/></g>`,
    dots: (() => {
      let s = '<g fill="currentColor" opacity=".42">';
      for (let y = 56; y <= 128; y += 16) for (let x = 14; x <= 88; x += 18) s += `<circle cx="${x}" cy="${y}" r="1.6"/>`;
      return s + '</g>';
    })(),
  };

  /**
   * 封面。size: xs | sm | md | lg
   * 纯 CSS + SVG，不依赖任何图片资源。
   */
  AR.cover = function (book, size = 'md', extra = '') {
    const c = book.cover;
    return (
      `<div class="cover cover-${size} ${extra}" style="--ca:${c.a};--cb:${c.b};--cink:${c.ink}">` +
      `<svg class="cover-motif" viewBox="0 0 100 140" preserveAspectRatio="none" aria-hidden="true">${MOTIF[c.motif] || ''}</svg>` +
      `<div class="cover-text"><div class="cover-title">${esc(book.title)}</div><div class="cover-author">${esc(book.author)}</div></div>` +
      `<span class="cover-spine" aria-hidden="true"></span></div>`
    );
  };

  /* ---------------------------------------------------------------- 正文解析 */
  const MARK = /\[\[(\w+)#(\w+)\|([\s\S]*?)\]\]/g;

  /**
   * 把一段带 [[颜色#id|文本]] 标记的原文拆成：
   *   plain  纯文本（朗读、搜索用）
   *   spans  [{id,color,start,end}]（纯文本坐标）
   * 并给出 纯文本坐标 → 原文坐标 的映射，供按句切分时回填标记。
   */
  function parsePara(raw) {
    let plain = '';
    const map = [];
    const spans = [];
    let last = 0;
    let m;
    MARK.lastIndex = 0;
    while ((m = MARK.exec(raw))) {
      for (let i = last; i < m.index; i++) {
        map.push(i);
        plain += raw[i];
      }
      spans.push({ id: m[2], color: m[1], start: plain.length, end: plain.length + m[3].length, text: m[3] });
      for (let i = 0; i < m[3].length; i++) {
        map.push(m.index + 2 + m[1].length + 1 + m[2].length + 1 + i);
        plain += m[3][i];
      }
      last = m.index + m[0].length;
    }
    for (let i = last; i < raw.length; i++) {
      map.push(i);
      plain += raw[i];
    }
    map.push(raw.length);
    return { plain, map, spans };
  }

  /** 按句切分：句末标点归前句；返回纯文本坐标区间。 */
  function splitSentences(plain) {
    const out = [];
    const re = /[^。！？]+[。！？]*["」』）]*/g;
    let m;
    while ((m = re.exec(plain))) {
      const t = m[0];
      const lead = t.length - t.replace(/^\s+/, '').length;
      const body = t.trim();
      if (!body) continue;
      out.push({ start: m.index + lead, end: m.index + t.length, text: body });
    }
    return out;
  }

  /** 一段的 HTML：句子包 <span class="sent">，标注包 <mark class="hl">。 */
  function paraHTML(raw, sentBase) {
    const { plain, map, spans } = parsePara(raw);
    const sents = splitSentences(plain);
    let html = '';
    let si = sentBase;
    for (const s of sents) {
      let inner = '';
      let pos = s.start;
      const inside = spans.filter((sp) => sp.start < s.end && sp.end > s.start).sort((a, b) => a.start - b.start);
      for (const sp of inside) {
        const a = Math.max(sp.start, s.start);
        const b = Math.min(sp.end, s.end);
        if (a > pos) inner += esc(plain.slice(pos, a));
        inner += `<mark class="hl hl-${sp.color}" data-aid="${sp.id}">${esc(plain.slice(a, b))}</mark>`;
        pos = b;
      }
      if (pos < s.end) inner += esc(plain.slice(pos, s.end));
      html += `<span class="sent" data-si="${si++}">${inner}</span>`;
    }
    return { html, count: sents.length, plain };
  }

  /** 某页的句子数组（朗读用）。 */
  AR.pageSentences = function (book, i) {
    const p = AR.content(book)[i];
    const out = [];
    for (const raw of [...(p.paras || []), ...(p.paras2 || [])]) {
      for (const s of splitSentences(parsePara(raw).plain)) out.push(s.text);
    }
    return out;
  };

  /** 某页的纯文本（搜索用）。 */
  AR.pageText = function (book, i) {
    const p = AR.content(book)[i];
    return [...(p.paras || []), ...(p.paras2 || [])].map((r) => parsePara(r).plain).join('\n');
  };

  /* ---------------------------------------------------------------- 图表 / 表格 */
  function figureHTML(fig) {
    const max = Math.max(...fig.bars.map((b) => b.value));
    return (
      `<figure class="fig"><div class="fig-bars">` +
      fig.bars
        .map(
          (b) =>
            `<div class="fig-row"><span class="fig-label">${esc(b.label)}</span>` +
            `<span class="fig-track"><span class="fig-fill" style="width:${Math.round((b.value / max) * 100)}%"></span></span>` +
            `<span class="fig-val">${b.value}<i>${esc(fig.unit)}</i></span></div>`
        )
        .join('') +
      `</div><figcaption>${esc(fig.caption)}</figcaption></figure>`
    );
  }

  function tableHTML(t) {
    return (
      `<figure class="fig"><table class="tbl"><thead><tr>` +
      t.head.map((h) => `<th>${esc(h)}</th>`).join('') +
      `</tr></thead><tbody>` +
      t.rows.map((r) => `<tr>${r.map((c) => `<td>${esc(c)}</td>`).join('')}</tr>`).join('') +
      `</tbody></table><figcaption>${esc(t.caption)}</figcaption></figure>`
    );
  }

  /* ---------------------------------------------------------------- 书页 */
  /**
   * 渲染一页。opts.sentBase: 这一页第一句的全局序号（朗读跨页时连续编号）。
   */
  AR.renderPage = function (book, i, opts = {}) {
    const p = AR.content(book)[i];
    let si = opts.sentBase || 0;
    let body = '';
    for (const raw of p.paras || []) {
      const r = paraHTML(raw, si);
      si += r.count;
      body += `<p>${r.html}</p>`;
    }
    if (p.figure) body += figureHTML(p.figure);
    if (p.table) body += tableHTML(p.table);
    for (const raw of p.paras2 || []) {
      const r = paraHTML(raw, si);
      si += r.count;
      body += `<p>${r.html}</p>`;
    }
    return (
      `<article class="page page-${book.type}" data-page="${i}">` +
      `<div class="page-inner">` +
      (p.kicker ? `<div class="page-kicker">${esc(p.kicker)}</div>` : '') +
      (p.title ? `<h2 class="page-title">${esc(p.title)}</h2>` : '') +
      body +
      `<div class="page-foot">${i + 1}</div>` +
      `</div></article>`
    );
  };

  /** 一本书所有页的 HTML（连续滚动 / 双页对开用）。 */
  AR.renderBook = function (book) {
    let out = '';
    let si = 0;
    AR.content(book).forEach((_, i) => {
      out += AR.renderPage(book, i, { sentBase: si });
      si += AR.pageSentences(book, i).length;
    });
    return out;
  };

  /* ---------------------------------------------------------------- Markdown */
  function inline(s) {
    return esc(s)
      .replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
      .replace(/`([^`]+)`/g, '<code>$1</code>');
  }

  /** 极简 Markdown：段落、列表、引用、行内粗体与代码。 */
  AR.md = function (text) {
    const blocks = String(text).split(/\n{2,}/);
    return blocks
      .map((b) => {
        const lines = b.split('\n');
        if (lines.every((l) => /^[-*]\s+/.test(l))) {
          return `<ul>${lines.map((l) => `<li>${inline(l.replace(/^[-*]\s+/, ''))}</li>`).join('')}</ul>`;
        }
        if (lines.every((l) => /^\d+\.\s+/.test(l))) {
          return `<ol>${lines.map((l) => `<li>${inline(l.replace(/^\d+\.\s+/, ''))}</li>`).join('')}</ol>`;
        }
        if (lines.every((l) => l.startsWith('>'))) {
          return `<blockquote>${lines.map((l) => inline(l.replace(/^>\s?/, ''))).join('<br>')}</blockquote>`;
        }
        return `<p>${lines.map(inline).join('<br>')}</p>`;
      })
      .join('');
  };

  /* ---------------------------------------------------------------- 小工具 */
  /** 把选区包成 <mark class="hl">，支持跨节点选区。返回创建的 mark 列表。 */
  AR.wrapSelection = function (range, cls, attrs) {
    const created = [];
    const root = range.commonAncestorContainer.nodeType === 1
      ? range.commonAncestorContainer
      : range.commonAncestorContainer.parentNode;
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, {
      acceptNode(node) {
        if (!node.nodeValue.trim()) return NodeFilter.FILTER_REJECT;
        if (node.parentElement.closest('.hl, .sent-tts')) return NodeFilter.FILTER_REJECT;
        return range.intersectsNode(node) ? NodeFilter.FILTER_ACCEPT : NodeFilter.FILTER_REJECT;
      },
    });
    const targets = [];
    while (walker.nextNode()) targets.push(walker.currentNode);
    for (const node of targets) {
      const start = node === range.startContainer ? range.startOffset : 0;
      const end = node === range.endContainer ? range.endOffset : node.nodeValue.length;
      if (end <= start) continue;
      const r = document.createRange();
      r.setStart(node, start);
      r.setEnd(node, end);
      const mark = document.createElement('mark');
      mark.className = cls;
      for (const k in attrs) mark.setAttribute(k, attrs[k]);
      try {
        r.surroundContents(mark);
        created.push(mark);
      } catch (e) {
        /* 选区跨越了元素边界时 surroundContents 会抛错，忽略这一段 */
      }
    }
    return created;
  };
})();
