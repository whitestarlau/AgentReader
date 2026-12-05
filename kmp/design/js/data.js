/* ==========================================================================
   原型数据：书架、书籍内容、标注、对话、设置。
   全部是示例数据，书籍为虚构书目；正文为原创示例文字。
   标注不单独存一份 —— 直接从正文里的 [[颜色#id|文本]] 标记扫出来，
   这样「页面上的高亮」和「标注列表」永远一致。
   ========================================================================== */
(function () {
  const AR = (window.AR = window.AR || {});

  /* ---------------------------------------------------------------- 书架 */
  AR.books = [
    {
      id: 'b1', title: '慢读的艺术', author: '林知远', type: 'epub',
      state: 'reading', page: 2, sync: 'synced', annotations: 14,
      lastRead: '今天 09:12', lastReadTs: 12, added: '11-02', size: '2.1 MB',
      cover: { a: '#0f4c4a', b: '#0e7c6b', motif: 'waves', ink: '#e8f6f2' },
    },
    {
      id: 'b2', title: '城市的尺度', author: '周予安', type: 'pdf',
      state: 'reading', page: 1, sync: 'synced', annotations: 6,
      lastRead: '昨天 21:40', lastReadTs: 11, added: '10-28', size: '18.4 MB',
      cover: { a: '#3b3f52', b: '#6b7089', motif: 'grid', ink: '#f1f2f6' },
    },
    {
      id: 'b5', title: '纸上漫游', author: '许知微', type: 'epub',
      state: 'reading', page: 1, sync: 'pending', annotations: 5,
      lastRead: '3 天前', lastReadTs: 9, added: '10-21', size: '1.4 MB',
      cover: { a: '#7a3b2e', b: '#c8643f', motif: 'arc', ink: '#fff3ea' },
    },
    {
      id: 'b7', title: '漫长的会话', author: '顾行舟', type: 'pdf',
      state: 'reading', page: 0, sync: 'synced', annotations: 3,
      lastRead: '上周', lastReadTs: 6, added: '10-15', size: '9.7 MB',
      cover: { a: '#2a3350', b: '#44598c', motif: 'lines', ink: '#eef2fb' },
    },
    {
      id: 'b3', title: 'The Quiet Machine', author: 'A. R. Vale', type: 'epub',
      state: 'new', page: 0, sync: 'synced', annotations: 0,
      lastRead: '未开始', lastReadTs: 5, added: '11-28', size: '1.8 MB',
      cover: { a: '#1d1f24', b: '#3a3f4a', motif: 'dots', ink: '#f3f4f6' },
    },
    {
      id: 'b8', title: '记忆的形状', author: '陆景行', type: 'epub',
      state: 'new', page: 0, sync: 'synced', annotations: 0,
      lastRead: '未开始', lastReadTs: 4, added: '11-24', size: '1.2 MB',
      cover: { a: '#5a2d4f', b: '#9b4f86', motif: 'circles', ink: '#fbeefa' },
    },
    {
      id: 'b11', title: '注意力简史', author: '沈既白', type: 'epub',
      state: 'new', page: 0, sync: 'pending', annotations: 0,
      lastRead: '未开始', lastReadTs: 3, added: '11-19', size: '1.6 MB',
      cover: { a: '#12402f', b: '#2f7d5b', motif: 'blocks', ink: '#eafaf1' },
    },
    {
      id: 'b6', title: 'Notes on Reading', author: 'H. Okabe', type: 'epub',
      state: 'new', page: 0, sync: 'cloud', annotations: 2,
      lastRead: '未开始', lastReadTs: 2, added: '11-12', size: '0.9 MB',
      cover: { a: '#4a4326', b: '#8a7a3c', motif: 'sun', ink: '#fbf6e2' },
    },
    {
      id: 'b10', title: '字体的呼吸', author: '宋青禾', type: 'pdf',
      state: 'reading', page: 0, sync: 'cloud', annotations: 8,
      lastRead: '11 月 20 日', lastReadTs: 1, added: '09-30', size: '26.3 MB',
      cover: { a: '#263238', b: '#4f6b78', motif: 'lines', ink: '#eef4f6' },
    },
    {
      id: 'b4', title: '算法与直觉', author: '沈既白', type: 'pdf',
      state: 'done', page: 2, sync: 'synced', annotations: 31,
      lastRead: '10 月 30 日', lastReadTs: 0, added: '09-12', size: '14.2 MB',
      cover: { a: '#1f2a44', b: '#3c5a94', motif: 'blocks', ink: '#eaf0fb' },
    },
    {
      id: 'b9', title: 'Reflow', author: 'M. Lindqvist', type: 'epub',
      state: 'done', page: 4, sync: 'synced', annotations: 22,
      lastRead: '10 月 18 日', lastReadTs: 0, added: '09-05', size: '1.1 MB',
      cover: { a: '#5b2a2a', b: '#a54a44', motif: 'waves', ink: '#fdeeed' },
    },
    {
      id: 'b12', title: 'A Brief History of Margins', author: 'E. Cho', type: 'pdf',
      state: 'done', page: 2, sync: 'synced', annotations: 17,
      lastRead: '9 月 28 日', lastReadTs: 0, added: '08-22', size: '11.0 MB',
      cover: { a: '#3c2f4a', b: '#6f5b86', motif: 'arc', ink: '#f4f0f8' },
    },
  ];

  /* ---------------------------------------------------------------- 正文 */
  const B1 = [
    {
      kicker: '第一章',
      title: '速度的代价',
      paras: [
        '我们这一代人读得比任何一代都快，也忘得比任何一代都快。信息像水一样流过屏幕，留下的只有一层薄薄的湿意。问题不在于读得多，而在于读的方式变了：我们在「扫」，而不再「读」。',
        '扫读是一种生存技能，它让我们在信息洪流里不致溺亡。但它有一个代价：扫读时大脑只做识别，不做建模。文字被认出来了，却没有变成可以调用的知识。[[amber#a1|识别不等于理解，而理解才是阅读的唯一目的。]]',
        '慢读不是读得慢，而是愿意在值得的地方停下来。一本三百页的书，真正决定你思维方式的往往只有二十页。剩下的二百八十页是铺垫、例子与重复——它们重要，但不需要同样的速度。',
        '第一次读到这句话时你可能无感；三年后在另一个语境里重逢它，才会明白它当初为什么被写下来。[[green#a2|阅读的收益，往往在很久以后才结算。]]',
      ],
    },
    {
      kicker: '第二章',
      title: '注意力是一种肌肉',
      paras: [
        '注意力不是一种态度，而是一种生理能力。它像肌肉一样可以被训练，也像肌肉一样会疲劳。连续四十分钟的高强度阅读之后，人会自然地想去摸手机——这不是意志薄弱，是疲劳。',
        '训练注意力的方法朴素得令人失望：每天在固定的时间、固定的地方、读同一本书。不要在开始前决定读多少，只决定读多久。[[sky#a3|把「读多少」换成「读多久」，是让阅读可持续的第一条技巧。]]',
        '环境比意志力更可靠。把手机放在另一个房间，比「不去看它」的决心有效十倍。桌面上只留一本书、一支笔、一杯水。仪式感不是矫情，它是在给大脑发信号：现在该进入另一种模式了。',
      ],
    },
    {
      kicker: '第三章',
      title: '纸上的空间感',
      paras: [
        '纸书有一个屏幕至今无法替代的属性：它有形状。你记得住「那句话在书的右上角、翻过去三页的地方」，这种空间记忆是理解的一部分。无限滚动的屏幕抹平了这种地形。',
        '所以在屏幕上读书，要主动重建空间感：给页面留白，给章节留页，把进度当成位置而不是百分比。[[rose#a4|进度条告诉你走了多远，位置感告诉你身在何处——后者才是理解地图的关键。]]',
        '标注是重建空间的另一种方式。一条高亮不只是「这里重要」，它是一个锚点：半年后你翻回这一页，能立刻想起当时为什么停下。',
      ],
    },
    {
      kicker: '第四章',
      title: '重读',
      paras: [
        '第一次读是认识，第二次读才是理解。[[violet#a5|重读不是重复，而是用新的自己，去见旧的文字。]]很多书的价值密度并不均匀，第一遍你只能在当时的水平上采样。',
        '带着问题重读，效果更好。合上书，先写下三个问题：作者想解决什么？他给的答案是什么？这个答案在什么条件下失效？然后再翻开。',
        '也不必等读完再重读。读到一半时回看前三章，常常会有「原来前面那句是伏笔」的惊喜。这是线性阅读给不了的体验。',
      ],
    },
    {
      kicker: '第五章',
      title: '慢读的技术',
      paras: [
        '慢读不需要意志，只需要几个小到不可能失败的动作：每次只读一节；读完写一句话；每周留一次不看手机的半小时。这些动作之所以有效，是因为它们把阅读从「任务」变成了「习惯」。',
        '给自己设一个上限也很重要。一本书如果读了两周还不想打开，就把它放下。[[amber#a6|放弃一本读不下去的书，不是失败，是把时间还给真正属于你的书。]]',
        '最后一条：读完就写。哪怕只有三行。写不出来说明没读懂，那就回去再读那一节。读与写，是同一件事的两半。',
      ],
    },
  ];

  const B2 = [
    {
      kicker: '第一章',
      title: '街道的宽度',
      paras: [
        '一条街的宽度决定了它能容纳多少种生活。四十米宽的大道适合车流，不适合人；十二米宽的街道可以同时容纳走路的人、停下来聊天的人、摆摊的人和在门口晒太阳的人。',
        '我们习惯把「宽」等同于「好」，把「窄」等同于「拥挤」。但历史上最迷人的街道，几乎都是窄的。佛罗伦萨的巷子只有三四米宽，却让人愿意一走就是一下午。',
      ],
      figure: {
        caption: '图 1-1　街道宽度与行人停留时长（示意数据）',
        bars: [
          { label: '6 米', value: 42 },
          { label: '12 米', value: 38 },
          { label: '24 米', value: 19 },
          { label: '40 米', value: 7 },
        ],
        unit: '分钟',
      },
      paras2: [
        '宽度不是审美问题，是行为问题。[[sky#c1|当一条街的宽度超过了人愿意停留的尺度，它就只剩下通行功能。]]剩下的空间不是被浪费了，而是被用来加速。',
      ],
    },
    {
      kicker: '第二章',
      title: '街区的长度',
      paras: [
        '街区越短，路口越多，人们就越愿意步行。[[amber#c2|一个两百米见方的街区，会让步行变成一种需要理由的事。]]',
      ],
      table: {
        caption: '表 2-1　街区边长与步行意愿（示意数据）',
        head: ['街区边长', '路口数 / km²', '愿步行 500 米'],
        rows: [
          ['80 米', '156', '91%'],
          ['120 米', '69', '84%'],
          ['200 米', '25', '61%'],
          ['400 米', '6', '34%'],
        ],
      },
      paras2: [
        '数字本身并不重要，重要的是它背后的机制：路口是选择点，选择点越多，人越愿意走。这也是为什么老城的街道网总是密的——不是因为古人更会规划，而是因为密的路网让每一步都有回报。',
      ],
    },
    {
      kicker: '第三章',
      title: '界面与边界',
      paras: [
        '街道的边界比它的宽度更重要。一条街如果两侧是连续的店面，它就是一条街；如果两侧是围墙和停车场，它就只是一条路。',
        '界面决定了人能不能停下来。橱窗、台阶、门口的一把椅子，都是界面的语言。[[green#c3|好的界面不邀请你进去，它只是让你觉得，站在这里是可以的。]]',
        '这与阅读器的界面是同一个问题：一个把工具藏在菜单里的阅读器，和一条两侧是围墙的街一样——功能都在，但人不愿停留。',
      ],
    },
  ];

  /* 没有专门写内容的书：给一份样张，保证点开任何一本都有东西看。 */
  function sample(book) {
    return [
      {
        kicker: '样张',
        title: book.title,
        paras: [
          `这是《${book.title}》在原型里的样张页。原型只为两本书写了完整正文（慢读的艺术、城市的尺度），其余书目用这份样张占位，点开、翻页、标注、对话、朗读的交互都是真的。`,
          '换一本书看，可以回书架点《慢读的艺术》或《城市的尺度》——前者是 EPUB（可调字号、行距、字体），后者是 PDF（固定版式，只能缩放）。',
        ],
      },
      {
        kicker: '样张 · 第二页',
        title: '翻页与标注',
        paras: [
          '在这一页可以试：选中文字弹出工具条、点色点高亮、拖动页面左右翻页、点一下页面收起工具栏。',
          '标注会同时出现在「标注」面板与底部的「标注」标签页里。',
        ],
      },
      {
        kicker: '样张 · 第三页',
        title: '朗读与对话',
        paras: [
          '朗读会按句切分并高亮当前句；对话可以引用选中内容，也可以用 @ 引用章节、页码与标注。',
        ],
      },
    ];
  }

  const CONTENT = { b1: B1, b2: B2 };

  AR.content = function (book) {
    return CONTENT[book.id] || sample(book);
  };

  /* ---------------------------------------------------------------- 目录 */
  AR.toc = function (book) {
    if (book.id === 'b1') {
      return [
        { title: '速度的代价', kicker: '第一章', page: 0, depth: 0 },
        { title: '扫读的代价', kicker: '1.1', page: 0, depth: 1 },
        { title: '二十页与二百八十页', kicker: '1.2', page: 0, depth: 1 },
        { title: '注意力是一种肌肉', kicker: '第二章', page: 1, depth: 0 },
        { title: '把「读多少」换成「读多久」', kicker: '2.1', page: 1, depth: 1 },
        { title: '环境比意志力可靠', kicker: '2.2', page: 1, depth: 1 },
        { title: '纸上的空间感', kicker: '第三章', page: 2, depth: 0 },
        { title: '用标注做锚点', kicker: '3.1', page: 2, depth: 1 },
        { title: '重读', kicker: '第四章', page: 3, depth: 0 },
        { title: '带着问题重读', kicker: '4.1', page: 3, depth: 1 },
        { title: '慢读的技术', kicker: '第五章', page: 4, depth: 0 },
      ];
    }
    if (book.id === 'b2') {
      return [
        { title: '街道的宽度', kicker: '第一章', page: 0, depth: 0 },
        { title: '宽度是行为问题', kicker: '1.1', page: 0, depth: 1 },
        { title: '街区的长度', kicker: '第二章', page: 1, depth: 0 },
        { title: '路口是选择点', kicker: '2.1', page: 1, depth: 1 },
        { title: '界面与边界', kicker: '第三章', page: 2, depth: 0 },
      ];
    }
    return AR.content(book).map((p, i) => ({
      title: p.title,
      kicker: p.kicker,
      page: i,
      depth: 0,
    }));
  };

  /* ---------------------------------------------------------------- 标注 */
  const MARK = /\[\[(\w+)#(\w+)\|([\s\S]*?)\]\]/g;

  /** 扫正文，产出标注数组（顺序 = 出现顺序）。 */
  AR.annotationsFor = function (book) {
    const out = [];
    AR.content(book).forEach((p, i) => {
      const all = [...(p.paras || []), ...(p.paras2 || [])].join('\n');
      let m;
      MARK.lastIndex = 0;
      while ((m = MARK.exec(all))) {
        out.push({
          id: m[2],
          bookId: book.id,
          page: i,
          color: m[1],
          kind: 'text',
          text: m[3],
          createdAt: ['2 天前', '2 天前', '上周', '上周', '10 月 28 日', '10 月 21 日'][
            out.length % 6
          ],
        });
      }
    });
    return out;
  };

  /** 全书库标注（书架「标注」标签页用）。 */
  AR.allAnnotations = function () {
    return AR.books.flatMap((b) => AR.annotationsFor(b));
  };

  /* ---------------------------------------------------------------- 对话 */
  AR.conversations = [
    {
      id: 'c1', bookId: 'b1', title: '这一章的核心论点', updated: '今天 09:20',
      messages: [
        {
          role: 'user',
          text: '这一章作者的核心论点是什么？',
          quote: '进度条告诉你走了多远，位置感告诉你身在何处——后者才是理解地图的关键。',
          quotePage: 3,
        },
        {
          role: 'assistant',
          tools: [{ name: 'read_chapter', arg: '第 3 章', state: 'done' }],
          text:
            '这一章的核心论点是：**纸书的空间感是理解的一部分**，在屏幕上读书需要主动重建它。\n\n' +
            '- 纸书有形状，位置记忆参与理解\n' +
            '- 无限滚动抹平了这种「地形」\n' +
            '- 重建方式：留白、把进度当位置、用标注做锚点\n\n' +
            '你引用的那句正是全章的落点：位置感不是进度条能给的。',
          cites: [{ label: '第 3 章 · 纸上的空间感', page: 2 }],
        },
        {
          role: 'user',
          text: '和第二章对照一下，两章的论证结构有什么不同？',
        },
        {
          role: 'assistant',
          tools: [
            { name: 'read_chapter', arg: '第 2 章', state: 'done' },
            { name: 'search_book', arg: '注意力', state: 'done' },
          ],
          text:
            '两章都是「问题 → 机制 → 做法」，但重心不同：\n\n' +
            '1. **第二章**从生理机制出发（注意力像肌肉会疲劳），所以做法是训练与环境；\n' +
            '2. **第三章**从媒介属性出发（纸有形状、屏幕没有），所以做法是重建空间。\n\n' +
            '一个治「人」，一个治「物」。合起来正好是作者后面第五章「慢读的技术」的两条腿。',
          cites: [
            { label: '第 2 章 · 注意力是一种肌肉', page: 1 },
            { label: '第 5 章 · 慢读的技术', page: 4 },
          ],
        },
      ],
    },
    {
      id: 'c2', bookId: 'b1', title: '重读的方法', updated: '昨天',
      messages: [
        { role: 'user', text: '作者说「带着问题重读」，具体怎么做？' },
        {
          role: 'assistant',
          tools: [{ name: 'read_chapter', arg: '第 4 章', state: 'done' }],
          text:
            '作者给的是三个问题，写在合上书之后、翻开之前：\n\n' +
            '- 作者想解决什么？\n- 他给的答案是什么？\n- 这个答案在什么条件下失效？\n\n' +
            '关键是**先合上书再写**——凭记忆写不出来的地方，就是没真正读懂的地方。',
          cites: [{ label: '第 4 章 · 重读', page: 3 }],
        },
      ],
    },
    {
      id: 'c3', bookId: 'b2', title: '街道宽度的数据', updated: '昨天',
      messages: [
        { role: 'user', text: '图 1-1 的数据说明什么？' },
        {
          role: 'assistant',
          tools: [{ name: 'read_page', arg: '第 1 页', state: 'done' }],
          text:
            '这张图说明：**街道越宽，人停留越短**。6 米与 12 米的街道停留时长接近（约 40 分钟），24 米断崖式下降，40 米几乎只剩通行。\n\n' +
            '作者的推论是「超过人愿意停留的尺度，就只剩下通行功能」。',
          cites: [{ label: '第 1 页 · 街道的宽度', page: 0 }],
        },
      ],
    },
    {
      id: 'c4', bookId: 'b5', title: '这本书适合什么时候读', updated: '3 天前',
      messages: [
        { role: 'user', text: '这本书适合什么时候读？' },
        {
          role: 'assistant',
          text: '从目录看，它更像是随笔集：每章独立，适合睡前或通勤时一次读一章，不适合连读。',
        },
      ],
    },
  ];

  /** 发送后的示例回复（按内容轮换，模拟流式）。 */
  AR.replies = [
    {
      tools: [{ name: 'read_chapter', arg: '当前章节', state: 'done' }],
      text:
        '我读完了当前章节。作者在这里其实在做一件事：**把「读得快」和「读得懂」拆开**。\n\n' +
        '- 扫读保证不溺水，但只做识别\n- 理解需要建模，而建模需要时间\n\n' +
        '所以慢读不是效率的对立面，它只是把时间花在会结算的地方。',
      cites: [{ label: '当前章节', page: 2 }],
    },
    {
      tools: [
        { name: 'search_book', arg: '重读', state: 'done' },
        { name: 'read_page', arg: '第 4 章', state: 'done' },
      ],
      text:
        '书中提到「重读」的地方有三处，最关键的是第四章：\n\n' +
        '> 重读不是重复，而是用新的自己，去见旧的文字。\n\n' +
        '作者建议合上书先写三个问题，再翻开重读。要我把这三个问题列出来吗？',
      cites: [{ label: '第 4 章 · 重读', page: 3 }],
    },
    {
      tools: [{ name: 'web_search', arg: '注意力 训练 研究', state: 'done' }],
      text:
        '结合书里的说法和外部研究：\n\n' +
        '1. 注意力更像**可训练的生理能力**，不是态度；\n' +
        '2. 环境设计（把手机放另一个房间）比意志力有效得多；\n' +
        '3. 「读多久」比「读多少」更能维持习惯。\n\n' +
        '外部来源与书中观点一致，没有冲突。',
      cites: [{ label: '第 2 章 · 注意力是一种肌肉', page: 1 }],
    },
  ];

  /* ---------------------------------------------------------------- 设置 */
  AR.settings = {
    sync: {
      provider: '坚果云',
      endpoint: 'https://dav.jianguoyun.com/dav/',
      user: 'reader@example.com',
      root: 'AgentReader',
      books: true,
      lastSync: '2 分钟前',
      auto: true,
    },
    ai: {
      preset: 'openai',
      baseUrl: 'https://api.openai.com/v1',
      model: 'gpt-4o-mini',
      api: 'openai',
      keySet: true,
      webSearch: true,
      webBackend: 'duckduckgo',
    },
    tts: {
      rate: 1.0,
      mode: 'auto',
      engine: '本机语音 · Tingting',
      online: { baseUrl: '', model: 'tts-1', voice: 'alloy' },
    },
    appearance: { theme: 'light', fontScale: 1, lineHeight: 1.7, font: 'serif', layout: 'paged' },
  };

  /* ---------------------------------------------------------------- 工具 */
  AR.esc = function (s) {
    return String(s).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
  };

  AR.HL = ['amber', 'green', 'sky', 'rose', 'violet'];
  AR.HL_LABEL = { amber: '琥珀', green: '草绿', sky: '天蓝', rose: '玫瑰', violet: '堇紫' };

  AR.stateLabel = function (book) {
    const pages = AR.content(book).length;
    if (book.state === 'new') return '未开始';
    if (book.state === 'done') return '已读完';
    return book.type === 'epub'
      ? `第 ${book.page + 1} / ${pages} 章`
      : `第 ${book.page + 1} / ${pages} 页`;
  };

  AR.progress = function (book) {
    const pages = AR.content(book).length;
    if (book.state === 'new') return 0;
    if (book.state === 'done') return 1;
    return Math.min(1, (book.page + 0.6) / pages);
  };

  AR.bookById = function (id) {
    return AR.books.find((b) => b.id === id);
  };
})();
