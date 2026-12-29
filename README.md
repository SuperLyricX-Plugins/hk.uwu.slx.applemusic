# Apple Music · SuperLyricX

通过Hook的方式为SuperLyricX 提供 Apple Music 的歌词

插件 `hk.uwu.slx.applemusic` 在切歌时主动请求 Apple Music 原生歌词，支持逐行、逐字时间和可用的系统语言译文。

## 使用

1. 在 SuperLyricX 的插件页面点击右上角 `+`，导入 `.slxp` 并启用。
2. 确认 LSPosed 作用域包含 Apple Music（`com.apple.android.music`），完全退出并重新打开 Apple Music。
3. 播放有同步歌词的歌曲，无需打开歌词页。需要校准播放延迟时，在插件设置中开启歌词偏移校准。

插件只使用 Apple Music 提供的歌词，不从其他曲库匹配同名歌曲。仅当 Apple Music 明确报告无歌词时才提交纯音乐状态；无法确认曲目或读取失败时不提交。切歌等待窗口为 3.5 秒，之后仍可接收同一首歌的迟到歌词。

## 本地构建

准备 JDK 21、Android SDK 36 和 Build Tools，配置 `ANDROID_HOME` 或在 `local.properties` 设置 `sdk.dir`。

```bash
./gradlew checkLicenseHeaders testDebugUnitTest packageSlxp
```

插件和校验文件输出到 `build/outputs/slxp/`。Windows 可使用 `gradlew.bat`。

## 许可

本插件使用 [GPL-3.0](LICENSE)。SuperLyricX 构建模板保留其 [MIT 许可](LICENSE-MIT)。
