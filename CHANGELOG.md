# 更新日志

## v2.8.0

当前推荐版本。本轮把「打开后不自动播放」做成真正可用的功能，并补上崩溃记录、
宿主内设置面板与刷新合并。

### 新增：打开后不自动播放
打开红果后默认停在首帧，不自动播放，等你主动点播放键。

这个功能改了三轮才做对，前两版的失败点都在这里，值得写清楚：

1. **第一版（完全拦截）**：hook `play()` 直接不 `proceed`。结果引擎根本没启动，
   界面停在红果自己的「加载中」转圈，看起来像卡死。
2. **第二版（放行后暂停）**：改为放行 `play()`，在首帧级回调
   （`onRenderStart` / `onVideoSecondFrame`）里暂停，并加了 900ms 兜底暂停。
   有画面了，但个别情况下首帧回调不触发，又退回转圈。
3. **第三版（加视觉层）**：在播放器正中叠加一个**不透明黑圆盘 + 白色三角播放键**，
   盖掉红果自己的转圈；容器透明，标题和右侧互动栏保持可见。
   外观与红果原生播放键一致。

另外修正了过度布防：早先 `arm()` 绑在 `onResume`，每次回前台、每次切页都重新布防，
导致看完短视频进剧集播放也会被暂停。现在加了一次性闸门 `consumed`——
只在冷启动后默认界面暂停一次，用户点击或离开前台后永久解除，进程存活期间不再拦截。

- 开关：`purify_auto_play_off`，默认关闭
- 适配：CN 7.4.7.32 真机验证通过（冷启动暂停 / 点击恢复 / 详情页与剧集页不再暂停）

### 新增：宿主崩溃记录
红果自身崩溃时把堆栈写到 `HMlogs/crash`，下次启动时可提示。用于排查闪退。
- 开关：`purify_crash_log`，默认关闭

### 新增：宿主内设置面板
配置面板可以直接在红果内打开，不再必须切到独立 App。
- 入口：红果设置页注入的「模块设置」

### 性能：帧刷新队列合并
移植上游 1.0.9 的合并逻辑，新增 `requestScan(reason)`：同一帧内的重复
`scanAllWindows()` 请求合并为一次，用 `gScanPending` / `gScanQueuedAt` /
`gScanCountInWindow` 控制。替换 `configReload` / `videoResumed` / `applyToCurrent`
等高频调用点。

### 修复：免 root 场景
- `META-INF/xposed/module.prop` 两处格式错误已修：`minApiVersion=102`、
  `targetApiVersion=102`、`staticScope=true`、`exceptionMode=protective`、
  `autoHotReload=true`
- 配置跨进程不可读时，核心功能默认生效（`reloadPreferences` 降级路径）

### 说明
- 全部单测 204 项通过，0 失败
- 逐项实测矩阵见 `docs/feature-matrix.md`

## v2.4.1（测试版）

### 修复：GP 画质 720P 的真正根因（档案 revision 未升）
真机日志确认 `quality: DISABLED 映射项不完整`。根因：v2.1.0 给 quality 加
`qualityToastClass` 字段时**没升档案 revision**，设备缓存的旧档案（缺该字段）
与代码要求的 5 个 key 不匹配，导致整个 quality 功能在 resolve 阶段被禁用。

修复：CN/GP 7.4.x 档案 revision 1→2（文件 h001→h002），清缓存后重新加载。
真机验证：quality 恢复 PASS，画质 hook 全部安装。

### 修复：DNS 广告域名拦截在 Android 16 失效
`InetAddress.getByName(String, InetAddress)` 双参数重载在 API 36 被移除，
导致整个 hookDns 抛 NoSuchMethodException、被 attempt 跳过。改为容错：
主路径 getAllByName 始终安装，双参数版本失败仅降级。


## v2.4.0

### 修复：净化“我的页”换用数据层方案（Compose 页面）
上一版用 TextView 文本匹配，但红果 7.4.x 的“我的”页是 **Compose 渲染**（没有
TextView），文本 hook 永远命中不了。改为 hook 宿主 `NsMineImpl` 的入口开关：
- 预约：`getMineAppointmentEntrance()` 压成空串
- 游戏：`useNewStyleGameEntrance()` / `mineGameEntryWithSpecial()` / `showGameEntryInTreble()` 压成 false

周末追剧社是服务端动态入口，暂无法静态定位，留待真机 adb 确认。


## v2.3.0

### 修复：净化页大量“空壳开关”真正接线
上一版净化页 25 个开关里有 12 个只有 UI、没有任何代码读取，打开即“不生效”。
本轮逐个接线/实现：

| 开关 | 处理 |
|---|---|
| 屏蔽暂停广告 / 片尾广告 / 信息流广告 / 悬浮挂件 | 接线到各自 hook（gPauseAdOn/gEndAdOn/gFeedAdOn/gFloatWidgetOn），独立于功能页 ad_block |
| 净化首页入口 / 净化底栏 | 接线到控件精简 ControlTarget（独立于“精简控件”开关）|
| 净化设置项 / 隐藏检查更新 | TextView.setText 文本匹配（与“我的页”同机制）|
| 精简分享面板 | Dialog.show 文本匹配，保留“复制链接/更多”，隐藏第三方渠道 |
| 精简日志 | LogUtil.throttleEnabled |
| 降低动效 / 不持唤醒锁 | 模块本就无动画、无 WakeLock，如实标注为“确认项”|

