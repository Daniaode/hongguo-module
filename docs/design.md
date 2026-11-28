# 设计说明：红果综合模块（融合版）

## 1. 选型结论

| 维度 | KEJIYUNB/hongguo | wchunlin1006/HGModule（果+） |
|---|---|---|
| 代码量 | Hooks.kt 5092 行，单文件 | Hooks.kt 4705 行 + 25 个职责单文件 |
| 版本适配 | `TargetNames.kt` 硬编码 4 个版本 | **v2 JSON 档案 + 结构校验 + 在线更新** |
| 测试 | 无 | **20 个 Robolectric 单测** |
| 构建 | AGP 8.13 / Gradle 9.0 | AGP 8.13 / Gradle 9.5.1 |
| 独有能力 | VIP 解锁、下载限制、通知栏菜单、顶部下滑拦截、OLED 亮度、双击评论 | 控件逐项精简、清屏播放、频道精简、透明度、抽屉入口、原生设置页注入 |

**以 HGModule 为基线**（适配层与测试是长期可维护性的关键），把 hongguo 的独有能力
按“同一实现只保留一份、更好的一方胜出”的原则合并进来。

## 2. 合并决策表

| 能力 | 采用 | 理由 |
|---|---|---|
| 控件逐项精简 / 清屏播放 / 频道精简 | HGModule | 有 ControlPolicy 纯逻辑 + 15 个测试；hongguo 是散在 Hooks 里的隐式规则 |
| 播放/暂停控件恢复 | HGModule | `pauseRestoresControls` 与 `delayedPauseRestore` 有档案开关 |
| 默认画质 | HGModule + 新增“最高”档 | HGModule 有 1080P 上限与 toast 抑制；按要求默认设为最高 |
| 默认倍速 | 合并 | 两边等价，取 HGModule 的弱引用播放器快照（内存更友好） |
| 双击评论 | 合并 | HGModule 分左右半屏（左清屏 / 右评论），更强 |
| 广告拦截 | 合并 + 新增 DNS 层 | 视图层用 HGModule，域名层新增（对应 Shadowrocket） |
| VIP 解锁 | hongguo | HGModule 无此实现 |
| 下载数量限制 | hongguo | HGModule 无此实现 |
| 通知栏快捷菜单 | hongguo | HGModule 无此实现 |
| 顶部下滑拦截 | HGModule | `TopSwipeInterceptor` 有单测，hongguo 无 |
| OLED 亮度拦截 | 合并 | 语义一致，取 HGModule 的档案化映射 |
| 设置页注入 | HGModule | 原生设置入口 + 长按抽屉，两条路径 |
| 弹窗/权限净化 | **新增** | 两个上游都没有系统化实现 |
| 省电 | **新增** | 两个上游都是 1s 固定扫描 |

冲突处理：凡两边都能实现且效果等价，选**实现更短、可测试、有档案映射**的一方；
无法合并的保持独立开关，用户可各自启停。

## 3. 新增层：净化（Purify）

```
com.hmodule.controls.PurifyTarget     26 个开关，4 组（弹窗/广告/入口/省电）
com.hmodule.controls.PurifyPolicy     纯决策：是否拦、扫描间隔
com.hmodule.controls.AdBlockHosts     Shadowrocket 17 条域名 + 后缀族 + 路径兜底
com.hmodule.controls.SensitivePermission  8 类敏感权限 ↔ Android 权限名
com.hmodule.hooks.PurifyHooks         运行时 hook：权限/弹窗/推送/DNS/开屏
com.hmodule.ui.PurifySettings         第 4 个 Tab
```

### 3.1 为什么用 DNS 拦截而不是 HTTPS 解密

参考模块（`hongguo-loading-experimental.module`）需要 MITM：
```
DOMAIN,ads3-normal.zijieapi.com,REJECT,extended-matching
^https://ads(3|5)-normal-lf\.zijieapi\.com/reject-dict
[MITM] hostname = ...
```
在模块里做等价效果有两条路：
1. Hook `okhttp` / `HttpURLConnection` —— 受混淆与实现细节影响，红果会换网络库。
2. **让域名解析失败** —— 与 REJECT 等价，且不依赖任何库、不需要证书。

采用 2。`InetAddress.getAllByName/getByName` 是 Java 层必经点，广告 SDK 拿不到 IP
就直接失败，也不会重试到耗尽电量。剩下 `pathPrefixes` 用于域名轮换后的兜底。

### 3.2 权限默认全拒

`PurifyTarget.BLOCK_PERMISSION_DIALOGS` 是唯一“默认开启”的语义（通过
`SensitivePermission` 全量拒绝实现），其余开关默认关闭。理由：权限弹窗是**打扰**，
而“净化入口”是**改变外观**，前者默认挡掉不会让用户困惑。

实现挂两个点：
- `Activity.requestPermissions` / `ActivityCompat.requestPermissions` —— 拦住弹窗本身；
- `ContextWrapper.checkPermission` —— 让宿主看到 DENIED，走无权限分支。

第二个点是关键：只拦请求不拦查询，宿主会反复重试。

### 3.3 省电

| 场景 | 原实现 | 现实现（省电开） |
|---|---|---|
| 播放中 | 1s | 2s |
| 空闲前台 | 1s | 5s |
| 后台 | 1s（不停） | **0（停止）** |

`PurifyPolicy.scanIntervalMs` 是纯函数，`PurifyPolicyTest` 覆盖 4 种组合。
后台判定用 `onPause` + 900ms 延迟 + `isFinishing`，避免“弹窗盖住播放页”被误判为后台。

## 4. 版本适配策略（7.4.x）

7.4.x 把 7.3.x 的混淆类名**整体重排**（`t65.v` 从播放器 holder 变成一个
Dialog OnShowListener 匿名类），所以：

- **不能用旧类名**。`profile-verify.py` 对 CN 7.4.7.32 的基线校验：68 个 delegate 里 58 个损坏。
- **资源 ID 存活**：7.3.9.32 档案的 31 个资源名在 CN 7.4.7.32 全部存在，
  所以 `controls` 组可以整体沿用（同名 ID → 同语义控件需抽样确认）。
- **未混淆 API 存活**：`TTVideoEngineImpl.configResolution(Resolution)`、
  `supportedResolutionTypes()`、`VipInfoModel`、`SettingsActivity` 等仍可作锚点。
- 因此为 CN 7.4.7.32 / GP 7.4.3.32 各出一份新档案，结构签名唯一性作为短名采纳门槛。

## 5. 目录约定

```
hongguo/
├── apks/                 宿主样本（本机）
├── module/               主模块源码（唯一开发副本）
├── repos/                上游只读镜像
├── scripts/              dex 索引、档案校验、TG 通知
├── docs/                 设计/适配/验证文档
└── out/                  构建产物与发布包
```

编译机同构：`/root/hongguo/{apks,module,repos,scripts,docs,out,dex,adaptation-out,logs}`。
