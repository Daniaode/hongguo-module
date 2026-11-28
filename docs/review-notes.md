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
