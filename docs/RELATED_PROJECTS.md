# 同类项目与方案评估

> 调研时间：2026-12-21。仅作技术参考，不代表与这些项目有代码复用或授权关系。

## 1. 同设备：REDMI Watch 6 录音

### [qianliji/watch6-recorder](https://github.com/qianliji/watch6-recorder)
- 能力：手表端离线录音、暂停/继续、回听、通过已配对的小米运动健康链路断点续传到 Android 手机；无云端、无转写。
- 架构：**录音表盘 `.bin`（Lua 页面）+ 原生采音/文件封存/播放适配层 + 身份 `.rpk` + 手机 APK**，不走快应用 `system.record`。
- 限制：仅适配 `REDMI Watch 6 / P65 / 3.100.043`，AP/audio 镜像指纹必须吻合，未知固件拒绝启动；需要「表盘自定义工具」安装 BIN/RPK；手机需 Android 12+。
- 许可：项目自有代码 MIT，但构建依赖厂商固件/SDK/打包器，需自行合法取得。
- **对本项目的意义**：证明 REDMI Watch 6 的麦克风在系统层可用，但快应用 JS 的 `system.record` 被关闭，必须走「表盘 + 原生适配」路线；该路线与固件强绑定、维护成本高。
- 建议：RW6 上要录音，优先直接试用它的 Release；我们的 rpk 只作为「验证接口是否放行」和 Xiaomi Watch S5 上的方案。

### [yxq953/Orbit-AI](https://github.com/yxq953/Orbit-AI)
- REDMI Watch 5 的腕上 AI 助手；实测 `@system.record` 不可用，转而借助手机微信语音转文字。
- 印证：Vela 快应用录音在 RW5 已被封，RW6 官方支持明细同样标注不支持。

### [oryonatan/xiaomi-band-development](https://github.com/oryonatan/xiaomi-band-development)
- 小米穿戴 Vela 快应用开发指南 + 无 IDE 构建/部署脚本（emu-deploy.sh / deploy.sh）。
- 可作为本仓库 `wrist-memo/` 的构建与真机部署参考。

## 2. Wear OS 全天候 AI 录音

### [ClawHark](https://github.com/LinFei83/clawhark)
- 定位：把 Wear OS 手表变成 Omi / Limitless 式 AI 可穿戴，无需订阅、无配套 App。
- 要点：前台服务 + WakeLock 息屏续录、**能量 VAD 过滤静音**、15 分钟 Opus 分片、**sidecar JSON 记录真实时间**、Google Drive / S3 兼容直传、上传后删除、开机/重启自动恢复、单按钮 UI。
- 与本项目关系：其 VAD、sidecar、S3 直传、开机恢复设计已在本仓库 `wear-android/` 中以更轻量的方式实现（60 秒分片、`MediaRecorder.getMaxAmplitude()` 能量 VAD、AWS SigV4 PUT）。

### [tberghuis/WristRecorder](https://github.com/tberghuis/WristRecorder)
- 开源 Wear OS 录音 + 回放 + 手机端下载，支持实体键触发，无 VAD / 云上传。
- 若只需要「录音 + 手机取回」，可直接用其现成 App。

## 3. 全天候录音后端 / 全套

### [suyiiyii/alldayrec](https://github.com/suyiiyii/alldayrec)（全天录）
- 自部署的 Plaud / Limitless / Bee / Omi 替代：手机/穿戴/导入录音 → 说话人分离转写 → 时间线、摘要、待办、每日回顾 → MCP 查询。
- 后端与本项目互补：本仓库 `server/server.py` 只做到接收分片，转写/做纪要可直接接 AllDayRec 或自建 ASR+LLM（`WM_ASR_URL` 已留接口）。

### [0xCoach/TaoSheng](https://github.com/0xCoach/TaoSheng)（涛声）
- Android 手机 24 小时收音 + 转写 + 认人 + 记忆，纯软件无硬件。

### [BasedHardware/omi](https://github.com/BasedHardware/omi)
- 开源 AI 可穿戴吊坠 + App + 记忆生态，商业产品的开源对照。

## 4. 商业对标
极米记得 L1（¥705–1199，全天候录音 + AI 纪要，2–5 天续航，无 NFC/心率）、Plaud、Limitless、Bee、Omi。
