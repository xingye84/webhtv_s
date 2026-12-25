# 弹幕分剧分集设置与 spider_dm 通知

## 恢复锚点

- 目标：在当前仓库加入分集和分剧弹幕时间偏移、电视端按剧记住弹幕开关，并在电视端弹幕开关变化时通知 `spider_dm`。
- 验收条件：分集偏移按稳定播放身份单独保存；设置分剧偏移后整剧使用该值，否则使用分集值；电视端关闭状态按剧保存；切换到弹幕可见的剧时将 `danmaku_show` 设为 true；手机端继续使用全局显示开关；设置记录有数量上限，删除历史时清理对应记录。
- 涉及文件和入口：`DanmakuSetting`、`PlayerManager.setDanmakuTimeOffsetMs`、`DanmakuSettingPanel.bindTiming`、电视与手机两端的 `VideoActivity`、`History.deleteRelated`。
- 已完成：方案经用户确认；已加入分剧/分集偏好记录、设置面板作用域开关、播放入口作用域切换、电视端分剧显示状态与历史删除清理。
- 未验证修改：Android leanback/mobile 主代码已编译通过；弹幕定向测试在测试源码重复类处失败，尚未执行断言。
- 待留意风险：用户数据迁移和设备上的 `spider_dm` 实际响应仍未验证。
- 下一步：完成最终 diff 检查与仓库验证，然后用一个提交和恢复标签收尾。

## 方案审查

### 参考依据

- 当前仓库 `app/src/main/java/com/fongmi/android/tv/setting/DanmakuSetting.java` 的 `isShow`、`putShow`、`putLoad` 和设置重置方法。当前弹幕设置通过 `Prefers` 保存。
- 当前仓库 `app/src/main/java/com/fongmi/android/tv/player/PlayerManager.java` 的 `setDanmakuTimeOffsetMs`、`resetDanmakuTimeOffset` 和 `setDanmakuEnabled`。偏移变化已有播放器配置更新与监听机制。
- 当前仓库 `app/src/main/java/com/fongmi/android/tv/ui/dialog/DanmakuSettingPanel.java` 的 `bindTiming`、`setupTimeOffset`、`resetTiming` 和 `resetAll`。手机端和电视端共用这个设置面板。
- 当前仓库电视端与手机端的 `VideoActivity.java`，包含历史播放身份、播放启动和电视弹幕开关入口。
- `../webhtv` 的提交 `18db8086` 将偏移范围扩到正负 300 秒；`acff3d38` 和 `0add83f2` 加入分作用域偏移与电视端可见状态；`a4e3295c` 加入 spider 信号。这些改动体现了所需行为和有上限的偏好记录做法。
- `../spider_dm` 提交 `394183668f253280ec29aaae0233ef5f13027ae9` 的 `Danmu.java` 中 `HostWatch.refresh()` 会观察 `danmaku_show` 变化，并在变化时清理自动匹配尝试状态。

### 可选方案

1. **不改。** 保留当前仅在播放期间生效的偏移和全局弹幕显示开关。没有迁移成本，但三个缺失行为仍然没有。
2. **直接照搬旁边仓库的实现。** 移植它的偏好记录和播放入口。行为接近目标，但当前仓库的连续播放队列与历史聚合逻辑更新，需要适配调用点。
3. **按当前仓库结构适配。** 继续使用 `Prefers`、`PlayerManager` 现有运行时偏移和监听机制，以及共用设置面板。按稳定的剧和分集身份读写有上限的偏移记录与电视端关闭名单；在电视端剧集切换时更新全局 `danmaku_show`。手机端仍使用全局显示开关。

### 建议方案

采用方案 3。保留现有渲染器接口，不改数据库结构。分剧偏移与分集偏移分别存储；设置了分剧偏移时整剧使用该值，否则使用当前分集值。每类偏好记录最多保存 100 条，超出时删除最久未修改的记录。偏移设为 0 时删除对应记录；分剧偏移设为 0 时清除该剧偏移和分集覆盖项。电视端关闭弹幕时记录该剧为关闭状态，开启时删除关闭记录并启用全局加载。每次电视端开始播放一部剧时，根据该剧实际显示状态更新 `danmaku_show`，让 `spider_dm` 观察到状态变化。历史删除时清理可由历史身份定位的记录。

### 验收条件

- 未设置的剧和分集偏移都为 0 毫秒。
- 修改分集偏移只影响该分集；分剧偏移设定后对整剧生效。
- 重置分剧偏移会删除该剧设置及其分集覆盖项；重置分集偏移只删除该分集的设置。
- 电视端按剧保存关闭状态；手机端显示开关仍保持全局行为。
- 电视端切换弹幕或切换到另一部剧时，`danmaku_show` 与实际生效状态一致。
- 设置记录有数量上限，删除历史时清理对应记录。
- 现有正负 300 秒偏移范围和播放时即时生效的行为继续可用。

### 回滚

回退本任务的单个提交即可。方案不涉及数据库结构、渲染器二进制或上游依赖变更。
