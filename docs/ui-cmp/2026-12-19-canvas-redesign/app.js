/* Canopy v0.5 画布重构提案 · 交互设计稿
 * 状态：主画板 / 展开文档 / 展开 Agent / 展开 Git；所有展开都在画板上（非模态），
 * 由 SVG 关联线连接来源与子组件（来源端口 → 画板边距走线 → 子组件端口）。
 */
(() => {
  const body = document.body;
  const $ = (sel, root = document) => root.querySelector(sel);
  const $$ = (sel, root = document) => Array.from(root.querySelectorAll(sel));
  const params = new URLSearchParams(location.search);
  const isStatic = params.get('static') === '1';
  if (!isStatic) body.classList.remove('static');

  const stage = $('#stage');
  const sheet = $('#sheet');
  const child = $('#childWidget');
  const svg = $('#connectorLayer');
  const aiToggle = $('#aiToggle');
  const themeSelect = $('#themeSelect');
  const toast = $('#toast');

  let currentKind = null;
  let currentSource = null;
  let currentRun = 'readme';
  let currentColorVar = '--accent';
  let currentOpts = {};
  let toastTimer = 0;

  function cssVar(name) {
    return getComputedStyle(body).getPropertyValue(name).trim() || '#60cdff';
  }

  function showToast(msg) {
    toast.textContent = msg;
    toast.classList.add('show');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => toast.classList.remove('show'), 2200);
  }

  // ── 文档示例内容（设计稿展示用） ──
  const DOCS = {
    'README.md': {
      title: 'README.md', tag: '最新', sync: '00:52',
      body: `
        <h1>gameflow</h1>
        <p>把任务流、看板与 Agent 执行记录放进同一张白板的桌面工具。项目群看进度，仓库画板看行动。</p>
        <h2>核心概念</h2>
        <ul>
          <li><b>仓库画板</b>：内容都在画板上展开，不弹窗。</li>
          <li><b>操作记录</b>：更新 / Git / 文档 / AI 全部留痕。</li>
          <li><b>关联子组件</b>：右侧展开，连线指向来源。</li>
        </ul>
      `,
    },
    'AGENTS.md': {
      title: 'AGENTS.md', tag: '最新', sync: '00:48',
      body: `
        <h1>AGENTS.md</h1>
        <p>只读检查 · 写入前请求权限 · 失败说清类别。</p>
        <ul>
          <li>客户端零写入；文档与进度全经引擎子进程。</li>
          <li>ACP 权限默认只读；写入在子组件内逐次批准。</li>
        </ul>
      `,
    },
    'CLAUDE.md': {
      title: 'CLAUDE.md', tag: '缺失', sync: '未同步',
      body: `
        <h1>CLAUDE.md</h1>
        <div class="doc-missing">尚未创建（缺失 ≠ 空文件）。深更新可补齐；生成后同样并入此同步视图。</div>
      `,
    },
  };

  // ── 操作记录样本（与静态 HTML 对应；子组件详情复用） ──
  const OP_DATA = {
    'op-shallow': { title: '浅更新 · main', kind: 'update', color: '--green', time: '00:53', actor: '规则引擎', summary: '拉取代码，0 个待记录提交', icon: 'i-refresh',
      detail: ['仓库：gameflow', '分支：main', '动作：浅更新（不触碰文档）', '结果：已是最新代码'],
      note: '浅更新只拉取代码；结果同时写入 STAMP 回执与操作记录。' },
    'op-doc-new': { title: '文档同步 · README.md', kind: 'doc', color: '--accent', time: '00:52', actor: '规则引擎', summary: '1 处变更 · 已同步', icon: 'i-doc',
      detail: ['仓库：gameflow', '文件：README.md', '变更：1 处', '结果：已同步，标记「最新」'],
      note: '点击下方按钮可在同一子组件位置展开文档阅读子组件（替换当前子组件，不弹窗）。', doc: 'README.md' },
    'op-ai-readme': { title: 'README 文档同步', kind: 'ai', color: '--amber', time: '00:51', actor: 'Claude Agent · ACP', summary: '请求写入 2 个文件 · 等待权限', icon: 'i-bot', run: 'readme' },
    'op-git-commit': { title: '本地提交 · docs: 提交单对位实测', kind: 'git', color: '--amber', time: '00:50', actor: '本机 Git', summary: '2 files changed', icon: 'i-git',
      detail: ['仓库：gameflow', '分支：main', '提交：docs: 提交单对位实测', '文件：README.md、AGENTS.md'],
      note: '引擎未回传 commit hash 时不伪造哈希；提交结果由操作记录留痕。' },
    'op-ai-arch': { title: '架构图重绘', kind: 'ai', color: '--ai', time: '00:49', actor: 'OpenCode · ACP', summary: '写出 reports/architecture', icon: 'i-flow', run: 'arch' },
    'op-doc-agents': { title: '文档同步 · AGENTS.md', kind: 'doc', color: '--accent', time: '00:48', actor: '规则引擎', summary: '1 处新增', icon: 'i-doc',
      detail: ['仓库：gameflow', '文件：AGENTS.md', '变更：1 处新增', '结果：已同步，标记「最新」'],
      note: '受管文档最新版本可在文档阅读子组件中查看。', doc: 'AGENTS.md' },
    'op-deep': { title: '深更新 · main', kind: 'update', color: '--deep', time: '00:46', actor: '规则引擎', summary: '文档 2 份变更', icon: 'i-layers',
      detail: ['仓库：gameflow', '分支：main', '动作：深更新（同步文档）', '文档：README.md、AGENTS.md'],
      note: '深更新会同步受管文档；若由 Agent 执行，会额外生成 AI 执行子组件。' },
  };

  // ── SVG 连线 ──
  function rectRel(el, sr) {
    const r = el.getBoundingClientRect();
    return { x: r.left - sr.left, y: r.top - sr.top, w: r.width, h: r.height, right: r.right - sr.left, bottom: r.bottom - sr.top };
  }

  function visible(el) {
    if (!el) return false;
    if (el.classList.contains('ai-only') && body.classList.contains('no-ai')) return false;
    if (el.style && el.style.display === 'none') return false;
    const r = el.getBoundingClientRect();
    return r.width > 0 && r.height > 0;
  }

  function roundedOrtho(pts, radius = 9) {
    // 去掉重复点
    const p = pts.filter((v, i) => i === 0 || Math.hypot(v.x - pts[i - 1].x, v.y - pts[i - 1].y) > 0.5);
    if (p.length < 2) return '';
    let d = `M ${p[0].x.toFixed(2)} ${p[0].y.toFixed(2)}`;
    for (let i = 1; i < p.length - 1; i++) {
      const a = p[i - 1], b = p[i], c = p[i + 1];
      const l1 = Math.hypot(b.x - a.x, b.y - a.y);
      const l2 = Math.hypot(c.x - b.x, c.y - b.y);
      const rr = Math.min(radius, l1 / 2, l2 / 2);
      const p1 = { x: b.x - (b.x - a.x) / l1 * rr, y: b.y - (b.y - a.y) / l1 * rr };
      const p2 = { x: b.x + (c.x - b.x) / l2 * rr, y: b.y + (c.y - b.y) / l2 * rr };
      d += ` L ${p1.x.toFixed(2)} ${p1.y.toFixed(2)} Q ${b.x.toFixed(2)} ${b.y.toFixed(2)} ${p2.x.toFixed(2)} ${p2.y.toFixed(2)}`;
    }
    const last = p[p.length - 1];
    d += ` L ${last.x.toFixed(2)} ${last.y.toFixed(2)}`;
    return d;
  }

  function addSvg(tag, attrs) {
    const el = document.createElementNS('http://www.w3.org/2000/svg', tag);
    Object.entries(attrs || {}).forEach(([k, v]) => el.setAttribute(k, v));
    svg.appendChild(el);
    return el;
  }

  function drawWire(pathD, color, opts = {}) {
    const opacity = opts.opacity ?? 1;
    const width = opts.width ?? 1.6;
    // 外圈柔光
    addSvg('path', { d: pathD, fill: 'none', stroke: color, 'stroke-width': width * 3.2, 'stroke-linecap': 'round', 'stroke-linejoin': 'round', opacity: (opacity * 0.16).toFixed(3), class: 'wire-halo' });
    addSvg('path', { d: pathD, fill: 'none', stroke: color, 'stroke-width': width, 'stroke-linecap': 'round', 'stroke-linejoin': 'round', opacity: opacity.toFixed(3), class: 'wire-main' });
    if (opts.ports) {
      opts.ports.forEach((pt) => {
        addSvg('circle', { cx: pt.x, cy: pt.y, r: 5.2, fill: color, opacity: (opacity * 0.20).toFixed(3) });
        addSvg('circle', { cx: pt.x, cy: pt.y, r: 2.6, fill: color, opacity: Math.max(0.75, opacity).toFixed(3) });
      });
    }
  }

  function drawConnectors() {
    svg.innerHTML = '';
    const sr = stage.getBoundingClientRect();
    const sheetR = rectRel(sheet, sr);

    // 1) 主画板静态连线：操作记录的 AI 行 → 执行记录子组件卡（克制、常驻）
    const pairs = [
      ['op-ai-readme', 'agent-card-readme', '--amber'],
      ['op-ai-arch', 'agent-card-arch', '--ai'],
    ];
    pairs.forEach(([srcId, dstId, colorVar]) => {
      const src = $(`[data-op="${srcId}"]`);
      const dst = $('#' + dstId);
      if (!visible(src) || !visible(dst)) return;
      // 当前展开来源就是这条 AI 行时，让位给活动连线避免并行重复
      if (currentSource === src) return;
      const a = rectRel(src, sr), b = rectRel(dst, sr);
      const sx = a.right, sy = a.y + a.h / 2;
      const tx = b.x, ty = b.y + b.h / 2;
      const dx = Math.max(20, (tx - sx) * 0.45);
      const d = `M ${sx.toFixed(2)} ${sy.toFixed(2)} C ${(sx + dx).toFixed(2)} ${sy.toFixed(2)}, ${(tx - dx).toFixed(2)} ${ty.toFixed(2)}, ${tx.toFixed(2)} ${ty.toFixed(2)}`;
      drawWire(d, cssVar(colorVar), { opacity: 0.5, width: 1.35, ports: [{ x: sx, y: sy }, { x: tx, y: ty }] });
    });

    // 2) 活动连线：来源 → 子组件
    if (!currentKind || !currentSource || !child.classList.contains('open')) return;
    if (!visible(currentSource)) return;
    const s = rectRel(currentSource, sr);
    const c = rectRel(child, sr);
    const color = cssVar(currentColorVar);
    const sx = s.right, sy = s.y + s.h / 2;
    const tx = c.x, ty = c.y + 43;
    const srcLocalRight = s.right - sheetR.x;

    if (srcLocalRight >= 840) {
      // 右侧列（执行记录卡 / 文档行）：同列直连弧线，短而清晰
      const dx = Math.max(18, (tx - sx) * 0.5);
      const d = `M ${sx.toFixed(2)} ${sy.toFixed(2)} C ${(sx + dx).toFixed(2)} ${sy.toFixed(2)}, ${(tx - dx).toFixed(2)} ${ty.toFixed(2)}, ${tx.toFixed(2)} ${ty.toFixed(2)}`;
      drawWire(d, color, { opacity: 0.95, width: 1.8, ports: [{ x: sx, y: sy }, { x: tx, y: ty }] });
    } else {
      // 左/中列：先横到列间走廊，再沿走廊上行到画板上方留白，越到右侧子组件左边进入
      const gutterLocal = srcLocalRight < 262 ? 262 : 630;
      const gutterX = sheetR.x + gutterLocal;
      const routeY = Math.max(10, sheetR.y - 12);
      const xEdge = c.x - 12;
      const pts = [
        { x: sx, y: sy },
        { x: gutterX, y: sy },
        { x: gutterX, y: routeY },
        { x: xEdge, y: routeY },
        { x: xEdge, y: ty },
        { x: tx, y: ty },
      ];
      const d = roundedOrtho(pts, 9);
      drawWire(d, color, { opacity: 0.95, width: 1.8, ports: [{ x: sx, y: sy }, { x: tx, y: ty }] });
    }
  }

  let redrawTimer = 0;
  function scheduleRedraw(duration = 260) {
    drawConnectors();
    requestAnimationFrame(drawConnectors);
    clearTimeout(redrawTimer);
    if (!isStatic) redrawTimer = setTimeout(drawConnectors, duration);
  }

  // ── 子组件模板 ──
  function head({ icon, colorVar, source, title, extraTag = '' }) {
    return `
      <div class="child-head">
        <span class="child-ic"><svg class="icon"><use href="#i-${icon}"/></svg></span>
        <div class="child-title-wrap">
          <div class="child-source-line"><svg class="icon xs"><use href="#i-arrow-right"/></svg>${source}</div>
          <div class="child-title">${title}${extraTag}</div>
        </div>
        <button class="child-close" data-close aria-label="关闭子组件"><svg class="icon"><use href="#i-x"/></svg></button>
      </div>`;
  }

  function docSectionHTML(name) {
    const doc = DOCS[name];
    return `
      <section class="doc-section" data-doc-section="${name}">
        <div class="doc-section-head"><span class="name">${name}</span><span class="tag ${doc.tag === '最新' ? 'green' : 'amber'}">${doc.tag}</span><span class="meta">${doc.tag === '最新' ? '已同步 ' + doc.sync : '等待深更新'}</span></div>
        <div class="doc-preview compact">${doc.body}</div>
      </section>`;
  }

  function renderDoc(sourceLabel, docName) {
    currentColorVar = '--accent';
    child.style.setProperty('--link', cssVar('--accent'));
    const active = DOCS[docName] ? docName : 'README.md';
    const tabs = Object.keys(DOCS).map((n) => `<span class="doc-tab ${n === active ? 'active' : ''}" data-doc-tab="${n}" title="${n} · ${DOCS[n].tag}"><span class="sdot ${DOCS[n].tag === '最新' ? '' : 'missing'}"></span>${n}</span>`).join('');
    const stack = Object.keys(DOCS).map(docSectionHTML).join('');
    child.innerHTML = `
      ${head({ icon: 'doc', source: sourceLabel || '来自 STACK · 3 份受管文档', title: '受管文档', extraTag: '<span class="tag accent" style="margin-left:7px;vertical-align:1px">同步视图</span>' })}
      <div class="child-body" id="docBody">
        <div class="doc-sync-bar">
          <div class="doc-tabs">${tabs}</div>
          <div class="doc-sync-meta"><span>3 份受管文档同步打开 · 只读</span><span>点标签跳转 · 可滚动</span></div>
        </div>
        <div class="doc-stack" id="docStack">${stack}</div>
      </div>
      <div class="child-foot">
        <span class="doc-foot-meta">引擎 docs 输出 · 同步视图 · 不启动 WebView</span>
        <button class="btn soft sm" data-close>关闭</button>
      </div>`;
    $$('.doc-section', child).forEach((sec) => sec.classList.toggle('active', sec.dataset.docSection === active));
  }

  function scrollDocTo(name, smooth) {
    const bodyEl = $('#docBody');
    if (!bodyEl) return;
    const target = bodyEl.querySelector(`[data-doc-section="${name}"]`);
    if (!target) return;
    $$('.doc-tab', child).forEach((t) => t.classList.toggle('active', t.dataset.docTab === name));
    $$('.doc-section', child).forEach((sec) => sec.classList.toggle('active', sec.dataset.docSection === name));
    const sticky = bodyEl.querySelector('.doc-sync-bar');
    const offset = (sticky ? sticky.offsetHeight : 0) + 12;
    const top = target.getBoundingClientRect().top - bodyEl.getBoundingClientRect().top + bodyEl.scrollTop - offset;
    bodyEl.scrollTo({ top: Math.max(0, top), behavior: smooth && !isStatic ? 'smooth' : 'auto' });
  }

  function stepHTML(state, title, desc, idx) {
    const icon = state === 'done' ? '<svg class="icon xs"><use href="#i-check"/></svg>' : state === 'todo' ? '<svg class="icon xs"><use href="#i-chev"/></svg>' : '<svg class="icon xs"><use href="#i-play"/></svg>';
    return `
      <div class="tl-step">
        <div class="tl-rail"><span class="tl-dot ${state}">${icon}</span></div>
        <div class="tl-body"><div class="tl-title">${title}</div><div class="tl-desc">${desc}</div></div>
      </div>`;
  }

  function renderAgentReadme(sourceLabel) {
    currentColorVar = '--amber';
    child.style.setProperty('--link', cssVar('--amber'));
    child.innerHTML = `
      ${head({ icon: 'bot', source: sourceLabel || '来自执行记录 · 操作记录 00:51', title: 'README 文档同步', extraTag: '<span class="tag amber" id="agentStatusTag" style="margin-left:7px;vertical-align:1px">等待权限</span>' })}
      <div class="child-body">
        <div class="agent-meta-row"><span>Claude Agent</span><span class="sep">·</span><span>ACP</span><span class="sep">·</span><span>sess_9f2c</span><span class="sep">·</span><span>02:18</span></div>
        <div class="run-summary">
          <div class="step-bars" id="agentBars"><span class="done"></span><span class="done"></span><span class="now-amber"></span><span></span></div>
          <span class="txt" id="agentSummary"><b>2 / 4</b> 步 · 等待写入权限</span>
        </div>
        <div class="timeline">
          ${stepHTML('done', '读取引擎 playback', '00:51 · 命中 1 处上下文与受管文档清单', 1)}
          ${stepHTML('done', '起草 README / AGENTS', '00:52 · 生成 2 个文件的草稿变更', 2)}
          <div class="tl-step">
            <div class="tl-rail"><span class="tl-dot now-amber" id="step3Dot"><svg class="icon xs"><use href="#i-key"/></svg></span></div>
            <div class="tl-body">
              <div class="tl-title" id="step3Title">请求写入权限</div>
              <div class="tl-desc" id="step3Desc">等待用户确认 · 权限仅对本次任务有效</div>
              <div class="perm-box" id="permBox">
                <div class="perm-head"><svg class="icon xs"><use href="#i-shield"/></svg>Claude Agent 请求写入 2 个文件</div>
                <div class="perm-files">
                  <div class="perm-file">projects/gameflow/README.md</div>
                  <div class="perm-file">projects/gameflow/AGENTS.md</div>
                </div>
                <div class="perm-actions">
                  <button class="btn green sm" data-perm="once">允许一次</button>
                  <button class="btn soft sm" data-perm="always">本任务始终允许</button>
                  <button class="btn danger sm" data-perm="deny">拒绝</button>
                </div>
              </div>
              <div class="permission-resolved" id="permResolved"></div>
            </div>
          </div>
          <div class="tl-step" id="step4">
            <div class="tl-rail"><span class="tl-dot todo" id="step4Dot"><svg class="icon xs"><use href="#i-chev"/></svg></span></div>
            <div class="tl-body"><div class="tl-title" id="step4Title">写入文档并写回操作记录</div><div class="tl-desc" id="step4Desc">等待上一步完成后开始 · 结果留在操作记录</div></div>
          </div>
        </div>
        <div class="output-box" id="outputBox">
          <div class="output-head">产物 · OUTPUT</div>
          <div class="output-line" id="outLine1"><span class="wait">○</span> README.md · 待写入</div>
          <div class="output-line" id="outLine2"><span class="wait">○</span> AGENTS.md · 待写入</div>
          <div class="output-line"><span class="ok">●</span> 操作记录 · 已追加 AI 行为</div>
        </div>
      </div>
      <div class="child-foot">
        <span class="doc-foot-meta">由 ACP 会话驱动 · 权限在子组件内签署</span>
        <button class="btn danger sm stop-btn" id="stopRun"><svg class="icon xs"><use href="#i-stop"/></svg>停止</button>
      </div>`;
  }

  function renderAgentArch(sourceLabel) {
    currentColorVar = '--ai';
    child.style.setProperty('--link', cssVar('--ai'));
    child.innerHTML = `
      ${head({ icon: 'flow', source: sourceLabel || '来自执行记录 · 操作记录 00:49', title: '架构图重绘', extraTag: '<span class="tag ai" style="margin-left:7px;vertical-align:1px">运行中 52%</span>' })}
      <div class="child-body">
        <div class="agent-meta-row"><span>OpenCode</span><span class="sep">·</span><span>ACP</span><span class="sep">·</span><span>sess_51ad</span><span class="sep">·</span><span>01:12</span></div>
        <div class="run-summary">
          <div class="step-bars"><span class="done"></span><span class="done"></span><span class="now-ai"></span><span></span></div>
          <span class="txt"><b>2 / 4</b> 步 · 正在写出产物</span>
        </div>
        <div class="timeline">
          ${stepHTML('done', '收集模块清单', '00:49 · 识别 4 个顶层模块', 1)}
          ${stepHTML('done', '解析模块依赖', '00:50 · 9 种语言 · 4 个模块 · 2/4', 2)}
          ${stepHTML('now-ai', '重绘架构图', '00:51 · 写出 reports/architecture.graph.json', 3)}
          ${stepHTML('todo', '返回产物回执', '完成后写入操作记录与回执', 4)}
        </div>
        <div class="output-box">
          <div class="output-head">产物 · OUTPUT</div>
          <div class="output-line"><span class="ok">●</span> reports/architecture.graph.json · 写入中</div>
          <div class="output-line"><span class="wait">○</span> 图谱入口 · 完成后可全页打开</div>
        </div>
        <div class="output-box">
          <div class="output-head">实时日志 · LIVE</div>
          <div class="output-line"><span class="ok">●</span> 00:49 读取 modules.json · 9 种语言</div>
          <div class="output-line"><span class="ok">●</span> 00:50 解析依赖边 · 4 个模块 · 2/4</div>
          <div class="output-line"><span class="ok">●</span> 00:51 写出 reports/architecture.graph.json</div>
          <div class="output-line"><span class="wait">○</span> 00:52 正在生成产物回执…</div>
        </div>
      </div>
      <div class="child-foot">
        <span class="doc-foot-meta">运行中的 AI 子组件 · 不影响画板其它物件</span>
        <button class="btn danger sm stop-btn" data-stop-run><svg class="icon xs"><use href="#i-stop"/></svg>停止</button>
      </div>`;
  }

  function renderGit(sourceLabel) {
    currentColorVar = '--amber';
    child.style.setProperty('--link', cssVar('--amber'));
    child.innerHTML = `
      ${head({ icon: 'git', source: sourceLabel || '来自 操作记录 · Git 状态', title: 'Git 操作' })}
      <div class="child-body">
        <div id="gitHome">
          <div class="git-summary">
            <span class="branch"><svg class="icon sm"><use href="#i-branch"/></svg>main</span>
            <span class="tag green">工作区干净</span>
            <span class="muted">0 修改 · 0 未跟踪</span>
          </div>
          <div class="git-section-label">快捷操作</div>
          <div class="git-actions">
            <button class="git-action primary" data-git="commit">
              <span class="a-ic"><svg class="icon sm"><use href="#i-edit"/></svg></span><span>提交改动…</span><span class="a-sub">填写提交信息</span><svg class="icon sm" style="color:var(--text-3)"><use href="#i-chev"/></svg>
            </button>
            <button class="git-action" data-git="pull"><span class="a-ic"><svg class="icon sm"><use href="#i-pull"/></svg></span><span>Pull</span><span class="a-sub">远端同步</span></button>
            <button class="git-action" data-git="push"><span class="a-ic"><svg class="icon sm"><use href="#i-push"/></svg></span><span>Push</span><span class="a-sub">推送本地提交</span></button>
            <button class="git-action" data-git="fetch"><span class="a-ic"><svg class="icon sm"><use href="#i-fetch"/></svg></span><span>Fetch</span><span class="a-sub">更新远端引用</span></button>
            <button class="git-action" data-git="stash"><span class="a-ic"><svg class="icon sm"><use href="#i-stash"/></svg></span><span>Stash</span><span class="a-sub">暂存当前改动</span></button>
            <button class="git-action" data-git="unstash"><span class="a-ic"><svg class="icon sm"><use href="#i-unstash"/></svg></span><span>Unstash</span><span class="a-sub">恢复暂存</span></button>
          </div>
          <div class="git-section-label" style="margin-top:10px">最近 Git 行为</div>
          <div class="detail-box" style="padding:6px 8px;margin-bottom:7px">
            <div class="detail-list">
              <div class="detail-line"><span class="tag green" style="height:16px;padding:0 5px;font-size:9px">00:50</span><span>本地提交 · docs: 提交单对位实测</span><span style="margin-left:auto;color:var(--text-3)">完成</span></div>
              <div class="detail-line"><span class="tag green" style="height:16px;padding:0 5px;font-size:9px">00:53</span><span>浅更新 · main 已是最新代码</span><span style="margin-left:auto;color:var(--text-3)">完成</span></div>
            </div>
          </div>
          <div class="git-note">所有 Git 操作仍经引擎白名单执行；结果追加到「操作记录」，不再弹模态窗口。删除 / 丢弃类不可逆操作仍需确认。</div>
        </div>
        <div id="commitForm" style="display:none">
          <span class="commit-back" data-git-back><svg class="icon xs"><use href="#i-arrow-right" style="transform:rotate(180deg)"/></svg>返回 Git 操作</span>
          <label class="form-label">提交类型</label>
          <div class="type-chips" id="commitTypes">
            <span class="type-chip active" data-type="docs">docs</span>
            <span class="type-chip" data-type="feat">feat</span>
            <span class="type-chip" data-type="fix">fix</span>
            <span class="type-chip" data-type="chore">chore</span>
            <span class="type-chip" data-type="refactor">refactor</span>
          </div>
          <label class="form-label">标题</label>
          <input class="input" id="commitTitle" placeholder="简述这次改动，例如：docs: 更新 README 使用说明" />
          <label class="form-label">说明（可选）</label>
          <textarea class="textarea" id="commitDesc" placeholder="补充背景、影响面或验证方式…"></textarea>
          <div class="commit-hint">提交经引擎写入并回传结果；成功后新增一条操作记录，STAMP 回执同步更新。</div>
        </div>
      </div>
      <div class="child-foot" id="gitFoot">
        <span class="doc-foot-meta" id="gitFootMeta">不会自动执行危险操作 · 操作全部留痕</span>
        <button class="btn soft sm" data-close>关闭</button>
      </div>`;
  }

  const GIT_ROWS = [
    { hash: '77c25c8f', msg: 'docs: 提交单对位实测', refs: [{ t: 'HEAD → main', c: 'main' }, { t: 'origin/main', c: 'dim' }], time: '00:50', lane: 0 },
    { hash: 'a13f0e2', msg: 'feat: 接入统一登录', refs: [{ t: 'tag v0.2.0', c: 'tag' }], time: '00:34', lane: 0, merge: true },
    { hash: '6fe2b0a', msg: 'docs: 更新 README 托管文档', refs: [], time: '昨天', lane: 0 },
    { hash: '9b2d1c4', msg: 'refactor: 分离会话模型', refs: [{ t: 'feat/unified-login', c: 'feature' }], time: '昨天', lane: 1 },
    { hash: 'e4c7a91', msg: 'test: 登录回归用例', refs: [], time: '昨天', lane: 1 },
    { hash: 'd5040f3', msg: 'fix: 登录态过期处理', refs: [], time: '12-17', lane: 0 },
    { hash: '2af18c0', msg: 'chore: 初始化 gameflow', refs: [{ t: 'initial', c: 'dim' }], time: '12-15', lane: 0 },
    { hash: '8c0b3d1', msg: 'chore: workspace scaffold', refs: [], time: '12-14', lane: 0 },
  ];

  function gitTreeSVG(selectedHash) {
    const H = 44, W = 54, N = GIT_ROWS.length, total = H * N;
    const accent = cssVar('--accent'), deep = cssVar('--deep'), amber = cssVar('--amber'), panel = cssVar('--panel-2');
    const mainX = 12, featX = 36;
    const yOf = (i) => i * H + H / 2;
    let g = `<svg class="git-graph-svg" width="${W}" height="${total}" viewBox="0 0 ${W} ${total}" aria-hidden="true">`;
    g += `<line x1="${mainX}" y1="${yOf(0) - 17}" x2="${mainX}" y2="${yOf(N - 1) + 16}" stroke="${accent}" stroke-width="1.7" opacity=".55"/>`;
    const feat = GIT_ROWS.map((r, i) => r.lane === 1 ? i : -1).filter((i) => i >= 0);
    if (feat.length) {
      const top = feat[0], bot = feat[feat.length - 1];
      g += `<line x1="${featX}" y1="${yOf(top)}" x2="${featX}" y2="${yOf(bot)}" stroke="${deep}" stroke-width="1.7" opacity=".7"/>`;
      const mergeIdx = GIT_ROWS.findIndex((r) => r.merge);
      if (mergeIdx >= 0) g += `<path d="M ${mainX} ${yOf(mergeIdx)} C ${mainX} ${yOf(mergeIdx) + 25}, ${featX} ${yOf(top) - 27}, ${featX} ${yOf(top)}" fill="none" stroke="${deep}" stroke-width="1.5" opacity=".62"/>`;
      const forkIdx = Math.min(bot + 1, N - 1);
      g += `<path d="M ${featX} ${yOf(bot)} C ${featX} ${yOf(bot) + 18}, ${mainX} ${yOf(forkIdx) - 18}, ${mainX} ${yOf(forkIdx)}" fill="none" stroke="${deep}" stroke-width="1.5" opacity=".55"/>`;
    }
    GIT_ROWS.forEach((r, i) => {
      const x = r.lane === 1 ? featX : mainX, y = yOf(i), c = r.lane === 1 ? deep : accent;
      if (r.hash === selectedHash) {
        g += `<circle cx="${x}" cy="${y}" r="7.5" fill="${amber}" opacity=".18"/><circle cx="${x}" cy="${y}" r="7.5" fill="none" stroke="${amber}" stroke-width="1.2" opacity=".8"/>`;
      }
      g += `<circle cx="${x}" cy="${y}" r="${r.merge ? 4.4 : 3.5}" fill="${panel}" stroke="${c}" stroke-width="1.8"/>`;
      if (r.merge) g += `<circle cx="${x}" cy="${y}" r="1.6" fill="${c}"/>`;
    });
    g += '</svg>';
    return g;
  }

  function renderGitTree(sourceLabel, selectedHash) {
    currentColorVar = '--amber';
    child.style.setProperty('--link', cssVar('--amber'));
    const sel = selectedHash || '77c25c8f';
    const rowsHtml = GIT_ROWS.map((r) => {
      const refs = r.refs.map((rf) => `<span class="ref-tag ${rf.c}">${rf.t}</span>`).join('');
      return `
        <button class="commit-row ${r.hash === sel ? 'selected' : ''}" data-commit="${r.hash}">
          <div class="commit-msg">${r.msg}${refs ? '<span style="display:inline-flex;gap:3px">' + refs + '</span>' : ''}</div>
          <div class="commit-sub"><span class="commit-hash">${r.hash}</span><span class="commit-author">gw</span><span class="commit-time">${r.time}</span></div>
        </button>`;
    }).join('');
    child.innerHTML = `
      ${head({ icon: 'branch', source: sourceLabel || '来自操作记录 · GIT 最新提交', title: 'Git Tree', extraTag: '<span class="tag amber" style="margin-left:7px;vertical-align:1px">完整历史</span>' })}
      <div class="child-body">
        <div class="git-tree-top">
          <div class="git-tree-summary"><span class="branch"><svg class="icon sm"><use href="#i-branch"/></svg>main</span><span class="tag accent">8 提交</span><span class="tag deep">2 分支</span><span class="muted">父子关系 · 时间倒序</span></div>
          <div class="git-legend"><span><i class="legend-line main"></i>main</span><span><i class="legend-line feature"></i>feat/unified-login</span><span><i class="legend-line tag"></i>tag v0.2.0</span></div>
        </div>
        <div class="git-graph-list" id="gitGraphList">${gitTreeSVG(sel)}${rowsHtml}</div>
        <div class="git-tree-note">完整提交树来自引擎 Git 读取；在画板右侧展开，不弹模态。分支线与合并节点按父子关系绘制；引擎未返回的提交、作者或 diff 不伪造。</div>
      </div>
      <div class="child-foot">
        <span class="doc-foot-meta">只读历史 · 不改写仓库 · 8 条样本</span>
        <button class="btn soft sm" data-close>关闭</button>
      </div>`;
  }

  function renderOpDetail(opId, sourceLabel) {
    const info = OP_DATA[opId] || OP_DATA['op-shallow'];
    currentColorVar = info.color;
    child.style.setProperty('--link', cssVar(info.color));
    const detailRows = info.detail.map((l) => {
      const [k, ...rest] = l.split('：');
      return rest.length ? `<div class="detail-kv"><span class="k">${k}</span><span class="v">${rest.join('：')}</span></div>` : `<div class="detail-line">${l}</div>`;
    }).join('');
    const openDoc = info.doc ? `<button class="btn primary sm" data-open-doc="${info.doc}" style="margin-top:8px"><svg class="icon xs"><use href="#i-doc"/></svg>展开文档阅读</button>` : '';
    child.innerHTML = `
      ${head({ icon: info.icon, source: sourceLabel || `来自操作记录 · ${info.time} ${info.kind.toUpperCase()}`, title: info.title })}
      <div class="child-body">
        <div class="agent-meta-row"><span>${info.time}</span><span class="sep">·</span><span>${info.actor}</span><span class="sep">·</span><span>${info.summary}</span></div>
        <div class="detail-box">
          <div class="detail-list">${detailRows}</div>
        </div>
        <div class="output-box">
          <div class="output-head">说明 · NOTE</div>
          <div class="output-line" style="line-height:1.6;align-items:flex-start">${info.note}</div>
        </div>
        ${openDoc}
      </div>
      <div class="child-foot">
        <span class="doc-foot-meta">操作详情 · 只读</span>
        <button class="btn soft sm" data-close>关闭</button>
      </div>`;
  }

  function renderBrief(sourceLabel) {
    currentColorVar = '--amber';
    child.style.setProperty('--link', cssVar('--amber'));
    child.innerHTML = `
      ${head({ icon: 'sparkle', source: sourceLabel || '来自 NOTE · 嵌入操作', title: '项目说明' })}
      <div class="child-body">
        <div class="agent-meta-row"><span>范围：gameflow</span><span class="sep">·</span><span>上下文：引擎事实 + 受管文档</span></div>
        <div class="brief-box">
          让 Agent 以引擎事实为据，说明项目定位、近期变化、风险与下一步。生成结果留在画板上的子组件与操作记录里，不另开助手窗口。
        </div>
        <label class="form-label">关注点（可选）</label>
        <div class="brief-scope-row">
          <span class="type-chip active">结构</span><span class="type-chip active">风险</span><span class="type-chip active">下一步</span><span class="type-chip">提交构成</span><span class="type-chip">文档覆盖率</span>
        </div>
        <div class="output-box" style="margin-top:8px">
          <div class="output-head">生成后会发生什么</div>
          <div class="output-line"><span class="ok">●</span> 操作记录新增一条 AI 行为（页面内可见）</div>
          <div class="output-line"><span class="ok">●</span> 执行记录新增一个紧凑子组件卡片，可展开同上 Agent 面板</div>
        </div>
        <div class="git-section-label" style="margin-top:10px">将读取的引擎事实</div>
        <div class="detail-box" style="padding:7px 9px">
          <div class="detail-list">
            <div class="detail-kv"><span class="k">文档</span><span class="v">受管 3 份 · README / AGENTS 最新，CLAUDE 缺失</span></div>
            <div class="detail-kv"><span class="k">操作</span><span class="v">操作记录 7 条 · 含 2 条 AI 行为与 1 条 Git 提交</span></div>
            <div class="detail-kv"><span class="k">提交</span><span class="v">近期 4 次 · 00:50 docs: 提交单对位实测</span></div>
            <div class="detail-kv"><span class="k">脉搏</span><span class="v">分支 1 · 未提交 0 · 覆盖率 100%</span></div>
          </div>
        </div>
      </div>
      <div class="child-foot">
        <span class="doc-foot-meta">同样使用关联子组件，不弹窗</span>
        <button class="btn soft sm" data-close>取消</button>
        <button class="btn primary sm" id="startBrief"><svg class="icon xs"><use href="#i-sparkle"/></svg>开始生成</button>
      </div>`;
  }

  // ── 打开 / 关闭子组件 ──
  function setSelectedSource(el) {
    $$('.selected').forEach((n) => n.classList.remove('selected'));
    if (el) el.classList.add('selected');
  }

  function openChild(kind, sourceEl, opts = {}) {
    currentKind = kind;
    currentSource = sourceEl || null;
    currentOpts = { ...opts };
    if (kind === 'doc') {
      const docName = opts.doc || 'README.md';
      const srcLabel = opts.sourceLabel || '来自 STACK · 3 份受管文档';
      renderDoc(srcLabel, docName);
    } else if (kind === 'agent') {
      const run = opts.run || 'readme';
      currentRun = run;
      const srcLabel = opts.sourceLabel || (run === 'arch' ? '来自执行记录 · 操作记录 00:49' : '来自执行记录 · 操作记录 00:51');
      if (run === 'arch') renderAgentArch(srcLabel); else renderAgentReadme(srcLabel);
    } else if (kind === 'git') {
      renderGit(opts.sourceLabel || '来自 操作记录 · Git 状态');
    } else if (kind === 'gittree') {
      renderGitTree(opts.sourceLabel || '来自操作记录 · Git 最新提交', opts.hash);
    } else if (kind === 'op') {
      renderOpDetail(opts.opId, opts.sourceLabel || `来自操作记录 · ${(OP_DATA[opts.opId] || {}).time || ''} ${((OP_DATA[opts.opId] || {}).kind || '').toUpperCase()}`);
    } else if (kind === 'brief') {
      renderBrief(opts.sourceLabel || '来自 NOTE · 嵌入操作');
    }
    child.classList.add('open');
    body.classList.add('child-open');
    child.dataset.kind = kind;
    setSelectedSource(sourceEl);
    syncTabs();
    bindChildActions();
    if (kind === 'doc') requestAnimationFrame(() => scrollDocTo(opts.doc || 'README.md', false));
    scheduleRedraw();
  }

  function closeChild() {
    currentKind = null;
    currentSource = null;
    currentOpts = {};
    child.classList.remove('open');
    body.classList.remove('child-open');
    child.innerHTML = '';
    delete child.dataset.kind;
    setSelectedSource(null);
    syncTabs();
    scheduleRedraw(60);
  }

  function syncTabs() {
    const activeState = currentKind === 'doc' ? 'doc' : currentKind === 'agent' ? 'agent' : currentKind === 'git' ? 'git' : currentKind === 'gittree' ? 'gittree' : 'main';
    $$('.state-tab').forEach((btn) => btn.classList.toggle('active', btn.dataset.state === activeState));
  }

  // ── 子组件内交互（事件委托：弹层内容替换后无需重绑） ──
  child.addEventListener('click', (e) => {
    const close = e.target.closest('[data-close]');
    if (close) { closeChild(); return; }
    const docTab = e.target.closest('[data-doc-tab]');
    if (docTab) {
      scrollDocTo(docTab.dataset.docTab, true);
      return;
    }
    const commitRow = e.target.closest('.commit-row[data-commit]');
    if (commitRow) {
      $$('.commit-row', child).forEach((r) => r.classList.toggle('selected', r === commitRow));
      showToast(`提交 ${commitRow.dataset.commit} · 点击查看文件变更（设计稿二级）`);
      return;
    }
    const perm = e.target.closest('[data-perm]');
    if (perm) {
      applyPermission(perm.dataset.perm);
      return;
    }
    const stopBtn = e.target.closest('#stopRun, [data-stop-run]');
    if (stopBtn) {
      showToast('停止请求已发送：状态将回到操作记录，子组件收起');
      setTimeout(closeChild, 260);
      return;
    }
    const gitAction = e.target.closest('[data-git]');
    if (gitAction) {
      const action = gitAction.dataset.git;
      if (action === 'commit') {
        const home = $('#gitHome'), form = $('#commitForm');
        if (home && form) { home.style.display = 'none'; form.style.display = 'block'; }
        const meta = $('#gitFootMeta'), foot = $('#gitFoot');
        if (meta) meta.textContent = '提交由引擎执行 · 结果写入操作记录';
        if (foot && !$('[data-commit-submit]', foot)) {
          const closeBtn = $('[data-close]', foot); if (closeBtn) closeBtn.remove();
          const submit = document.createElement('button');
          submit.className = 'btn primary sm'; submit.dataset.commitSubmit = '1';
          submit.innerHTML = '<svg class="icon xs"><use href="#i-check"/></svg>提交并记录';
          foot.appendChild(submit);
        }
      } else {
        showToast(`git ${action} 已发送至引擎 · 结果将追加到操作记录`);
      }
      return;
    }
    const back = e.target.closest('[data-git-back]');
    if (back) {
      const home = $('#gitHome'), form = $('#commitForm');
      if (home && form) { home.style.display = 'block'; form.style.display = 'none'; }
      const foot = $('#gitFoot'); if (foot) {
        const submit = $('[data-commit-submit]', foot); if (submit) submit.remove();
        if (!$('[data-close]', foot)) {
          const closeBtn = document.createElement('button');
          closeBtn.className = 'btn soft sm'; closeBtn.dataset.close = '1'; closeBtn.textContent = '关闭';
          foot.appendChild(closeBtn);
        }
        const meta = $('#gitFootMeta'); if (meta) meta.textContent = '不会自动执行危险操作 · 操作全部留痕';
      }
      return;
    }
    const submitCommit = e.target.closest('[data-commit-submit]');
    if (submitCommit) {
      const typeChip = $('#commitTypes .type-chip.active');
      const titleTxt = ($('#commitTitle')?.value || '').trim();
      showToast(`已提交：${typeChip ? typeChip.dataset.type : 'docs'}${titleTxt ? ' · ' + titleTxt : ''} · 已写入操作记录`);
      setTimeout(closeChild, 260);
      return;
    }
    const typeChip = e.target.closest('.type-chip[data-type]');
    if (typeChip && typeChip.parentElement && typeChip.parentElement.id === 'commitTypes') {
      $$('.type-chip', typeChip.parentElement).forEach((c) => c.classList.remove('active'));
      typeChip.classList.add('active');
      return;
    }
    const openDoc = e.target.closest('[data-open-doc]');
    if (openDoc) {
      const doc = openDoc.dataset.openDoc;
      // 在同一子组件位置切换到文档阅读（保持右侧栏不抖动）
      openChild('doc', currentSource, { doc, sourceLabel: `来自操作记录 · ${doc}` });
      return;
    }
    const startBrief = e.target.closest('#startBrief');
    if (startBrief) {
      showToast('已开始生成项目说明：AI 记录出现在操作记录与执行记录中');
      setTimeout(closeChild, 300);
      return;
    }
  });

  function applyPermission(decision) {
    const permBox = $('#permBox');
    const resolved = $('#permResolved');
    const statusTag = $('#agentStatusTag');
    const step3Dot = $('#step3Dot');
    const step3Desc = $('#step3Desc');
    const step4Dot = $('#step4Dot');
    const step4Title = $('#step4Title');
    const step4Desc = $('#step4Desc');
    const bars = $('#agentBars');
    const summary = $('#agentSummary');
    if (!permBox || !resolved) return;
    const allow = decision === 'once' || decision === 'always';
    permBox.style.display = 'none';
    resolved.classList.add('show');
    if (allow) {
      resolved.innerHTML = `<span class="tag green">${decision === 'always' ? '已允许本任务写入' : '已允许一次'}</span><span>写入权限已授予 · 子组件继续执行</span>`;
      if (statusTag) { statusTag.className = 'tag ai'; statusTag.textContent = '运行中'; statusTag.style.marginLeft = '7px'; statusTag.style.verticalAlign = '1px'; }
      if (step3Dot) step3Dot.className = 'tl-dot done';
      if (step3Desc) step3Desc.textContent = `${decision === 'always' ? '本任务始终允许' : '允许一次'} · 00:52`;
      if (step4Dot) step4Dot.className = 'tl-dot now-ai';
      if (step4Title) step4Title.textContent = '写入文档并写回操作记录';
      if (step4Desc) step4Desc.textContent = '正在写入 2 个文件 · 随后追加操作记录';
      if (bars) bars.innerHTML = '<span class="done"></span><span class="done"></span><span class="done"></span><span class="now-ai"></span>';
      if (summary) summary.innerHTML = '<b>3 / 4</b> 步 · 写入中';
      currentColorVar = '--ai';
      child.style.setProperty('--link', cssVar('--ai'));
      const logRow = $('[data-op="op-ai-readme"]');
      if (logRow) {
        logRow.classList.remove('waiting'); logRow.classList.add('running');
        const st = $('.status', logRow); if (st) { st.className = 'status ai'; st.textContent = '运行中 76%'; }
        const tx = $('.type-ic', logRow); if (tx) tx.classList.remove('amber');
        const meta = $('.rmeta', logRow); if (meta) meta.textContent = '00:51 · ACP · 已允许写入 2 个文件';
      }
      showToast('已允许一次写入：权限回传给 ACP 会话');
    } else {
      resolved.innerHTML = `<span class="tag amber">已拒绝</span><span>写入取消 · 保持只读结果</span>`;
      if (statusTag) { statusTag.className = 'tag neutral'; statusTag.textContent = '已拒绝'; statusTag.style.marginLeft = '7px'; statusTag.style.verticalAlign = '1px'; }
      if (step3Dot) step3Dot.className = 'tl-dot todo';
      if (step3Desc) step3Desc.textContent = '已拒绝写入 · 0 个文件被修改';
      if (step4Desc) step4Desc.textContent = '不会写入文档，也不会追加写入类操作记录';
      if (bars) bars.innerHTML = '<span class="done"></span><span class="done"></span><span></span><span></span>';
      if (summary) summary.innerHTML = '<b>2 / 4</b> 步 · 已拒绝写入';
      currentColorVar = '--amber';
      child.style.setProperty('--link', cssVar('--amber'));
      const logRow = $('[data-op="op-ai-readme"]');
      if (logRow) {
        const st = $('.status', logRow); if (st) { st.className = 'status done'; st.textContent = '已拒绝'; }
      }
      showToast('已拒绝写入：optionId 回传 ACP 会话');
    }
    scheduleRedraw(160);
  }

  function bindChildActions() {
    // 事件委托已在容器上；此处保留钩子（后续可加滚动/快捷键等）
  }

  // ── 主画板交互 ──
  $$('.op-row').forEach((row) => {
    row.addEventListener('click', () => {
      const opId = row.dataset.op;
      const info = OP_DATA[opId];
      if (row.dataset.kind === 'ai' && info) {
        openChild('agent', row, { run: info.run || 'readme', sourceLabel: `来自操作记录 · ${info.time} AI 执行` });
      } else {
        openChild('op', row, { opId });
      }
    });
  });

  $$('.agent-card').forEach((card) => {
    card.addEventListener('click', () => {
      openChild('agent', card, { run: card.dataset.run || 'readme' });
    });
  });

  $$('.doc-row').forEach((row) => {
    row.addEventListener('click', () => {
      openChild('doc', row, { doc: row.dataset.doc });
    });
  });

  $('#gitPill').addEventListener('click', (e) => {
    openChild('git', e.currentTarget);
  });
  $('#gitTreeLink').addEventListener('click', (e) => {
    openChild('gittree', e.currentTarget, { hash: '77c25c8f' });
  });
  $$('.git-latest-row').forEach((row) => {
    row.addEventListener('click', (e) => {
      openChild('gittree', e.currentTarget, { hash: row.dataset.gitRow || '77c25c8f' });
    });
  });

  $$('.action-row').forEach((row) => {
    row.addEventListener('click', () => {
      const kind = row.dataset.action;
      showToast(`${kind === 'shallow' ? '浅更新' : '深更新'}已开始 · 进度与回执写入操作记录`);
      // 让 STAMP 回执同步示意（原型只做视觉反馈）
      const stampText = $('.stamp-text');
      if (stampText) stampText.textContent = kind === 'shallow' ? '浅更新运行中 · 操作记录已追加' : '深更新运行中 · 文档同步中';
    });
  });
  $('#noteBrief').addEventListener('click', (e) => {
    openChild('brief', e.currentTarget);
  });
  $$('[data-graph]').forEach((link) => {
    link.addEventListener('click', () => {
      showToast('图谱两页保持独立全页（WebView 渲染）；画板内容才在画板内展开');
    });
  });

  // 操作记录筛选（纯视图筛选，不改数据）
  $('#filters').addEventListener('click', (e) => {
    const btn = e.target.closest('.filter');
    if (!btn) return;
    $$('.filter').forEach((f) => f.classList.toggle('active', f === btn));
    const filter = btn.dataset.filter;
    $$('.op-row').forEach((row) => {
      const hiddenByNoAi = body.classList.contains('no-ai') && row.classList.contains('ai-only');
      const match = filter === 'all' || row.dataset.kind === filter;
      row.style.display = (!hiddenByNoAi && match) ? '' : 'none';
    });
    if (currentKind && currentSource && !visible(currentSource)) closeChild();
    else scheduleRedraw(60);
  });

  // 顶栏设计稿 tabs
  $$('.state-tab').forEach((btn) => {
    btn.addEventListener('click', () => {
      const state = btn.dataset.state;
      if (state === 'main') { closeChild(); return; }
      if (state === 'doc') { openChild('doc', $('.doc-row'), { doc: 'README.md' }); return; }
      if (state === 'agent') {
        if (body.classList.contains('no-ai')) { aiToggle.checked = true; setAI(true); }
        openChild('agent', $('#agent-card-readme'), { run: 'readme', sourceLabel: '来自执行记录 · 操作记录 00:51' });
        return;
      }
      if (state === 'git') { openChild('git', $('#gitPill')); return; }
      if (state === 'gittree') { openChild('gittree', $('#gitLatestRow1'), { hash: '77c25c8f' }); return; }
    });
  });

  // AI 记录开关（空态 vs 有 AI）
  function updateAICounts() {
    const noAI = body.classList.contains('no-ai');
    const all = noAI ? 4 : 6;
    const set = (id, v) => { const el = $(id); if (el) el.textContent = String(v); };
    set('#opCount', all); set('#footCount', all); set('#countAll', all);
    set('#countAi', noAI ? 0 : 2); set('#countUpdate', 2); set('#countGit', 1); set('#countDoc', 1);
    set('#agentCount', noAI ? 0 : 2);
    $$('.agent-card').forEach((c) => c.style.display = noAI ? 'none' : '');
    $$('.agent-empty').forEach((c) => c.style.display = noAI ? 'flex' : 'none');
    $('.agent-lane').style.flexBasis = noAI ? '84px' : '206px';
    const footHint = document.querySelector('.op-foot > span:last-child');
    if (footHint) footHint.textContent = noAI ? '点击任意操作行查看详情（不弹窗）' : 'AI 行可展开子组件 · 其余行可看详情';
    // 筛选 AI 若无记录则退回全部
    if (noAI) {
      $$('.filter').forEach((f) => f.classList.toggle('active', f.dataset.filter === 'all'));
      $$('.op-row').forEach((row) => { row.style.display = row.classList.contains('ai-only') ? 'none' : ''; });
    } else {
      $$('.op-row').forEach((row) => { row.style.display = ''; });
    }
    // AI 关闭时如果正展开 Agent 子组件则收起
    if (noAI && currentKind === 'agent') closeChild();
    scheduleRedraw(60);
  }
  function setAI(on) {
    body.classList.toggle('no-ai', !on);
    aiToggle.checked = on;
    updateAICounts();
  }
  aiToggle.addEventListener('change', () => setAI(aiToggle.checked));

  // 主题切换（设计稿审阅用）
  themeSelect.addEventListener('change', () => {
    ['theme-fluent', 'theme-frutiger', 'theme-glass', 'theme-clay'].forEach((c) => body.classList.remove(c));
    body.classList.add(themeSelect.value);
    scheduleRedraw(60);
  });

  // 键盘：Esc 收起子组件；点画板空白也收起
  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && currentKind) closeChild();
  });
  stage.addEventListener('click', (e) => {
    // 只处理真正的画板空白点击：子组件内按钮替换 DOM 后 target 可能已脱离文档，不能靠 closest 判断
    if (!currentKind) return;
    if (e.target !== stage) return;
    closeChild();
  });

  // 初始化 URL 状态（截图 / 审阅直接定位状态与主题）
  function init() {
    const themeMap = { fluent: 'theme-fluent', frutiger: 'theme-frutiger', glass: 'theme-glass', clay: 'theme-clay' };
    let theme = params.get('theme') || 'fluent';
    if (themeMap[theme]) theme = themeMap[theme];
    if (!theme.startsWith('theme-')) theme = 'theme-fluent';
    body.classList.remove('theme-fluent', 'theme-frutiger', 'theme-glass', 'theme-clay');
    body.classList.add(theme);
    themeSelect.value = theme;
    if (params.get('ai') === 'none') {
      aiToggle.checked = false;
      body.classList.add('no-ai');
    } else {
      aiToggle.checked = true;
      body.classList.remove('no-ai');
    }
    updateAICounts();
    const state = params.get('state') || 'main';
    if (state === 'doc') openChild('doc', $('.doc-row'), { doc: 'README.md' });
    else if (state === 'agent') {
      if (body.classList.contains('no-ai')) { aiToggle.checked = true; setAI(true); }
      openChild('agent', $('#agent-card-readme'), { run: 'readme', sourceLabel: '来自执行记录 · 操作记录 00:51' });
    } else if (state === 'agent-row') {
      if (body.classList.contains('no-ai')) { aiToggle.checked = true; setAI(true); }
      openChild('agent', $('[data-op="op-ai-readme"]'), { run: 'readme', sourceLabel: '来自操作记录 · 00:51 AI 执行' });
    } else if (state === 'agent-arch') {
      if (body.classList.contains('no-ai')) { aiToggle.checked = true; setAI(true); }
      openChild('agent', $('#agent-card-arch'), { run: 'arch', sourceLabel: '来自执行记录 · 操作记录 00:49' });
    } else if (state === 'git') openChild('git', $('#gitPill'));
    else if (state === 'gittree') openChild('gittree', $('#gitLatestRow1'), { hash: '77c25c8f' });
    else if (state === 'commit') {
      openChild('git', $('#gitPill'));
      setTimeout(() => { const btn = $('[data-git="commit"]'); if (btn) btn.click(); }, 0);
    } else if (state === 'brief') openChild('brief', $('#noteBrief'));
    else if (state === 'op') openChild('op', $('[data-op="op-deep"]'), { opId: 'op-deep' });
    else closeChild();
    // 首帧布局稳定后再画连线（字体加载会改宽度）
    drawConnectors();
    requestAnimationFrame(drawConnectors);
    if (document.fonts && document.fonts.ready) document.fonts.ready.then(() => { drawConnectors(); });
    setTimeout(drawConnectors, 80);
    setTimeout(drawConnectors, 260);
  }

  window.addEventListener('resize', () => scheduleRedraw(40));
  init();
})();
