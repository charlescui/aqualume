<div align="center">

<img src="https://cdn.jsdelivr.net/gh/charlescui/aqualume@v1.4.0/docs/images/app-icon.png" width="96" height="96" alt="AquaLume Icon" style="border-radius: 22px;" />

# AquaLume · 水漾时光

**家庭 4K 横竖屏智能电子相册 · 阿里云百炼 AIGC 画境屏保 & 原生系统待机屏保**

*以潘通年度流行色「水漾蓝」PANTONE 14-4812 TCX（`#85CED1`）与建筑画廊美学为灵感，为可旋转闺蜜机打造的客厅艺术相框*

[![Latest Release](https://img.shields.io/github/v/release/charlescui/aqualume?color=85CED1&label=Release&style=flat-square)](https://github.com/charlescui/aqualume/releases/latest)
[![Download APK](https://img.shields.io/badge/APK-Download%20v1.5.0-85CED1?style=flat-square&logo=android&logoColor=08171A)](https://github.com/charlescui/aqualume/releases/latest/download/AquaLume-v1.5.0.apk)
[![Android](https://img.shields.io/badge/Android-10%2B%20(4K%20Ready)-13171A?style=flat-square)](https://github.com/charlescui/aqualume)
[![Hisense X8 Pro](https://img.shields.io/badge/Tested%20On-海信大白%20X8%20Pro-257379?style=flat-square)](#海信大白-x8-pro-闺蜜机系统相册--默认待机屏保模式)

</div>

<br />

<p align="center">
  <img src="https://cdn.jsdelivr.net/gh/charlescui/aqualume@v1.4.0/docs/images/hero-living-room.jpg" width="100%" alt="AquaLume Living Room Smart Display Showcase" />
</p>

---

## 直接下载安装 APK

无需自行编译，直接点击下方链接下载最新版可安装 APK：

- **直接下载安装包（推荐）**：[AquaLume-v1.5.0.apk](https://github.com/charlescui/aqualume/releases/latest/download/AquaLume-v1.5.0.apk)
- **全部 Release 版本**：[GitHub Releases 页面](https://github.com/charlescui/aqualume/releases)

---

## 横竖屏自适应画廊展示

专为 32 寸 4K 可旋转闺蜜机（`2160×3840`）设计，物理旋转屏幕零闪烁重排，提供 **5 种轮播美学风格** 与 **5 种电影级转场动效**：

<p align="center">
  <img src="https://cdn.jsdelivr.net/gh/charlescui/aqualume@v1.4.0/docs/images/dual-orientation.jpg" width="100%" alt="AquaLume Landscape Dual-Portrait and Portrait Gallery Showcase" />
</p>

- **智能双图拼贴（默认）**：横屏遇竖拍照片自动**左右双竖图并排**，竖屏遇横拍照片自动**上下双横图叠排**；单张不匹配时采用 GPU 高斯模糊氛围底衬居中完整展示。
- **画廊卡纸装裱**：博物馆级温润棉纸卡框（`#F6F7F5`）配建筑深炭墙面与 `Cormorant Garamond` 衬线斜体拍摄日期印记。
- **拍立得时光卡**：轻斜拍立得质感相纸浮于氛围底衬之上，呈现家人写下的温馨回忆配文。
- **模糊氛围原图 / 全屏沉浸裁切**：100% 不裁切细节或 4K 无边满屏铺满自由切换。
- **照片 + 短视频一体轮播**：原生支持 JPG / PNG / WebP / HEIC（自动 EXIF 方向校正与真实拍摄时间提取）/ GIF，以及 iPhone 拍摄的 MOV / MP4 短视频（Media3 ExoPlayer 硬件解码，默认静音可一键开声）。
- **直觉手势 & 定制毛玻璃设置抽屉**：左右滑动切图、双击点赞水漾蓝爱心收藏、单击呼出 visionOS 风格悬浮控制坞与右侧滑出式设置抽屉；内置**夜间护眼时钟**（`23:00–07:00` 纤细 `200 ExtraLight` 等宽数字柔光时钟）与独立的**定时息屏与节能**（默认关闭常亮，按需自由设定）。

---

## 定时息屏与节能（默认常亮 · 与夜间护眼时钟互补不冲突）

- **默认永不息屏**：新安装默认关闭定时息屏，保持 24 小时客厅画廊常亮；可随时在 **手机扫码网页 → 大屏 → 定时息屏与节能** 或 **4K 大屏侧滑设置抽屉** 按需开启。
- **精细作息时段 & 重复周期**：精确到分钟（`HH:mm → HH:mm`，支持跨午夜如 `23:00–07:00` 及白天离家省电如 `09:00–18:00`），支持 `每天` / `工作日` / `周末` 与周一～周日单日多选；并与「夜间护眼时钟」互不冲突（例如 `22:00` 先切换柔光时钟、`23:30` 自动彻底息屏、`07:00` 准时亮屏，重叠时段优先息屏）。
- **睡前倒计时 & 一键遥控**：支持 `15 分钟` / `30 分钟` / `1 小时` / `2 小时` 倒计时息屏，以及「立即息屏 / 唤醒亮屏」遥控；定时息屏前 10 秒轻提示可一键推迟 30 分钟，息屏时段内轻触唤醒自带 30 分钟临时亮屏缓冲。
- **三层渐进式真息屏 + 闹钟自动亮屏**：优先调用可选一键授权的 Android 标准设备管理器实现插电 **0 秒瞬时关闭硬件背光**，零权限时自动通过原生 `DreamService.finish()` / 系统休眠 + `#000000` 零亮度纯黑兜底并暂停解码；借助系统 `AlarmManager` 到点物理唤醒亮屏，**息屏期间局域网收图服务照常在线、半夜传图不打扰睡眠**。

---

## 阿里云百炼 AIGC · 水漾 AI 画境屏保（全旗舰模型驱动）

集成 **阿里云百炼（Model Studio）最新旗舰多模态模型**，**零云存储配置**（家庭照片在局域网本地自动编码 Base64 直传），用户只需在手机扫码网页的「**画境**」页粘贴 **1 个百炼 API Key（`sk-...`）** 点击验证即可解锁全部玩法（高级设置还支持直接填写业务空间 ID 切换 `happywan-prime`）：

<p align="center">
  <img src="https://cdn.jsdelivr.net/gh/charlescui/aqualume@v1.4.0/docs/images/ai-atelier-ui.jpg" width="100%" alt="AquaLume Bailian Flagship AI Atelier Showcase" />
</p>

1. **8 种 2K 美术馆级艺术变画（`qwen-image-3.0-pro` 满血旗舰 + 深度思考）**：
   - 启用 `enable_thinking` 与反向提示词约束，严格保留家人真实五官、神情与构图，直出 **2K 高清（`1920×1080` / `1440×1920` / `1920×1440`）** 适配 32 寸 4K 客厅大屏：内置**水漾光影画廊**（招牌限定）、**莫奈印象派油画**、**宫崎骏夏日手绘**、**法式淡彩水彩**、**新中式青绿水墨**、**手作黏土童话**（全家趣玩）、**港风复古胶片**、**极简艺术画报**，并支持自由创意微调。
2. **1080P 30fps 魔法微动壁画（`wan3.0-video-prime` 万相 3.0 旗舰 / 可选 `happywan-prime`）**：
   - 提供「**微风轻拂**」「**光影流转**」「**电影缓推**」三种克制动态氛围，`ratio: adaptive` 自动匹配横竖屏，让静态照片的发丝、云水与光线轻柔呼吸，生成后自动融入 4K 待机屏保播放。
3. **万相 3.0 旗舰首尾帧「时光变画」（`wan3.0-video-prime` `first_frame` + `last_frame`，1080P 30fps）**：
   - **现实入画（一键二连）**：选 1 张照片 + 1 种艺术风格，先由 `qwen-image-3.0-pro` 绘制 2K 尾帧艺术画，再自动以「**原图 = 首帧、艺术画 = 尾帧**」调用万相 3.0 合成 5 秒 1080P 现实化画电影短片（同时保留高清画作与入画视频）。
   - **双照时光穿梭**：任选相册里的 2 张照片作为首帧与尾帧，丝滑衔接两段家庭回忆。
4. **AI 诗意策展配文（`qwen4-max` 通义千问 4 旗舰）**：在大图浏览页轻点「**AI 写配文**」，由最新旗舰多模态模型看图撰写克制温暖的中文画廊短句，直接呈现在「画廊卡纸」与「拍立得」模式下方。
5. **屏保每日自动焕新（可选，默认关闭）**：开启后，闺蜜机进入待机屏保时每日最多自动挑 1 张精选照片创作 1 幅 2K 旗舰画境 + Qwen4-Max 诗意配文；也可直接在 4K 大屏侧滑抽屉一键触发。

---

## 视觉设计系统（85 / 10 / 5 建筑色彩与多字重排版）

<p align="center">
  <img src="https://cdn.jsdelivr.net/gh/charlescui/aqualume@v1.4.0/docs/images/design-system.jpg" width="100%" alt="AquaLume Editorial Color Palette and Typography System" />
</p>

- **克制的 85 / 10 / 5 配色比例**：85% 采用色彩中性的建筑曜石暗灰（`#0A0C0E` / `#13171A`）与画廊瓷白（`#F5F7F7`），确保人物肤色与风景照片色彩 100% 准确还原；10% 轻透海雾仅用于选中态层次；5% 精准聚焦 **潘通流行色「水漾蓝」PANTONE 14-4812 TCX（`#85CED1`）**。
- **内置离线专业字体与完整字重层级**：大屏 App 与手机扫码网页共享同一套离线内置字体 —— **Plus Jakarta Sans**（`200 ExtraLight` ~ `700 Bold`）与 **Cormorant Garamond**（`Regular` / `Medium` / `SemiBold` / `Italic`），全链路启用等宽数字（`tnum`）与精细字距控制，纯局域网离线毫秒加载。

---

## 手机零客户端 · 扫码传图、下载保存与大屏遥控

无需在手机安装任何第三方 App，同一局域网 Wi-Fi 下扫码即可享受与 4K 大屏视觉完全统一的 ToC 家庭相册伴侣体验 —— **既能传图与 AI 变画，也能随时把大屏里的照片与 AI 作品无损保存到手机**：

<p align="center">
  <img src="https://cdn.jsdelivr.net/gh/charlescui/aqualume@v1.4.0/docs/images/mobile-web-ui.jpg" width="100%" alt="AquaLume Mobile Web UI Gallery, Photo Save, and Dark Remote Showcase" />
</p>

1. **扫码浏览与双向传存（支持全家下载保存原图）**：
   - **原画质批量传图**：iPhone / Android 相机扫大屏二维码打开 `http://<设备IP>:8080` 或 `http://xiangce.local:8080`，多选原图与短视频一键直传，支持写回忆配文与标星精选收藏。
   - **单张无损保存到手机**：全屏大图查看器支持左右滑动翻页，轻点水漾蓝「**保存原图**」按钮即可下载原文件，iPhone 用户也可直接**长按照片**存入系统「照片」。
   - **多选 & 全册流式 ZIP 打包下载**：点「**选图保存**」多选想要的合影，或点「**全部保存**」一键打包当前分类，服务端以零重压缩 `STORED` 流式 ZIP 直出，不占手机内存。
2. **与 4K 大屏一致的遥控与视觉设置**：实时「正在展映」双图/单图缩略预览 + 5 种画廊风格 SVG 卡片 + 触感胶囊选项，浅色/暗色双主题一键切换。
3. **iPhone 原生「快捷指令」进系统分享菜单**：网页内置已由 macOS `shortcuts sign --mode anyone` 官方签名的 `.shortcut` 文件；导入一次后，在 iPhone「照片」选图 → **分享** → **传到闺蜜机相册**，原图无损直达并立刻上墙。
4. **AirPrint 隔空打印零配置直传**：内置 mDNS（`_ipp._tcp` + `_universal._sub._ipp._tcp`）与 IPP/2.0 接收服务（端口 `8631`），亲友连上家里 Wi-Fi 后，直接在 iPhone「照片 → 分享 → 打印 → 闺蜜机相册」免配置传图并自动去白边。

---

## 阿里云 ARMS RUM 用户体验监控与分设备行为统计

APK 已集成官方 **阿里云 ARMS 用户体验监控 Android SDK（`alibabacloud-android-rum-sdk:2.4.3`）**，接入杭州区 RUM 监控应用 **`AquaLume水漾时光`**（`Pid: amxq3q0380@534b06b7a008407`）：

- **唯一设备识别与画像**：每台安装设备通过 `DeviceIdentity` 生成持久且脱敏的唯一 `device_id`（`aql_<12位十六进制>`），绑定至 RUM `withDeviceID` 与 `setUserName`，并自动上报设备厂商/型号、Android 版本、屏幕分辨率、APK 版本、是否已设为默认待机屏保、相册照片/视频/AI画境规模、以及是否已配置百炼 AI（**绝不上报用户的 API Key**）。
- **全链路行为打点（全部附带 `device_id`）**：
  - `lifecycle`：`app_launch`、`screen_enter` / `screen_exit`（区分主应用 `main_app` 与待机屏保 `screensaver` 及停留时长）、`service_started`
  - `transfer`：`web_portal_visit`、`media_upload`（区分 `web`/`shortcut`/`airprint`）、`media_download`（区分单张/多选ZIP/全册ZIP）、`media_delete`、`shortcut_download`
  - `gallery`：`setting_change`、`media_favorite`、`gesture_swipe`、`screen_rotated`、`night_standby`、`screensaver_config`、`screen_off_schedule`、`screen_off_entered`、`screen_off_woken`
  - `aigc`：`bailian_config_saved`、`aigc_generate_start` / `aigc_generate_success` / `aigc_generate_fail` 及耗时指标 `aigc_latency_ms`

---

## 海信大白 X8 Pro 闺蜜机「系统相册 / 默认待机屏保」模式

AquaLume 可直接接管海信大白 X8 Pro 的**系统默认待机屏保（替代原厂系统相册屏保）**：平时自由追剧、刷微信，一旦闲置无操作满设定时间就自动变身 4K 家庭电子相册。

### 1. 海信大白 X8 Pro 实机机制与特性
在海信大白 X8 Pro（`Hisense 32X8N-PRO`，MT8195，Android 13）上实机验证确认：
- **底层原生框架**：海信原厂「系统相册 / 艺术画廊」屏保（`com.juos.frametvalbum/.screensaver.AlbumDreamService`）采用的就是 **Android 标准 `DreamService` 框架**。
- **电源策略对闺蜜机极其友好**：
  - `mDreamsSupportedConfig = true`：原生支持系统屏保；
  - `mDreamsEnabledOnBatteryConfig = true`（电量阈值 `15%`）：**拔掉电源使用内置电池待机时，同样会自动触发相册屏保**；
  - `sleep_timeout = -1`：进入屏保后**不会再次自动熄屏**，会持续展示相册直至用户操作或主动按物理电源键关屏。
- **看视频 / 通话绝不打断**：走 Android 原生 `PowerManager` + `DreamService` 机制，任何前台播放视频、投屏、视频通话等持有 `FLAG_KEEP_SCREEN_ON` 常亮锁的应用都**绝不会被误打断**；仅在真正闲置无操作满设定时间后才进入屏保。
- **突破海信设置隐藏限制（无需 Root）**：海信系统「设置」UI 隐藏了第三方 `DreamService` 选项。只需首次通过 ADB 写入标准 `Settings.Secure` 并授权设置权限，即可重启永久生效（内置重启守护逻辑防止厂商开机广播覆写默认配置）。

### 2. 一键启用「系统相册 / 默认待机屏保」模式（无需 Root）

```bash
# 1. 连接闺蜜机无线 ADB 并安装最新版 APK
adb connect 192.168.124.42:5555
adb -s 192.168.124.42:5555 install -r AquaLume-v1.5.0.apk

# 2. 一键启用为系统默认待机屏保（参数 3 表示无操作 3 分钟自动进入，可自定义）
bash scripts/enable_screensaver_adb.sh 192.168.124.42:5555 3
```

脚本内部执行的标准 ADB 命令参考：

```bash
# 授权后可直接在手机网页或大屏设置抽屉中自由修改超时时间与开关，无需再连电脑
adb shell pm grant com.guimi.photoframe android.permission.WRITE_SECURE_SETTINGS
adb shell appops set com.guimi.photoframe WRITE_SETTINGS allow

# 加入系统 Doze 省电白名单，确保后台收图服务与开机自启稳定在线
adb shell dumpsys deviceidle whitelist +com.guimi.photoframe

# 将默认待机屏保切换为 AquaLume 并设置默认 3 分钟（180000 ms）无操作触发
adb shell settings put secure screensaver_components com.guimi.photoframe/com.guimi.photoframe.dream.PhotoFrameDreamService
adb shell settings put secure screensaver_activate_on_sleep 1
adb shell settings put secure screensaver_activate_on_dock 1
adb shell settings put secure screensaver_enabled 1
adb shell settings put system screen_off_timeout 180000
```

### 3. 日常交互与一键恢复原厂
- **屏保内全交互**：自动进入屏保后可**左右滑动切图、双击收藏、单击呼出控制坞与设置抽屉**；点右上角「**回到桌面**」、底部栏「**退出屏保**」或按系统**返回键 / 手势**即可瞬间退回之前的应用。
- **随时自定义时间**：打开手机网页 `http://<设备IP>:8080` → **大屏** → **待机自动变相册**，或轻触大屏打开侧滑设置抽屉，随时切换开关与静置时间（1 / 2 / 3 / 5 / 10 / 15 / 30 / 60 分钟）。
- **随时还原海信原厂系统相册屏保**：
  ```bash
  adb shell settings put secure screensaver_components com.juos.frametvalbum/com.juos.frametvalbum.screensaver.AlbumDreamService
  ```

---

## 源码编译与工程结构

### 环境要求与编译
- JDK 17+ / Android SDK（API 35）/ Gradle 8.11+

```bash
# 编译 Debug APK & 运行全部单元测试
gradle assembleDebug testDebugUnitTest
# 产物位置：app/build/outputs/apk/debug/app-debug.apk

# macOS 重签 iPhone 快捷指令（更换局域网 IP 时使用）
python3 scripts/generate_shortcuts.py 192.168.124.42
```

### 目录结构

```text
├── docs/images/                  # README 展示图（家居场景、横竖双屏、AI画境工坊、设计规范、手机 Web 界面）
├── scripts/
│   ├── enable_screensaver_adb.sh # 海信大白 X8 Pro 一键启用系统默认屏保脚本
│   └── generate_shortcuts.py     # macOS 官方签发 iPhone 快捷指令脚本
└── app/src/main/
    ├── assets/
    │   ├── shortcuts/            # 官方签名 iOS 快捷指令（IP 直连版 + xiangce.local 版）
    │   └── web/                  # 离线水漾蓝手机端 Web SPA + AI 画境工坊 + 离线字体
    ├── java/com/guimi/photoframe/
    │   ├── MainActivity.kt       # 主入口 Activity
    │   ├── ai/                   # 阿里云百炼 AIGC 引擎（艺术变画、魔法微动、万相 2.7 首尾帧、诗意配文、每日焕新）
    │   ├── analytics/            # 阿里云 ARMS RUM 接入、持久唯一 device_id 与全链路行为打点
    │   ├── dream/                # Android 原生系统待机屏保 PhotoFrameDreamService
    │   ├── ui/                   # 共享 4K 画廊渲染引擎、侧滑抽屉与横竖双图调度器
    │   ├── data/                 # 媒体库、EXIF 方向/拍摄时间解析、AI 元数据、收藏配文与设置流
    │   ├── server/               # 内置 HTTP 服务（传图、下载、流式 ZIP、AI 接口）、mDNS、AirPrint IPP
    │   ├── service/              # 前台常驻服务与开机自启广播（含重启屏保守护）
    │   └── util/                 # 系统屏保读写助手、局域网 IP 发现与二维码生成
    └── res/                      # 85/10/5 配色体系、Plus Jakarta Sans & Cormorant 字体、定制图标与矢量图
```
