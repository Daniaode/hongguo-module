# 功能适配矩阵（CN / Google Play）

每个功能在 CN（国内 7.4.7.32）与 GP（海外 7.4.3.32）的适配情况。
验证手段：宿主真实 dex 反射解析（设备探针）+ 静态索引 + 契约校验。

图例：✅ 生效 · ⚠️ 部分/确认项 · ❌ 不适用（宿主已移除该能力）

## 净化页

| 功能 | CN | GP | 实现方式 |
|---|---|---|---|
| 屏蔽权限弹窗 | ✅ | ✅ | Activity.requestPermissions + ContextWrapper.checkPermission |
| 屏蔽隐私/协议弹窗 | ✅ | ✅ | Dialog.show 文本匹配 |
| 屏蔽更新/评分弹窗 | ✅ | ✅ | Dialog.show 文本匹配 |
| 屏蔽未成年人弹窗 | ✅ | ✅ | Dialog.show 文本匹配 |
| 屏蔽登录挽留弹窗 | ✅ | ✅ | Dialog.show 文本匹配 |
| 屏蔽金币任务弹窗 | ✅ | ✅ | Dialog.show 文本匹配 |
| 屏蔽好评引导 | ✅ | ✅ | Dialog.show 文本匹配 |
| 屏蔽推送通知 | ✅ | ✅ | NotificationManager.notify |
| 屏蔽广告域名 | ✅ | ✅ | InetAddress DNS 拦截（17 域名，无需 HTTPS 解密）|
| 跳过开屏广告 | ✅ | ✅ | SplashActivity.finish |
| 屏蔽暂停广告 | ✅ | ✅ | SeriesPauseAdImpl（两版类均存在）|
| 屏蔽片尾广告 | ✅ | ✅ | AdVideoEndLayer（两版类均存在）|
| 屏蔽信息流广告 | ✅ | ✅ | AdIconLayer（两版类均存在）|
| 屏蔽悬浮挂件 | ✅ | ✅ | pendant / redPacket / goldBox |
| 净化首页入口 | ✅ | ✅ | 控件精简 ControlTarget（GAME_CENTER/MALL/EARN/WELFARE）|
| 净化底栏 | ✅ | ✅ | 控件精简 ControlTarget（THEATER/MALL/EARN/WELFARE）|
| 净化我的页 | ✅ | ✅ | TextView.setText 文本匹配 |
| 净化设置项 | ✅ | ✅ | TextView.setText 文本匹配 |
| 精简分享面板 | ✅ | ✅ | Dialog.show + 文本（保留复制链接/更多）|
| 隐藏检查更新 | ✅ | ✅ | TextView.setText 文本匹配 |

## 省电

| 功能 | CN | GP | 实现方式 |
|---|---|---|---|
| 降低扫描频率 | ✅ | ✅ | 扫描循环 1s→2s/5s |
| 后台停止刷新 | ✅ | ✅ | 后台停扫描 |
| 精简日志 | ✅ | ✅ | LogUtil.throttleEnabled |
| 降低动效 | ⚠️ | ⚠️ | 模块本就无动画（确认项）|
| 不持唤醒锁 | ⚠️ | ⚠️ | 模块本就不申请 WakeLock（确认项）|

## 功能页

| 功能 | CN | GP | feature |
|---|---|---|---|
| 隐藏状态栏 | ✅ | ✅ | playback |
| 精简控件 | ✅ | ✅ | controls（GP 仅播放页控件）|
| 清屏播放 | ✅ | ✅ | playback |
| 默认画质（最高）| ✅ | ✅ | quality（已修 GP 720P 断点）|
| 默认倍速 | ✅ | ✅ | speed |
| 双击评论/清屏 | ✅ | ✅ | comments（已修双击点赞冲突）|
| 广告拦截 | ✅ | ✅ | ads |
| VIP 解锁 | ✅ | ✅ | membership |
| 画面铺满 | ✅ | ✅ | setDisplayMode |
| OLED 亮度拦截 | ❌ | ❌ | 7.4.x 宿主已移除该类 |

## 运行时映射校验（设备实测）

| 版本 | 静态索引 | 运行时反射 | 契约 |
|---|---|---|---|
| CN 7.4.7.32 | 60/0 | 79/0 | CONTRACT OK |
| GP 7.4.3.32 | 59/0 | 77/0 | CONTRACT OK |

## 说明

1. **通用 hook**（权限/弹窗/DNS/通知/文本净化）不依赖宿主混淆类名，两版天然一致。
2. **宿主 hook**（广告层/VIP/画质/倍速）依赖档案映射，已在两版真实 dex 上逐一验证。
3. **OLED 亮度**：宿主 7.4.x 移除了对应类，标记 UNSUPPORTED 并隐藏开关——这是宿主能力缺失，不是适配缺陷。
4. **省电"降低动效/不持唤醒锁"**：模块代码本身就没有动画、没有 WakeLock 调用，这两个开关描述的是模块固有属性，已如实标注为"确认项"。
