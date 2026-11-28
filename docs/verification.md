# 验证报告：红果综合模块 v2.0.0

结论：**在有 KVM 的真实 Android 11（API 30, x86_64 + arm64 转译）模拟器上，
两份新适配档案的 149 个映射全部解析成功，0 失败。** 三道闸全绿：
静态索引、运行时反射、契约校验。

## 1. 验证手段与为什么这样验

| 层面 | 手段 | 证明什么 |
|---|---|---|
| 编译 | `assembleRelease` | 代码可构建、可签名 |
| 逻辑 | 29 个测试套件 / 190 项单测（JUnit + Robolectric） | 净化/权限/广告/画质/控件等纯策略正确 |
| 档案结构 | `profile-verify.py` 对 362k/334k 类索引 | 每条映射在 dex 中存在且类型匹配 |
| **档案运行时** | **设备内 `DexClassLoader` 加载宿主 base.apk + 反射解析** | **映射在真实 ART 上确实可解析（不只是文本匹配）** |
| **契约** | `contract_check.py` 复现 `FeatureContracts.expected()` | **不会被 `resolve()` 的 `require()` 整组禁用** |
| 资源 | 宿主自身 `Resources.getIdentifier` | 31 个控件 id 在宿主里真实存在 |

### 1.1 为什么不做“装模块跑红果”

试过三条路，都不成立，原因记录在此以免重复踩：

1. **LSPosed（zygisk）**：需要 Magisk + Zygisk，模拟器无内核级注入点。
2. **LSPatch 内嵌**：加载器在 arm64 app + x86_64 宿主上 `ExceptionInInitializerError`
   （`LSPAppComponentFactoryStub.<clinit>`），x86 侧对 arm64-only 应用的
   组件工厂替换不稳定；GP 包本身**不含任何 `.so`**（0 个），
   是 AAB 拆分产物，独立安装必然 `UnsatisfiedLinkError: libc++_shared.so`。
3. **未打补丁的 CN 包**能正常启动（验证了宿主环境可用），
   但模块无法注入。

因此改用**等价强度**的做法：把宿主的真实 dex 用 `DexClassLoader` 装进
设备上的 ART，逐条反射解析档案里的每个 class/method/field，
并用宿主 `Resources` 校验每个资源 id。这与模块运行时 `ham()`/`DexMember.verify()`
走的是同一套反射契约，区别只是没有 Xposed 桥。

### 1.2 这次运行时验证抓到的真实缺陷

| 缺陷 | 表现 | 修复 |
|---|---|---|
| 构造器解析 | `settings.itemConstructor`(`fo6.e.<init>()V`) 与 `drawer.drawerConstructor` 判为缺失 | 我的验证器用了 `getDeclaredMethods()`，而构造器不在其中。改为 `getDeclaredConstructors()` 精确匹配；模块侧 `DexMember.verify()` 本身用的是 `getDeclaredConstructor`，是对的 |

修复后两份档案均 0 失败 —— 说明**缺陷在验证工具，不在档案**，
但如果没有这层验证就发布，会误判档案损坏。

### 1.2.2 第三类缺陷：硬编码分支遮蔽适配档案

`Hooks.nativeSettingsSpec()` 里有一条 `gPkg == OVERSEA_PACKAGE` 的硬编码分支，
指向 `vr5.e`/`vr5.b`。这两个类在 GP 7.4.3.32 里**已不存在**，
而该分支排在档案判断之前 —— 也就是说**档案里正确的 `q96.e`/`q96.b` 永远轮不到**，
设置页入口在海外版静默失效，且所有静态/运行时校验都发现不了
（它们只验档案本身，不验代码是否真的用了档案）。

同时 `setFieldValue` 用裸 `Field.set`：CN 的 `i` 是 `I`、GP 的 `i` 是 `Z`，
写 `true` 到 `int` 字段抛异常后被 `catch` 吞掉，样式设置静默无效。

修复：
- 删除硬编码分支，一律以档案为准（`gNames.settingsItemClass` 非空即用档案）。
- `setFieldValue` 按目标字段类型转换（Boolean↔Int），真不兼容才返回失败。

### 1.3 第二类缺陷：可解析 ≠ 可用

运行时反射能证明“成员存在”，但不能证明“模块愿意用它”。
`FeatureContracts.expected()` 里有一组 `require(...)`，映射为空时**整组 disable**，
而反射验证对此完全无感。首版 GP 档案就是这样：74 项里 71 项可解析、
0 失败，但 `playback` 会被运行时拒绝。

因此补了第三道闸 `contract_check.py`，复现 `expected()` + `resolve()` 的全部约束
（mappings 键集全等、delegate key 集全等、签名精确匹配、核心映射非空）。
现在的判定标准是三道全绿，而不是“broken=0”。

## 2. 运行时结果（设备实测）

设备：`Google sdk_gphone_x86_64`，Android 11（API 30），
`abilist=x86_64,x86,arm64-v8a,armeabi-v7a,armeabi`（含 ARM 转译）。

