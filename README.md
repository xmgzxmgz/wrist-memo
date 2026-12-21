# 腕记（WristMemo）— REDMI Watch 6 分段录音原型

Vela 快应用（`.rpk`）：手表端分段录音（opus 16kbps / 60s 一片）、后台常驻、本地队列、上传到自建服务端。

## 目录

```
src/
  manifest.json                 # 包名 com.nieck.wristmemo，features + background.system.record
  app.ux                        # 全局状态订阅 / 分片元数据持久化 / endpoint 配置
  common/scripts/recorder.js    # 分段录音状态机（record.start duration=60s 续录）
  pages/index/index.ux          # 主界面：开始/停止、计时、分片计数
  pages/files/files.ux          # 分片列表、服务端地址、批量上传、删除/清空
  common/images/icon.png
server/server.py                # 标准库 HTTP 服务：POST /upload 落盘，GET /files
dist/
  com.nieck.wristmemo.release.0.1.0.rpk   # 自签证书签名（build/release 会互相覆盖 dist，当前为 release）
```

## 构建与安装

```bash
npm install
npx aiot build      # -> dist/*.debug.*.rpk
npx aiot release    # -> dist/*.release.*.rpk（用 sign/ 下自签证书）
```

安装：AstroBox 连接手表（设置 → 我的设备 → 连接新手机）→「安装快应用」选择 `dist/com.nieck.wristmemo.release.0.1.0.rpk`。

## 服务端

```bash
python3 server/server.py            # 0.0.0.0:8787，落盘 server/data/*.opus
```

手表连接手机后，在「分片管理」页把地址改成 `http://<电脑局域网IP>:8787/upload`，点「上传待传分片」。

可选 ASR 环境变量：`WM_ASR_URL`（OpenAI 兼容 `/v1/audio/transcriptions`）、`WM_ASR_KEY`。

## 重要限制

- **小米官方 `system.record` 支持明细：REDMI Watch 6 = 不支持；目前仅 Xiaomi Watch S5 支持。** REDMI Watch 5 社区实测亦不可用。
- 本应用在 RW6 上可安装、可启动，但点击「开始录音」调用 `record.start` 会失败并提示错误码；界面会明确显示失败原因。
- 已确认 RW6 支持 `system.fetch`（官方明细），`system.file` / `system.storage` / `system.resident` 用于本地队列与后台常驻。
- 存储上限约 512MB，`MAX_CHUNKS=240`（约 4 小时/天）自动循环删旧片。
- 快应用槽位有限（约 10 个）；自签 rpk 部分机型/固件可能拒装，必要时用 debug 版或社区签名。


## Android / Wear OS 版本

仓库同时提供 Wear OS / Android 手表 APK（`wear-android/`，产物 `dist/wrist-memo-wear-0.1.0.apk`），覆盖三星 Galaxy Watch、Pixel Watch、OnePlus Watch、TicWatch、小米 Watch 2 等 Wear OS 机型；多生态适配矩阵见 [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md)。

```bash
cd wear-android && ./build_apk.sh   # 产物写入 ../dist/wrist-memo-wear-0.1.0.apk
adb install -r dist/wrist-memo-wear-0.1.0.apk
```


## v0.2.0 新增（Wear OS APK）

- **能量 VAD**：录音时每 500ms 采样 `MediaRecorder.getMaxAmplitude()`，整片 60 秒无人声（峰值 < 阈值，默认 1500）直接丢弃；可在界面开关，阈值通过 `wm` SharedPreferences 的 `vad_threshold` 调。
- **sidecar JSON**：每个保留分片生成 `<name>.json`（start/end/durationMs/peak/size/vad），与音频一起上传。
- **S3 兼容直传**：填 Endpoint/Bucket/Region/AK/SK/Prefix 后优先走 S3 AWS SigV4 PUT（七牛 Kodo、阿里云 OSS S3 兼容、MinIO、R2 等）；未填则走 HTTP POST `server/server.py`。
- **上传后删除**：可选，成功后删除手表分片与 sidecar。
- **开机自启**：`BootReceiver` 监听 `BOOT_COMPLETED`，勾选「开机自动继续录音」后重启自动恢复（Android 14+ 后台启动麦克风前台服务可能被系统拒绝，失败时需手动打开 App）。
- 调研与同类项目评估见 [docs/RELATED_PROJECTS.md](docs/RELATED_PROJECTS.md)（含 REDMI Watch 6 为何只能走表盘路线）。
