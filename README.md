<div align="center">
  <img src="assets/icon.png" alt="Columbina Icon" width="112" />
  <h1>☾ 哥伦比娅桌面宠物 · Columbina Desktop Pet v2.0.0 ✧</h1>
  <p>Windows（PyQt6 + VP9 透明视频）& Android 原生（Kotlin + Jetpack Compose + Animated WebP）双平台桌面陪伴应用</p>
</div>

> **⚠️ 二创版权声明（必读）**  
> 本项目为《原神》角色「哥伦比娅（少女）」的**非官方粉丝二创开源项目**，角色形象与相关知识产权归属 **米哈游 / HoYoverse**。  
> 本项目**完全免费、开源**，仅限个人桌面欣赏与学习交流，**严禁任何形式的商用、付费分发或二次倒卖**。

---

## ✨ 实机演示

<p align="center"><img src="assets/demo.gif" alt="Columbina Desktop Pet Demo" width="600" /></p>

---

## 🚀 v2.0.0 跨平台更新亮点

- **正式支持 Android 原生版（Android 9+ / API 28+）：** 全新 Kotlin + Jetpack Compose + 原生 `AnimatedImageDrawable` 硬解架构，轻盈省电。
- **PC 端外层羽翼边框与黑边修复：** 彻底消除透明弹窗阴影黑边，控制面板升级为外层羽翼、弯月与蕾丝透出轮廓。
- **PC 端哥伦比娅主题安装/卸载向导：** 全新定制月光粉紫向导配图与安装/卸载界面换肤。
- **双端非强制版本更新检查：** 基于 GitHub Releases API 异步检测最新版本，支持自主选择下载更新，绝不打断日常陪伴。

---

## 📱 Android 原生端功能（v2.0.0）

- **480×448 高清透明动图：** 17 段动作统一裁切对齐、原生硬解流畅播放，切换动作零跳变。
- **完整状态机与移动端省电：**
  - 支持 6 向自由漫步（含站姿起手转身、匀速巡游与停步回正）、自动月灵互动、三段式弯月睡眠、拖拽悬空与甩出边缘反弹。
  - 左右贴边 2 秒斜探头收纳（含全面屏返回手势防误触），息屏自动彻底休眠，支持横屏自动退让与横屏半透明独立开关。
  - 提供系统下拉快捷设置磁贴（一键显隐）与常驻通知栏 3 项快捷按钮。
- **3 Tab 月光控制面板 + 启动页：**
  - 淡丁香雾白印象启动页（SplashScreen）丝滑过渡。
  - **「陪伴」**：自动折叠权限引导 + 桌宠主控 + **一键添加桌面小窝** + 11 项完整语义动作面板。
  - **「定制」**：缩放、贴边收纳深度、透明度、音量滑块及 9 项行为开关（实时生效）。
  - **「更多」**：自定义台词增删改（UTF-8）与版本更新检查。
- **全透明羽翼弯月桌面小窝（AppWidget）：**
  - 支持 `2×2` 与 `4×2` 尺寸，透明透出桌面壁纸，支持出游/归巢双向联动、点击立绘换姿刷台词、深夜（23:00–06:00）与低电量（< 20%）自动变身。

---

## 🌙 PC 端核心功能（Windows）

- **17 段 24 FPS 透明视频动画：** 待机漂浮、轻盈摇曳、开心歪头、闭眼哼歌、优雅行礼、挥手打招呼、月灵互动、悬空晃脚、打盹点头、弯月三段式入睡/醒来、左右轻跑。
- **6 方向失重漫步与 2 秒贴边斜探头：** 60 FPS 平滑位移、贴边 `±45°` 斜探头收纳与悬停探出。
- **Q 弹物理与碰撞反弹：** 支持连点 Q 弹脉冲及自由甩出边缘反弹。
- **外层羽翼月光控制面板：** 珍珠月白内卡搭配 `menu_frame_columbina.png` 羽翼蕾丝外框、11 项动作胶囊、9 项定制开关、缩放档位及更新检查入口。
- **热重载语录、点击音效、全屏退让与鼠标穿透：** 支持同级 `quotes.txt` 热重载、自定义 `.wav` 音效、全屏游戏退让与开机自启动。

---

## 📦 下载与使用

前往 [GitHub Releases](https://github.com/pqnlyx/columbina-desktop-pet/releases) 下载对应平台安装包：

### 1. Windows 安装版（Setup `.exe`）
1. 下载并运行 `ColumbinaPet_v2.0_Windows_Setup.exe`，默认安装至 `%LOCALAPPDATA%\Programs\ColumbinaPet`（无需管理员权限弹窗）；
2. 支持桌面快捷方式与开始菜单卸载入口。

### 2. Windows 绿色便携版（Portable `.zip`）
1. 下载 `ColumbinaPet_v2.0_Windows_Portable.zip` 并解压到任意文件夹；
2. 双击 `ColumbinaPet.exe` 即可运行，无命令行黑框。

### 3. Android 安装包（`.apk`）
1. 下载 `ColumbinaPet_v2.0_Android.apk` 安装到 Android 9.0 及以上手机/平板；
2. 打开后按引导授予悬浮窗与通知栏权限，点击「唤醒哥伦比娅到桌面」，也可点击「一键添加桌面小窝」固定到桌面。

> **关于未签名安装包提示说明**  
> 本开源项目未购买商业代码签名证书，Windows SmartScreen 或手机安全提示“未知发布者/未备案”时，选择允许/继续安装即可；你也可以通过下方源码方式自行本地编译打包。

---

## 🎨 自定义语录与音效（PC 端）

- **自定义语录：** 点击控制面板底部「编辑语录」或编辑同级目录 `quotes.txt`（UTF-8 编码，一行一句），保存后无需重启即可生效。
- **自定义音效：** 将 `.wav` 短音频覆盖替换 `assets/sounds/click.wav` 即可。
- **进阶参数：** 可在 `config.json` 中调整动画权重、缩放尺寸、漫步速度与弹性系数。

---

## 🛠️ 源码运行与打包

### PC 端（Windows）
```bash
pip install -r requirements.txt
python pet.py

# PyInstaller 打包便携版
pyinstaller --noconfirm ColumbinaPet.spec
```
使用 [Inno Setup 6](https://jrsoftware.org/isinfo.php) 编译 `installer/columbina_setup.iss` 可产出安装版 `Setup.exe`。

### Android 端
```bash
# （可选）重新转码 PC 素材到 Android 资源目录
python scripts/convert_assets_android.py --src assets/videos --out android/app/src/main

# 运行单测与打包 APK
cd android
./gradlew testDebugUnitTest assembleDebug assembleRelease
```

---

## 📄 开源协议

源代码部分采用 [MIT License](LICENSE) 开源。
