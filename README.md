# 红果助手 · v2.8.0

面向红果短剧（`com.phoenix.read` / `com.phoenix.read.oversea.gp`）的 Xposed / LSPosed 模块。
目标只有一个：**打开就能痛快刷剧** —— 不弹窗、不推权限、不放广告、不烧电池。

包名 `com.hmodule` · 应用名称 **红果助手** · 当前版本 **v2.8.0**
仓库 <https://github.com/Daniaode/hongguo-module>
要求 Android 10（API 29）+ 支持 **libxposed API 102** 的 Xposed / LSPosed。

> 本模块基于两位上游作者的项目合并重做，**请先阅读文末的《致谢与来源》**。

![界面](docs/ui-v2.1.0.png)

---

## 这一版做了什么

在 [wchunlin1006/HGModule](https://github.com/wchunlin1006/HGModule) 的架构上，
并入 [KEJIYUNB/hongguo](https://github.com/KEJIYUNB/hongguo) 的独有能力，
并补齐两者都缺的一层：**弹窗/权限/域名级净化 + 省电**。

四个页面：**首页 / 功能 / 净化 / 设置**。

**v2.8.0**：新增「打开后不自动播放」（默认停在首帧，带原生风格暂停键）、
宿主崩溃记录、宿主内设置面板；帧刷新队列合并降低重复扫描开销。
详细变更见 [CHANGELOG.md](CHANGELOG.md)。

打开后不自动播放的实现要点：放行 `play()` 让引擎正常准备并渲染首帧，在首帧级回调
里暂停，同时在播放器正中叠加**不透明黑圆盘 + 白色三角播放键**盖掉红果自身的加载转圈
（容器透明，标题与右侧互动栏不受影响）。布防是一次性的：只在冷启动后默认界面暂停，
点击播放或离开前台后永久解除，进剧集播放不会再被暂停。

### 1. 净化（新增）

所有净化项**默认关闭**，可单项开启，也可一键开启。共 25 项，分四组：

| 组 | 项目 |
| --- | --- |
| 弹窗 | 权限弹窗、隐私与协议、更新与评分、未成年人、登录挽留、金币任务、好评引导、营销推送 |
| 广告 | 广告域名、开屏、暂停、片尾、信息流、悬浮挂件 |
| 入口 | 首页入口、底栏、设置项、分享面板、检查更新 |
| 省电 | 扫描降频、后台停止、降低动效、精简日志、不持唤醒锁 |

还有两个预设按钮：**一键净化全部**、**只净化广告与弹窗**。

### 2. 敏感权限默认拒绝

8 类权限在模块层面直接拒绝，**连系统弹窗都不出现**：

手机信息 / 通讯录 / 通知 / 定位 / 存储 / 日历 / 麦克风 / 相机

挂两个点：`Activity.requestPermissions`（拦弹窗本身）与
`ContextWrapper.checkPermission`（让宿主看到 DENIED，走无权限分支）。
只拦前者不拦后者，宿主会反复重试。

### 3. 广告域名拦截 —— 不需要 HTTPS 解密

参考 `hongguo-loading-experimental.module` 的 17 条 Shadowrocket 规则，
改成进程内 DNS 拦截：广告 SDK 拿不到 IP 就直接失败，
不重试、不消耗电量，也不需要装证书或开 MITM。

覆盖：穿山甲 / 巨量全家桶（含 `…-toutiao1..5`、`…-toutiao-b`、`…-b.com` 等编号族）、
`pglstatp-toutiao` 联盟族、`p3/p6/p9-ad-sign.byteimg.com`。
另加 6 条 URL 路径兜底，应对域名轮换。

### 4. 省电

| 场景 | 上游行为 | 本模块（省电开启） |
| --- | --- | --- |
| 播放中 | 每 1s 扫一遍界面 | 2s |
| 空闲前台 | 每 1s | 5s |
| 应用在后台 | 不停 | **完全停止** |

后台判定用 `onPause` + 900ms 延迟 + `isFinishing`，
避免“弹窗盖住播放页”被误判成切后台。

### 5. 画质默认最高

打开后自动选当前视频支持的最高档，并抑制“已切换清晰度”的 toast
（对应上游 issue #2：每集都切换提示一次太吵）。
可在“功能 → 播放设置 → 默认画质”里改成固定档位。

### 6. 合并进来的上游能力

- 控件逐项精简（顶部/侧边/播放/互动/信息/底栏，共 29 个目标）
- 清屏播放（可保留弹幕）、暂停时临时恢复控件
- 频道标签精简与自定义
- 双击：左半屏清屏 / 右半屏评论区
- 顶部下滑拦截、禁用下拉刷新
- 默认倍速（0.75x–3x）
- VIP 状态解锁、下载数量限制
- 通知栏快捷菜单
- 原生设置页入口 + 长按播放抽屉入口
- OLED 亮度拦截（7.3.x 可用；7.4.x 宿主已移除该类，自动隐藏）

---

## 版本适配

适配采用 **JSON 适配档案 + 运行时契约校验**：混淆类名写在档案里，
每条映射带精确签名，加载时逐条校验，不匹配就跳过而不是崩。

| 版本 | 包名 | 状态 |
| --- | --- | --- |
| 7.3.2.32 | 国内 | 完整 |
| 7.3.9.32 | 国内 | 完整 |
| **7.4.7.32** | 国内 | **完整**，79 项映射运行时全部解析通过 |
| **7.4.3.32** | 海外 GP | **完整**，77 项映射运行时全部解析通过 |

v2.8.0 的「打开后不自动播放」已在 **CN 7.4.7.32** 真机逐环节验证
（冷启动暂停 / 点击恢复 / 详情页与剧集页不再暂停）。

适配档案放在 `adaptation/`，`manifest.json` 带 sha256，支持在线更新。

**7.4.x 的坑**：混淆类名被整体重排（7.3.x 的播放器 holder `t65.v`
在 7.4.7.32 里变成了一个对话框监听器匿名类），
所以旧档案对新版本有 58/68 条失效。解决办法是按结构签名重新定位，
而不是沿用旧名。资源 id 反而高度稳定 —— 7.3.9.32 档案的 31 个资源名
在 7.4.7.32 里全部还在。

---

## 安装与使用

1. 安装 APK，在 LSPosed 中启用“红果助手”，勾选红果作用域。
2. 完全结束红果进程后重新打开（无需重启手机）。
3. 从 LSPosed 模块页、红果设置页入口、或长按播放抽屉进入模块。
4. 先开“总开关”，再去“净化”页按需开启。

首次使用建议直接点“一键净化全部”，再回来关掉不想要的项目。

---

## 构建

```bash
# JDK 17+、Android SDK 36
echo "sdk.dir=/path/to/android-sdk" > local.properties
cp keystore.properties.example keystore.properties   # 填自己的签名
./gradlew assembleRelease
```

输出在 `app/build/outputs/apk/release/`。

验证：

```bash
./gradlew testReleaseUnitTest    # 29 suites / 190 tests
```

`tools/` 下另有适配档案的生成与校验脚本。三道闸都要过，缺一不可：

```bash
python tools/update_adaptation_manifest.py --check   # manifest 与文件一致
./gradlew testReleaseUnitTest                        # 含 ShippedProfilesTest
# 静态：class/method/field 是否存在且类型匹配
# 契约：FeatureContracts.expected() 的键集与签名，决定运行时是否整组禁用
```

---

## 已知限制

- **7.4.x 的 OLED 防烧屏不可用**：宿主在 7.4.x 已移除对应类，标记 UNSUPPORTED
  并隐藏该开关。这是宿主能力缺失，不是适配缺陷，界面不再因此显示“部分适配”。
- 双击评论的右侧互动区在 CN 7.4.7.32 已定位（`RightViewAgencyProductDelegateImpl`，
  字段 `k` + 事件 `l(Bundle,String)`），与 GP 一样转 PASS。
- **真机行为未验证**：本次只验证到“映射在真实 ART 上可解析 + 模块 UI 可运行”。
  实际 hook 装上后的显示效果需要一台带 LSPosed 的 arm64 设备复测。
- **海外 GP 包不含 native 库**，无法在 x86 模拟器上独立启动，其映射只做了反射校验。

详细验证数据见仓库内 `docs/verification.md`（包含"未验证项"清单）。

---

## 致谢与来源

本模块是两位作者成果的合并与延续。没有他们的工作，这个项目不存在。

### [wchunlin1006/HGModule](https://github.com/wchunlin1006/HGModule)（果+）
本项目的**架构基线**。提供了整套控件精简策略（`ControlPolicy` /
`ControlVisibilityManager`）、清屏播放、频道精简、原生设置页与抽屉注入，
以及最关键的 **JSON 版本适配层**与 20 个回归测试。
`app/src/main/kotlin/com/hmodule/controls/`、`adaptation/`、`ui/` 大量沿用其实现。
GPL-3.0。

### [KEJIYUNB/hongguo](https://github.com/KEJIYUNB/hongguo)（红果综合模块）
提供了本模块并入的多项能力：VIP 状态解锁、下载数量限制、
通知栏快捷菜单、顶部下滑拦截、OLED 亮度拦截、双击开评论区，
以及 `Hooks.kt` 中大量针对红果私有 API 的 hook 经验。
其 `TargetNames.kt` 的硬编码版本表是本项目适配档案的起点。

### [akiralereal/shadowrocket-toolkit](https://github.com/akiralereal/shadowrocket-toolkit)
`hongguo-loading-experimental.module` 提供了红果去广告的域名清单。
本模块把这套规则从「代理层 REJECT + HTTPS 解密」改写为「进程内 DNS 拦截」，
规则内容（17 个域名）忠实保留。

### 其他
- [libxposed](https://github.com/libxposed) —— 模块 API 102。
- 上游 issue 作者：两份仓库的 issue 反馈（横屏白条、清屏后无法退出、
  画质提示过频、画面黑边等）直接影响了本版的默认值与开关设计。

---

## 许可

GNU GPL v3，与 HGModule 一致。

## 免责

仅供学习与技术交流。使用本模块产生的任何后果由使用者自行承担。
请勿用于商业用途，请尊重内容平台的版权与用户协议。
