# 验证记录

日期：2026-09-03。环境：Windows，项目内 JDK 17.0.18、SDK 35、Build Tools 35.0.0、Gradle 8.11.1 / AGP 8.9.2。

## 已完成

| 检查 | 结果 |
| --- | --- |
| `assembleDebug` | 成功，生成 1.0.2 测试签名 APK |
| `testDebugUnitTest` | 50 项通过，0 失败、0 跳过 |
| `CoreTest` | 32 项：配置、URL、密钥导出排除、BV、分 P、锚点、转写时间偏移、SSE、取消、重采样、双端播放进度与整数溢出边界 |
| `AppSmokeTest` | 8 项：游客启动、分享链接预填、设置及游客列表入口、Activity 重建、前台剪贴板弹窗及取消、底部文字居中、旧缓存亮点实际跳转 Intent、稍后再看「总结」按钮 |
| `BiliSubtitleTest` | 10 项：成功空列表后签名重试、备用接口、真正空列表、登录限制、过期会话、不完整元数据、无效字幕内容、URL/Cookie/Referer 边界、取消、转写提示及游客回退配置 |
| `lintDebug` | No issues found（0 错误、0 警告） |
| `apksigner verify --verbose` | 通过 APK v2 签名校验 |
| `aapt dump badging` | `io.github.bilisummary`，versionCode 3，versionName 1.0.2，minSdk 26，targetSdk 35，主入口有效 |
| 覆盖安装签名 | 1.0.2 与 1.0.1 签名证书的 SHA-256 一致 |
| Gradle 分发包 | 本地 SHA-256 与官方校验文件一致，已写入 wrapper 配置 |

公开接口只读探测（未使用 Cookie）：`BV1xx411c7mD` 的视频信息接口 code=0；字幕接口 code=0、0 条字幕；音频接口 code=0、2 条 DASH 音频流。仅确认该样例的匿名数据获取入口，不等于所有视频均可访问；没有上传视频内容到任何模型或转写服务。

1.0.2 的新增字幕测试使用 OkHttp 拦截器模拟响应，经过应用真实的请求构造、响应解析及重试流程，不访问用户账号或付费服务。确认原实现只在非零 code 时重试，空列表直接进入转写，且忽略登录提示；此次修复这些明确的代码缺陷。登录字段的处理也对照了 [yt-dlp 的 Bilibili 提取器源码](https://github.com/yt-dlp/yt-dlp/blob/master/yt_dlp/extractor/bilibili.py) 中的 `need_login_subtitle` 分支。尚未获得用户报错视频的 BV，不能据此断言该具体视频的字幕已在真实账号下读取成功。

APK SHA-256：

```text
ee2cf82a0bfed9f574704775838c894fbbab9c8bdcf345f03e97e4e3e1c3d8e4
```

## 尚未完成的真机验证

`adb devices -l` 没有连接的设备。界面测试使用 Robolectric / API 28，不代表真机渲染截图或不同厂商系统行为已经验收。

- 真实 B 站 WebView 登录、验证码、个人稍后再看列表、过期会话。
- 使用实际付费 API Key 的端到端总结、OpenRouter / multipart / DashScope 转写。
- Android 设备上的 MediaCodec 解码、长音频实际上传和点击时间点后的 B 站跳转。
- 真机前后台剪贴板访问、系统提示及不同厂商行为。

执行 `acceptance.md` 中的步骤可完成上述验收。本次未读取或使用用户密钥、B 站 Cookie 或账号，交付包内不包含这些凭据。
