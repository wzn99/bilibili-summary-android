# B站总结 Android

**[下载最新版 APK](https://github.com/wzn99/bilibili-summary-android/raw/refs/heads/main/release/bili-summary-latest-debug.apk)**（1.1.3，Android 8.0 及以上，当前为开发测试签名）

1.1.3 修复部分音频线路拒绝移动端请求的问题。总结页顶部可重新生成、强制音频总结，或将已加入稍后再看的视频移出列表。新总结会优先回答标题问题、列出具体做法和结论。

1.1.2 默认打开「稍后再看」。如需默认进入「总结」，在「设置 → 外观与启动」取消勾选“启动时默认打开「稍后再看」”并保存设置。分享视频到应用仍直接进入总结页。

1.1.1 增加字幕、音轨和总结任务校验。旧版历史可查看，不再自动复用。内容有误时可点「用音频重新总结」，确认后会重新转写并产生相应服务费用。成功后替换旧总结和问答。

1.1.0 采用 [BiliGlade](https://github.com/wzn99/BiliGlade) 的蓝色主题与分段导航。结果页保留概览，在「章节」「亮点」「问答」之间切换。长按正文即可引用提问。无字幕视频新增百炼北京区私有临时上传，避免服务端直接拉取 B 站音频时遇到 403。

1.0.5 新增外观设置，可选择跟随系统、浅色或深色。深色模式覆盖主界面、设置、弹窗、系统栏及登录页外围界面；切换外观后立即生效，原有登录状态、配置和总结历史保持不变。

1.0.4 在稍后再看列表中标记已有本地总结并可直接查看，支持确认后通过 B 站接口移除指定视频。打开原视频时会先把链接解析为当前用户空间内明确的官方 B 站组件，以减少普通选择框；手机厂商的应用分身属于独立用户空间，系统仍可能强制显示主应用/分身选择框。

1.0.3 增加视频信息 BV 校验及字幕 BV/CID 归属校验；不再自动复用旧版缓存，但保留历史。结果页新增「查看原文」和复制功能，便于核对字幕/转写文本与总结。针对 `BV1BY4o6cEXE` 的校园内容错配，匿名接口尚未复现，不能将本次加固视为该具体根因已确认修复。

1.0.2 修复字幕空列表被直接判定为无字幕：补充签名及备用接口重试，区分登录限制、字幕内容读取失败和未返回独立字幕。稍后再看按钮简化为「总结」，点击直接开始。

1.0.1 修复「回到这一刻」和章节跳转：链接同时携带网页的秒数 `t` 与客户端的毫秒进度 `start_progress`。旧历史记录无需重新总结即可使用修复后的链接。

独立原生 Android 应用，可从 B 站分享视频生成总结，按时间点跳回原视频。最低 Android 8.0（API 26），目标 Android 15（API 35）。原插件文件未改动。

## 使用

1. 安装 `release/bili-summary-1.1.3-debug.apk`。这是开发测试签名的安装包，可覆盖安装旧版本。
2. 打开「设置」，填写自己的总结服务 Base URL、模型名称、API Key，并勾选允许将内容发送给所配置服务。也可导入原插件导出的 `bsa-settings.json`。
3. 在「总结」粘贴 BV 号或 B 站分享链接，点击「开始总结」。支持完整链接、`b23.tv` 短链、分 P 链接中的 `?p=2`，以及系统「分享 → B站总结」。
4. 返回应用时，如果剪贴板中有未提示过的 BV，会弹窗询问是否总结；取消后本次进程内不会重复提示相同 BV。可以在设置关闭检测。
5. 要读取「稍后再看」，进入该页面并前往 B 站官方网页登录，完成后点击「已完成登录，返回应用」。点击「总结」直接开始，已总结的视频显示「查看总结」；也可多选顺序总结，或确认后从 B 站稍后再看列表移除指定视频。

游客入口不会强制登录。公开元信息、可匿名读取的字幕和音频可直接使用；B 站要求登录、权限不足、限流或视频被删除时会返回对应提示。免登录不等于免 API Key 或免第三方服务费用，也不能保证所有视频均可匿名总结。

## 无字幕视频的转写配置

1. 在「设置 → 音频转写」选择「阿里云百炼 · 推荐」。新安装默认选中该项。升级会保留已有配置。
2. 使用北京地域的 API Key。服务地址为 `https://dashscope.aliyuncs.com/api/v1/services/audio/asr/transcription`，模型为 `qwen-audio-3.1-asr-flash-filetrans`。旧版 3.0 用户可点「填入所选服务的默认地址与模型」切换。
3. 确认内容发送授权并保存。切换提供商时请填写该服务自己的密钥。仅当前选中的转写配置会保存。
4. 保持应用在前台。进度会显示下载、上传、排队或转写、生成总结。云端转写和总结可能分别计费。

百炼北京区预设只下载独立 M4A 音轨，直接上传至百炼私有临时存储，结束时清理本机临时文件。缺少独立音轨时可切换至 OpenAI 兼容模式。自定义 Filetrans 服务会收到音频地址。详见[百炼临时文件说明](https://help.aliyun.com/zh/model-studio/get-temporary-file-url)。

## 阅读和追问

- 点击章节标题或亮点下方的时间按钮跳回原视频。点击「查看原文」可以核对总结依据。
- 长按概览、章节正文、亮点或历史回答，选择「提问」后填写问题。也可在「问答」里直接提问。进度文字不提供提问操作。
- 问答会发送已有总结、视频标题、最多最近 6 轮问答和相关原文。超过 16000 字符的原文按关键词选择相关片段及相邻内容，无匹配时按时间抽样。可能遗漏细节，重要信息请回到原文核实。
- 同一进程可复用最近一次转写，最长一小时，限 15000 句和 30 万字符以内。重新获取播放地址并核对视频、分 P 和转写配置后才会复用。退出登录或清除历史会清除这份内存缓存。

## 功能

- 字幕优先；无字幕时解析 B 站音频并调用转写服务。
- OpenAI Chat Completions 兼容总结接口，流式生成概览，最终呈现章节、时间点和亮点原话。
- 模型只能引用真实输入锚点；未知章节锚点、不完整 JSON、截断响应会报错，不制造跳转时间。
- 音频支持 OpenAI 兼容上传（multipart）、OpenRouter Base64 JSON，以及 DashScope 异步 Filetrans。
- OpenAI 兼容模式使用系统 MediaExtractor / MediaCodec 解码为单声道 16 kHz WAV，流式切片处理，保留每片起始时间偏移。
- 有字幕时只需总结服务；无字幕时需要另配转写服务。
- 本地最多保存 100 条总结，支持多关键词 AND 搜索、删除、分享 Markdown 和继续提问。每个视频保留最近 20 组问答。
- 进入后台、取消任务或切换任务时取消网络调用；页面只接收当前任务结果。横竖屏切换保留正在进行的总结任务。
- 外观支持跟随当前手机系统设置、固定浅色或固定深色。
- 原插件配置导入；普通配置导出不包含密钥与 Cookie。

## 与插件的对应关系

| 原插件 | Android 实现 |
| --- | --- |
| `DEFAULT_SETTINGS` / `normalizeSettings()` | `core/Settings.java`，唯一的配置读取与归一化边界 |
| `background.js` 总结、SSE | `core/LlmClient.java`、`core/Summary.java` |
| `content.js` 字幕与时间锚点 | `core/BiliApi.java`、`core/Transcript.java` |
| `audio-utils.js`、`offscreen.js` | `AudioDecoder.java`、`core/PcmResampler.java` |
| 两种转写服务 | `Transcriber.java` |
| 本地存储、100 条缓存 | `Store.java`（Android Keystore + 私有文件 + AtomicFile） |
| 流式任务断开即取消 | `core/TaskToken.java` + `BiliApp.java` |

保留的配置范围：分片 60–3600 秒（实际最多 540）；请求超时 30–3600 秒；轮询间隔 1–60 秒；轮询总超时 30–7200 秒；文本至少 120000 字符。Android 端另设 2000000 字符上限以限制内存；超出输入在完整行处截断并明确标注。

Android 不需要浏览器的可选主机权限和 offscreen 文档。OpenAI 兼容模式使用原生 WAV 分片，每片最多约 16.5 MiB，低于插件的约 20 MiB 分片阈值。服务地址要求 HTTPS；默认关闭第三方数据同意，需用户开启。不会把 Cookie 发给模型或 CDN，也不把模型密钥发给 B 站；不自动跨站跟随携带凭据的重定向。

## 构建

使用 JDK 17、Android SDK 35 / Build Tools 35.0.0、Gradle 8.11.1、AGP 8.9.2。项目不依赖 Android Studio，可直接用 Android Studio 打开此目录。

```powershell
# 已配置 JAVA_HOME 和 ANDROID_HOME 时
.\gradlew.bat assembleDebug testDebugUnitTest lintDebug

# 本机项目内已有 .toolchain 时自动使用它，成功后复制 APK 到 release/
powershell -ExecutionPolicy Bypass -File scripts/build.ps1
```

macOS / Linux 使用 `sh ./gradlew assembleDebug testDebugUnitTest lintDebug`。第一次构建需要联网下载 Gradle/Maven 依赖；`.toolchain`、SDK、JDK、构建缓存、签名密钥不会包含在源码交付包内。正式分发应使用你自己的 release 签名，不应以测试签名上架。

## 验证

- `CoreTest`：BV 边界、服务 URL/配置钳制、密钥排除、转写偏移、真实锚点、SSE 异常与取消、重采样时长等。
- `BiliSubtitleTest`：字幕空列表重试、签名及备用接口、登录提示、错误响应、HTTPS 与 Cookie 边界、取消和游客音频回退。
- `FileTransTest` 覆盖私有上传、临时文件清理、服务域名、403 和时间戳解析。
- `AppSmokeTest`：无登录启动、分享预填、设置和游客入口、Activity 重建、剪贴板确认与取消。
- Android Lint 检查最低 API 兼容性与资源配置。
- 手工真机验收流程见 `docs/acceptance.md`。实际验证结果见 `docs/verification.md`。

## 边界

- 总结任务在前台运行；离开应用会停止本地请求，已提交的 DashScope 云端任务可能继续执行。
- Web 登录、验证码和站内非公开接口可能随 B 站更新而变化。已失效的登录需要在应用中重新登录，目前不自动刷新 Cookie。
- 北京区以外的自定义 Filetrans 接口仍可能遇到 CDN 拒绝访问。
- 多段 `durl` 视频流目前提示无法完整提取，不把第一段冒充整片；MediaCodec 能力因设备及音频编码而异。
- 不提供自己的模型服务，不绕过付费、会员或访问权限。模型结果仍可能存在内容误差。
- 本版本没有后台长期下载、字幕语言选择、插件的 AI 历史语义搜索或自动 Cookie 刷新。

开发参考：[AGP 8.9 的官方工具链要求](https://developer.android.com/build/releases/agp-8-9-0-release-notes)、[Android 剪贴板行为](https://developer.android.com/develop/ui/views/touch-and-input/copy-paste)、[Robolectric 兼容范围](https://robolectric.org/compatibility_table/)。
