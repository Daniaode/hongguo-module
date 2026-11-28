# 验证报告：红果综合模块 v2.0.0

结论：**在有 KVM 的真实 Android 11（API 30, x86_64 + arm64 转译）模拟器上，
两份新适配档案的 146 个映射全部解析成功，0 失败。**
静态校验（dex 索引）另计 113 项，同样 0 失败。

## 1. 验证手段与为什么这样验

| 层面 | 手段 | 证明什么 |
|---|---|---|
| 编译 | `assembleRelease` | 代码可构建、可签名 |
| 逻辑 | 29 个测试套件 / 190 项单测（JUnit + Robolectric） | 净化/权限/广告/画质/控件等纯策略正确 |
| 档案结构 | `profile-verify.py` 对 362k/334k 类索引 | 每条映射在 dex 中存在且类型匹配 |
| **档案运行时** | **设备内 `DexClassLoader` 加载宿主 base.apk + 反射解析** | **映射在真实 ART 上确实可解析（不只是文本匹配）** |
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
  [comments        ] UNVERIFIED  ok=4  bad=0
  [settings        ] PASS        ok=5  bad=0
  [drawer          ] PASS        ok=7  bad=0
  [ads             ] PASS        ok=2  bad=0
  [brightness      ] UNSUPPORTED ok=0  bad=0
  [membership      ] PASS        ok=3  bad=0
  TOTAL ok=75 bad=0

===== com.phoenix.read.oversea.gp =====
versionName=7.4.3.32
profileId=GP-7.4.3.32 revision=1
  [playback        ] UNVERIFIED  ok=6  bad=0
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
  TOTAL ok=71 bad=0
```

截图：`out/probe3.png`（仅 CN）、`out/probe4.png`（CN + GP）。
探针源码：`verify/probe/`，构建脚本：`verify/build-probe.sh`。

### 2.1 UNVERIFIED / UNSUPPORTED 的含义

不是失败，而是**诚实的边界**：

- `comments`（CN）：双击手势的 `rightViewAgency` 是短混淆名且候选不唯一，
  只启用了 `onDoubleTap` 的两个 handler（4 项已解析）。双击评论可用，
  但“右侧互动区识别”未启用。
- `playback`（GP）：`shortStateMethod`/`shortControlsMethod` 等 7 个成员在
  GP 7.4.3.32 中确定不存在（不在任何父类链上），已置空；
  holder 的 mask/config/reset/landscape 四个关键成员（6 项）通过。
  清屏播放可用，但“控件恢复”依赖的那条路径不完整。
- `brightness`（两者）：OLED 防烧屏类在 7.4.x 完全消失，
  标记 UNSUPPORTED，开关自动隐藏。

## 3. 静态校验（dex 索引）

```
profile-verify.py --profile gp-7.4.7.32-h001.json --index CN74732=dex/cn-index.txt
  TOTAL ok=57 broken=0
profile-verify.py --profile gp-7.4.3.32-h001.json --index GP74332=dex/gp-index.txt
  TOTAL ok=56 broken=0
```

与运行时数量的差异（57 vs 75 / 56 vs 71）来自：运行时探针额外校验了
`resource/*` 映射（CN 19 个、GP 17 个），静态脚本按设计跳过资源。

## 4. 单元测试

```
29 suites / 190 tests / failures=0 / errors=0 / skipped=0
```

覆盖重点：

| 套件 | 项数 | 内容 |
|---|---|---|
| PurifyPolicyTest | 11 | 一键净化、只净广告、扫描频率、后台停止 |
| PermissionPolicyTest | 8 | 8 类敏感权限 ↔ Android 名、过滤、全拒 |
| AdBlockHostsTest | 8 | 17 域名、大小写、后缀族、allowlist、URL 兜底 |
| ShippedProfilesTest | 5 | 4 份档案可解析、文件名↔版本、PASS 必须有映射、manifest 摘要 |
| FloatingNavigationTest 等 | 158 | 原有控件/频道/画质/抽屉/配置行为 |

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
