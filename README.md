# 随听

一个简洁的 Android 本地 MP3 播放器，专为有声书、播客与长音频连续收听设计，支持按文件名排序播放、每个文件夹独立记忆播放进度、倍速与音量增益调节。

## 界面预览

<img src="docs/screenshot_main.png" alt="随听 v2.0.0 主界面" width="320" />

## 下载安装

前往 [Releases](https://github.com/fengerzh/mp3_player/releases/latest) 下载最新的 APK 文件（当前版本 `v2.0.0`），直接安装到 Android 15+ 设备即可使用。

## 功能

- **文件夹管理**：选择本地文件夹后自动列出所有 MP3 文件并按文件名排序，内置「最近播放」快速切换历史文件夹
- **连续播放模式**：支持 **顺序连播 / 单曲循环 / 播完暂停** 一键切换并持久化保存
- **长音频播控**：播放/暂停、上一曲/下一曲、**快退 15 秒 / 快进 30 秒**、拖动进度条跳转、实时显示已播/总时长
- **倍速播放**：`1× / 1.25× / 1.5× / 2× / 3×` 分段快速切换（全局记忆）
- **音量增益**：支持 **`-10 dB ~ +24 dB`**（步进 `2 dB`）音频本身增益调节，点击数值一键归零；超过 `+6 dB` 显示高增益安全提示，到达上下限自动置灰
- **播放列表**：显示曲目总数与总时长、当前曲目播放/暂停状态徽章、支持最多 2 行长文件名显示及「定位当前」快捷滚动
- **断点续播**：播放中每 5 秒同步写盘（`commit()`），暂停/停止/切文件夹时立即保存，重启手机后自动恢复上次位置
- **后台与硬件联动**：前台服务 + 锁屏/通知栏 `MediaSession` 控制，蓝牙/耳机断开自动暂停

## 权限

- `MANAGE_EXTERNAL_STORAGE` — 所有文件访问权限，只需授权一次，无需每次选文件夹弹确认框
- `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_MEDIA_PLAYBACK` — 后台播放服务

## 技术栈

- Kotlin, Android SDK 35 (Android 15)
- MediaPlayer + LoudnessEnhancer + Foreground Service + MediaSessionCompat
- SharedPreferences（`commit()` 同步写盘，保证进度不丢失）
- RecyclerView 曲目列表 + 内置目录浏览器（不依赖 SAF OpenDocumentTree）

## 项目结构

```
app/src/main/java/com/buzz/mp3player/
├── App.kt              — Application，初始化 PlaybackStore
├── MainActivity.kt     — 主界面、播控、文件夹选择、倍速/增益/模式切换
├── PlaybackService.kt  — 前台服务、MediaPlayer 生命周期、音效增益与断开监听
├── PlaybackStore.kt    — SharedPreferences 持久化存储（按文件夹独立保存）
└── TrackAdapter.kt     — RecyclerView 曲目列表适配器（含播放/暂停态指示）
```

## 构建 & 安装

```bash
# 构建 Debug APK（可直接安装）
./gradlew assembleDebug

# 安装到设备
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

首次打开会请求「所有文件访问」权限，授权后点击底部「选择本地文件夹」浏览目录，选择包含 MP3 文件的文件夹即可开始播放。
