# 从源码构建

项目不使用 Gradle，`build.sh` 直接调用 Android SDK 工具生成 APK。APK 主体是
纯 Java，无第三方运行库。

## 环境

- JDK 17
- Android SDK Platform 34 的 `android.jar`
- build-tools：`aapt2`、`apksigner`、`zipalign`
- 可选：`python3` + `json5`（只在重新生成 GKD 规则时需要）

`build.sh` 默认使用下面这些路径，可用同名环境变量覆盖：

```bash
ANDROID_JAR=/opt/android-sdk/android-34/android.jar
D8_JAR=/opt/android-sdk/android-14/lib/d8.jar
AAPT2=aapt2
```

arm64 环境请使用可运行的 arm64 `aapt2`；`d8.jar` 是 Java 跨架构版本。
包名 `com.dsh.shakeskip`，minSdk 26，targetSdk 34。

## 构建

```bash
cd ShakeSkip
./build.sh
```

输出 `dist/ShakeSkip-<version>.apk`，脚本会自动执行 zipalign 和 apksigner verify。

仓库不包含官方签名密钥。没有 `keystore.jks` 时，`build.sh` 会生成一把本地开发密钥
（签名与官方版不同，不能覆盖官方安装）。官方发布时请把自己的私钥放在仓库根目录并
不要提交它。

## 测试

```bash
mkdir -p build/test
javac -encoding UTF-8 -d build/test tools/SkipMatcherTest.java \
    src/com/dsh/shakeskip/SkipMatcher.java
java -cp build/test com.dsh.shakeskip.SkipMatcherTest

javac -encoding UTF-8 -d build/test tools/VersionUtilTest.java \
    src/com/dsh/shakeskip/VersionUtil.java
java -cp build/test com.dsh.shakeskip.VersionUtilTest
```

## 更新 GKD 规则

`assets/splash_rules.json` 是生成文件，源数据在
`tools/gkd-subscription-1.186.0.json5`：

```bash
pip install json5
python3 tools/build_gkd_rules.py
```

脚本只导入开屏分组里的简单 id 规则，并保留原 GKD 订阅的 MIT 许可证。

## 发版

1. 同时修改 `AndroidManifest.xml` 的 `versionName`、`versionCode`，以及
   `build.sh` 里的 `VERSION_NAME`。
2. 用官方密钥执行 `./build.sh`。
3. 提交、打 tag（格式 `vX.Y`），在 GitHub 创建 Release 并上传 `.apk` 附件。
4. 自动更新读取 `releases/latest` 的 `tag_name` 和其中的 `.apk` 资产；
   `versionCode` 必须比上一版大。

应用内的更新仓库和网盘地址在
`src/com/dsh/shakeskip/UpdateManager.java`（`REPO`、`QUARK_URL`）。Fork 后需要同步修改。
