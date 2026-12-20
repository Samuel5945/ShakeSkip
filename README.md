# 摇一摇

一个免 Root 的 Android 开屏广告跳过工具：摇一摇手机，自动点击当前屏幕上的
「跳过 / Skip」按钮；也可以开启「自动跳过」。现在支持应用级规则、支付保护、
摇动诊断和自更新。

- 当前版本：**0.7**（versionCode 24）
- 包名：`com.dsh.shakeskip`
- 开源协议：[MIT](LICENSE)
- GitHub：<https://github.com/Samuel5945/ShakeSkip>
- 下载：
  - GitHub Releases：<https://github.com/Samuel5945/ShakeSkip/releases>
  - 夸克网盘：<https://pan.quark.cn/s/cec3a2197bbf>
- 文件名：`ShakeSkip-0.7.apk`

> v0.1 是第一个公开版本（内部开发版到 2.7）；当前 v0.7 的 versionCode 为 24，
> 可以直接覆盖 v0.1 / v0.2 / v0.3 / v0.4 / v0.5 / v0.6。

## 功能

- 摇一摇跳过开屏广告（前台保活服务 + 无障碍兜底，两路摇动检测会去重）。
- 自动跳过：只在应用重新进入前台的 10 秒窗口内匹配，每次进入最多自动点 1 次。
- 支付/密码/验证码/输入法界面保护：宁可漏点，不在敏感页面点击。
- 可调摇动灵敏度、跳过成功震动、摇一摇关闭右上角 X 兜底、摇动测试。
- 开机/重启后自动恢复前台保活（系统允许的情况下），提供电池优化入口。
- 应用级开屏规则：从 GKD 订阅筛选 14 条简单 id 规则，运行时同样受安全限制。
- 摇一摇诊断导出：可选项，默认开启，写到 `下载/DSH-Go/shakeskip-diag.txt`。
- 自更新：检查 GitHub Release，下载 APK 后调用系统安装器；GitHub 不可用时
  提供夸克网盘入口。

## 安装

1. 从 GitHub Releases 或夸克网盘下载 `ShakeSkip-0.7.apk`，用文件管理器安装
   （需要允许安装未知应用）。
2. 打开「摇一摇」，点「去开启」，在系统无障碍列表里找到「摇一摇」并打开。
3. Android 13 及以上如果提示「受限设置」：到 系统设置 → 应用 → 摇一摇 →
   右上角 ⋮ → 允许受限设置，然后回来重新开启。
4. 回到本应用，确认顶部显示「无障碍服务：已开启」。Android 13 及以上首次
   会请求通知权限：通知栏会常驻一条「摇一摇」通知，用于保持前台；Android 9+
   在其他应用里收不到摇动传感器数据。
5. 点顶部的「后台运行」按钮，允许关闭电池优化。荣耀/华为还需到
   设置 → 电池 → 应用启动管理，把本应用改成手动管理，并允许自启动、关联启动、
   后台活动。
6. 打开任意有开屏广告的应用，等广告出现时摇一摇手机即可；成功跳过会轻震一下（可关）。

## 自更新

应用会在打开时每天检查一次 GitHub 最新 Release，也可以在「版本与更新」卡片里
点「检查更新」手动检查。

- 发现新版本后，弹窗提供「GitHub 下载」和「夸克网盘」。
- 点 GitHub 下载时，先确认应用有「安装未知应用」权限，否则会打开系统设置页；
  允许后返回会自动继续下载。
- 下载完成后交给系统安装器确认安装，应用不会静默安装。
- GitHub 检查、下载失败，或 Release 没有 APK 附件时，会提示并提供夸克网盘地址。
- 安装包写入应用缓存目录，不需要存储权限；系统会校验包名和签名，不能覆盖
  用不同签名密钥打包的 APK。

维护者发版时注意：新 Release 的 tag 使用 `vX.Y`，APK 附件名以 `.apk` 结尾；
`versionName` 要和 tag 对应，`versionCode` 必须比上一版大。自动检查会读取
`releases/latest` 的 `tag_name`，并下载其中的 `.apk` 资产。

## 选项

