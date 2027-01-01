# 2027-01-02 · 动画流畅度：WebView 的 30fps 封顶与弹层入场（用户：「内置 WebView 的图谱动画、特效流畅度和浏览器差距大，嵌入方式有问题；弹窗的动画和过渡不流畅且卡顿」）

全部真窗口实拍，Aero 皮肤，1270×830，按窗口 ID `import -window` 取图。测量方法写在 `client/PLAN.md`
「动画流畅度」一节，这里只列图与数字。

## WebView（图谱页，KCEF 离屏渲染）

探针 = 隔离 store（`DEEPGIT_HOME`）里 gameflow 的 `render/index.html`，在 `</body>` 前注入一段 rAF 计数脚本：
每帧向画布派发一次滚轮事件驱动重绘，角标显示累计 FPS / 慢帧（>34ms）数 / 最差帧。同一份注入文件给内嵌与独立浏览器。

- `01-webview-osr-30fps-before.png`：修前。**30.0 fps，慢帧 0，最差帧 34ms**——整页被 CEF 的 `windowless_frame_rate`
  默认值 30 钉死：不是跑不动，是被封顶。所有 CSS 过渡、悬停特效、画布重绘都只有 30Hz，独立浏览器是 60。
- `02-webview-60fps-after.png`：修后（`setWindowlessFrameRate(60)`）。**60.1 fps，慢帧 0，最差帧 17ms**。
  这张是在机器被别的构建打到 CPU 90%+ 时拍的（独立浏览器在同一条件下只有 17–24fps）。
- `03-webview-100hz-uncapped-81fps.png`：本机显示器是 **100Hz**，按刷新率要不封顶时 **81.2 fps、慢帧 2、最差 40ms**——
  离屏模式每帧都要回到 Swing 的 EDT 上传纹理，要 100 反而出慢帧。所以定稿封顶 60：稳的 60 好过抖的 81。
- `04-standalone-browser-baseline.png`：同一份探针文件在独立浏览器（360 安全浏览器，Chromium，独立 profile）里
  **17.0 fps、慢帧 348/421、最差 180ms**——「浏览器更流畅」在这台机器上不是交互动画帧率上的事实；
  差别在呼吸动效：嵌入模式默认关掉呼吸（装饰性动效），独立打开时默认开着（页内本身限 30fps）。
- `05-windowed-mode-black-after-resize.png`：换嵌入方式的尝试——KCEF 的窗口化渲染（`offScreenRendering = false`）
  在 Linux 下 rAF 能到 98fps，但**窗口一改尺寸原生子窗口不跟着走，整块黑**（Compose 的底也花掉）。不可用，
  Linux 只能离屏渲染；「嵌入方式有问题」的根因是帧率封顶而不是离屏本身。

## 弹层（命令面板 / 偏好）

没有归档图——弹层的问题用 ffmpeg 60fps 抓屏 + 应用内帧时间戳（`CANOPY_FRAME_TRACE`）量，数字在 `client/PLAN.md`：
首开时 260ms 的淡入被首帧吞掉（遮罩先出、隔 270–480ms 模态硬蹦出来）、缩放让每帧重光栅化、G1 回收停顿 15–163ms。
修法：ZGC、首帧预热再淡入 + 上浮、面板与遮罩一起淡入。
