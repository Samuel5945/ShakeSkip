<div align="center">
  <img src="docs/icon.svg" width="96" alt="摇一摇图标">
  <h1 align="center">摇一摇</h1>
  <p>摇一摇手机，跳过开屏广告</p>
  <p>
    <a href="https://github.com/Samuel5945/ShakeSkip/releases/latest">
      <img src="https://img.shields.io/github/v/release/Samuel5945/ShakeSkip?style=flat-square&label=release" alt="Latest release">
    </a>
    <a href="LICENSE">
      <img src="https://img.shields.io/github/license/Samuel5945/ShakeSkip?style=flat-square" alt="License">
    </a>
    <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+">
  </p>
  <p>
    <a href="https://github.com/Samuel5945/ShakeSkip/releases/latest"><strong>下载最新版 APK</strong></a>
    &nbsp;·&nbsp;
    <a href="https://pan.quark.cn/s/cec3a2197bbf">夸克网盘备用</a>
  </p>
</div>

一个**无需 Root** 的 Android 开屏广告跳过工具。摇一摇手机，或者开启自动跳过，
找到屏幕上的「跳过 / Skip」按钮并点击。Android 端纯 Java 实现，无第三方 SDK，
MIT 开源。

> GitHub Releases 只保留最新版本；历史变化见 [CHANGELOG.md](CHANGELOG.md)。

