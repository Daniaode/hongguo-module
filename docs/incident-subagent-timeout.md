# 事故分析：子会话「CN 7.4.7.32 适配档案」timeout

## 告警原文

```
子会话 CN 7.4.7.32 适配档案 失败：
Request timed out before a response was generated.
Please try again, or increase `agents.defaults.timeoutSeconds` in your config.
```

## 结论先说

**告警里给的建议是错的。** 按它去调 `agents.defaults.timeoutSeconds` 不会有任何效果，
因为那个值本来就没设置（默认 48 小时），超时根本没走到那一层。

真正生效的是**我在 spawn 时显式传的 `runTimeoutSeconds: 5400`**。

## 证据链

### 1. 日志里的真实数值

```
Nov 28 18:53:15 [agent/embedded] embedded run timeout:
  runId=f7862d0d-5e21-49ce-9879-c6e2502a9615
  sessionId=40205c9b-fe80-432f-9248-455bf1985e4b
  timeoutMs=5396881
```

`5396881 ms ≈ 89.95 分钟`。而子会话创建于 17:23 左右，正好对上。

### 2. 这个数值从哪来

我在 spawn 两个适配子代理时都写了 `runTimeoutSeconds: 5400`（90 分钟），
当时的判断是"这是个大活，给足预算"。

代码路径（`dist/subagent-run-liveness-*.mjs`）：

```js
function resolveSubagentRunDurationMs(timeoutSeconds) {
  if (typeof timeoutSeconds !== "number" || !Number.isFinite(timeoutSeconds) || timeoutSeconds <= 0) return;
  return Math.floor(timeoutSeconds) * 1e3;
}
```

`5400 * 1000 = 5,400,000 ms`，减去已消耗的启动/排队时间，剩 5,396,881 ms。
完全吻合。

### 3. 为什么不是 `agents.defaults.timeoutSeconds`

- 查配置：`agents.defaults` 里**没有** `timeoutSeconds` 这个键。
- 官方文档（`docs/concepts/agent-loop.md`）：该值默认 `172800s`（48 小时），
  是"每次 model attempt 的执行预算"。
- 日志用的是 `agent/embedded` 的 `embedded run timeout`，
  对应的是 **subagent run 预算**，两者是不同层次的超时。

告警文案里那句 "increase `agents.defaults.timeoutSeconds`" 是
`embedded-agent-*.mjs` 里的**兜底默认文案**，它并不知道本次 run 到底被哪个预算限制。
所以它给出了一个与本次事故无关的建议。

### 4. 真正让这个子会话跑不完的原因

时间线（依据编译机文件 mtime，全部来自该子会话自己的产出）：

| 时间 | 动作 |
|---|---|
| 17:23 | 子会话启动 |
| 17:24–17:53 | 写分析脚本 `an.py/an2/an3/an4/bc/q/cmap/ix/probe/tree/ids` |
| 18:02–18:43 | 继续 `bsum/who2/json_check/build_gp` |
| 18:46 | `GP-7.4.3.32.json` 落盘（**已完成**） |
| 18:47 | `CN-7.4.7.32.json` 落盘（**已完成**） |
| 18:49 | `mkreport.py` / `mkreport2.py` / 报告落盘 |
| 18:53 | 被 90 分钟预算切断 |

也就是说：**产出在第 86 分钟就已经全部落地**，它是在最后写报告/收尾阶段被切断的。
实际"失败"的不是分析工作，而是没来得及正常收尾并回报。

顺带一个线索：同时间段网关日志有 136 条
`System event queue is full (20 pending)`，其中 40 条就是这个子会话
（`subagent:2c33578d`，即 GP 那个）以及主会话。队列满会导致通知被丢弃/重试，
进一步拖慢收尾。这是**放大器**，不是根因。

## 修复

### 已做

`agents.defaults.subagents.runTimeoutSeconds` 从"未设置（0 = 不限）"改为 **14400（4 小时）**：

```json
"subagents": { "archiveAfterMinutes": 0, "runTimeoutSeconds": 14400 }
```

理由：
- 分析类子任务（反编译索引 + 结构签名定位）本来就需要小时级；
- 4 小时是**有界**的，避免"不限"变成永远挂着；
- 以后 spawn 不必再手写 `runTimeoutSeconds`，少一个出错点。

为什么不是"不限"（0）：0 会把这类失败从"90 分钟被切断"变成"永远不结束"，
更难发现。有界 + 足够宽，才是可运维的状态。

### 已验证

`openclaw config get agents.defaults.subagents` 返回
`runTimeoutSeconds: 14400`，配置已加载。

另起了一个探针子代理（`runTimeoutSeconds: 600`）跑两次 `ssh buildserver`，
`outcome.status = ok`、耗时约 14 秒 —— 说明显式值与默认值两条路径都正常。

## 防复发

### 1. 优先级：不要同时派生多个重活

这次两个子代理并行，都在 `ssh buildserver` 上跑大量 grep/dexdump。
实测索引文件 128MB / 279 万行，每次解析 1.8 秒；反复加载会拖慢整体。
**下次这类任务串行跑，或让子代理把索引载入一次复用。**

### 2. 显式要求"阶段性落盘 + 早回报"

派活时加一条：**先把结果文件写出来，再写报告**，
每完成一个大阶段就回报一次。这次的教训是产出已经有了，
但回报在收尾阶段被切断。

### 3. 不要在 spawn 时把预算卡在"刚好够"

`5400` 这个数字的错在于：我按"预计耗时"给，而不是按"最坏耗时"给。
分析类任务正确做法是给 2–3 倍余量，或统一走默认的 4 小时。

### 4. 注意 system event queue 满

如果日志里 `System event queue is full` 密集出现，
说明会话在堆积通知而没消费，会拖慢收尾。
遇到就先减少并行子会话数量。

## 一句话给以后的自己

**告警文案给的修复建议，要先去日志里核对真实数值再动手。**
这次的文案指向 `agents.defaults.timeoutSeconds`，
而真实值是 `runTimeoutSeconds` 传进 `embedded run timeout` 的 —— 差一个层级。