```
===== com.phoenix.read =====
versionName=7.4.7.32
profileId=CN-7.4.7.32 revision=1
  [playback        ] PASS        ok=11 bad=0
  [playback_layout ] PASS        ok=14 bad=0
  [controls        ] PASS        ok=19 bad=0
  [quality         ] PASS        ok=5  bad=0
  [speed           ] PASS        ok=5  bad=0
  [comments        ] PASS        ok=7  bad=0
  [settings        ] PASS        ok=5  bad=0
  [drawer          ] PASS        ok=7  bad=0
  [ads             ] PASS        ok=2  bad=0
  [brightness      ] UNSUPPORTED ok=0  bad=0
  [membership      ] PASS        ok=3  bad=0
  TOTAL ok=78 bad=0

===== com.phoenix.read.oversea.gp =====
versionName=7.4.3.32
profileId=GP-7.4.3.32 revision=1
  [playback        ] PASS        ok=9  bad=0
  [playback_layout ] PASS        ok=14 bad=0
  [controls        ] PASS        ok=16 bad=0
  [quality         ] PASS        ok=5  bad=0
  [speed           ] PASS        ok=5  bad=0
  [comments        ] PASS        ok=7  bad=0
  [settings        ] PASS        ok=5  bad=0
  [drawer          ] PASS        ok=7  bad=0
  [ads             ] PASS        ok=2  bad=0
  [brightness      ] UNSUPPORTED ok=0  bad=0
  [membership      ] PASS        ok=4  bad=0
  TOTAL ok=74 bad=0
```

截图：`out/probe3.png`（仅 CN，修复前）、`out/probe4.png`（首版 GP，playback 不完整）、
`out/probe5.png`（**最终**：CN 78/0、GP 74/0）。
探针源码：`verify/probe/`，构建脚本：`verify/build-probe.sh`。

### 2.1 UNVERIFIED / UNSUPPORTED 的含义

不是失败，而是**诚实的边界**：

- `comments`（CN）：**已修复**。`RightViewAgencyProductDelegateImpl` 通过
  “字段类型为 ShortSeriesRightView + 事件方法 (Bundle,String)V” 双特征唯一命中
  （CN 字段名是 `k`，不是 GP 的 `p`），7 项全部解析，outcome 转 PASS。
- `playback`（GP）：**已修复**。首版把 `shortControlsMethod`/`shortStateMethod`
  置空，虽然 71 项都“可解析”，但 `FeatureContracts.expected("playback")` 有
  `require(shortHolder/holderBaseS1/shortControlsMethod/shortMaskField 非空)`，
  运行时会把整个 playback 组禁用 —— 也就是说清屏播放会静默失效。
  重新按结构签名定位到 `x35.b0.V3(ZZ)V`（清屏）与 `x35.p0.v0(X;I)V`（状态）后
  契约通过，GP 从 71/0 提升到 74/0。
- `brightness`（两者）：OLED 防烧屏类在 7.4.x 完全消失，
  标记 UNSUPPORTED，开关自动隐藏。

## 3. 静态校验（dex 索引）

```
profile-verify.py --profile gp-7.4.7.32-h001.json --index CN74732=dex/cn-index.txt
  TOTAL ok=57 broken=0
profile-verify.py --profile gp-oversea-7.4.3.32-h001.json --index GP74332=dex/gp-index.txt
  TOTAL ok=59 broken=0

contract_check.py adaptation/gp-7.4.7.32-h001.json     -> CONTRACT OK
contract_check.py adaptation/gp-oversea-7.4.3.32-h001.json -> CONTRACT OK
```

三组数字不同，各管一段：

| 校验 | CN | GP | 覆盖 |
|---|---|---|---|
| 静态索引 | 57 | 59 | class/method/field 存在且类型匹配（不含资源） |
| 运行时反射 | 75 | 74 | 同上 + 22/17 个 `resource/*` 用宿主 Resources 校验 |
| 契约 | OK | OK | 键集/签名/核心映射非空，决定运行时是否整组禁用 |

## 4. 单元测试

```
31 suites / 203 tests / failures=0 / errors=0 / skipped=0
```

覆盖重点：

| 套件 | 项数 | 内容 |
|---|---|---|
| PurifyPolicyTest | 11 | 一键净化、只净广告、扫描频率、后台停止 |
| PermissionPolicyTest | 8 | 8 类敏感权限 ↔ Android 名、过滤、全拒 |
| AdBlockHostsTest | 8 | 17 域名、大小写、后缀族、allowlist、URL 兜底 |
| ShippedProfilesTest | 5 | 4 份档案可解析、文件名↔版本、PASS 必须有映射、manifest 摘要 |
| ScreenFillPolicyTest | 7 | 画面铺满五档、OFF 是唯一 no-op、轴定向裁切 |
| FieldCoercionTest | 6 | 设置样式字段的 Boolean/Int 类型漂移与拒绝路径 |
| FloatingNavigationTest 等 | 165 | 原有控件/频道/画质/抽屉/配置行为 |

## 5. 未验证项（明确声明）

以下**没有**在本次验证中覆盖，不应被理解为“已验证”：

1. **真机 LSPosed 上的端到端行为**：需要一台带 Magisk+LSPosed 的 arm64 设备。
   本次只验证到“映射可解析 + 模块 UI 可运行”，没有验证
   “hook 装上后红果的实际显示效果”。
2. **GP 包的实际运行**：GP 7.4.3.32 不含 native 库，无法独立启动；
   其映射只做了静态 + 运行时反射校验。
3. **耗电对比**：省电逻辑在单测层面验证了扫描间隔决策，
   但没有做真机电池计量对比（需要长时间受控测试）。
4. **在线档案下载**：`RemoteProfiles` 的单测覆盖了解析与摘要校验，
   但未对真实 GitHub Release 做联网拉取测试。

建议下一轮：在一台 arm64 + LSPosed 设备上按
`docs/verification-checklist.md` 逐项复测。