**目录**：[功能](#功能) · [下载与安装](#下载与安装) · [两种模式](#两种模式) ·
[选项](#选项) · [自更新](#自更新) · [常见问题](#常见问题) ·
[权限与隐私](#权限与隐私) · [已知限制](#已知限制) · [实现细节](#实现细节) ·
[开发](#开发) · [版本历史](#版本历史) · [许可证与致谢](#许可证与致谢)

## 功能

- **摇一摇跳过**：前台保活服务监听加速度传感器，不需要 Root。
- **自动跳过**：应用重新进入前台后 10 秒内自动查找，每次最多点 1 次。
- **应用级规则**：GKD 订阅中的 14 条开屏规则、酷安 `ad_container` 结构规则、
  百度网盘、铁路12306 等。
- **防误点**：支付/密码/验证码/输入法键盘等界面不点；自动模式不点普通右上角 X。
- **摇一摇关闭**：摇一摇模式可点普通右上角「关闭 / × / Close」，可在选项里关闭。
- **摇动诊断**：需要时可导出诊断记录，默认开启，只写本机。
- **自更新**：GitHub Release 下载，失败时可走夸克网盘。
- **原生实现**：纯 Android SDK，无第三方库。

## 下载与安装

- GitHub：[最新版](https://github.com/Samuel5945/ShakeSkip/releases/latest)（APK 在 Release 附件）
- 夸克网盘：[备用下载](https://pan.quark.cn/s/cec3a2197bbf)

1. 下载 APK，用文件管理器安装；需要允许安装未知应用。
2. 打开「摇一摇」，点「无障碍设置」，在系统无障碍列表里打开本应用。
   Android 13+ 如提示「受限设置」，到 系统设置 → 应用 → 摇一摇 →
   允许受限设置。
3. 允许通知权限；点顶部的「后台运行」，关闭电池优化。荣耀/华为还需要在
   应用启动管理里允许自启动、关联启动和后台活动。
4. 打开有开屏广告的应用，广告出现时摇一摇即可；也可以打开「自动跳过」。

## 两种模式

|  | 自动跳过 | 摇一摇 |
| --- | --- | --- |
| 触发时机 | 应用重新进入后 10 秒内，每次最多 1 次 | 每次摇动 |
| 跳过 / Skip 按钮 | 匹配并点击 | 匹配并点击 |
| 明确写有「关闭广告」 | 点击 | 点击 |
| 普通右上角 X / 关闭 | 不点 | 点击（可在选项里关闭） |
| 支付、密码、验证码、输入法键盘 | 不点 | 不点 |

自动跳过默认关闭。关闭按钮兜底也受「摇一摇时也点右上角『关闭 / ×』」开关控制；
关掉后两种模式都不会触发通用关闭兜底（应用级规则不受这个开关影响）。

## 选项

| 选项 | 默认 | 说明 |
| --- | --- | --- |
| 摇动灵敏度 | 中 | 低 18 / 中 13 / 高 9.5（线性加速度阈值，m/s²） |
| 跳过成功时轻震一下 | 开 | 点击成功后轻震；使用摇动测试可查看强度 |
| 摇一摇时也点右上角「关闭 / ×」 | 开 | 摇一摇模式可点普通 X/关闭；自动模式只点明确「关闭广告」 |
| 自动跳过 | 关 | 只在前台进入后的 10 秒内自动点，最多 1 次 |
| 摇一摇时导出诊断记录 | 开 | 手动摇动时把控件摘要写到本机 `下载/DSH-Go` |

关掉「摇一摇时也点右上角『关闭 / ×』」后，自动和摇一摇都不再触发关闭按钮兜底。

## 自更新

应用在打开时每天检查一次 GitHub Release，也可以在「版本与更新」里手动检查。

- 发现新版本会提供「GitHub 下载」和「夸克网盘」。
- GitHub 下载优先走 API 附件接口；失败再试 `github.com`，仍失败才提示网盘。
- 需要允许「安装未知应用」权限，安装确认和签名校验由系统完成，不会静默安装。
- v0.1/v0.2 的更新代码还是旧的 `github.com` 下载地址；在 GitHub 被限制的网络下
  需要手动安装一次 v0.3 或更新版本，之后即可使用应用内自更新。

## 常见问题

### 为什么自动跳过不点右上角 X，而摇一摇会点？

自动跳过无法判断界面意图，文件分享、网盘上传、聊天等界面右上角经常有普通 X，
为避免误关，自动模式只点明确写着「关闭广告 / Close Ad」的按钮。摇一摇是用户主动
触发，会保留普通右上角关闭兜底；不需要时可在选项里关掉。

### 摇一摇没反应？

确认无障碍服务已连接、通知已允许，并关闭电池优化；荣耀/华为还要允许应用自启动
和后台活动。Android 13+ 请检查「受限设置」。

### GitHub 更新/下载失败？

先确认应用版本是否 v0.3 或更高；旧版本需要手动升级一次。仍失败时用 Release 页面
或夸克网盘下载。应用内检查更新失败时也会直接提供夸克网盘入口。

### 为什么这个广告跳不过？

纯图片、自绘控件、SurfaceView 或未暴露无障碍节点的 WebView 广告无法被通用规则
识别；部分应用也会屏蔽辅助点击。应用级规则覆盖有限，GKD 规则也有时会被应用改版
影响。

## 权限与隐私

应用只在**检查更新/下载更新**时访问网络；屏幕内容只在内存中用于当次匹配，
诊断文件只写本机。不收集、不上传个人数据。

- `VIBRATE`：跳过成功时震动。
- `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_SPECIAL_USE`、`POST_NOTIFICATIONS`、
  `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`：保持摇动检测在后台工作。
- `INTERNET`：检查 GitHub Release 和下载 APK。
- `REQUEST_INSTALL_PACKAGES`：安装应用内更新。

不申请存储权限；更新包通过应用缓存和系统安装器安装。
「摇一摇时导出诊断记录」默认开启，会把当时窗口的控件文字/包名等写到本机
`Download/DSH-Go/shakeskip-diag.txt`，每次摇动覆盖，可在选项里关闭。

## 已知限制

- 纯图片/自绘控件、SurfaceView、未暴露无障碍节点的 WebView 广告可能识别不到。
- 自动跳过只处理应用启动 10 秒内；10 秒后的普通弹窗不处理。
- 自动模式不点普通 X，只用普通 X 关闭的广告会漏掉；摇一摇模式会点，需注意。
- 支付/金融/银行类应用和支付页面被故意排除，这是安全取舍。
- 应用级规则来自 GKD 订阅，未逐一真机验证；应用改版后 id 变化时可能失效。
- 酷安坐标兜底来自截图位置，酷安改布局后可能失效。
- GitHub 无法访问、API 限流、Release 没有 APK 附件时会回退到夸克网盘。
- 诊断开启时会抓取控件树，摇动后可能有几百毫秒延迟。

## 实现细节

<details>
<summary>匹配、防误点、规则来源与诊断</summary>

### 匹配与点击

1. 摇一摇后按 0 / 250 / 600 / 1000 / 1500 / 2200 ms 扫描当前活动窗口和其它
   可交互窗口，用 `AccessibilityNodeInfo` 广度优先遍历。
2. 识别文字/描述为「跳过 / 跳過 / Skip」的短标签，限制前后缀，拒绝
   「跳过密码」「跳过验证」「跳过绑卡」「跳过设置」等正常流程按钮。
3. 识别 id 含 `skip` 或同时含 `count`、`down`（排除 `download`）的控件；也支持
   穿山甲 `com.byted.pangle:id/tt_splash_skip_btn` 和 12306
   `com.MobileTicket:id/tv_skip`。
4. 酷安按 GKD 的 `ad_container` 结构定位无文字跳过按钮；GKD 订阅另外提供 14 条
   应用级简单 id 规则（见下）。
5. 点击依次尝试：无障碍节点点击 → 不超过屏幕 40% 的可点击父容器 → 节点中心手势。
   酷安开屏页拿到空控件树时，最后使用按截图位置量出的坐标兜底。
6. 自动模式只在重新进入应用 10 秒内生效、最多点 1 次；应用级规则在手动摇动时
   也有同样的 10 秒时间窗。

### 防误点

- 已知支付/金融/银行应用包名整体跳过；任意应用的 Activity 或窗口标题包含支付、
  收银台、密码、验证码、绑卡、免密、刷脸、指纹、实名、充值、转账、钱包、订单、
  结算等特征时不点击；本次进入应用后见过这类页面，整个会话不再点击。
- 输入法键盘弹出时不点击；不扫描桌面、SystemUI、无障碍悬浮窗、放大镜和分屏条。
- 自动模式不会点击普通关闭 X；关闭兜底开关关闭后，两种模式都不点关闭类按钮。
- 无障碍配置包含 `flagIncludeNotImportantViews`，让标记为「不重要」的广告控件也能读取。
- 文件名（`.apk`、`.md` 等）不参与跳过匹配；`ShakeSkip` 这类名称不会被误识别。

### GKD 规则来源

`assets/splash_rules.json` 由 `tools/build_gkd_rules.py` 从
[GKD 订阅规则](https://github.com/gkd-kit/subscription) 1.186.0 生成，使用 MIT License。

只导入「开屏广告」分组里单节点、明确带 skip/close/jump/count/time 等语义 id 的
14 条规则，覆盖：ECOVACS HOME、PicACG、TeraBox、安吉星、驾考宝典、肯德基、快科技、
链工宝、人人视频、淘宝、小特、用药参考、越牛新闻、掌医课堂。

GKD 其余开屏规则多是通用文字规则（本应用自己的通用规则已覆盖）或依赖父子/兄弟
关系的复杂结构选择器，暂未导入。MIT 许可证见 `third_party/GKD_SUBSCRIPTION_LICENSE.txt`。

### 摇动诊断

选项开启时，手动摇动会在每个重试点把当前所有窗口的控件树、包名、Activity 和点击
结果写到 `Download/DSH-Go/shakeskip-diag.txt`。文件只在本机，每次覆盖；可用于排查
「没收到摇动」或「点到了哪个控件」。自动模式不写诊断。

### 已验证

- 百度网盘：文字 `跳过 04` 的 TextView。
- 铁路12306：`com.MobileTicket:id/tv_skip`。
- 酷安：`flagIncludeNotImportantViews` 读取开屏控件后，通过 `action_click` 成功跳过。

</details>

## 开发

Android 端是纯 Java，无第三方库；源码、构建、测试、签名和发版说明见
[docs/BUILDING.md](docs/BUILDING.md)。包名 `com.dsh.shakeskip`，minSdk 26，targetSdk 34。
官方签名密钥不在仓库中。

问题反馈可以提 [Issue](https://github.com/Samuel5945/ShakeSkip/issues)，附上 Android
版本、目标应用和复现步骤；如需附诊断文件，请先检查里面是否包含敏感文字。

## 版本历史

见 [CHANGELOG.md](CHANGELOG.md)。GitHub Release 只保留最新版本。

## 许可证与致谢

- 本仓库代码：[MIT](LICENSE)
- GKD subscription 规则数据：MIT，
  见 [third_party/GKD_SUBSCRIPTION_LICENSE.txt](third_party/GKD_SUBSCRIPTION_LICENSE.txt)
- 参考项目：[GKD](https://github.com/gkd-kit/gkd)、
  [轻跳 LiteSkip](https://github.com/stone1524/LiteSkip)、
  [Android-Touch-Helper](https://github.com/zfdang/Android-Touch-Helper)