| 选项 | 默认 | 说明 |
| --- | --- | --- |
| 摇动灵敏度 | 中 | 低 18 / 中 13 / 高 9.5（线性加速度阈值，m/s²） |
| 跳过成功时轻震一下 | 开 | 点击成功后震 35 ms |
| 摇一摇时也点右上角「关闭 / ×」 | 开 | 自动模式只点明确的「关闭广告 / Close Ad」；摇一摇模式可点普通右上角「关闭 / × / Close」及 close id；支付/输入法界面不点 |
| 自动跳过（不用摇一摇） | 关 | 只在应用刚进入前台的 10 秒内自动找跳过按钮，每次进入最多点 1 次；支付/密码/输入法界面不点 |
| 摇一摇诊断导出 | 开 | 手动摇动后把窗口控件树、点击目标和点击结果写到 `下载/DSH-Go/shakeskip-diag.txt` |

「摇动测试」会显示当前晃动强度和触发阈值。一次合格摇动需要在 1 秒内出现两次
超过阈值的上升沿，避免走路误触；触发后有 0.9 秒冷却。

## 工作方式

1. 摇动检测在前台保活服务（常驻通知）里直接监听加速度传感器；无障碍服务里也
   有一份兜底监听。Android 9+ 的后台应用收不到加速度传感器事件，所以前台服务是必需的。
2. 摇一摇后，按 0 / 250 / 600 / 1000 / 1500 / 2200 ms 多次扫描当前活动窗口
   及其它可交互窗口，用 `AccessibilityNodeInfo` 广度优先遍历控件树。
3. 匹配方式包括：
   - 文字或 contentDescription 只允许「跳过 / 跳過 / Skip」加广告/倒计时类后缀；
     「跳过密码」「跳过验证」「跳过绑卡」「跳过设置」「跳过登录」「跳过此步骤」等拒绝；
   - id 含 `skip`、同时含 `count` 和 `down`（排除 `download`）等模式；
   - 穿山甲 id `com.byted.pangle:id/tt_splash_skip_btn`、铁路12306
     `com.MobileTicket:id/tv_skip`；
   - 酷安按 GKD 的 ad_container 结构规则定位无文字跳过按钮；
   - 从 GKD 订阅生成的 14 条应用级简单 id 规则（见「规则来源」）；
   - contentDescription 里含 skip / count+down（如 `GdtCountDownView`）。
4. 没找到「跳过」且开启关闭选项时：自动模式只在应用进入 10 秒内、且按钮明确写着
   「关闭广告 / Close Ad」时才点击；摇一摇模式额外允许点击普通右上角「关闭 / × / Close」或 close id。
5. 不扫描本应用、桌面、SystemUI、系统设置、Android 系统窗口。

点击时先尝试无障碍节点点击，再尝试面积小于屏幕 40% 的可点击父容器，最后在
节点中心派发无障碍点按手势。酷安开屏页的 `SplashAdActivity` 如果无障碍仍然拿不到
控件树，会按截图量出的右上角位置兜底点击一次。

## 防误点保护

- 自动模式只在重新进入应用后 10 秒内生效；同一个应用内切换页面不重置。
- 每次重新进入应用最多自动点 1 次。
- 已知支付/金融/银行类应用包名整体跳过；任意应用里，当前 Activity/窗口标题包含
  支付、付款、收银台、密码、验证码、绑卡、银行卡、免密、刷脸、指纹、实名、充值、
  转账、钱包、订单、结算等特征时不点击；本次进入应用后见过这类页面，整个会话都不再点击。
- 输入法键盘弹出时不点击。
- 无障碍配置包含 `flagIncludeNotImportantViews`，让标记为「不重要」的广告控件也能读取；
  同时跳过无障碍悬浮窗、放大镜、分屏条和输入法窗口。
- 应用级规则即使手动摇动，也只在该应用进入后的 10 秒窗口内生效（同样受上面保护）。

## 规则来源