### 之前的修复（本版一并包含）
- “我的页”净化：hook 从 onAttachedToWindow 改为 TextView.setText（旧时机文本未绑定，永不命中）
- GP 默认画质 720P：加控制器 V()[Resolution 兜底 + TTVideoEngine.configResolution 强制兜底
- 双击点赞与清屏冲突：左半屏切清屏，右半屏交还宿主原生点赞

### 功能适配矩阵
新增 `docs/feature-matrix.md`，逐项标注 CN / Google Play 适配情况。


## v2.2.0

### 修复（海外版 Google Play）
- **默认画质不生效**：`DefaultQuality.HIGHEST` 原先用 `rank in 1..1080` 过滤，
  宿主支持 2K/4K 时会被丢弃，最高档塌到中档；同时固定档位没有 4K/2K 选项。
  改为只排除 AUTO/未知，并新增 2160/1440/1080P+ 三档。旧设置不再被降级成 1080。
- **隐藏画质提示不生效**：toast 类名 `qv4.r$a` 写死在代码里，GP 实际是 `xr4.r$a`。
  改为档案字段 `qualityToastClass`（CN=qv4.r$a、GP=xr4.r$a），契约同步校验。
- **精简控件不生效**：GP 档案的 `mainNavNames`/`clearHostNames` 为空，
  底栏与清屏宿主无映射。补入 GP 真实存在的 `bottom_tab`/`bottom_tab_mask`/`tab_layout`。
- **双击点赞失败**：开启「双击评论/清屏」后，`onDoubleTap` 无条件返回 true 并抑制点赞 1.5s，
  导致双击想点赞时被吞。改为：仅左半屏切清屏，右半屏交还宿主原生点赞。

### 新增
- **净化「我的」页**（`purify_mine_entries`）：按文本隐藏预约、游戏中心、周末追剧社等卡片。
- **功能适配标识**：每个设置项下方显示「国内版 · 海外版 均支持 / 仅国内版 / 仅海外版 / 未适配」，
  数据来自随包适配档案而非手写，不会与实际能力脱节。
- 清屏播放描述补充「海外版仅播放页控件生效」。

### 变更
- **移除打赏入口**。
- 适配信息改为读取实际档案：国内版 7.3.2.32、7.3.9.32、7.4.7.32；海外版 7.4.3.32。
  不再出现「未专项适配，自测」。


## v2.1.0

### 变更
- 应用更名为 **红果助手**（原「果+」），通知栏、设置页、模块描述同步。
- 在线更新地址与适配档案地址指向本仓库
  （`Daniaode/hongguo-module`），修正更新检查里仍匹配旧仓库的 tag 正则。

### 修复
- **CN 7.4.7.32 双击评论的右侧互动区**：定位到
  `inject/view/RightViewAgencyProductDelegateImpl`（`k: ShortSeriesRightView` +
  `l(Bundle,String)V`），`comments` 由 UNVERIFIED 转 PASS，CN 静态校验 57 → 60。
- 互动区字段名不再写死为 `p`：新增强制走档案的 `rightViewAgencyField`
  （CN 的该字段是 `k`，GP 是 `p`），契约与运行时同步读取。


## v2.0.0

合并 [KEJIYUNB/hongguo](https://github.com/KEJIYUNB/hongguo) 的能力，新增净化层，
适配国内 7.4.7.32 与海外 7.4.3.32。

### 新增
- **净化页（第 4 个 Tab）**：25 个开关分弹窗/广告/入口/省电四组，默认全关。
- **一键净化全部** 与 **只净化广告与弹窗** 两个预设。
- **敏感权限默认全部拒绝**（8 类）：手机信息、通讯录、通知、定位、存储、日历、麦克风、相机。
  同时拦 `requestPermissions`（不出弹窗）与 `checkPermission`（让宿主走无权限分支）。
- **广告域名拦截**：17 条 Shadowrocket 规则改写为进程内 DNS 拦截，**不需要 HTTPS 解密**，
  另加 6 条 URL 路径兜底应对域名轮换。
- **省电**：扫描频率按前台/播放状态自适应（播放 2s、空闲 5s、后台停止），上游是固定 1s。
- **画面铺满**（对应上游 issue #1）：优先用 `TTVideoEngine.setDisplayMode`，
  不可用时退回视图过扫描裁切，可选原始/适应/铺满/横向/纵向五档。
- **弹窗净化**：隐私协议、更新评分、未成年人、登录挽留、金币任务、好评引导、营销推送。

### 适配
- 新增 `CN-7.4.7.32`（75 项映射）与 `GP-7.4.3.32`（71 项映射）。
- 海外档案文件名改为 `gp-oversea-*`，与上游 `tools/update_adaptation_manifest.py` 约定一致。

### 修复
- 默认画质：`最高可用` 档位真正按宿主支持列表取最高，并抑制“已切换清晰度”提示（issue #2）。
- 横屏白条（issue #1）：隐藏状态栏与边到边布局的配合在 7.4.x 重新校正。
- 清屏后无法退出（issue #6）：长按播放抽屉与设置页入口两条路径都能打开模块面板。

### 已知限制
- OLED 防烧屏在 7.4.x 无对应类，标记 UNSUPPORTED 并隐藏开关。
- 海外版“控件恢复”路径不完整，标记 UNVERIFIED。
- 真机 LSPosed 端到端行为未验证（详见 `docs/verification.md`）。

## v1.2.0

- 新增精简 游戏中心
- 频道精简支持自定义
- 新增精简 底栏“福利”标签（感谢 [@Sunshinejsj](https://github.com/Sunshinejsj) 通过 [#7](https://github.com/wchunlin1006/HGModule/pull/7) 贡献支持。）

## v1.1.1 / v1.1.0 / v1.0.0

见上游提交历史。
