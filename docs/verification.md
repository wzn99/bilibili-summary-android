# 验证记录

## 1.1.2

- assembleDebug、testDebugUnitTest 和 lintDebug 通过，81 项测试全部通过。版本号 9，APK 签名证书与 1.1.1 一致。
- Robolectric 覆盖默认进入稍后再看、关闭开关并保存后重新启动、页面重建保留当前标签，以及分享视频优先进入总结页。未做真机覆盖安装或登录态列表加载验证。

## 1.1.1

- assembleDebug、testDebugUnitTest 和 lintDebug 通过，80 项测试全部通过。版本号 8，APK 签名证书与 1.1.0 一致。

- 匿名查询反馈视频，三个播放器请求均返回空字幕列表。视频时长 1341 秒，播放接口为 1340544 毫秒，主音轨路径的 CID 与视频信息相符。没有读取用户账号、设备历史、登录态字幕或密钥，无法确认当时错误文本是如何产生的。
- 回归用例模拟字幕正文与 URL 的 CID 冲突、AI 字幕标记、音频路径 CID 冲突、转写任务编号错误、总结响应错配和模型报告主题冲突。
- 字幕文件可能缺少归属字段，音轨路径也可能不含 CID。模型在同一次总结请求中判断标题和正文是否明显矛盾，可能误判或漏判。任务编号只用于识别错次响应，不能证明内容正确。未做真机覆盖安装、登录态回放或付费模型端到端验证。

## 1.1.0

- `lintDebug` 通过，报告无问题。构建期间 Android 统计配置目录不可写，未影响检查。
- 使用项目的 JDK 17、SDK 35 和 Gradle 8.11.1。测试用户目录、临时目录和 Android 构建缓存放在本地工具目录，以绕开用户目录锁文件的写入限制。签名继续使用原有开发证书。
- `assembleDebug` 生成 `io.github.bilisummary`，versionCode 7，versionName 1.1.0，最低 API 26，目标 API 35。通过 APK v2 签名验证，证书 SHA-256 与 1.0.5 相同。
- `testDebugUnitTest` 共 76 项通过，失败、错误和跳过均为 0。其中 CoreTest 37 项、BiliSubtitleTest 17 项、FileTransTest 7 项、AppSmokeTest 15 项。
- 文件转写测试使用 OkHttp 拦截器模拟下载、上传凭证、临时存储、任务提交、查询和结果返回。覆盖独立音轨筛选、取消清理、域名限制、鉴权请求隔离、子任务 403 和毫秒换算。
- Robolectric API 28 验证结果标签、正文选择菜单、进度文字不可提问、服务切换和密钥草稿隔离。另有测试覆盖分享文本中的分 P 编号、长文本问答取段及截断响应处理。
- 本次没有可用的 ADB 设备连接。未实测真机渲染、覆盖安装、登录、MediaCodec、百炼真实上传或付费模型调用。未使用个人凭据。APK 校验值见 `release/SHA256SUMS.txt`。

## 1.0.5 及此前版本

日期：2026-09-08。环境：Windows，项目内 JDK 17.0.18、SDK 35、Build Tools 35.0.0、Gradle 8.11.1 / AGP 8.9.2。

## 已完成

| 检查 | 结果 |
| --- | --- |
| `assembleDebug` | 成功，生成 1.0.5 测试签名 APK |
| `testDebugUnitTest` | 64 项通过，0 失败、0 跳过 |
| `CoreTest` | 35 项：外观配置归一化与导出、旧缓存复用边界、原文核对字段隔离、配置、URL、密钥导出排除、BV、分 P、锚点、转写时间偏移、SSE、取消、重采样、双端播放进度与整数溢出边界 |
| `AppSmokeTest` | 12 项：固定深色、跟随系统夜间模式、稍后再看已有总结直达、删除确认、旧记录原文展示及复制、游客启动、分享链接预填、设置及游客列表入口、Activity 重建、前台剪贴板弹窗及取消、底部文字居中、旧缓存亮点实际跳转 Intent、稍后再看「总结」按钮 |
| `BiliSubtitleTest` | 17 项：单条移除请求、CSRF/Cookie 精确边界、BV/CID 错配拦截、缺失归属拒绝、截图视频 64 位 CID、视频元信息错配拦截、成功空列表后签名重试、备用接口、真正空列表、登录限制、过期会话、不完整元数据、无效字幕内容、URL/Cookie/Referer 边界、取消、转写提示及游客回退配置 |
| `lintDebug` | No issues found（0 错误、0 警告） |
| `apksigner verify --verbose` | 通过 APK v2 签名校验 |
| `aapt dump badging` | `io.github.bilisummary`，versionCode 6，versionName 1.0.5，minSdk 26，targetSdk 35，主入口有效 |
| 覆盖安装签名 | 1.0.5 与 1.0.4 签名证书的 SHA-256 一致 |
| Gradle 分发包 | 本地 SHA-256 与官方校验文件一致，已写入 wrapper 配置 |

