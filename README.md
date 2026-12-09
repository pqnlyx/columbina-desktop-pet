<div align="center">
  <img src="assets/icon.png" alt="Columbina Icon" width="112" />
  <h1>☾ 哥伦比娅桌面宠物 · Columbina Desktop Pet v1.0 ✧</h1>
  <p>基于 PyQt6 + 24 FPS VP9 透明视频渲染的轻盈桌面陪伴应用</p>
</div>

> **⚠️ 二创版权声明（必读）**  
> 本项目为《原神》角色「哥伦比娅（少女）」的**非官方粉丝二创开源项目**，角色形象与相关知识产权归属 **米哈游 / HoYoverse**。  
> 本项目**完全免费、开源**，仅限个人桌面欣赏与学习交流，**严禁任何形式的商用、付费分发或二次倒卖**。

---

## ✨ 实机演示

<!-- 将录制好的 GIF 放到 assets/demo.gif 后取消下方注释即可展示 -->
<!-- <p align="center"><img src="assets/demo.gif" alt="Columbina Desktop Pet Demo" width="560" /></p> -->
> *（预留实机展示 GIF 占位：`assets/demo.gif`）*

---

## 🌙 核心功能

- **17 段 24 FPS 透明视频动画**：覆盖待机漂浮、轻盈摇曳、开心歪头、闭眼哼歌、优雅行礼、挥手打招呼、月灵互动、悬空晃脚、打盹点头、弯月三段式入睡/醒来、左右失重轻跑。
- **6 方向失重漫步**：60 FPS 平滑位移配合 `0.5x` 舒缓步频（`68 px/s`），支持屏幕内自由漫步。
- **2 秒左右贴边斜探头收纳**：将角色停放到左/右屏边 `2.0s` 后平滑旋转 `±45°` 藏入屏边探头，鼠标悬停轻轻探出，移开自动缩回；四边手动拖拽严格 0% 嵌入。
- **Q 弹物理与碰撞反弹**：支持即时连点 Q 弹按压脉冲，以及可切换的「弹力球碰撞反弹」与「零阻尼直拖」双模式。
- **哥伦比娅主题悬浮控制面板**：月光瓷白半透明圆角卡片、双列动作胶囊网格、9 项定制拨动开关、行内缩放档位与系统托盘同色系菜单。
- **随机语句气泡（支持热重载）**：同级 `quotes.txt` 一行一句自定义，修改保存即刻生效；气泡实时跟随角色移动并自动防出屏。
- **轻柔点击音效**：内置 `assets/sounds/click.wav` 水滴铃音（支持自行替换 `.wav`），低延迟并发播放。
- **全屏游戏自动退让**：检测到同屏独占全屏或无边框全屏游戏/视频时自动无闪烁降层退让，退出全屏立即恢复置顶。
- **全局鼠标穿透 & 开机自启动**：支持防误触鼠标穿透（托盘右键一键关闭）与 Windows 注册表无黑框开机自启，内置单实例互斥锁。

---

## 📦 下载与使用

### 1. 绿色便携版（Portable `.zip`）
1. 下载 `ColumbinaPet_v1.0_Windows_Portable.zip` 并解压到任意文件夹；
2. 双击 `ColumbinaPet.exe` 即可运行，无命令行黑框；
3. 如需移动或卸载，直接删除整个文件夹即可。

### 2. 安装版（Setup `.exe`）
1. 运行 `ColumbinaPet_v1.0_Windows_Setup.exe`，默认安装至 `%LOCALAPPDATA%\Programs\ColumbinaPet`（无需管理员权限弹窗）；
2. 支持自动创建桌面快捷方式与开始菜单卸载入口。

> **关于未签名 `.exe` 杀软/SmartScreen 提示说明**  
> 本开源项目未购买商业代码签名证书，首次运行 Windows Defender / SmartScreen 或部分杀软可能会弹出“未知发布者”拦截提示，选择“仍要运行”或添加信任即可；你也可以随时通过下方源码方式自行本地打包验证。

---

## 🎨 自定义语录与音效

- **自定义语录**：点击控制面板底部「编辑语录」或直接用记事本打开程序同级目录的 `quotes.txt`（UTF-8 编码），**一行一句**（空行与 `#` 开头行会被忽略），保存后**无需重启**，下次冒泡自动生效。
- **自定义点击音效**：将你喜欢的短音频（`.wav` 格式）覆盖替换 `assets/sounds/click.wav` 即可。
- **进阶参数**：所有动画权重、缩放尺寸、漫步速度、弹性系数等均可在同级 `config.json` 中自由调整。

---

## 🛠️ 源码运行与打包

```bash
# 1. 安装依赖
pip install -r requirements.txt

# 2. 源码运行
python pet.py

# 3. 打包 Windows 绿色版（PyInstaller --onedir）
pyinstaller --onedir --windowed --noconfirm --icon=assets/icon.ico --name=ColumbinaPet --collect-all av --hidden-import=PyQt6.QtMultimedia pet.py
```

如需编译安装版 `Setup.exe`，安装 [Inno Setup 6](https://jrsoftware.org/isinfo.php)（可通过 `winget install JRSoftware.InnoSetup` 安装）后编译 `installer/columbina_setup.iss`。

---

## 📄 开源协议

源代码部分采用 [MIT License](LICENSE) 开源。
