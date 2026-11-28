# 子代理回报复核记录

两个适配子代理在发布后回报。本文记录复核结论，避免以后重复踩坑。

## CN 子代理（timeout）

- 状态：`timed out`，51 次工具调用无可见输出。
- 但它**已经写出了产出**（`adaptation-out/CN-7.4.7.32.json`，18:47）。
- 复核：契约通过（`CONTRACT OK`），但质量不如已发布版本：

| 项 | 子代理版 | 已发布版 |
|---|---|---|
| controls deleg | 2 | **19** |
| ads deleg | 1 | **2** |
| playback_layout | 9 项 | 9 项 |

子代理把 controls 只做了 2 个 delegate（14 个控件映射全丢），
已发布版保留了 19 个（含 17 个资源 id 校验）。
**采纳已发布版，弃用子代理版。**

结论：超时任务不代表没产出，但产出质量要单独验，不能因为"它跑完了"就替换。

## GP 子代理（ok）

- 产出 `adaptation-out/GP-7.4.3.32.json`，`ok=59 broken=0`，契约通过。
- **它的档案确实比我的好**，暴露了我的一处真实缺陷：

### 缺陷：可解析 ≠ 可用

我的 GP 首版把 `shortControlsMethod` 置空，`profile-verify` 报 59/0（干净），
运行时探针报 71/0（干净），但 `FeatureContracts.expected("playback")` 有：

```kotlin
require(n.shortHolder.isNotBlank() && n.holderBaseS1.isNotBlank() &&
        n.shortControlsMethod.isNotBlank() && n.shortMaskField.isNotBlank()) { "播放核心映射为空" }
```

不满足 → `resolve()` 抛异常 → 整个 playback feature 被 disable →
**清屏播放静默失效**。两道闸都发现不了这件事。

我此前还把这一项写成"UNVERIFIED，诚实边界"，其实是**错的**：
不是"能力边界"，是"配置会被拒"。

### 修复

- `shortControlsMethod` → `x35.b0.V3(ZZ)V`（结构签名定位）
- `shortStateMethod` → `x35.p0.v0(X;I)V`
- GP 运行时 71/0 → **74/0**，playback UNVERIFIED → PASS

### 子代理的契约检查器自身也有 bug

`contract_check.py` 里硬编码了：

```python
need(hold[0]["descriptor"].endswith("<init>(Lcm4/d;)V"), "drawer: constructor descriptor unexpected")
```

`Lcm4/d;` 是 GP 的类型。CN 的 provider 是 `Llv4/d;`，于是**所有 CN 档案都假阳性**。
而运行时契约里 `drawerConstructor` 声明的是 `parameters = null`（任意构造器），
本来就不该比对参数类型。

改成"构造器参数 == provider 字段类型"后，CN 通过 —— 说明这是我的工具误报，
不是 CN 档案的问题（差一点就误改一份好档案）。

## 教训

1. **判定标准要从"broken=0"升级为"三道闸全绿"**：
   静态索引 → 运行时反射 → 契约。前两道只回答"存在吗"，
   第三道才回答"模块会用吗"。
2. **验证工具的 bug 会伪装成档案的 bug**。看到报错先确认工具本身正确，
   尤其是硬编码了某个版本的常量时。
3. **超时/失败的子代理也要看产出**，但要比对质量而不是直接采纳。

## 第二轮复核：子代理的三条判断逐条验

子代理在完成通知里给了三条判断。不能因为它"跑完了"就采信，逐条验：

### 1. `seriesLayoutFields` 9 → 6（采纳，但本已如此）

它说 `C3`/`D3`/`E3` 在 7.4.x 改类型（`I`/`List`/`Z`），沿用会让 `requestLayout()`
打到无关字段。核实：两份已发布档案都已经是 6 个字段，且**逐个确认全是 View 子类**
（`RelativeLayout`/`ViewPager2`/`ViewPager2Container`/`FrameLayout`）。
我没有只是"删掉报错的 3 个"，而是一直保证了"留下的是 View"。
结论：判断正确，我此前已按此实现。

### 2. `settings` 样式改 `oversea-arrow`（采纳，并牵出两个真 bug）

它注意到 `q96.e` 没有 `a/b/c` 字段，所以不能沿用 CN 的 `grouped-atomic-arrow`。
核实后采纳。但顺着这条线查出更要命的东西：

**bug A：硬编码分支遮蔽档案。**
`nativeSettingsSpec()` 的 `gPkg == OVERSEA_PACKAGE` 分支指向 `vr5.e`/`vr5.b`，
这两个类在 GP 7.4.3.32 **不存在**，而分支位置在档案判断之前。
结果：档案里正确的 `q96.e`/`q96.b` 永远用不上，海外设置入口静默失效。
**我的三道闸全都没发现** —— 它们验的是档案，不是"代码有没有真的用档案"。
这类缺陷只能靠读代码发现。

**bug B：`setFieldValue` 用裸 `Field.set`。**
CN 的 `i` 是 `I`、GP 的 `i` 是 `Z`。写 `true` 到 `int` 字段抛
`IllegalArgumentException`，被 `catch (_: Throwable) {}` 吞掉 → 样式设置静默无效。
改成按字段类型转换（Boolean↔Int），真不兼容才返回 false。

两个 bug 都不是"档案写错了"，而是"档案对了也用不上"。
这提醒我：三道闸覆盖的是数据面，控制流面还得靠读。

### 3. `brightness` UNSUPPORTED（采纳）

它核了 55 个 `a(List)V` 候选，CN 侧同类也已消失。与我的结论一致。

## 累计缺陷清单

| # | 缺陷 | 发现方式 | 谁发现的 |
|---|---|---|---|
| 1 | 构造器用 `getDeclaredMethods()` 查不到 | 设备反射探针报 FAIL | 我的探针 |
| 2 | GP playback 核心映射为空 → 整组禁用 | 契约校验 | 子代理 |
| 3 | 契约检查器硬编码 GP provider 类型 → CN 假阳性 | 交叉验证 | 我 |
| 4 | 硬编码 overseas settings 分支遮蔽档案 | 读代码 | 我（顺着子代理线索） |
| 5 | `Field.set` 类型不匹配被吞 → 样式静默失效 | 读代码 + 字段类型对比 | 我 |

值得记的是：1、3、5 都属于"错误被吞掉" —— 探针吞异常、检查器吞版本差异、
反射吞类型错误。**静默失败是这类项目最大的风险**，比崩溃难查得多。