- `assets/splash_rules.json` 由 `tools/build_gkd_rules.py` 从
  [GKD 订阅规则](https://github.com/gkd-kit/subscription) 1.186.0 生成（MIT License）。
- 只导入「开屏广告」分组里单节点、明确带 skip/close/jump/count/time 等语义 id 的
  14 条规则，覆盖：
  ECOVACS HOME、PicACG、TeraBox、安吉星、驾考宝典、肯德基、快科技、链工宝、人人视频、
  淘宝、小特、用药参考、越牛新闻、掌医课堂。
- GKD 其余开屏规则多数是通用文字规则（本应用已有自己的通用规则）或依赖父/子/兄弟关系的
  结构选择器；这些复杂选择器、疑似广告容器 id、支付/金融类应用尚未导入。
- GKD 订阅的 MIT 许可证全文随 APK 放在 `assets/GKD_SUBSCRIPTION_LICENSE.txt`，
  项目内也在 `third_party/GKD_SUBSCRIPTION_LICENSE.txt`。

## 诊断

「选项」里的「摇一摇时导出诊断记录到 下载/DSH-Go」默认开启。手动摇动时，每个
重试点（0 / 250 / 600 / 1000 / 1500 / 2200 ms）都会把当时所有窗口的控件树、
包名、Activity、点击结果写到：

`Download/DSH-Go/shakeskip-diag.txt`

- 如果摇动后文件时间不变，说明服务没有收到摇动。
- 如果文件里出现 `result=clicked`、`clicked via=action_click` 或
  `clicked via=blind_tap`，可以看到实际点击的控件或坐标。
- 文件只在本机，每次摇动覆盖；不需要时可在选项里关闭。抓取控件树会带来几百毫秒延迟。

## 已验证

- 百度网盘：文字 `跳过 04` 的 TextView。
- 铁路12306：`com.MobileTicket:id/tv_skip`。
- 酷安：补上 `flagIncludeNotImportantViews` 后，能读取 `SplashAdActivity` 里的
  `ad_container` 和可点击 View，通过 `action_click` 成功跳过；坐标兜底保留作最后手段。

## 已知限制

- 纯图片/自绘控件、SurfaceView、未暴露无障碍节点的 WebView 广告可能识别不到。
- id 完全不含 `skip`、又没有文字或描述的跳过按钮无法通用识别。
- 少数应用会屏蔽辅助点击；部分机型会限制后台，需要关闭电池优化或允许自启动、后台活动。
- 带「摇一摇跳转」的广告，摇动本身也可能被它识别。
- 有些广告的「跳过」会跳转到落地页；本工具只负责点击，无法分辨跳转结果。
- 自动模式的关闭兜底只认明确的「关闭广告 / Close Ad」文案；摇一摇模式会点右上角普通 X/关闭（用户主动触发，仍受支付、输入法保护）。
- 自动模式不处理启动 10 秒后的普通弹窗；支付/金融类应用和支付页面被故意排除。
- 酷安坐标兜底的位置来自截图（屏幕宽约 89.8%、高约 15.0%）；酷安改布局后可能失效。
- GitHub 无法访问、API 限流、Release 没附 APK 时会回退到夸克网盘。
- 应用级规则来自 GKD 订阅，未逐一真机验证；应用改版后 id 变化时可能失效。
- 诊断开启时会增加摇动后的延迟。

## 隐私

- 除「检查更新」和打开夸克网盘外，应用不访问网络。
- 检查更新通过 GitHub 公共 API 读取最新 Release 信息；下载 APK 时直连 GitHub
  资源地址。不携带账号、设备标识或屏幕内容；GitHub 会按自己的隐私政策收到常规
  HTTP 请求信息。
- 屏幕上的控件文字只在内存里用于当次匹配。诊断开关开启时才会写到本机文件。
- 不收集、不上传屏幕内容、诊断记录或任何个人数据。
- 夸克网盘链接在系统浏览器里打开，由夸克页面负责后续下载。

权限：`VIBRATE`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_SPECIAL_USE`、
`POST_NOTIFICATIONS`、`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`、`INTERNET`、
`REQUEST_INSTALL_PACKAGES`。不申请存储权限；更新包通过应用缓存和系统安装器安装。

## 构建

本机（arm64 proot Ubuntu）需要：`openjdk-17`、arm64 版 `aapt2` / `apksigner` /
`zipalign`、`/opt/android-sdk/android-34/android.jar`、`/opt/android-sdk/android-14/lib/d8.jar`。

```bash
cd ShakeSkip
./build.sh
```

- 输出 `dist/ShakeSkip-<version>.apk`。
- 仓库不包含签名密钥。没有 `keystore.jks` 时，构建脚本会自动生成一个本地开发密钥
  （包名相同但签名不同，不能覆盖官方版本；官方版本必须用作者自己的发布密钥签名）。
- 更新规则后重新生成规则库需要 `pip install json5`：

```bash
python3 tools/build_gkd_rules.py
```

测试：

```bash
mkdir -p build/test
javac -encoding UTF-8 -d build/test tools/SkipMatcherTest.java \
    src/com/dsh/shakeskip/SkipMatcher.java
java -cp build/test com.dsh.shakeskip.SkipMatcherTest

javac -encoding UTF-8 -d build/test tools/VersionUtilTest.java \
    src/com/dsh/shakeskip/VersionUtil.java
java -cp build/test com.dsh.shakeskip.VersionUtilTest
```

应用内自更新指向 `Samuel5945/ShakeSkip`；相关常量在
`src/com/dsh/shakeskip/UpdateManager.java`（`REPO`、`QUARK_URL`）。Fork 后需要同步修改
并按照 `vX.Y` 的 tag 发布 Release。

## 更新记录

- **v0.7**：区分自动和摇一摇的关闭兜底：
  ① 自动模式继续不点普通 X/关闭，只点明确的「关闭广告 / Close Ad」；
  ② 摇一摇模式恢复普通关闭兜底，可点右上角「关闭 / × / Close」或 close id，不再限制 10 秒窗口（支付、输入法保护仍在）；
  ③ 关闭兜底开关现在只影响摇一摇（及自动模式的明确关闭广告）。
- **v0.6**：彻底移除普通 X 的关闭兜底：
  ① 不再按「关闭 / × / Close」文字或 close id 匹配，也不再依赖广告上下文猜测；
  ② 只点击明确写着「关闭广告 / Close Ad」的按钮（且仍在开屏时间窗内、右上角）；
  ③ 文件分享、网盘上传、聊天等普通界面的 X 不会再被点击。
- **v0.5**：修复关闭兜底误点普通界面的右上角 X（如系统文件分享页）：
  ① 关闭候选必须位于应用进入后的 10 秒窗口内；
  ② 只有按钮明确写着「关闭广告 / Close Ad」，或节点位于广告容器/开屏 Activity 中时才点击；
  ③ 普通「关闭 / × / Close」和普通 close id 不再触发；文件分享、聊天等界面的 X 不会被点。
- **v0.4**：修复自动跳过把 DSH Go 等界面里的文件卡片误识别成“跳过”：
  ① contentDescription 不再走通用 id 匹配（之前 `ShakeSkip-0.3.apk` 里的 `skip`
  会被当成跳过控件）；只认明确的广告 SDK 控件名或资源 id；
  ② 文件名（`.apk`、`.md` 等）直接排除，不再点击安装包/说明文件；
  ③ 补充 ShakeSkip 安装包与 README 的回归测试。
- **v0.3**：修复部分网络下 GitHub 直连下载超时：
  ① 下载优先走 GitHub API 的 release assets 接口
  （`api.github.com/repos/<owner>/<repo>/releases/assets/<id>`，`Accept: application/octet-stream`），
  避免 `github.com/.../releases/download/...` 的 443 连接超时；
  ② 该接口失败后再试 `github.com` 原始下载地址，仍失败才提示夸克网盘；
  ③ 连接超时从 15 秒放宽到 20 秒。需要先手动安装一次 v0.3，之后的版本即可走 API 下载。
- **v0.2**：精简界面：
  ① 顶部把「无障碍设置」和「后台运行」两个按钮并列，直接显示无障碍和后台运行状态；
  ② 「工作原理与说明」默认收起，点击标题展开；
  ③ 去掉灵敏度、自动跳过、诊断、更新、后台运行等卡片里的长段解释，只保留必要提示；
  ④ 其他功能和 v0.1 一致。
- **v0.1（首个公开版）**：程序改名「摇一摇」，版本重置为 0.1；加入自更新
  （GitHub Release 检查、APK 下载、系统安装、夸克网盘兜底、每天检查一次）；
  加入联网和安装权限；简化图标（纯色背景 + 白色跳过图标，去掉摇晃弧线）；
  开源（MIT）；保留摇一摇/自动跳过、支付保护、GKD 规则、酷安开屏修复和诊断导出。
- 之前的 2.x 为内部开发版本，未公开发布。

## 许可证

- 本仓库代码：[MIT](LICENSE)
- GKD subscription 规则数据：MIT，见 `third_party/GKD_SUBSCRIPTION_LICENSE.txt`
- 参考项目：[GKD](https://github.com/gkd-kit/gkd)、
  [轻跳 LiteSkip](https://github.com/stone1524/LiteSkip)、
  [Android-Touch-Helper](https://github.com/zfdang/Android-Touch-Helper)
