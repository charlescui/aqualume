# 水漾时光 · 闺蜜机家庭电子相册（GuimiPhotoFrame）

专为可横可竖大屏安卓闺蜜机（实机深度适配 **海信大白闺蜜机 X8 Pro / `Hisense 32X8N-PRO`** 4K 屏 `2160×3840`）打造的**家庭电子相册与系统待机默认屏保**。以 **潘通流行色「水漾蓝」PANTONE 14-4812 TCX（`#85CED1`）** 为核心视觉体系，提供多模式画廊轮播、横竖屏自适应双图拼贴，以及 **iPhone 零第三方客户端三合一隔空传图** 能力。

---

## 直接下载安装 APK

无需自行编译，直接在 GitHub Releases 页面下载最新版安装包：

- **最新版安装包下载**：[GuimiPhotoFrame-v1.0.0.apk（GitHub Releases）](https://github.com/charlescui/guimi-photo-frame/releases/latest/download/GuimiPhotoFrame-v1.0.0.apk)
- **全部历史版本**：[GitHub Releases 列表](https://github.com/charlescui/guimi-photo-frame/releases)

---

## 核心亮点

### 1. 多种轮播展示方式与转场美学
- **5 种展示风格**：
  - **智能双图拼贴（默认）**：横屏遇竖拍照片自动**左右双竖图并排拼贴**，竖屏遇横拍照片自动**上下双横图叠排拼贴**；单张不匹配时采用 GPU 高斯模糊氛围底衬居中完整展示。
  - **画廊卡纸装裱**：博物馆级留白卡纸相框 + 拍摄日期与回忆配文标注。
  - **拍立得时光卡**：轻斜拍立得质感卡片浮于氛围背景，呈现温馨家庭回忆配文。
  - **模糊氛围原图**：100% 完整原图不裁切 + 同图 GPU 模糊底衬。
  - **全屏沉浸裁切**：4K 无边满屏铺满展示。
- **5 种转场动效**：随机灵动转场 / 柔和淡入淡出 / 电影推镜滑动 / 微距缩放浮现 / 景深卡片叠进，搭配 Ken Burns 轻柔动态推拉。
- **照片 + 短视频一体轮播**：支持 JPG / PNG / WebP / HEIC（自动 EXIF 方向校正与真实拍摄时间提取）/ GIF，以及 iPhone 拍摄的 MOV / MP4 短视频（Media3 ExoPlayer 硬件解码，默认静音可一键开声）。

### 2. 专为家庭场景打磨的交互与护眼
- **横竖屏无缝自适应**：随闺蜜机物理旋转实时重排双图、画廊卡纸及欢迎页（横屏双栏宽屏 / 竖屏居中排版），零闪烁、不中断后台收图服务。
- **直觉屏幕手势**：左右滑动切换上一张/下一张、双击屏幕点赞水漾蓝爱心收藏、单击呼出/隐藏悬浮毛玻璃控制栏（呼出时自动淡出底角时钟与二维码避免重叠）。
- **家庭精选 & 回忆配文**：支持手机端或大屏标星收藏，可一键切换「仅看精选收藏」；支持给每张或整批照片写一句温馨配文。
- **夜间护眼定时时钟**：默认 `23:00 - 07:00` 自动调暗屏幕进入极简水漾蓝时钟待机界面，轻触随时唤醒（也可手动一键切换）。
- **后台常驻服务 + 开机自启**：核心收图服务运行在前台服务中并监听 `BOOT_COMPLETED`，切到其他 App 或重启设备后仍可后台无感收图。

### 3. iPhone 零客户端「三合一」隔空传图
无需在 iPhone 上安装任何 App（同一局域网 Wi-Fi 即可）：
1. **扫码局域网网页直传 + 远程遥控**：iPhone 相机扫大屏二维码打开 `http://<设备IP>:8080` 或固定域名 `http://xiangce.local:8080`（内置 RFC 6762 mDNS 自动解析），支持 3 通道并发批量传原图与短视频、自动重试、管理相册、编辑配文与远程遥控；Safari 点「分享 → 添加到主屏幕」即可生成水漾蓝桌面快捷入口。
2. **iPhone 原生「快捷指令」进系统分享菜单**：网页内置已由 macOS `shortcuts sign --mode anyone` 官方签名的 `.shortcut` 文件；导入一次后，在 iPhone「照片」选图 → **分享** → **传到闺蜜机相册**，原图无损直达并立刻上墙。
3. **AirPrint 隔空打印零配置直传**：内置 mDNS（`_ipp._tcp` + `_universal._sub._ipp._tcp`）与 IPP/2.0 接收服务（端口 `8631`），支持 `image/jpeg`、Apple UNIRAST（`image/urf`）与 `application/pdf` 多页解码及智能去白边；亲友连上家里 Wi-Fi 后，直接在 iPhone「照片 → 分享 → 打印 → 闺蜜机相册」即可零配置传图。

---

## 海信大白 X8 Pro 闺蜜机「系统相册 / 默认待机屏保」模式详解

这是本项目的核心落地能力之一：把「水漾时光」直接接管为海信大白 X8 Pro 的**系统默认待机屏保（替代原厂系统相册屏保）**，平时自由看剧、刷微信，一旦闲置无操作满设定时间就自动变身 4K 家庭电子相册。

### 1. 海信大白 X8 Pro 的底层机制与实机参数
在海信大白 X8 Pro（`Hisense 32X8N-PRO`，MT8195，Android 13）上实测确认：
- **底层框架**：海信自带的「系统相册 / 艺术画廊」待机屏保（`com.juos.frametvalbum/.screensaver.AlbumDreamService`）采用的就是 **Android 标准原生 `DreamService`（互动屏保）框架**。
- **硬件与电源策略对电子相册极友好**：
  - `mDreamsSupportedConfig = true`：系统原生启用 DreamService 屏保机制。
  - `mDreamsEnabledOnBatteryConfig = true`（电量阈值 `15%`）：**拔掉电源使用内置滚轮电池待机时，同样会自动进入相册屏保**。
  - `sleep_timeout = -1`：进入屏保后**不会再次自动熄屏**，会持续展示相册直到用户操作或按物理电源键熄屏。
- **看视频 / 通话绝不打断**：因为走的是 Android 原生 `PowerManager` + `DreamService` 机制（而非第三方定时弹窗），任何前台看视频、投屏、视频通话等持有 `FLAG_KEEP_SCREEN_ON` 常亮锁的应用都**不会被误打断**；只有真正停留在桌面或普通静止页面无操作满设定时间后才会触发屏保。
- **唯一限制与突破方式**：海信系统「设置」UI 中隐藏了第三方 `DreamService` 选择入口。因为设备归自己所有，无需 Root，仅需首次通过 ADB 写入系统 `Settings.Secure` 并授权设置权限即可永久生效（开机自启服务内置了重启守护逻辑，防止系统相册覆写默认配置）。

### 2. 一键启用「系统相册 / 默认待机屏保」模式（无需 Root）

安装 APK 后，在电脑上连接无线 ADB 并执行仓库内置脚本（默认待机时间 **3 分钟**）：

```bash
# 1. 下载并安装 APK
adb connect 192.168.124.42:5555
adb -s 192.168.124.42:5555 install -r GuimiPhotoFrame-v1.0.0.apk

# 2. 一键启用为系统默认待机屏保（参数 3 表示无操作 3 分钟进入，可自行改数字）
bash scripts/enable_screensaver_adb.sh 192.168.124.42:5555 3
```

脚本内部执行的标准 ADB 命令如下（供手动执行或参考）：

```bash
# 授予 App 修改待机时长与屏保开关的权限（授权后可在手机网页/大屏自由调整，无需再连电脑）
adb shell pm grant com.guimi.photoframe android.permission.WRITE_SECURE_SETTINGS
adb shell appops set com.guimi.photoframe WRITE_SETTINGS allow

# 加入 Doze 省电白名单，保证后台收图与屏保永不被系统清理
adb shell dumpsys deviceidle whitelist +com.guimi.photoframe

# 将系统默认待机屏保切换为「水漾时光」并设为 3 分钟（180000 ms）无操作自动触发
adb shell settings put secure screensaver_components com.guimi.photoframe/com.guimi.photoframe.dream.PhotoFrameDreamService
adb shell settings put secure screensaver_activate_on_sleep 1
adb shell settings put secure screensaver_activate_on_dock 1
adb shell settings put secure screensaver_enabled 1
adb shell settings put system screen_off_timeout 180000
```

### 3. 日常使用与交互说明
- **屏保内可直接互动**：进入屏保后可**左右滑动切图、双击点赞收藏、单击呼出毛玻璃控制栏**；点右上角「**回到桌面**」、底部栏「**退出屏保**」或按系统**返回键/手势**即可立刻退回刚才的应用或桌面。
- **随时自由修改超时时间**：打开手机网页 `http://<设备IP>:8080` → **遥控与设置** → **系统待机默认屏保**（或直接轻触闺蜜机大屏「设置」），可随时开关屏保或修改待机触发时间（1 / 2 / 3 / 5 / 10 / 15 / 30 / 60 分钟）。
- **随时恢复海信原厂「系统相册」屏保**（如需还原）：
  ```bash
  adb shell settings put secure screensaver_components com.juos.frametvalbum/com.juos.frametvalbum.screensaver.AlbumDreamService
  ```

---

## 视觉设计规范（Pantone 水漾蓝）

| Token | 色值 | 用途 |
|---|---|---|
| 水漾蓝主色（PANTONE 14-4812 TCX） | `#85CED1` | 核心强调色、应用图标、水漾蓝选中态、夜间时钟 |
| 冰透浅水蓝 | `#B5E6E8` | 高亮文字、动效光晕、进度条渐变 |
| 深海曜石底 | `#071316` | 4K 画廊暗色画布、夜间待机底色 |
| 雾面海玻璃 | `#D10B1E24` | 悬浮毛玻璃控制栏、欢迎卡片、通知横幅 |

---

## 源码编译与开发

### 环境要求
- JDK 17+ / Android SDK（API 35）/ Gradle 8.11+

### 编译命令
```bash
gradle assembleDebug
# 产物位置：app/build/outputs/apk/debug/app-debug.apk
```

### 重新签发 iPhone 快捷指令（如更换局域网 IP）
在 macOS 上运行：
```bash
python3 scripts/generate_shortcuts.py 192.168.124.42
```

---

## 目录结构

```text
app/src/main/
├── assets/
│   ├── shortcuts/      # 官方签名 iOS 快捷指令（IP 版 + xiangce.local 版）
│   └── web/            # 离线水漾蓝手机端 Web 管理与传图 SPA + PWA 图标
├── java/com/guimi/photoframe/
│   ├── MainActivity.kt # 主入口 Activity
│   ├── dream/          # Android 原生系统待机屏保 PhotoFrameDreamService
│   ├── ui/             # 共享 4K 自适应渲染引擎与横竖双图轮播调度器
│   ├── data/           # 媒体库、EXIF/缩略图、收藏与配文、设置状态流
│   ├── server/         # 内置 HTTP 服务器、mDNS 广播、AirPrint IPP + URF/PDF 解码器
│   ├── service/        # 前台常驻服务与开机自启广播（含重启屏保守护）
│   └── util/           # 系统屏保配置助手、局域网 IP 发现与二维码生成
└── res/                # 潘通水漾蓝色彩体系、定制图标、光影底图与全套矢量图标
scripts/
├── enable_screensaver_adb.sh # 海信大白 X8 Pro 一键启用系统默认屏保脚本
└── generate_shortcuts.py     # macOS 重签 iPhone 快捷指令脚本
```