公开接口只读探测（未使用 Cookie）：`BV1xx411c7mD` 的视频信息接口 code=0；字幕接口 code=0、0 条字幕；音频接口 code=0、2 条 DASH 音频流。仅确认该样例的匿名数据获取入口，不等于所有视频均可访问；没有上传视频内容到任何模型或转写服务。

1.0.2 的新增字幕测试使用 OkHttp 拦截器模拟响应，经过应用真实的请求构造、响应解析及重试流程，不访问用户账号或付费服务。确认原实现只在非零 code 时重试，空列表直接进入转写，且忽略登录提示；此次修复这些明确的代码缺陷。登录字段的处理也对照了 [yt-dlp 的 Bilibili 提取器源码](https://github.com/yt-dlp/yt-dlp/blob/master/yt_dlp/extractor/bilibili.py) 中的 `need_login_subtitle` 分支。该版本当时未获得报错视频 BV，没有验证真实账号下的字幕读取。

1.0.3 排查截图中的 `BV1BY4o6cEXE`：公开视频信息为「1M上下文的秘密 Sparse Attention, GQA, KV Cache」，CID 为 `41333097018`，时长 680 秒；匿名 unsigned WBI、signed WBI、legacy 三种请求均 code=0，返回的 BV/CID 正确，字幕列表为空。使用与应用相同的 UA/Referer 也为空。没有复现校园内容，没有证据确认是音频转写或稍后再看第一项导致。

本次加固：非当前 BV 的视频信息立即报错；有字幕轨道时必须确认 BV/CID 一致，任何已知错配立即停止，不继续用错误文本总结；缓存复用要求当前内容版本及 BV/CID/page 匹配。旧历史保留并可查看/复制原文，原文查看只提取视频元信息、来源和当时保存的文本，不导出配置或凭据。新测试使用模拟响应验证边界，尚需用户手机中错误记录的原文以及重新生成结果，才能继续定位根因。
1.0.4 的稍后再看删除实现对照当前公开接口资料：`POST /x/v2/history/toview/del`，表单包含 `aid` 与 Cookie 中 `bili_jct` 对应的 `csrf`。自动化测试使用拦截器验证请求方法、路径、64 位 AV ID、CSRF、Referer 与 Cookie 边界，没有操作真实 B 站列表。已有总结入口只接受内容版本、BV、CID、分 P 均匹配的本地记录。

应用分身真机行为尚未验证。实现会将视频链接解析为当前用户空间中已安装 B 站的明确 Activity；这符合 Android 显式 Intent 的处理方式，但小米应用分身基于独立用户空间，厂商仍可强制显示跨用户选择器，普通第三方应用没有跨用户静默选择权限。
1.0.5 新增 `appearance` 普通配置字段，仅接受 `system`、`light`、`dark`，旧配置和非法值默认 `system`。Robolectric API 28 验证固定深色模式的背景、状态栏及设置选项，并使用 night qualifier 验证跟随系统；主题变更不修改加密凭据或历史目录。登录 WebView 内的官方页面配色由网页自身控制。
APK SHA-256：

```text
4489c4b145f9abb891a03411e0bc6646c806cdc9d4f77628b6d6503d8efa7e92
```

## 尚未完成的真机验证

`adb devices -l` 没有连接的设备。界面测试使用 Robolectric / API 28，不代表真机渲染截图或不同厂商系统行为已经验收。

- 真实 B 站 WebView 登录、验证码、个人稍后再看列表、过期会话。
- 使用实际付费 API Key 的端到端总结、OpenRouter / multipart / DashScope 转写。
- Android 设备上的 MediaCodec 解码、长音频实际上传和点击时间点后的 B 站跳转。
- 真机前后台剪贴板访问、系统提示及不同厂商行为。

执行 `acceptance.md` 中的步骤可完成上述验收。本次未读取或使用用户密钥、B 站 Cookie 或账号，交付包内不包含这些凭据。
