# 手表适配矩阵（Android / Wear OS / Vela）

腕记提供两个产物，按手表系统选择：

| 产物 | 系统 | 安装方式 |
|---|---|---|
| `dist/wrist-memo-wear-0.2.0.apk` | **Wear OS 2+**、可侧载 APK 的 Android 手表（Android 8.0 / API 26+） | `adb install -r` 或手表端文件管理器安装 |
| `wrist-memo/dist/com.nieck.wristmemo.release.0.1.0.rpk` | **小米 Vela / 澎湃 OS 手表** | AstroBox → 安装快应用 |

## 覆盖范围

| 生态 | 代表机型 | 能否用本仓库产物 | 说明 |
|---|---|---|---|
| **Wear OS（Google）** | 三星 Galaxy Watch 4/5/6/7/8、Pixel Watch 1/2/3、OnePlus Watch 2/3、TicWatch Pro 5/6、小米 Watch 2 / 2 Pro、Mobvoi 等 | ✅ APK | 标准 `MediaRecorder` + 前台服务，麦克风权限授予后可后台分段录音 |
| **Android 底层非 Wear OS** | OPPO Watch 1/2/3（ColorOS Watch，Android 内核，可 adb 侧载 APK 的版本） | ⚠️ 视系统开放程度 | 只要允许 `adb install` 且系统未阉割 `MediaRecorder`/前台服务即可；部分机型限制第三方 APK |
| **小米 Vela / 澎湃 OS** | Xiaomi Watch S3/S4/S5、REDMI Watch 4/5/6 | ✅ rpk（录音能力受限） | 官方 `system.record` 目前仅 Xiaomi Watch S5 标注支持；REDMI Watch 6 可装可启动但录音接口预期失败，见主 README |
| **华为 HarmonyOS** | 华为 Watch 3/4/5、Watch GT 系列 | ❌ | 需 ArkTS/JS 手表应用单独开发，APK 不可用；GT 系列为 RTOS 无三方应用 |
| **荣耀 MagicOS / 手表 RTOS** | 荣耀手表 4/5/6 系列 | ❌ | 无公开三方应用 Runtime（GS 系列基于 RTOS） |
| **vivo / iQOO** | vivo Watch 3/5、iQOO Watch | ❌ | BlueOS/RTOS，无三方应用安装入口 |
| **Amazfit / Zepp OS** | T-Rex、GTR、Balance 等 | ❌ | 需 Zepp OS 小程序（JS）单独适配，麦克风 API 机型相关 |
| **Garmin / Coros / 佳明** | Fenix、Forerunner 等 | ❌ | Connect IQ 无麦克风录音能力 |

结论：**Android 系手表已由 Wear OS APK 尽量覆盖，Vela 系由 rpk 覆盖；HarmonyOS、Zepp OS 与各家闭源 RTOS 无法「一个包全吃」，需要各自平台单独写。** 本仓库当前未包含 HarmonyOS / Zepp OS 工程。

## Wear OS APK 功能

- 主界面：状态、计时、分片数、HTTP/S3 配置、VAD/上传后删除/开机自启开关、开始/停止、上传待传分片。
- 能量 VAD 丢弃静音整片；分片附 sidecar JSON；S3 兼容直传（SigV4）；上传后可删；开机自启。
- 前台服务 `RecorderService`（`foregroundServiceType="microphone"`）+ `PARTIAL_WAKE_LOCK`。
- 每 60 秒切一片，自动续录；最多保留 240 片（约 4 小时）循环删旧。
- Android 10+：`OGG + OPUS`，16kHz 单声道 16kbps（约 7MB/小时）；Android 8/9：`MPEG_4 + AAC` 32kbps。
- 分片落盘 `filesDir/rec/`，上传 `POST <endpoint>`，`Content-Type: application/octet-stream`，`X-File-Name: <urlencode>`，与 `server/server.py` 的 `/upload` 对齐。

## 构建

```bash
cd wear-android && ./build_apk.sh      # 产物: ../dist/wrist-memo-wear-0.2.0.apk
```

脚本只用 Android SDK build-tools（aapt2 / javac / d8 / zipalign / apksigner），不依赖 Gradle；需要 JDK 17+ 与 `platforms/android-34`、`build-tools/34.0.0`。

## 已知限制

- 未在真机实测（无手表设备连接），仅完成编译、签名与清单校验。
- Wear OS 息屏/后台保活受各家省电策略影响；录音时会常驻前台通知。
- 快应用/APK 安装权限、厂商 OTA 可能收紧；如遇限制以设备固件为准。
