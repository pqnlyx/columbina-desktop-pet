"""Columbina (哥伦比娅) PyQt6 Desktop Pet — 24 FPS VP9 Alpha + Spirit & 6-Dir Roaming."""

from __future__ import annotations

from collections import deque
import ctypes
import ctypes.wintypes
import json
import math
import os
import random
import sys
import threading
import time
import winreg
import winsound
from pathlib import Path

import av
import numpy as np
from PyQt6.QtCore import QPoint, QPointF, QRect, QRectF, QSize, Qt, QTimer, QUrl, pyqtSignal
from PyQt6.QtGui import (
    QAction,
    QActionGroup,
    QColor,
    QCursor,
    QDesktopServices,
    QFont,
    QFontMetrics,
    QGuiApplication,
    QIcon,
    QImage,
    QKeyEvent,
    QLinearGradient,
    QMouseEvent,
    QPainter,
    QPainterPath,
    QPen,
    QPixmap,
    QTransform,
    qAlpha,
)
from PyQt6.QtWidgets import (
    QAbstractButton,
    QApplication,
    QDialog,
    QFrame,
    QGraphicsDropShadowEffect,
    QGridLayout,
    QHBoxLayout,
    QLabel,
    QMenu,
    QPushButton,
    QSystemTrayIcon,
    QTextEdit,
    QVBoxLayout,
    QWidget,
)

from version_check import APP_VERSION, ReleaseInfo, fetch_latest_release, is_newer_version

try:
    from PyQt6.QtMultimedia import QSoundEffect

    HAS_QT_MULTIMEDIA = True
except ImportError:
    QSoundEffect = None
    HAS_QT_MULTIMEDIA = False


def _resolve_app_and_resource_dirs() -> tuple[Path, Path]:
    if getattr(sys, "frozen", False):
        app_dir = Path(sys.executable).resolve().parent
        res_dir = Path(getattr(sys, "_MEIPASS", app_dir)).resolve()
        return app_dir, res_dir
    src_dir = Path(__file__).resolve().parent
    return src_dir, src_dir


APP_DIR, RESOURCE_DIR = _resolve_app_and_resource_dirs()
BASE_DIR = APP_DIR
VIDEOS_DIR = (
    APP_DIR / "assets" / "videos"
    if (APP_DIR / "assets" / "videos").exists()
    else RESOURCE_DIR / "assets" / "videos"
)
CONFIG_PATH = APP_DIR / "config.json"
QUOTES_PATH = APP_DIR / "quotes.txt"

AUTOSTART_REG_PATH = r"Software\Microsoft\Windows\CurrentVersion\Run"
AUTOSTART_REG_NAME = "ColumbinaDesktopPet"

DEFAULT_QUOTES = (
    "月光落在指尖的时候，世界好像也安静下来了呢。",
    "哼着只有夜风听得见的歌，时间就会走得慢一点吧。",
    "你今天也在忙吗？偶尔也要像这样轻轻漂浮一会儿哦。",
    "闭上眼睛的话，就能听见月灵在耳边细语的声音……",
    "这里的空气很温柔，就像微凉的晚风一样。",
    "如果累了的话，就靠在月影里稍微打个盹吧。",
    "每一步都要轻悄悄的，才不会惊扰到沉睡的梦境。",
    "你伸手碰过来的时候，感觉像是接住了一片落雪。",
    "不用急着赶路，云朵和月亮都会慢慢陪着你的。",
    "夜色越深，月光反而会越清澈哦。",
    "真奇怪呢，心情像水面一样泛起了轻轻的涟漪。",
    "再靠近一点的话，说不定能听清我刚才哼的旋律呢。",
)


def resolve_click_sound_path() -> Path:
    ext = APP_DIR / "assets" / "sounds" / "click.wav"
    if ext.exists():
        return ext
    return RESOURCE_DIR / "assets" / "sounds" / "click.wav"


def resolve_icon_path() -> Path:
    ext = APP_DIR / "assets" / "icon.ico"
    if ext.exists():
        return ext
    return RESOURCE_DIR / "assets" / "icon.ico"


def resolve_menu_frame_path() -> Path:
    ext = APP_DIR / "assets" / "menu_frame_columbina.png"
    if ext.exists():
        return ext
    return RESOURCE_DIR / "assets" / "menu_frame_columbina.png"


def acquire_single_instance_mutex(name: str = "Local\\ColumbinaDesktopPet_SingleInstance") -> int | None:
    """Create a Windows named mutex; return handle if acquired, or None if another instance exists."""
    kernel32 = ctypes.windll.kernel32
    handle = kernel32.CreateMutexW(None, False, name)
    if not handle:
        return None
    if kernel32.GetLastError() == 183:  # ERROR_ALREADY_EXISTS
        kernel32.CloseHandle(handle)
        return None
    return int(handle)


def ensure_quotes_file() -> Path:
    if not QUOTES_PATH.exists():
        header = (
            "# 哥伦比娅语录配置（UTF-8 编码，一行一句，空行与 # 开头行将被忽略）\n"
            "# 保存后无需重启桌宠，下一次气泡弹出时自动热重载生效。\n"
        )
        try:
            QUOTES_PATH.write_text(header + "\n".join(DEFAULT_QUOTES) + "\n", encoding="utf-8")
        except OSError as exc:
            print(f"Warning: failed to create quotes.txt ({exc}).")
    return QUOTES_PATH


def get_autostart_command() -> str:
    if getattr(sys, "frozen", False):
        return f'"{Path(sys.executable).resolve()}"'
    py_dir = Path(sys.executable).resolve().parent
    pythonw = py_dir / "pythonw.exe"
    exe = pythonw if pythonw.exists() else Path(sys.executable).resolve()
    script = os.path.abspath(sys.argv[0]) if sys.argv and sys.argv[0] else str(Path(__file__).resolve())
    return f'"{exe}" "{script}"'


def is_autostart_registered() -> bool:
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, AUTOSTART_REG_PATH, 0, winreg.KEY_READ) as key:
            val, _ = winreg.QueryValueEx(key, AUTOSTART_REG_NAME)
            return bool(str(val).strip())
    except OSError:
        return False


def set_autostart_registered(enabled: bool) -> bool:
    try:
        if enabled:
            with winreg.CreateKeyEx(winreg.HKEY_CURRENT_USER, AUTOSTART_REG_PATH, 0, winreg.KEY_SET_VALUE) as key:
                winreg.SetValueEx(key, AUTOSTART_REG_NAME, 0, winreg.REG_SZ, get_autostart_command())
        else:
            with winreg.OpenKey(winreg.HKEY_CURRENT_USER, AUTOSTART_REG_PATH, 0, winreg.KEY_SET_VALUE) as key:
                try:
                    winreg.DeleteValue(key, AUTOSTART_REG_NAME)
                except FileNotFoundError:
                    pass
        return True
    except OSError as exc:
        print(f"Warning: failed to update auto-start registry ({exc}).")
        return False

ALL_VIDEO_CLIPS = (
    "idle_float",
    "float_sway",
    "happy_tilt",
    "sing_hum",
    "bow_curtsy",
    "wave_hello",
    "held_dangle",
    "doze_nod",
    "sleep_enter",
    "sleep_loop",
    "sleep_wake",
    "spirit_enter",
    "spirit_exit",
    "run_left_enter",
    "run_left_exit",
    "run_right_enter",
    "run_right_exit",
)

OPTIONAL_CLIPS = ("spirit_play", "run_left_loop", "run_right_loop")

MENU_ACTIONS = (
    "idle_float",
    "float_sway",
    "happy_tilt",
    "sing_hum",
    "bow_curtsy",
    "wave_hello",
    "spirit_interact",
    "roam",
    "held_dangle",
    "doze_nod",
    "sleep_loop",
)

ACTION_LABELS = {
    "idle_float": "待机漂浮",
    "float_sway": "轻盈摇曳",
    "happy_tilt": "开心歪头",
    "sing_hum": "闭眼哼歌",
    "bow_curtsy": "优雅行礼",
    "wave_hello": "挥手打招呼",
    "spirit_interact": "与月灵互动",
    "roam": "自由漫步",
    "held_dangle": "悬空晃脚",
    "doze_nod": "打盹点头",
    "sleep_loop": "弯月安睡",
}

SCALE_LABELS = {
    "small": "小",
    "medium": "中",
    "large": "大",
}

DEFAULT_CONFIG = {
    "auto_chain_weights": {
        "idle_float": 40,
        "float_sway": 15,
        "happy_tilt": 15,
        "sing_hum": 12,
        "bow_curtsy": 8,
        "spirit_interact": 5,
        "roam": 15,
    },
    "scale_presets": {"small": 200, "medium": 280, "large": 360},
    "default_scale": "medium",
    "always_on_top": True,
    "auto_chain_enabled": True,
    "roam_enabled": True,
    "roam_speed_px_per_sec": 68.0,
    "roam_vertical_ratio": 0.38,
    "roam_timings": {
        "run_left": {
            "start_move_sec": 1.67,
            "accel_sec": 0.30,
            "stop_move_sec": 2.40,
            "decel_sec": 0.35,
        },
        "run_right": {
            "start_move_sec": 1.04,
            "accel_sec": 0.30,
            "stop_move_sec": 2.45,
            "decel_sec": 0.35,
        },
    },
    "squish_enabled": True,
    "throw_bounce_enabled": True,
    "allow_edge_embed": False,
    "max_edge_embed_ratio": 0.0,
    "edge_dock_enabled": True,
    "dock_delay_sec": 2.0,
    "dock_tilt_deg": 45.0,
    "dock_hover_tilt_deg": 38.0,
    "dock_snap_margin_px": 20,
    "dock_tucked_ratio": 0.70,
    "dock_hover_ratio": 0.50,
    "dock_hover_leave_delay_sec": 0.45,
    "spring_stiffness": 260.0,
    "spring_damping": 14.0,
    "throw_restitution": 0.75,
    "throw_air_drag": 1.35,
    "throw_min_speed": 140.0,
    "throw_max_speed": 900.0,
    "idle_sleep_timeout_sec": 60,
    "double_click_sing_loops": 2,
    "auto_start_enabled": False,
    "speech_enabled": True,
    "click_through_enabled": False,
    "yield_to_fullscreen": True,
    "sound_enabled": True,
    "sound_volume": 0.55,
}

SLEEP_STATES = {"sleep_enter", "sleep_loop", "sleep_wake", "doze_nod"}
CRESCENT_SLEEP_STATES = {"sleep_enter", "sleep_loop"}
SPIRIT_STATES = {"spirit_enter", "spirit_play", "spirit_exit"}
ROAM_LEFT_STATES = {"run_left_enter", "run_left_loop", "run_left_exit"}
ROAM_RIGHT_STATES = {"run_right_enter", "run_right_loop", "run_right_exit"}
ROAM_STATES = ROAM_LEFT_STATES | ROAM_RIGHT_STATES
TRANSITION_CLIPS = {
    "sleep_enter",
    "sleep_wake",
    "spirit_enter",
    "spirit_play",
    "spirit_exit",
    "run_left_enter",
    "run_left_loop",
    "run_left_exit",
    "run_right_enter",
    "run_right_loop",
    "run_right_exit",
}

DRAG_THRESHOLD_PX = 5
ALPHA_HIT_THRESHOLD = 32
ALPHA_HIT_RADIUS_PX = 2
WM_NCHITTEST = 0x0084
HTTRANSPARENT = -1
HWND_TOPMOST = -1
HWND_NOTOPMOST = -2
SWP_NOMOVE = 0x0002
SWP_NOSIZE = 0x0001
SWP_NOACTIVATE = 0x0010
SWP_SHOWWINDOW = 0x0040
MONITOR_DEFAULTTONEAREST = 2
QUNS_BUSY = 2
QUNS_RUNNING_D3D_FULL_SCREEN = 3
DESKTOP_SHELL_CLASSES = {
    "Progman",
    "WorkerW",
    "Shell_TrayWnd",
    "Shell_SecondaryTrayWnd",
    "NotifyIconOverflowWindow",
    "SHELLDLL_DefView",
    "SysListView32",
    "Windows.UI.Core.CoreWindow",
}


class MONITORINFO(ctypes.Structure):
    _fields_ = [
        ("cbSize", ctypes.wintypes.DWORD),
        ("rcMonitor", ctypes.wintypes.RECT),
        ("rcWork", ctypes.wintypes.RECT),
        ("dwFlags", ctypes.wintypes.DWORD),
    ]


def load_config() -> dict:
    """Load config.json merged with defaults."""
    cfg = json.loads(json.dumps(DEFAULT_CONFIG))
    if CONFIG_PATH.exists():
        try:
            user_cfg = json.loads(CONFIG_PATH.read_text(encoding="utf-8"))
            for key in ("auto_chain_weights", "scale_presets", "roam_timings"):
                if isinstance(user_cfg.get(key), dict):
                    if key == "roam_timings":
                        for side in ("run_left", "run_right"):
                            if isinstance(user_cfg[key].get(side), dict):
                                cfg[key][side].update(user_cfg[key][side])
                    else:
                        cfg[key].update(user_cfg[key])
            for key in (
                "default_scale",
                "always_on_top",
                "auto_chain_enabled",
                "roam_enabled",
                "roam_speed_px_per_sec",
                "roam_vertical_ratio",
                "squish_enabled",
                "throw_bounce_enabled",
                "allow_edge_embed",
                "max_edge_embed_ratio",
                "edge_dock_enabled",
                "dock_delay_sec",
                "dock_tilt_deg",
                "dock_hover_tilt_deg",
                "dock_snap_margin_px",
                "dock_tucked_ratio",
                "dock_hover_ratio",
                "dock_hover_leave_delay_sec",
                "spring_stiffness",
                "spring_damping",
                "throw_restitution",
                "throw_air_drag",
                "throw_min_speed",
                "throw_max_speed",
                "idle_sleep_timeout_sec",
                "double_click_sing_loops",
                "auto_start_enabled",
                "speech_enabled",
                "click_through_enabled",
                "yield_to_fullscreen",
                "sound_enabled",
                "sound_volume",
            ):
                if key in user_cfg:
                    cfg[key] = user_cfg[key]
        except (OSError, json.JSONDecodeError) as exc:
            print(f"Warning: failed to read config.json ({exc}); using defaults.")
    return cfg


def save_config(cfg: dict) -> None:
    """Persist updated configuration to config.json."""
    try:
        CONFIG_PATH.write_text(json.dumps(cfg, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    except OSError as exc:
        print(f"Warning: failed to save config.json ({exc}).")


def compute_entity_insets(qimg: QImage, alpha_thresh: int = ALPHA_HIT_THRESHOLD) -> tuple[float, float, float, float]:
    """Measure normalized (left, right, top, bottom) transparent inset ratios of the main entity."""
    w, h = qimg.width(), qimg.height()
    ptr = qimg.bits()
    ptr.setsize(h * qimg.bytesPerLine())
    arr = np.frombuffer(ptr, dtype=np.uint8).reshape((h, qimg.bytesPerLine() // 4, 4))[:, :w, :]
    ys, xs = np.where(arr[:, :, 3] >= alpha_thresh)
    if len(xs) == 0:
        return 0.0, 0.0, 0.0, 0.0
    il = float(xs.min()) / w
    ir = float(w - 1 - xs.max()) / w
    it = float(ys.min()) / h
    ib = float(h - 1 - ys.max()) / h
    return il, ir, it, ib
def create_vp9_alpha_decoder() -> av.CodecContext:
    """Explicitly create a libvpx-vp9 decoder so yuva420p alpha channel is preserved."""
    codec = av.Codec("libvpx-vp9", "r")
    ctx = av.CodecContext.create(codec)
    ctx.open()
    return ctx


def inspect_video_meta(video_path: Path) -> tuple[int, int, float, float, QImage]:
    """Decode first frame via libvpx-vp9, verify RGBA alpha corners, and estimate duration."""
    container = av.open(str(video_path.resolve()))
    stream = container.streams.video[0]
    fps = float(stream.average_rate) if stream.average_rate else 24.0
    if stream.duration and stream.time_base:
        duration_sec = float(stream.duration * stream.time_base)
    elif container.duration:
        duration_sec = float(container.duration) / 1_000_000.0
    else:
        duration_sec = 3.9

    ctx = create_vp9_alpha_decoder()
    try:
        for pkt in container.demux(stream):
            if pkt.dts is None:
                continue
            for frame in ctx.decode(pkt):
                arr = frame.to_ndarray(format="rgba")
                h, w, c = arr.shape
                assert c == 4 and w > 0 and h > 0, f"Invalid RGBA shape {arr.shape} in {video_path.name}"
                corners = (int(arr[0, 0, 3]), int(arr[0, -1, 3]), int(arr[-1, 0, 3]), int(arr[-1, -1, 3]))
                assert all(a <= 16 for a in corners), (
                    f"Alpha check failed for {video_path.name}: corners={corners}, pix_fmt={frame.format.name}"
                )
                qimg = QImage(arr.data, w, h, w * 4, QImage.Format.Format_RGBA8888).copy()
                return w, h, fps, max(duration_sec, 0.5), qimg
    finally:
        container.close()
    raise RuntimeError(f"No video frames decoded from {video_path}")


class VideoPlaybackWorker:
    """Background thread decoding VP9 Alpha frames at native FPS without blocking UI."""

    def __init__(self, on_frame, on_clip_finished) -> None:
        self._on_frame = on_frame
        self._on_clip_finished = on_clip_finished
        self._lock = threading.Lock()
        self._wake = threading.Event()
        self._stop = False
        self._generation = 0
        self._target_path: Path | None = None
        self._loop = True
        self._thread = threading.Thread(target=self._run, name="VP9AlphaDecoder", daemon=True)
        self._thread.start()

    def play(self, path: Path, loop: bool) -> int:
        with self._lock:
            self._generation += 1
            self._target_path = path
            self._loop = loop
            gen = self._generation
        self._wake.set()
        return gen

    def stop(self) -> None:
        with self._lock:
            self._stop = True
            self._generation += 1
        self._wake.set()
        self._thread.join(timeout=1.5)

    def _run(self) -> None:
        while True:
            self._wake.wait()
            self._wake.clear()

            with self._lock:
                if self._stop:
                    return
                path = self._target_path
                loop = self._loop
                gen = self._generation

            if path is None:
                continue

            self._stream_clip(path, loop, gen)

    def _stream_clip(self, path: Path, loop: bool, gen: int) -> None:
        while True:
            with self._lock:
                if self._stop or gen != self._generation:
                    return

            container = av.open(str(path))
            stream = container.streams.video[0]
            fps = float(stream.average_rate) if stream.average_rate else 24.0
            frame_interval = 1.0 / max(fps, 1.0)
            ctx = create_vp9_alpha_decoder()
            next_pts_time = time.perf_counter()

            try:
                for pkt in container.demux(stream):
                    if pkt.dts is None:
                        continue
                    for frame in ctx.decode(pkt):
                        with self._lock:
                            if self._stop or gen != self._generation:
                                return

                        arr = frame.to_ndarray(format="rgba")
                        h, w, _ = arr.shape
                        qimg = QImage(arr.data, w, h, w * 4, QImage.Format.Format_RGBA8888).copy()

                        now = time.perf_counter()
                        sleep_sec = next_pts_time - now
                        if sleep_sec > 0.002:
                            if self._wake.wait(timeout=sleep_sec):
                                with self._lock:
                                    if self._stop or gen != self._generation:
                                        return
                        next_pts_time = max(next_pts_time + frame_interval, time.perf_counter())
                        self._on_frame(qimg, gen)

                for frame in ctx.decode(None):
                    with self._lock:
                        if self._stop or gen != self._generation:
                            return
                    arr = frame.to_ndarray(format="rgba")
                    h, w, _ = arr.shape
                    qimg = QImage(arr.data, w, h, w * 4, QImage.Format.Format_RGBA8888).copy()
                    self._on_frame(qimg, gen)
            finally:
                container.close()

            with self._lock:
                if self._stop or gen != self._generation:
                    return
                if not loop:
                    self._on_clip_finished(gen)
                    return


TRAY_MENU_QSS = """
QMenu {
    background-color: rgba(250, 248, 255, 246);
    border: 1.5px solid #D9CCF5;
    border-radius: 10px;
    padding: 6px 4px;
    color: #3B264D;
    font-family: "Microsoft YaHei", "Segoe UI", sans-serif;
    font-size: 9pt;
}
QMenu::item {
    padding: 5px 22px 5px 24px;
    border-radius: 6px;
    margin: 1px 4px;
}
QMenu::item:selected {
    background-color: #EDE7FA;
    color: #3B264D;
}
QMenu::item:disabled {
    color: #A79AB8;
}
QMenu::separator {
    height: 1px;
    background: #E7DFF6;
    margin: 4px 10px;
}
QMenu::indicator {
    width: 12px;
    height: 12px;
    left: 6px;
}
"""


class ColumbinaToggleSwitch(QAbstractButton):
    """Compact pill toggle switch styled in Columbina moonlight-lilac palette."""

    def __init__(self, checked: bool = False, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.setCheckable(True)
        self.setChecked(checked)
        self.setFixedSize(34, 18)
        self.setCursor(Qt.CursorShape.PointingHandCursor)

    def paintEvent(self, event) -> None:  # noqa: N802
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        rect = QRectF(1.0, 1.0, self.width() - 2.0, self.height() - 2.0)
        radius = rect.height() / 2.0

        if self.isChecked():
            grad = QLinearGradient(rect.topLeft(), rect.bottomRight())
            grad.setColorAt(0.0, QColor("#9FB5F2"))
            grad.setColorAt(1.0, QColor("#C68FB2"))
            painter.setBrush(grad)
            painter.setPen(QPen(QColor("#B48CC8"), 1.0))
        else:
            painter.setBrush(QColor("#E6E0F4"))
            painter.setPen(QPen(QColor("#CFC4E8"), 1.0))
        painter.drawRoundedRect(rect, radius, radius)

        knob_d = self.height() - 6.0
        knob_y = 3.0
        knob_x = (self.width() - knob_d - 3.0) if self.isChecked() else 3.0
        painter.setPen(QPen(QColor(59, 38, 77, 35), 1.0))
        painter.setBrush(QColor("#FFFFFF"))
        painter.drawEllipse(QRectF(knob_x, knob_y, knob_d, knob_d))


class ColumbinaSpeechBubble(QWidget):
    """Mouse-transparent, Columbina-themed translucent speech bubble with 60 FPS fade."""

    PAD_X = 14
    PAD_Y = 9
    TAIL_H = 8
    TAIL_W = 14
    MARGIN = 6
    MAX_TEXT_W = 228

    def __init__(self) -> None:
        super().__init__(
            None,
            Qt.WindowType.ToolTip
            | Qt.WindowType.FramelessWindowHint
            | Qt.WindowType.NoDropShadowWindowHint
            | Qt.WindowType.WindowStaysOnTopHint
            | Qt.WindowType.WindowDoesNotAcceptFocus,
        )
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setAttribute(Qt.WidgetAttribute.WA_ShowWithoutActivating, True)
        self._font = QFont("Microsoft YaHei", 9)
        self._text: str = ""
        self._text_rect = QRectF()
        self._tail_x: float = 40.0
        self._opacity: float = 0.0
        self._phase: str = "hidden"  # "fade_in" | "hold" | "fade_out" | "hidden"
        self._phase_start: float = 0.0
        self._hold_sec: float = 3.5

        self._anim_timer = QTimer(self)
        self._anim_timer.setInterval(16)
        self._anim_timer.timeout.connect(self._on_anim_tick)

    def nativeEvent(self, eventType, message):  # noqa: N802, N803
        if eventType == b"windows_generic_MSG" and message is not None:
            msg_id = ctypes.c_uint.from_address(int(message) + ctypes.sizeof(ctypes.c_void_p)).value
            if msg_id == WM_NCHITTEST:
                return True, HTTRANSPARENT
        return False, 0

    def show_message(
        self,
        text: str,
        anchor_global: QPoint,
        avail_rect: QRect,
        duration_sec: float = 3.5,
    ) -> None:
        text = text.strip()
        if not text:
            return
        self._text = text
        self._hold_sec = max(1.0, duration_sec)

        fm = QFontMetrics(self._font)
        bound = fm.boundingRect(
            QRect(0, 0, self.MAX_TEXT_W, 500),
            Qt.TextFlag.TextWordWrap,
            self._text,
        )
        box_w = max(84, bound.width() + self.PAD_X * 2)
        box_h = max(32, bound.height() + self.PAD_Y * 2)
        total_w = box_w + self.MARGIN * 2
        total_h = box_h + self.TAIL_H + self.MARGIN * 2

        self.resize(total_w, total_h)
        self._text_rect = QRectF(
            self.MARGIN + self.PAD_X,
            self.MARGIN + self.PAD_Y,
            box_w - self.PAD_X * 2,
            box_h - self.PAD_Y * 2,
        )

        # Position above anchor, clamped within availableGeometry()
        self.update_anchor(anchor_global, avail_rect)

        self._phase = "fade_in"
        self._phase_start = time.perf_counter()
        self._opacity = 0.02
        self.show()
        self.raise_()
        if not self._anim_timer.isActive():
            self._anim_timer.start()
        self.update()

    def update_anchor(self, anchor_global: QPoint, avail_rect: QRect) -> None:
        """Reposition bubble above anchor_global, clamped inside avail_rect without restarting fade."""
        total_w = self.width()
        total_h = self.height()
        if total_w <= 0 or total_h <= 0:
            return
        x = anchor_global.x() - total_w // 2
        y = anchor_global.y() - total_h + 2
        min_x = avail_rect.left() - self.MARGIN + 6
        max_x = avail_rect.right() - total_w + self.MARGIN - 6
        min_y = avail_rect.top() - self.MARGIN + 6
        max_y = avail_rect.bottom() - total_h + self.MARGIN - 6
        if max_x >= min_x:
            x = max(min_x, min(max_x, x))
        if max_y >= min_y:
            y = max(min_y, min(max_y, y))

        rel_tail = float(anchor_global.x() - x)
        min_tail = self.MARGIN + 18.0
        max_tail = total_w - self.MARGIN - 18.0
        new_tail = max(min_tail, min(max_tail, rel_tail))
        tail_changed = abs(new_tail - self._tail_x) >= 0.5
        self._tail_x = new_tail
        if self.x() != x or self.y() != y:
            self.move(x, y)
        if tail_changed and self.isVisible():
            self.update()

    def hide_immediately(self) -> None:
        self._anim_timer.stop()
        self._phase = "hidden"
        self._opacity = 0.0
        self.hide()

    def _on_anim_tick(self) -> None:
        now = time.perf_counter()
        elapsed = now - self._phase_start
        if self._phase == "fade_in":
            dur = 0.22
            self._opacity = min(1.0, elapsed / dur)
            if elapsed >= dur:
                self._phase = "hold"
                self._phase_start = now
                self._opacity = 1.0
        elif self._phase == "hold":
            self._opacity = 1.0
            if elapsed >= self._hold_sec:
                self._phase = "fade_out"
                self._phase_start = now
        elif self._phase == "fade_out":
            dur = 0.35
            self._opacity = max(0.0, 1.0 - elapsed / dur)
            if elapsed >= dur:
                self.hide_immediately()
                return
        self.update()

    def paintEvent(self, event) -> None:  # noqa: N802
        if self._opacity <= 0.0 or not self._text:
            return
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        alpha = max(0.0, min(1.0, self._opacity))

        box = QRectF(
            self.MARGIN,
            self.MARGIN,
            self.width() - self.MARGIN * 2,
            self.height() - self.MARGIN * 2 - self.TAIL_H,
        )
        r = 12.0
        tx = self._tail_x
        half_tw = self.TAIL_W * 0.5
        by = box.bottom()

        path = QPainterPath()
        path.moveTo(box.left() + r, box.top())
        path.lineTo(box.right() - r, box.top())
        path.quadTo(box.right(), box.top(), box.right(), box.top() + r)
        path.lineTo(box.right(), by - r)
        path.quadTo(box.right(), by, box.right() - r, by)
        path.lineTo(tx + half_tw, by)
        path.lineTo(tx, by + self.TAIL_H)
        path.lineTo(tx - half_tw, by)
        path.lineTo(box.left() + r, by)
        path.quadTo(box.left(), by, box.left(), by - r)
        path.lineTo(box.left(), box.top() + r)
        path.quadTo(box.left(), box.top(), box.left() + r, box.top())
        path.closeSubpath()

        painter.setPen(Qt.PenStyle.NoPen)
        painter.setBrush(QColor(59, 38, 77, round(36 * alpha)))
        painter.drawPath(path.translated(0, 2.0))

        painter.setBrush(QColor(250, 248, 255, round(242 * alpha)))
        painter.setPen(QPen(QColor(217, 204, 245, round(255 * alpha)), 1.4))
        painter.drawPath(path)

        painter.setFont(self._font)
        painter.setPen(QColor(59, 38, 77, round(255 * alpha)))
        painter.drawText(
            self._text_rect,
            Qt.AlignmentFlag.AlignCenter | Qt.TextFlag.TextWordWrap,
            self._text,
        )


class _MenuFrameOverlay(QWidget):
    """Click-through decorative Columbina frame painted atop ColumbinaControlPanel."""

    def __init__(self, parent: QWidget) -> None:
        super().__init__(parent)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        frame_path = resolve_menu_frame_path()
        self._pixmap = QPixmap(str(frame_path)) if frame_path.exists() else QPixmap()

    def paintEvent(self, _event) -> None:  # noqa: N802
        if self._pixmap.isNull():
            return
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        painter.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)
        painter.drawPixmap(self.rect(), self._pixmap)


class ColumbinaControlPanel(QWidget):
    """Frameless translucent Columbina-themed floating control panel."""

    SHADOW_MARGIN = 12

    def __init__(self, pet: "ColumbinaPet") -> None:
        super().__init__(
            pet,
            Qt.WindowType.Popup
            | Qt.WindowType.FramelessWindowHint
            | Qt.WindowType.NoDropShadowWindowHint,
        )
        self._pet = pet
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setFont(QFont("Microsoft YaHei", 9))

        outer = QVBoxLayout(self)
        outer.setContentsMargins(
            self.SHADOW_MARGIN, self.SHADOW_MARGIN, self.SHADOW_MARGIN, self.SHADOW_MARGIN
        )

        # Outer transparent host so wings/crescent/lace form the true outermost silhouette
        self._card = QFrame(self)
        self._card.setObjectName("ColumbinaOuter")
        outer_card_layout = QVBoxLayout(self._card)
        outer_card_layout.setContentsMargins(14, 14, 14, 14)

        self._inner_card = QFrame(self._card)
        self._inner_card.setObjectName("ColumbinaCard")
        shadow = QGraphicsDropShadowEffect(self._inner_card)
        shadow.setBlurRadius(20)
        shadow.setOffset(0, 4)
        shadow.setColor(QColor(59, 38, 77, 45))
        self._inner_card.setGraphicsEffect(shadow)
        outer_card_layout.addWidget(self._inner_card)
        outer.addWidget(self._card)

        root = QVBoxLayout(self._inner_card)
        root.setContentsMargins(18, 28, 18, 30)
        root.setSpacing(7)

        # Header
        title = QLabel("☾ 哥伦比娅 · 少女 ✧", self._card)
        title.setObjectName("PanelTitle")
        title.setAlignment(Qt.AlignmentFlag.AlignCenter)
        root.addWidget(title)

        title_line = QFrame(self._card)
        title_line.setObjectName("TitleDivider")
        title_line.setFixedHeight(1)
        root.addWidget(title_line)

        # Actions grid (2 columns)
        act_header = QLabel("动作姿态", self._card)
        act_header.setObjectName("SectionLabel")
        root.addWidget(act_header)

        grid = QGridLayout()
        grid.setHorizontalSpacing(6)
        grid.setVerticalSpacing(5)
        self._action_buttons: dict[str, QPushButton] = {}
        total_actions = len(MENU_ACTIONS)
        for idx, action in enumerate(MENU_ACTIONS):
            btn = QPushButton(ACTION_LABELS[action], self._card)
            btn.setObjectName("ActionPill")
            btn.setCheckable(True)
            btn.setCursor(Qt.CursorShape.PointingHandCursor)
            btn.clicked.connect(lambda _checked=False, a=action: self._on_action_clicked(a))
            row = idx // 2
            col = idx % 2
            if idx == total_actions - 1 and total_actions % 2 == 1:
                grid.addWidget(btn, row, 0, 1, 2)
            else:
                grid.addWidget(btn, row, col)
            self._action_buttons[action] = btn
        root.addLayout(grid)

        root.addWidget(self._make_divider())

        # Toggles (compact 2-column grid for 9 switches)
        self._toggles: dict[str, ColumbinaToggleSwitch] = {}
        toggle_specs = (
            ("auto_chain_enabled", "自动动画链", self._pet.set_auto_chain),
            ("roam_enabled", "允许自主移动", self._pet.set_roam_enabled),
            ("edge_dock_enabled", "贴边收纳", self._pet.set_edge_dock_enabled),
            ("throw_bounce_enabled", "碰撞反弹", self._pet.set_throw_bounce_enabled),
            ("speech_enabled", "随机语句", self._pet.set_speech_enabled),
            ("sound_enabled", "点击音效", self._pet.set_sound_enabled),
            ("click_through_enabled", "鼠标穿透", self._pet.set_click_through_enabled),
            ("auto_start_enabled", "开机自启动", self._pet.set_auto_start_enabled),
            ("always_on_top", "始终置顶", self._pet.set_always_on_top),
        )
        toggle_grid = QGridLayout()
        toggle_grid.setHorizontalSpacing(14)
        toggle_grid.setVerticalSpacing(5)
        for idx, (key, label_text, callback) in enumerate(toggle_specs):
            cell = QHBoxLayout()
            cell.setContentsMargins(2, 0, 2, 0)
            cell.setSpacing(6)
            lbl = QLabel(label_text, self._card)
            lbl.setObjectName("ToggleLabel")
            sw = ColumbinaToggleSwitch(parent=self._card)
            sw.toggled.connect(lambda checked, cb=callback: self._on_toggle_changed(cb, checked))
            cell.addWidget(lbl)
            cell.addStretch(1)
            cell.addWidget(sw)
            toggle_grid.addLayout(cell, idx // 2, idx % 2)
            self._toggles[key] = sw
        root.addLayout(toggle_grid)

        root.addWidget(self._make_divider())

        # Scale inline pill group
        scale_row = QHBoxLayout()
        scale_row.setContentsMargins(2, 0, 2, 0)
        scale_row.setSpacing(5)
        scale_lbl = QLabel("缩放大小", self._card)
        scale_lbl.setObjectName("ToggleLabel")
        scale_row.addWidget(scale_lbl)
        scale_row.addStretch(1)
        self._scale_buttons: dict[str, QPushButton] = {}
        for key in self._pet.scale_presets:
            px = self._pet.scale_presets[key]
            btn = QPushButton(f"{SCALE_LABELS.get(key, key)} {px}", self._card)
            btn.setObjectName("ScalePill")
            btn.setCheckable(True)
            btn.setCursor(Qt.CursorShape.PointingHandCursor)
            btn.clicked.connect(lambda _checked=False, k=key: self._on_scale_clicked(k))
            scale_row.addWidget(btn)
            self._scale_buttons[key] = btn
        root.addLayout(scale_row)

        root.addWidget(self._make_divider())

        # Bottom actions (3 compact buttons)
        bottom_row = QHBoxLayout()
        bottom_row.setContentsMargins(0, 2, 0, 0)
        bottom_row.setSpacing(6)

        quotes_btn = QPushButton("编辑语录", self._card)
        quotes_btn.setObjectName("FooterBtn")
        quotes_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        quotes_btn.clicked.connect(self._on_edit_quotes_clicked)
        bottom_row.addWidget(quotes_btn, 1)

        center_btn = QPushButton("重置居中", self._card)
        center_btn.setObjectName("FooterBtn")
        center_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        center_btn.clicked.connect(self._on_center_clicked)
        bottom_row.addWidget(center_btn, 1)

        quit_btn = QPushButton("退出", self._card)
        quit_btn.setObjectName("QuitBtn")
        quit_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        quit_btn.clicked.connect(self._on_quit_clicked)
        bottom_row.addWidget(quit_btn, 1)

        root.addLayout(bottom_row)

        self._update_btn = QPushButton(f"检查更新 · v{APP_VERSION}", self._card)
        self._update_btn.setObjectName("UpdateBtn")
        self._update_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self._update_btn.clicked.connect(self._on_check_update_clicked)
        root.addWidget(self._update_btn)

        self._card.setStyleSheet(
            """
            QFrame#ColumbinaOuter {
                background-color: transparent;
                border: none;
            }
            QFrame#ColumbinaCard {
                background-color: rgba(250, 248, 255, 244);
                border: none;
                border-radius: 16px;
            }
            QPushButton#UpdateBtn {
                background-color: transparent;
                border: none;
                color: #7D6992;
                font-family: "Microsoft YaHei", "Segoe UI", sans-serif;
                font-size: 8pt;
                padding: 2px 4px;
            }
            QPushButton#UpdateBtn:hover {
                color: #B86E90;
            }
            QLabel#PanelTitle {
                color: #3B264D;
                font-family: "Microsoft YaHei", "Segoe UI", sans-serif;
                font-size: 10.5pt;
                font-weight: bold;
                padding: 1px 0 2px 0;
            }
            QFrame#TitleDivider {
                border: none;
                background: qlineargradient(
                    x1:0, y1:0, x2:1, y2:0,
                    stop:0 rgba(217, 204, 245, 0),
                    stop:0.2 #D9CCF5,
                    stop:0.5 #C58FB0,
                    stop:0.8 #D9CCF5,
                    stop:1 rgba(217, 204, 245, 0)
                );
            }
            QFrame#SectionDivider {
                border: none;
                background-color: #EAE2F8;
            }
            QLabel#SectionLabel {
                color: #7D6992;
                font-family: "Microsoft YaHei", "Segoe UI", sans-serif;
                font-size: 8.5pt;
                padding-left: 2px;
            }
            QLabel#ToggleLabel {
                color: #3B264D;
                font-family: "Microsoft YaHei", "Segoe UI", sans-serif;
                font-size: 9pt;
            }
            QPushButton#ActionPill {
                background-color: rgba(255, 255, 255, 200);
                border: 1px solid #DFD5F5;
                border-radius: 10px;
                color: #3B264D;
                font-family: "Microsoft YaHei", "Segoe UI", sans-serif;
                font-size: 8.8pt;
                padding: 5px 10px;
                min-width: 86px;
            }
            QPushButton#ActionPill:hover {
                background-color: #F0ECFC;
                border-color: #C3AFEB;
            }
            QPushButton#ActionPill:checked {
                background: qlineargradient(
                    x1:0, y1:0, x2:1, y2:1,
                    stop:0 #E6EAFF,
                    stop:1 #F5E6F4
                );
                border: 1.5px solid #B86E90;
                color: #3B264D;
                font-weight: bold;
            }
            QPushButton#ActionPill:disabled {
                background-color: rgba(241, 237, 248, 150);
                border-color: #EAE3F4;
                color: #ACA0BE;
            }
            QPushButton#ScalePill {
                background-color: rgba(255, 255, 255, 200);
                border: 1px solid #DFD5F5;
                border-radius: 9px;
                color: #3B264D;
                font-family: "Microsoft YaHei", "Segoe UI", sans-serif;
                font-size: 8.3pt;
                padding: 3px 8px;
            }
            QPushButton#ScalePill:hover {
                background-color: #F0ECFC;
                border-color: #C3AFEB;
            }
            QPushButton#ScalePill:checked {
                background: qlineargradient(
                    x1:0, y1:0, x2:1, y2:1,
                    stop:0 #E6EAFF,
                    stop:1 #F5E6F4
                );
                border: 1.5px solid #B86E90;
                color: #3B264D;
                font-weight: bold;
            }
            QPushButton#FooterBtn {
                background-color: rgba(244, 240, 255, 220);
                border: 1px solid #D9CCF5;
                border-radius: 10px;
                color: #3B264D;
                font-family: "Microsoft YaHei", "Segoe UI", sans-serif;
                font-size: 8.8pt;
                padding: 6px 10px;
            }
            QPushButton#FooterBtn:hover {
                background-color: #EAE3FA;
                border-color: #BEA9EA;
            }
            QPushButton#QuitBtn {
                background-color: rgba(252, 243, 247, 220);
                border: 1px solid #E8CBD8;
                border-radius: 10px;
                color: #6B364F;
                font-family: "Microsoft YaHei", "Segoe UI", sans-serif;
                font-size: 8.8pt;
                padding: 6px 10px;
            }
            QPushButton#QuitBtn:hover {
                background-color: #F9DCE7;
                border-color: #B04A6E;
                color: #8A2449;
            }
            """
        )

    def _make_divider(self) -> QFrame:
        line = QFrame(self._card)
        line.setObjectName("SectionDivider")
        line.setFixedHeight(1)
        return line

    def sync_from_pet(self) -> None:
        active_key = self._pet._menu_action_key_for_state(self._pet.state)
        for action, btn in self._action_buttons.items():
            btn.blockSignals(True)
            btn.setChecked(action == active_key)
            if action == "roam":
                btn.setEnabled(self._pet.roam_enabled)
            btn.blockSignals(False)

        toggle_values = {
            "auto_chain_enabled": self._pet.auto_chain_enabled,
            "roam_enabled": self._pet.roam_enabled,
            "edge_dock_enabled": self._pet.edge_dock_enabled,
            "throw_bounce_enabled": self._pet.throw_bounce_enabled,
            "speech_enabled": self._pet.speech_enabled,
            "sound_enabled": self._pet.sound_enabled,
            "click_through_enabled": self._pet.click_through_enabled,
            "auto_start_enabled": self._pet.auto_start_enabled,
            "always_on_top": self._pet.always_on_top,
        }
        for key, val in toggle_values.items():
            sw = self._toggles.get(key)
            if sw is not None:
                sw.blockSignals(True)
                sw.setChecked(val)
                sw.blockSignals(False)

        for key, btn in self._scale_buttons.items():
            btn.blockSignals(True)
            btn.setChecked(key == self._pet.scale_key)
            btn.blockSignals(False)

        self._frame_overlay = _MenuFrameOverlay(self._card)
        self._frame_overlay.raise_()

    def resizeEvent(self, event) -> None:  # noqa: N802
        super().resizeEvent(event)
        if hasattr(self, "_frame_overlay"):
            self._frame_overlay.setGeometry(self._card.rect())
            self._frame_overlay.raise_()

    def popup_at(self, global_pos: QPoint) -> None:
        self.sync_from_pet()
        self.adjustSize()
        self._frame_overlay.setGeometry(self._card.rect())
        self._frame_overlay.raise_()
        screen = QGuiApplication.screenAt(global_pos) or QGuiApplication.primaryScreen()
        avail = screen.availableGeometry() if screen else QRect(0, 0, 1536, 816)
        m = self.SHADOW_MARGIN
        min_x = avail.left() - m
        max_x = avail.right() - self.width() + 1 + m
        min_y = avail.top() - m
        max_y = avail.bottom() - self.height() + 1 + m
        x = max(min_x, min(max_x, global_pos.x() - m))
        y = max(min_y, min(max_y, global_pos.y() - m))
        self.move(x, y)
        self.show()
        self.raise_()
        self.activateWindow()

    def keyPressEvent(self, event: QKeyEvent) -> None:  # noqa: N802
        if event.key() == Qt.Key.Key_Escape:
            self.hide()
            event.accept()
            return
        super().keyPressEvent(event)

    def hideEvent(self, event) -> None:  # noqa: N802
        super().hideEvent(event)
        QTimer.singleShot(0, self._pet._reinforce_topmost)

    def _on_action_clicked(self, action: str) -> None:
        self.hide()
        self._pet._on_menu_select_action(action)

    def _on_toggle_changed(self, callback, checked: bool) -> None:
        callback(checked)
        self.sync_from_pet()

    def _on_scale_clicked(self, scale_key: str) -> None:
        self._pet.set_scale(scale_key)
        self.sync_from_pet()

    def _on_check_update_clicked(self) -> None:
        self.hide()
        self._pet.check_for_updates(manual=True)

    def set_update_available(self, remote_version: str | None) -> None:
        if remote_version:
            self._update_btn.setText(f"● 发现新版本 v{remote_version}（点击查看）")
            self._update_btn.setStyleSheet("color: #B86E90; font-weight: bold;")
        else:
            self._update_btn.setText(f"检查更新 · v{APP_VERSION}")
            self._update_btn.setStyleSheet("")

    def _on_edit_quotes_clicked(self) -> None:
        self.hide()
        self._pet.open_quotes_file()

    def _on_center_clicked(self) -> None:
        self.hide()
        self._pet.center_on_screen()

    def _on_quit_clicked(self) -> None:
        self.hide()
        self._pet._quit_app()


class ColumbinaPet(QWidget):
    """Frameless, transparent, interactive 24 FPS video desktop pet."""

    _frame_signal = pyqtSignal(QImage, int)
    _clip_finished_signal = pyqtSignal(int)
    _update_checked_signal = pyqtSignal(object, bool, object)

    def __init__(self, config: dict) -> None:
        super().__init__()
        self.config = config
        self.video_paths, self.video_durations, first_meta = self._discover_and_verify_videos()

        sample_w, sample_h, sample_fps, _, first_img = first_meta
        self._aspect_ratio = sample_w / sample_h
        self._native_fps = sample_fps
        self._current_image: QImage = first_img
        (
            self._inset_left,
            self._inset_right,
            self._inset_top,
            self._inset_bottom,
        ) = compute_entity_insets(first_img)

        self.scale_presets: dict[str, int] = self.config["scale_presets"]
        self.scale_key: str = self.config.get("default_scale", "medium")
        if self.scale_key not in self.scale_presets:
            self.scale_key = "medium"

        self.always_on_top: bool = bool(self.config.get("always_on_top", True))
        self.auto_chain_enabled: bool = bool(self.config.get("auto_chain_enabled", True))
        self.roam_enabled: bool = bool(self.config.get("roam_enabled", True))
        self.squish_enabled: bool = bool(self.config.get("squish_enabled", True))
        self.throw_bounce_enabled: bool = bool(self.config.get("throw_bounce_enabled", True))
        self.allow_edge_embed: bool = bool(self.config.get("allow_edge_embed", False))
        self.max_edge_embed_ratio: float = max(0.0, min(0.75, float(self.config.get("max_edge_embed_ratio", 0.0))))
        self.edge_dock_enabled: bool = bool(self.config.get("edge_dock_enabled", True))
        self.speech_enabled: bool = bool(self.config.get("speech_enabled", True))
        self.click_through_enabled: bool = bool(self.config.get("click_through_enabled", False))
        self.yield_to_fullscreen: bool = bool(self.config.get("yield_to_fullscreen", True))
        self._yielding_to_fullscreen: bool = False
        self._last_yield_fg_hwnd: int = 0
        self.sound_enabled: bool = bool(self.config.get("sound_enabled", True))
        self.sound_volume: float = max(0.0, min(1.0, float(self.config.get("sound_volume", 0.55))))

        actual_autostart = is_autostart_registered()
        self.auto_start_enabled: bool = actual_autostart
        if bool(self.config.get("auto_start_enabled", False)) != actual_autostart:
            self.config["auto_start_enabled"] = actual_autostart
            save_config(self.config)

        self.state: str = "idle_float"
        self._remaining_loops: int = 0
        self._active_generation: int = 0
        self._post_wake_action: str = "idle_float"
        self._post_wake_loops: int = 1

        # Tilt & Edge-Docking state
        self._tilt_angle: float = 0.0
        self._tilt_target: float = 0.0
        self._dock_side: str | None = None  # "left" | "right" | None
        self._pending_dock_side: str | None = None
        self._dock_hovered: bool = False
        self._dock_target_pos: QPointF | None = None
        self._dock_pos_x: float = 0.0
        self._dock_pos_y: float = 0.0
        self._dock_impact_pending: bool = False
        self._pending_after_undock: tuple[str, int] | None = None

        # Jelly spring state (volume-conserving squash & stretch)
        self._q: float = 0.0
        self._vq: float = 0.0
        self._pivot_norm: tuple[float, float] = (0.5, 1.0 - self._inset_bottom)
        self._wall_squishing: bool = False
        self._physics_last_tick: float = time.perf_counter()

        # Throw / glide physics state
        self._is_throwing: bool = False
        self._throw_vx: float = 0.0
        self._throw_vy: float = 0.0
        self._throw_pos_x: float = 0.0
        self._throw_pos_y: float = 0.0
        self._drag_history: deque[tuple[float, float, float]] = deque(maxlen=16)

        # Roaming motion state (60 FPS decoupled from 24 FPS video)
        self._roaming_active: bool = False
        self._roam_dir_x: int = 1
        self._roam_vx: float = 0.0
        self._roam_vy: float = 0.0
        self._roam_pos_x: float = 0.0
        self._roam_pos_y: float = 0.0
        self._roam_phase_start: float = 0.0
        self._roam_last_tick: float = 0.0
        self._roam_phase: str = "enter"  # "enter" | "loop" | "exit"

        # Mouse interaction state
        self._press_global_pos = QPointF()
        self._drag_offset = QPointF()
        self._is_dragging = False
        self._suppress_next_single_click = False

        # Signals from background decoder & update checker
        self._frame_signal.connect(self._on_decoded_frame, Qt.ConnectionType.QueuedConnection)
        self._clip_finished_signal.connect(self._on_clip_finished, Qt.ConnectionType.QueuedConnection)
        self._update_checked_signal.connect(self._on_update_checked, Qt.ConnectionType.QueuedConnection)
        self._update_check_inflight = False
        QTimer.singleShot(1800, lambda: self.check_for_updates(manual=False))

        self._worker = VideoPlaybackWorker(
            on_frame=lambda img, gen: self._frame_signal.emit(img, gen),
            on_clip_finished=lambda gen: self._clip_finished_signal.emit(gen),
        )

        # Timers
        self._physics_timer = QTimer(self)
        self._physics_timer.setInterval(16)  # ~60 FPS spring & throw physics
        self._physics_timer.timeout.connect(self._on_physics_tick)

        self._roam_timer = QTimer(self)
        self._roam_timer.setInterval(16)  # ~60 FPS smooth movement
        self._roam_timer.timeout.connect(self._on_roam_tick)

        self._idle_sleep_timer = QTimer(self)
        self._idle_sleep_timer.setSingleShot(True)
        self._idle_sleep_timer.timeout.connect(self._on_idle_timeout)

        self._single_click_timer = QTimer(self)
        self._single_click_timer.setSingleShot(True)
        self._single_click_timer.timeout.connect(self._handle_single_click)

        self._dock_hover_leave_timer = QTimer(self)
        self._dock_hover_leave_timer.setSingleShot(True)
        self._dock_hover_leave_timer.timeout.connect(self._on_dock_hover_leave_timeout)

        self._dock_poll_timer = QTimer(self)
        self._dock_poll_timer.setInterval(60)
        self._dock_poll_timer.timeout.connect(self._on_dock_hover_poll)

        self._dock_delay_timer = QTimer(self)
        self._dock_delay_timer.setSingleShot(True)
        self._dock_delay_timer.timeout.connect(self._on_dock_delay_timeout)

        # Speech bubble & quotes hot-reload
        self._quotes: list[str] = []
        self._quotes_mtime: float = -1.0
        ensure_quotes_file()
        self._reload_quotes_if_needed()
        self._speech_bubble = ColumbinaSpeechBubble()
        self._last_click_speech_time: float = 0.0
        self._speech_idle_timer = QTimer(self)
        self._speech_idle_timer.setSingleShot(True)
        self._speech_idle_timer.timeout.connect(self._on_speech_idle_timeout)

        # Sound effects pool
        self._sound_effects: list = []
        self._sound_pool_idx: int = 0
        self._init_sound_effects()

        # Fullscreen yield check timer (400ms)
        self._fullscreen_timer = QTimer(self)
        self._fullscreen_timer.setInterval(400)
        self._fullscreen_timer.timeout.connect(self._on_fullscreen_check_tick)

        self._setup_window()
        self._apply_scale()
        self._place_initial_position()
        self._setup_menus_and_tray(first_img)

        self.play_action("idle_float", reset_idle_timer=True)
        self._schedule_next_idle_speech()
        if self.always_on_top and self.yield_to_fullscreen:
            self._fullscreen_timer.start()

    def _discover_and_verify_videos(self) -> tuple[dict[str, Path], dict[str, float], tuple]:
        paths: dict[str, Path] = {}
        durations: dict[str, float] = {}
        first_meta = None
        for clip in ALL_VIDEO_CLIPS:
            p = (VIDEOS_DIR / f"{clip}.webm").resolve()
            assert p.exists(), f"Missing video asset: {p}"
            paths[clip] = p
        for clip in OPTIONAL_CLIPS:
            p = (VIDEOS_DIR / f"{clip}.webm").resolve()
            if p.exists():
                paths[clip] = p

        for clip, p in paths.items():
            w, h, fps, dur, qimg = inspect_video_meta(p)
            durations[clip] = dur
            if clip == "idle_float":
                first_meta = (w, h, fps, dur, qimg)
        assert first_meta is not None
        return paths, durations, first_meta

    def _setup_window(self) -> None:
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setWindowTitle("哥伦比娅桌宠")
        self._apply_window_flags(initial=True)

    def _apply_window_flags(self, initial: bool = False) -> None:
        # Keep v1.0.0 main pet flags (do NOT add NoDropShadowWindowHint on main pet window)
        flags = Qt.WindowType.FramelessWindowHint | Qt.WindowType.Tool
        if self.always_on_top:
            flags |= Qt.WindowType.WindowStaysOnTopHint
        self.setWindowFlags(flags)
        if not initial:
            self.show()
            self.raise_()
        QTimer.singleShot(0, self._reinforce_topmost)

    def _apply_scale(self) -> None:
        target_h = int(self.scale_presets[self.scale_key])
        target_w = max(1, round(target_h * self._aspect_ratio))
        self.setFixedSize(QSize(target_w, target_h))
        self.update()

    def _available_screen_rect(self) -> QRect:
        screen = QGuiApplication.primaryScreen()
        if not screen:
            return QRect(0, 0, 1536, 816)
        return screen.availableGeometry()

    def _entity_insets_px(self) -> tuple[int, int, int, int]:
        """Return current pixel insets (left, right, top, bottom) of visible entity inside window."""
        w, h = self.width(), self.height()
        return (
            round(self._inset_left * w),
            round(self._inset_right * w),
            round(self._inset_top * h),
            round(self._inset_bottom * h),
        )

    def _window_bounds_for_entity(self) -> tuple[float, float, float, float]:
        """Return allowed window (min_x, max_x, min_y, max_y) so visible entity stays inside screen."""
        avail = self._available_screen_rect()
        il, ir, it, ib = self._entity_insets_px()
        min_x = float(avail.left() - il)
        max_x = float(avail.right() - self.width() + ir)
        min_y = float(avail.top() - it)
        max_y = float(avail.bottom() - self.height() + ib)
        if max_x < min_x:
            min_x = max_x = float(avail.left())
        if max_y < min_y:
            min_y = max_y = float(avail.top())
        return min_x, max_x, min_y, max_y

    def _window_bounds_for_drag(self) -> tuple[float, float, float, float]:
        """Return manual drag bounds: strictly 0% embed on all 4 edges (availableGeometry)."""
        return self._window_bounds_for_entity()

    def _visible_clip_rect(self) -> QRect:
        """Return availableGeometry() mapped into window-local coordinates for wall/taskbar clipping."""
        avail = self._available_screen_rect()
        avail_local = QRect(self.mapFromGlobal(avail.topLeft()), avail.size())
        return self.rect().intersected(avail_local)

    def _place_initial_position(self) -> None:
        avail = self._available_screen_rect()
        x = avail.x() + int(avail.width() * 0.75) - self.width() // 2
        y = avail.y() + (avail.height() - self.height()) // 2
        x = max(avail.left(), min(x, avail.right() - self.width()))
        y = max(avail.top(), min(y, avail.bottom() - self.height()))
        self.move(x, y)

    def center_on_screen(self) -> None:
        self._stop_roaming()
        self._stop_throwing()
        self._clear_dock_state()
        avail = self._available_screen_rect()
        x = avail.x() + (avail.width() - self.width()) // 2
        y = avail.y() + (avail.height() - self.height()) // 2
        self.move(x, y)

    def _setup_menus_and_tray(self, icon_image: QImage) -> None:
        self._menu = QMenu(self)
        self._menu.setStyleSheet(TRAY_MENU_QSS)

        # Unified user-facing actions (underlying *_enter/*_exit clips are hidden)
        self._action_group = QActionGroup(self)
        self._action_group.setExclusive(True)
        self._action_menu_items: dict[str, QAction] = {}
        for action in MENU_ACTIONS:
            act = QAction(ACTION_LABELS[action], self, checkable=True)
            act.triggered.connect(lambda checked, a=action: self._on_menu_select_action(a))
            self._action_group.addAction(act)
            self._menu.addAction(act)
            self._action_menu_items[action] = act

        self._menu.addSeparator()

        # Auto chain toggle
        self._auto_chain_action = QAction("自动动画链（取消则锁定当前动作）", self, checkable=True)
        self._auto_chain_action.setChecked(self.auto_chain_enabled)
        self._auto_chain_action.triggered.connect(self.set_auto_chain)
        self._menu.addAction(self._auto_chain_action)

        # Roam permission toggle
        self._roam_toggle_action = QAction("允许自主移动", self, checkable=True)
        self._roam_toggle_action.setChecked(self.roam_enabled)
        self._roam_toggle_action.triggered.connect(self.set_roam_enabled)
        self._menu.addAction(self._roam_toggle_action)
        self._action_menu_items["roam"].setEnabled(self.roam_enabled)

        # Edge docking toggle
        self._edge_dock_toggle_action = QAction("贴边收纳", self, checkable=True)
        self._edge_dock_toggle_action.setChecked(self.edge_dock_enabled)
        self._edge_dock_toggle_action.triggered.connect(self.set_edge_dock_enabled)
        self._menu.addAction(self._edge_dock_toggle_action)

        # Throw bounce toggle
        self._throw_bounce_toggle_action = QAction("碰撞反弹", self, checkable=True)
        self._throw_bounce_toggle_action.setChecked(self.throw_bounce_enabled)
        self._throw_bounce_toggle_action.triggered.connect(self.set_throw_bounce_enabled)
        self._menu.addAction(self._throw_bounce_toggle_action)

        # Speech toggle
        self._speech_toggle_action = QAction("随机语句", self, checkable=True)
        self._speech_toggle_action.setChecked(self.speech_enabled)
        self._speech_toggle_action.triggered.connect(self.set_speech_enabled)
        self._menu.addAction(self._speech_toggle_action)

        # Sound toggle
        self._sound_toggle_action = QAction("点击音效", self, checkable=True)
        self._sound_toggle_action.setChecked(self.sound_enabled)
        self._sound_toggle_action.triggered.connect(self.set_sound_enabled)
        self._menu.addAction(self._sound_toggle_action)

        # Click-through toggle
        self._click_through_toggle_action = QAction("鼠标穿透", self, checkable=True)
        self._click_through_toggle_action.setChecked(self.click_through_enabled)
        self._click_through_toggle_action.triggered.connect(self.set_click_through_enabled)
        self._menu.addAction(self._click_through_toggle_action)

        # Auto-start toggle
        self._auto_start_toggle_action = QAction("开机自启动", self, checkable=True)
        self._auto_start_toggle_action.setChecked(self.auto_start_enabled)
        self._auto_start_toggle_action.triggered.connect(self.set_auto_start_enabled)
        self._menu.addAction(self._auto_start_toggle_action)

        # Scale submenu
        scale_menu = self._menu.addMenu("缩放大小")
        scale_menu.setStyleSheet(TRAY_MENU_QSS)
        self._scale_group = QActionGroup(self)
        self._scale_group.setExclusive(True)
        self._scale_menu_items: dict[str, QAction] = {}
        for key in ("small", "medium", "large"):
            if key not in self.scale_presets:
                continue
            label = f"{SCALE_LABELS.get(key, key)} ({self.scale_presets[key]}px)"
            act = QAction(label, self, checkable=True)
            act.setChecked(key == self.scale_key)
            act.triggered.connect(lambda checked, k=key: self.set_scale(k))
            self._scale_group.addAction(act)
            scale_menu.addAction(act)
            self._scale_menu_items[key] = act

        # Always on top toggle
        self._top_action = QAction("始终置顶", self, checkable=True)
        self._top_action.setChecked(self.always_on_top)
        self._top_action.triggered.connect(self.set_always_on_top)
        self._menu.addAction(self._top_action)

        # Fullscreen yield toggle
        self._yield_fullscreen_action = QAction("全屏自动退让", self, checkable=True)
        self._yield_fullscreen_action.setChecked(self.yield_to_fullscreen)
        self._yield_fullscreen_action.triggered.connect(self.set_yield_to_fullscreen)
        self._menu.addAction(self._yield_fullscreen_action)

        edit_quotes_action = QAction("编辑语录", self)
        edit_quotes_action.triggered.connect(self.open_quotes_file)
        self._menu.addAction(edit_quotes_action)

        center_action = QAction("重置到屏幕中央", self)
        center_action.triggered.connect(self.center_on_screen)
        self._menu.addAction(center_action)

        self._check_update_action = QAction(f"检查更新 (v{APP_VERSION})", self)
        self._check_update_action.triggered.connect(lambda _checked=False: self.check_for_updates(manual=True))
        self._menu.addAction(self._check_update_action)

        self._menu.addSeparator()

        quit_action = QAction("退出", self)
        quit_action.triggered.connect(self._quit_app)
        self._menu.addAction(quit_action)

        # Custom Columbina-themed floating control panel for desktop right-click
        self._control_panel = ColumbinaControlPanel(self)

        # Window & System tray icon (prefer assets/icon.ico)
        icon_path = resolve_icon_path()
        if icon_path.exists():
            app_icon = QIcon(str(icon_path))
        else:
            tray_pm = QPixmap.fromImage(icon_image).scaled(
                64, 64, Qt.AspectRatioMode.KeepAspectRatio, Qt.TransformationMode.SmoothTransformation
            )
            app_icon = QIcon(tray_pm)
        self.setWindowIcon(app_icon)
        self._tray = QSystemTrayIcon(app_icon, self)
        self._tray.setToolTip("哥伦比娅桌宠")
        self._tray.setContextMenu(self._menu)
        self._tray.activated.connect(self._on_tray_activated)
        self._tray.show()

    def check_for_updates(self, manual: bool = False) -> None:
        if self._update_check_inflight:
            return
        self._update_check_inflight = True

        def _worker() -> None:
            try:
                info = fetch_latest_release(timeout_sec=6.0)
                self._update_checked_signal.emit(info, manual, None)
            except Exception as exc:
                self._update_checked_signal.emit(None, manual, str(exc))

        threading.Thread(target=_worker, daemon=True).start()

    def _on_update_checked(self, info: object, manual: bool, error: object) -> None:
        self._update_check_inflight = False
        if error is not None or not isinstance(info, ReleaseInfo):
            if manual:
                self.show_speech_text("检查更新失败，请检查网络后稍后再试~")
            return

        has_update = is_newer_version(APP_VERSION, info.version)
        if has_update:
            self._check_update_action.setText(f"● 检查更新 (发现 v{info.version})")
            self._control_panel.set_update_available(info.version)
            if manual:
                self._show_update_dialog(info)
        else:
            self._control_panel.set_update_available(None)
            if manual:
                self.show_speech_text(f"当前已是最新版本（v{APP_VERSION}）~")

    def _show_update_dialog(self, info: ReleaseInfo) -> None:
        dlg = QDialog(self)
        dlg.setWindowTitle("发现新版本 · 哥伦比娅桌宠")
        dlg.setWindowFlags(
            Qt.WindowType.Dialog
            | Qt.WindowType.WindowStaysOnTopHint
        )
        dlg.setFixedWidth(360)
        dlg.setStyleSheet(
            """
            QDialog { background-color: #FAF8FF; }
            QLabel { color: #3B264D; font-family: "Microsoft YaHei", sans-serif; }
            QTextEdit {
                background-color: #F0ECFC;
                border: 1px solid #D9CCF5;
                border-radius: 10px;
                color: #3B264D;
                padding: 8px;
                font-family: "Microsoft YaHei", sans-serif;
            }
            QPushButton#PrimaryBtn {
                background-color: #9D92D8;
                color: #FFFFFF;
                border: none;
                border-radius: 10px;
                padding: 7px 14px;
                font-weight: bold;
            }
            QPushButton#PrimaryBtn:hover { background-color: #8A7EC9; }
            QPushButton#SkipBtn {
                background-color: #FFFFFF;
                color: #7D6992;
                border: 1px solid #DFD5F5;
                border-radius: 10px;
                padding: 7px 14px;
            }
            """
        )
        layout = QVBoxLayout(dlg)
        layout.setContentsMargins(18, 16, 18, 16)
        layout.setSpacing(10)

        header = QLabel(f"☾ 发现新版本：v{APP_VERSION} → v{info.version}", dlg)
        header.setStyleSheet("font-size: 10.5pt; font-weight: bold;")
        layout.addWidget(header)

        notes = QTextEdit(dlg)
        notes.setReadOnly(True)
        notes.setPlainText(info.body)
        notes.setFixedHeight(140)
        layout.addWidget(notes)

        btn_row = QHBoxLayout()
        skip_btn = QPushButton("暂不更新", dlg)
        skip_btn.setObjectName("SkipBtn")
        skip_btn.clicked.connect(dlg.reject)
        dl_btn = QPushButton("前往下载更新", dlg)
        dl_btn.setObjectName("PrimaryBtn")
        dl_btn.clicked.connect(
            lambda: (QDesktopServices.openUrl(QUrl(info.windows_download_url)), dlg.accept())
        )
        btn_row.addWidget(skip_btn)
        btn_row.addWidget(dl_btn)
        layout.addLayout(btn_row)

        dlg.exec()

    def _quit_app(self) -> None:
        self._stop_roaming()
        self._stop_throwing()
        self._cancel_pending_dock()
        self._fullscreen_timer.stop()
        self._speech_idle_timer.stop()
        self._speech_bubble.hide_immediately()
        self._dock_poll_timer.stop()
        self._dock_hover_leave_timer.stop()
        self._physics_timer.stop()
        self._worker.stop()
        QApplication.instance().quit()

    def _on_tray_activated(self, reason: QSystemTrayIcon.ActivationReason) -> None:
        if reason in (QSystemTrayIcon.ActivationReason.Trigger, QSystemTrayIcon.ActivationReason.DoubleClick):
            self.show()
            self.raise_()
            self.activateWindow()
            if self.state in CRESCENT_SLEEP_STATES:
                self.wake_from_sleep("idle_float", 1)
            elif self.state == "doze_nod":
                self.play_action("idle_float", reset_idle_timer=True)

    def _on_menu_select_action(self, action: str) -> None:
        self._stop_roaming()
        self._stop_throwing()
        self._cancel_pending_dock()
        if self._dock_side is not None:
            self._exit_dock(slide_back=True, pending_action=(action, 1))
            return
        self._execute_menu_action(action)

    def _execute_menu_action(self, action: str) -> None:
        if action == "sleep_loop":
            if self.state not in CRESCENT_SLEEP_STATES:
                self.start_sleep_sequence()
            return
        if self.state in CRESCENT_SLEEP_STATES:
            self.wake_from_sleep(action, 1)
            return
        if self.state == "sleep_wake":
            self._post_wake_action = action
            self._post_wake_loops = 1
            return
        if action == "spirit_interact":
            self.start_spirit_interaction()
            return
        if action == "roam":
            self.start_roaming()
            return
        self.play_action(action, reset_idle_timer=(action not in SLEEP_STATES))

    def start_sleep_sequence(self) -> None:
        self._stop_roaming()
        self.play_action("sleep_enter", loops=1, reset_idle_timer=False)

    def wake_from_sleep(self, next_action: str = "idle_float", next_loops: int = 1) -> None:
        self._stop_roaming()
        self._post_wake_action = next_action
        self._post_wake_loops = max(1, next_loops)
        if self.state == "sleep_wake":
            return
        if self.state in CRESCENT_SLEEP_STATES:
            self.play_action("sleep_wake", loops=1, reset_idle_timer=True)
        else:
            self._dispatch_post_wake(self._post_wake_action, self._post_wake_loops)

    def _dispatch_post_wake(self, target_action: str, target_loops: int) -> None:
        if target_action == "spirit_interact":
            self.start_spirit_interaction()
        elif target_action == "roam":
            self.start_roaming()
        else:
            self.play_action(target_action, loops=target_loops, reset_idle_timer=True)

    def start_spirit_interaction(self) -> None:
        """Play spirit_enter -> (spirit_play) -> spirit_exit -> idle_float."""
        self._stop_roaming()
        self.play_action("spirit_enter", loops=1, reset_idle_timer=True)

    def _choose_roam_direction(self) -> tuple[int, int]:
        """Choose (dir_x, dir_y) among 6 directions; if embedded in an edge, walk back into screen."""
        min_x, max_x, min_y, max_y = self._window_bounds_for_entity()
        x, y = float(self.x()), float(self.y())

        # If currently half-embedded in left/right edge, force direction back into screen
        if x < min_x:
            dir_x = 1
        elif x > max_x:
            dir_x = -1
        else:
            margin_x = max(80.0, self.width() * 0.45)
            can_left = (x - min_x) >= margin_x
            can_right = (max_x - x) >= margin_x
            if can_left and can_right:
                dir_x = random.choice((-1, 1))
            elif can_left:
                dir_x = -1
            elif can_right:
                dir_x = 1
            else:
                dir_x = -1 if (x - min_x) > (max_x - x) else 1

        if y < min_y:
            dir_y = random.choice((0, 1))
        elif y > max_y:
            dir_y = random.choice((0, -1))
        else:
            margin_y = max(48.0, self.height() * 0.22)
            y_choices = [0]
            if (y - min_y) >= margin_y:
                y_choices.append(-1)
            if (max_y - y) >= margin_y:
                y_choices.append(1)
            dir_y = random.choice(y_choices)
        return dir_x, dir_y

    def start_roaming(self, forced_dir: tuple[int, int] | None = None) -> None:
        """Start 6-direction weightless roaming with calibrated turn deadzones."""
        if not self.roam_enabled or self._is_dragging or self._dock_side is not None or self.state in SLEEP_STATES:
            return
        self._cancel_pending_dock()
        self._stop_throwing()
        dir_x, dir_y = forced_dir if forced_dir is not None else self._choose_roam_direction()

        base_speed = float(self.config.get("roam_speed_px_per_sec", 135.0))
        scale_factor = self.height() / 280.0
        cruise_vx = base_speed * scale_factor
        v_ratio = float(self.config.get("roam_vertical_ratio", 0.38))

        self._roaming_active = True
        self._roam_dir_x = -1 if dir_x < 0 else 1
        self._roam_vx = self._roam_dir_x * cruise_vx
        self._roam_vy = dir_y * cruise_vx * v_ratio
        self._roam_pos_x = float(self.x())
        self._roam_pos_y = float(self.y())
        now = time.perf_counter()
        self._roam_phase_start = now
        self._roam_last_tick = now
        self._roam_phase = "enter"

        enter_clip = "run_left_enter" if self._roam_dir_x < 0 else "run_right_enter"
        self.play_action(enter_clip, loops=1, reset_idle_timer=True)
        self._roam_timer.start()

    def _stop_roaming(self) -> None:
        if self._roaming_active:
            self._roaming_active = False
            self._roam_timer.stop()

    @staticmethod
    def _smoothstep(t: float) -> float:
        t = max(0.0, min(1.0, t))
        return t * t * (3.0 - 2.0 * t)

    def _get_roam_timings(self) -> dict[str, float]:
        side = "run_left" if self._roam_dir_x < 0 else "run_right"
        defaults = DEFAULT_CONFIG["roam_timings"][side]
        return self.config.get("roam_timings", {}).get(side, defaults)

    def _on_roam_tick(self) -> None:
        if not self._roaming_active or not self.roam_enabled:
            self._stop_roaming()
            return

        now = time.perf_counter()
        dt = min(0.05, max(0.0, now - self._roam_last_tick))
        self._roam_last_tick = now
        elapsed = now - self._roam_phase_start

        timings = self._get_roam_timings()
        start_move_sec = float(timings.get("start_move_sec", 1.2))
        accel_sec = max(0.05, float(timings.get("accel_sec", 0.3)))
        stop_move_sec = float(timings.get("stop_move_sec", 2.4))
        decel_sec = max(0.05, float(timings.get("decel_sec", 0.35)))

        if self._roam_phase == "enter":
            if elapsed < start_move_sec:
                speed_mult = 0.0
            else:
                speed_mult = self._smoothstep((elapsed - start_move_sec) / accel_sec)
        elif self._roam_phase == "exit":
            if elapsed >= stop_move_sec:
                speed_mult = 0.0
            elif elapsed > (stop_move_sec - decel_sec):
                speed_mult = self._smoothstep((stop_move_sec - elapsed) / decel_sec)
            else:
                speed_mult = 1.0
        else:
            speed_mult = 1.0

        if speed_mult <= 0.0:
            return

        min_x, max_x, min_y, max_y = self._window_bounds_for_entity()

        new_x = self._roam_pos_x + self._roam_vx * speed_mult * dt
        new_y = self._roam_pos_y + self._roam_vy * speed_mult * dt

        # Bounce smoothly on top/bottom edges
        if new_y <= min_y and self._roam_vy < 0:
            new_y = min_y
            self._roam_vy = abs(self._roam_vy)
        elif new_y >= max_y and self._roam_vy > 0:
            new_y = max_y
            self._roam_vy = -abs(self._roam_vy)

        # Never cross left/right edges: clamp, zero horizontal velocity, and begin *_exit deceleration
        hit_lr = False
        if new_x <= min_x and self._roam_vx < 0:
            new_x = min_x
            hit_lr = True
        elif new_x >= max_x and self._roam_vx > 0:
            new_x = max_x
            hit_lr = True

        if hit_lr:
            self._roam_vx = 0.0
            self._roam_vy = 0.0
            if self._roam_phase != "exit":
                self._roam_phase = "exit"
                self._roam_phase_start = now
                exit_clip = "run_left_exit" if self._roam_dir_x < 0 else "run_right_exit"
                self.play_action(exit_clip, loops=1, reset_idle_timer=True)

        self._roam_pos_x = new_x
        self._roam_pos_y = new_y
        if self._roam_vx <= 0 and min_x <= new_x <= max_x:
            self._roam_pos_x = max(min_x, min(max_x, new_x))
        elif not (self._roam_pos_x < min_x and self._roam_vx > 0) and not (self._roam_pos_x > max_x and self._roam_vx < 0):
            self._roam_pos_x = max(min_x, min(max_x, new_x))
        if not (self._roam_pos_y < min_y and self._roam_vy > 0) and not (self._roam_pos_y > max_y and self._roam_vy < 0):
            self._roam_pos_y = max(min_y, min(max_y, new_y))
        self.move(round(self._roam_pos_x), round(self._roam_pos_y))

    def _menu_action_key_for_state(self, action: str) -> str:
        if action in CRESCENT_SLEEP_STATES:
            return "sleep_loop"
        if action in SPIRIT_STATES:
            return "spirit_interact"
        if action in ROAM_STATES:
            return "roam"
        return action

    def _sync_control_panel(self) -> None:
        if hasattr(self, "_control_panel") and self._control_panel.isVisible():
            self._control_panel.sync_from_pet()

    def set_auto_chain(self, enabled: bool) -> None:
        self.auto_chain_enabled = enabled
        self._auto_chain_action.setChecked(enabled)
        self.config["auto_chain_enabled"] = enabled
        save_config(self.config)
        if self.state not in SLEEP_STATES and self.state not in SPIRIT_STATES and self.state not in ROAM_STATES:
            self.play_action(self.state, reset_idle_timer=True)
        self._sync_control_panel()

    def set_roam_enabled(self, enabled: bool) -> None:
        self.roam_enabled = enabled
        self._roam_toggle_action.setChecked(enabled)
        self._action_menu_items["roam"].setEnabled(enabled)
        self.config["roam_enabled"] = enabled
        save_config(self.config)
        if not enabled:
            was_roaming = self._roaming_active or self.state in ROAM_STATES
            self._roam_vx = 0.0
            self._roam_vy = 0.0
            self._stop_roaming()
            if was_roaming:
                self.play_action("idle_float", reset_idle_timer=True)
        self._sync_control_panel()

    def set_throw_bounce_enabled(self, enabled: bool) -> None:
        self.throw_bounce_enabled = enabled
        self._throw_bounce_toggle_action.setChecked(enabled)
        self.config["throw_bounce_enabled"] = enabled
        save_config(self.config)
        if not enabled:
            self._stop_throwing()
            self._drag_history.clear()
        self._sync_control_panel()

    def set_speech_enabled(self, enabled: bool) -> None:
        self.speech_enabled = enabled
        self._speech_toggle_action.setChecked(enabled)
        self.config["speech_enabled"] = enabled
        save_config(self.config)
        if enabled:
            self._schedule_next_idle_speech()
        else:
            self._speech_idle_timer.stop()
            self._speech_bubble.hide_immediately()
        self._sync_control_panel()

    def set_sound_enabled(self, enabled: bool) -> None:
        self.sound_enabled = enabled
        self._sound_toggle_action.setChecked(enabled)
        self.config["sound_enabled"] = enabled
        save_config(self.config)
        self._sync_control_panel()

    def set_click_through_enabled(self, enabled: bool) -> None:
        self.click_through_enabled = enabled
        self._click_through_toggle_action.setChecked(enabled)
        self.config["click_through_enabled"] = enabled
        save_config(self.config)
        if enabled:
            self._is_dragging = False
            msg = "已开启鼠标穿透，可在右下角托盘图标右键关闭"
            if hasattr(self, "_tray") and self._tray.isVisible():
                self._tray.showMessage(
                    "哥伦比娅桌宠",
                    msg,
                    QSystemTrayIcon.MessageIcon.Information,
                    3500,
                )
            self.show_speech_text(msg, duration_sec=3.5)
        self._sync_control_panel()

    def set_auto_start_enabled(self, enabled: bool) -> None:
        ok = set_autostart_registered(enabled)
        actual = is_autostart_registered() if ok else self.auto_start_enabled
        self.auto_start_enabled = actual
        self._auto_start_toggle_action.setChecked(actual)
        self.config["auto_start_enabled"] = actual
        save_config(self.config)
        self._sync_control_panel()

    def open_quotes_file(self) -> None:
        qpath = ensure_quotes_file()
        try:
            os.startfile(str(qpath))
        except OSError as exc:
            print(f"Warning: failed to open quotes.txt ({exc}).")

    def _reload_quotes_if_needed(self) -> list[str]:
        ensure_quotes_file()
        try:
            mtime = QUOTES_PATH.stat().st_mtime
            if mtime != self._quotes_mtime:
                lines = QUOTES_PATH.read_text(encoding="utf-8").splitlines()
                parsed = [
                    line.strip()
                    for line in lines
                    if line.strip() and not line.lstrip().startswith("#")
                ]
                self._quotes = parsed if parsed else list(DEFAULT_QUOTES)
                self._quotes_mtime = mtime
        except OSError:
            if not self._quotes:
                self._quotes = list(DEFAULT_QUOTES)
        return self._quotes

    def _speech_anchor_global(self) -> QPoint:
        il, ir, it, _ = self._entity_insets_px()
        ent_w = max(1, self.width() - il - ir)
        ent_cx = self.x() + il + ent_w // 2
        ent_top = self.y() + it
        if self._dock_side == "left":
            avail = self._available_screen_rect()
            ent_cx = max(avail.left() + 56, ent_cx + round(ent_w * 0.28))
        elif self._dock_side == "right":
            avail = self._available_screen_rect()
            ent_cx = min(avail.right() - 56, ent_cx - round(ent_w * 0.28))
        return QPoint(ent_cx, ent_top)

    def _update_speech_bubble_position(self) -> None:
        if self._yielding_to_fullscreen:
            if self._speech_bubble.isVisible():
                self._speech_bubble.hide_immediately()
            return
        if self._speech_bubble.isVisible():
            self._speech_bubble.update_anchor(
                self._speech_anchor_global(),
                self._available_screen_rect(),
            )

    def show_speech_text(self, text: str, duration_sec: float = 3.5) -> None:
        if self._yielding_to_fullscreen:
            return
        self._speech_bubble.show_message(
            text,
            self._speech_anchor_global(),
            self._available_screen_rect(),
            duration_sec=duration_sec,
        )
        self._speech_bubble.raise_()

    def _show_random_speech(self, bypass_cooldown: bool = False) -> bool:
        if not self.speech_enabled:
            return False
        now = time.perf_counter()
        if not bypass_cooldown and (now - self._last_click_speech_time) < 3.5:
            return False
        quotes = self._reload_quotes_if_needed()
        if not quotes:
            return False
        self._last_click_speech_time = now
        self.show_speech_text(random.choice(quotes), duration_sec=3.5)
        return True

    def _schedule_next_idle_speech(self) -> None:
        if not self.speech_enabled:
            self._speech_idle_timer.stop()
            return
        delay_ms = random.randint(40_000, 85_000)
        self._speech_idle_timer.start(delay_ms)

    def _on_speech_idle_timeout(self) -> None:
        if (
            self.speech_enabled
            and not self._yielding_to_fullscreen
            and not self._is_dragging
            and not self._roaming_active
            and not self._is_throwing
            and self._dock_side is None
            and self.state not in SLEEP_STATES
        ):
            self._show_random_speech(bypass_cooldown=True)
        self._schedule_next_idle_speech()

    def _init_sound_effects(self) -> None:
        self._sound_effects.clear()
        sound_path = resolve_click_sound_path()
        if HAS_QT_MULTIMEDIA and sound_path.exists():
            url = QUrl.fromLocalFile(str(sound_path))
            for _ in range(3):
                fx = QSoundEffect(self)
                fx.setSource(url)
                fx.setVolume(self.sound_volume)
                self._sound_effects.append(fx)

    def _play_click_sound(self) -> None:
        if not self.sound_enabled:
            return
        sound_path = resolve_click_sound_path()
        if not sound_path.exists():
            return
        if HAS_QT_MULTIMEDIA:
            if not self._sound_effects:
                self._init_sound_effects()
            if self._sound_effects:
                fx = self._sound_effects[self._sound_pool_idx]
                self._sound_pool_idx = (self._sound_pool_idx + 1) % len(self._sound_effects)
                fx.setVolume(self.sound_volume)
                fx.play()
                return
        try:
            winsound.PlaySound(str(sound_path), winsound.SND_FILENAME | winsound.SND_ASYNC)
        except RuntimeError:
            pass

    def set_scale(self, scale_key: str) -> None:
        if scale_key not in self.scale_presets:
            return
        old_bottom_center = QPoint(self.x() + self.width() // 2, self.y() + self.height())
        self.scale_key = scale_key
        if scale_key in self._scale_menu_items:
            self._scale_menu_items[scale_key].setChecked(True)
        self.config["default_scale"] = scale_key
        save_config(self.config)
        self._apply_scale()
        nx = old_bottom_center.x() - self.width() // 2
        ny = old_bottom_center.y() - self.height()
        if self._dock_side is None:
            min_x, max_x, min_y, max_y = self._window_bounds_for_entity()
            nx = round(max(min_x, min(max_x, float(nx))))
            ny = round(max(min_y, min(max_y, float(ny))))
        self.move(nx, ny)
        self._roam_pos_x = float(self.x())
        self._roam_pos_y = float(self.y())
        self._update_speech_bubble_position()
        self._sync_control_panel()

    def set_always_on_top(self, enabled: bool) -> None:
        self.always_on_top = enabled
        self._top_action.setChecked(enabled)
        self.config["always_on_top"] = enabled
        save_config(self.config)
        self._yielding_to_fullscreen = False
        self._last_yield_fg_hwnd = 0
        self._apply_window_flags(initial=False)
        if enabled and self.yield_to_fullscreen:
            self._fullscreen_timer.start()
            self._on_fullscreen_check_tick()
        else:
            self._fullscreen_timer.stop()
        self._sync_control_panel()

    def set_yield_to_fullscreen(self, enabled: bool) -> None:
        self.yield_to_fullscreen = enabled
        self._yield_fullscreen_action.setChecked(enabled)
        self.config["yield_to_fullscreen"] = enabled
        save_config(self.config)
        if enabled and self.always_on_top:
            self._fullscreen_timer.start()
            self._on_fullscreen_check_tick()
        else:
            self._fullscreen_timer.stop()
            if self._yielding_to_fullscreen:
                self._apply_fullscreen_yield(False, 0)

    def _set_window_zorder(self, hwnd_insert_after: int, extra_flags: int = 0) -> None:
        hwnd = int(self.winId())
        if hwnd:
            ctypes.windll.user32.SetWindowPos(
                hwnd,
                hwnd_insert_after,
                0,
                0,
                0,
                0,
                SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE | extra_flags,
            )

    def _reinforce_topmost(self) -> None:
        if self.always_on_top and not self._yielding_to_fullscreen:
            self._set_window_zorder(HWND_TOPMOST, SWP_SHOWWINDOW)

    @staticmethod
    def _window_class_and_title(hwnd: int) -> tuple[str, str]:
        if not hwnd:
            return "", ""
        user32 = ctypes.windll.user32
        cls_buf = ctypes.create_unicode_buffer(256)
        user32.GetClassNameW(hwnd, cls_buf, 256)
        title_buf = ctypes.create_unicode_buffer(256)
        user32.GetWindowTextW(hwnd, title_buf, 256)
        return cls_buf.value.strip(), title_buf.value.strip()

    def _detect_fullscreen_on_same_monitor(self) -> tuple[bool, int]:
        user32 = ctypes.windll.user32
        shell32 = ctypes.windll.shell32
        pet_hwnd = int(self.winId())
        if not pet_hwnd:
            return False, 0

        own_hwnds = {pet_hwnd, int(self._speech_bubble.winId())}
        if hasattr(self, "_control_panel"):
            own_hwnds.add(int(self._control_panel.winId()))

        pet_mon = user32.MonitorFromWindow(pet_hwnd, MONITOR_DEFAULTTONEAREST)
        fg_hwnd = user32.GetForegroundWindow()
        if not fg_hwnd or fg_hwnd in own_hwnds:
            return False, 0

        # Exclude all windows belonging to our own process (dialogs, quote editors, popups)
        fg_pid = ctypes.c_ulong(0)
        user32.GetWindowThreadProcessId(fg_hwnd, ctypes.byref(fg_pid))
        if fg_pid.value == os.getpid():
            return False, 0

        if not user32.IsWindowVisible(fg_hwnd) or user32.IsIconic(fg_hwnd):
            return False, 0

        cls_name, title = self._window_class_and_title(fg_hwnd)
        # Never yield to desktop, taskbar, shell overlays, or untitled/empty-class wallpaper hosts
        if not cls_name or cls_name in DESKTOP_SHELL_CLASSES:
            return False, 0

        fg_mon = user32.MonitorFromWindow(fg_hwnd, MONITOR_DEFAULTTONEAREST)
        if fg_mon != pet_mon:
            return False, 0

        # 1. Exclusive fullscreen check (D3D / busy)
        qstate = ctypes.c_int(0)
        if shell32.SHQueryUserNotificationState(ctypes.byref(qstate)) == 0:
            if qstate.value in (QUNS_BUSY, QUNS_RUNNING_D3D_FULL_SCREEN):
                if title or qstate.value == QUNS_RUNNING_D3D_FULL_SCREEN:
                    return True, fg_hwnd

        # 2. Borderless fullscreen third-party app/game window (require non-empty title)
        if not title:
            return False, 0

        win_rect = ctypes.wintypes.RECT()
        if not user32.GetWindowRect(fg_hwnd, ctypes.byref(win_rect)):
            return False, 0
        mi = MONITORINFO()
        mi.cbSize = ctypes.sizeof(MONITORINFO)
        if not user32.GetMonitorInfoW(fg_mon, ctypes.byref(mi)):
            return False, 0

        mon_rect = mi.rcMonitor
        if (
            abs(win_rect.left - mon_rect.left) <= 2
            and abs(win_rect.top - mon_rect.top) <= 2
            and abs(win_rect.right - mon_rect.right) <= 2
            and abs(win_rect.bottom - mon_rect.bottom) <= 2
        ):
            return True, fg_hwnd
        return False, 0

    def _apply_fullscreen_yield(self, yielding: bool, fg_hwnd: int = 0) -> None:
        if not self.always_on_top:
            self._yielding_to_fullscreen = False
            self._last_yield_fg_hwnd = 0
            return
        if yielding:
            if not self._yielding_to_fullscreen or (fg_hwnd and fg_hwnd != self._last_yield_fg_hwnd):
                cls_name, title = self._window_class_and_title(fg_hwnd)
                print(
                    f"[ColumbinaPet] fullscreen_yield=True hwnd={fg_hwnd} class={cls_name!r} title={title!r}",
                    flush=True,
                )
                self._yielding_to_fullscreen = True
                self._last_yield_fg_hwnd = fg_hwnd
                self._set_window_zorder(HWND_NOTOPMOST)
                if fg_hwnd and fg_hwnd != int(self.winId()):
                    self._set_window_zorder(fg_hwnd)
                self._speech_bubble.hide_immediately()
        elif self._yielding_to_fullscreen:
            print("[ColumbinaPet] fullscreen_yield=False -> restoring HWND_TOPMOST", flush=True)
            self._yielding_to_fullscreen = False
            self._last_yield_fg_hwnd = 0
            self._reinforce_topmost()

    def _on_fullscreen_check_tick(self) -> None:
        if not self.always_on_top or not self.yield_to_fullscreen:
            if self._yielding_to_fullscreen:
                self._apply_fullscreen_yield(False, 0)
            return
        is_fs, fg_hwnd = self._detect_fullscreen_on_same_monitor()
        self._apply_fullscreen_yield(is_fs, fg_hwnd)

    def _pick_next_chain_action(self) -> str:
        weights_cfg: dict[str, float] = self.config.get("auto_chain_weights", {})
        candidates: list[str] = []
        weights: list[float] = []
        for action, w in weights_cfg.items():
            if w <= 0:
                continue
            if action == "roam" and (not self.roam_enabled or self._dock_side is not None):
                continue
            if action == "spirit_interact" and self._dock_side is not None:
                continue
            if action in ("spirit_interact", "roam") or action in self.video_paths:
                candidates.append(action)
                weights.append(float(w))
        if not candidates:
            return "idle_float"
        return random.choices(candidates, weights=weights, k=1)[0]

    def play_action(self, action: str, loops: int = 1, reset_idle_timer: bool = True) -> None:
        if action not in self.video_paths:
            return
        prev_state = self.state
        self.state = action
        self._remaining_loops = max(1, loops)
        if prev_state != action:
            print(f"[State] {prev_state} -> {action}", flush=True)

        menu_key = self._menu_action_key_for_state(action)

        if menu_key in self._action_menu_items:
            self._action_menu_items[menu_key].setChecked(True)
        self._sync_control_panel()

        is_transition = action in TRANSITION_CLIPS
        continuous_loop = (
            action in ("held_dangle", "doze_nod", "sleep_loop")
            or (not self.auto_chain_enabled and not is_transition)
        )
        self._active_generation = self._worker.play(self.video_paths[action], loop=continuous_loop)

        if reset_idle_timer and action not in SLEEP_STATES:
            self._reset_idle_timer()
        elif action in SLEEP_STATES:
            self._idle_sleep_timer.stop()

    def _on_decoded_frame(self, img: QImage, gen: int) -> None:
        if gen != self._active_generation:
            return
        self._current_image = img
        self.update()

    def _on_clip_finished(self, gen: int) -> None:
        if gen != self._active_generation:
            return
        self._remaining_loops -= 1
        if self._remaining_loops > 0:
            self._active_generation = self._worker.play(self.video_paths[self.state], loop=False)
            return

        # 3-stage sleep transitions
        if self.state == "sleep_enter":
            self.play_action("sleep_loop", reset_idle_timer=False)
            return
        if self.state == "sleep_wake":
            target_action = self._post_wake_action
            target_loops = self._post_wake_loops
            self._post_wake_action = "idle_float"
            self._post_wake_loops = 1
            self._dispatch_post_wake(target_action, target_loops)
            return

        # Spirit interaction sequence
        if self.state == "spirit_enter":
            if "spirit_play" in self.video_paths:
                self.play_action("spirit_play", loops=1, reset_idle_timer=True)
            else:
                self.play_action("spirit_exit", loops=1, reset_idle_timer=True)
            return
        if self.state == "spirit_play":
            self.play_action("spirit_exit", loops=1, reset_idle_timer=True)
            return
        if self.state == "spirit_exit":
            self.play_action("idle_float", loops=1, reset_idle_timer=True)
            return

        # 6-direction roaming sequence
        if self.state == "run_left_enter":
            if "run_left_loop" in self.video_paths:
                self._roam_phase = "loop"
                self._roam_phase_start = time.perf_counter()
                self.play_action("run_left_loop", loops=1, reset_idle_timer=True)
            else:
                self._roam_phase = "exit"
                self._roam_phase_start = time.perf_counter()
                self.play_action("run_left_exit", loops=1, reset_idle_timer=True)
            return
        if self.state == "run_left_loop":
            self._roam_phase = "exit"
            self._roam_phase_start = time.perf_counter()
            self.play_action("run_left_exit", loops=1, reset_idle_timer=True)
            return
        if self.state == "run_right_enter":
            if "run_right_loop" in self.video_paths:
                self._roam_phase = "loop"
                self._roam_phase_start = time.perf_counter()
                self.play_action("run_right_loop", loops=1, reset_idle_timer=True)
            else:
                self._roam_phase = "exit"
                self._roam_phase_start = time.perf_counter()
                self.play_action("run_right_exit", loops=1, reset_idle_timer=True)
            return
        if self.state == "run_right_loop":
            self._roam_phase = "exit"
            self._roam_phase_start = time.perf_counter()
            self.play_action("run_right_exit", loops=1, reset_idle_timer=True)
            return
        if self.state in ("run_left_exit", "run_right_exit"):
            self._stop_roaming()
            self.play_action("idle_float", loops=1, reset_idle_timer=True)
            return

        if not self.auto_chain_enabled:
            return

        next_action = self._pick_next_chain_action()
        if next_action == "spirit_interact":
            self.start_spirit_interaction()
        elif next_action == "roam":
            self.start_roaming()
        else:
            self.play_action(next_action, loops=1, reset_idle_timer=False)

    def _reset_idle_timer(self) -> None:
        timeout_sec = float(self.config.get("idle_sleep_timeout_sec", 60))
        if timeout_sec > 0:
            self._idle_sleep_timer.start(int(timeout_sec * 1000))

    def _on_idle_timeout(self) -> None:
        if not self._is_dragging and not self._roaming_active and self.state not in SLEEP_STATES:
            self.start_sleep_sequence()

    def _is_opaque_at(self, local_pos: QPoint) -> bool:
        """Return True if current frame has alpha >= ALPHA_HIT_THRESHOLD inside visible clip rect (inverse-mapped)."""
        if self._current_image.isNull() or self.width() <= 0 or self.height() <= 0:
            return True
        if not self.rect().contains(local_pos):
            return False
        if (self.allow_edge_embed or self._dock_side is not None) and not self._is_dragging:
            if not self._visible_clip_rect().contains(local_pos):
                return False

        t = self._build_render_transform()
        if not t.isIdentity():
            inv_t, ok = t.inverted()
            if ok:
                mapped = inv_t.map(QPointF(local_pos))
                mx, my = mapped.x(), mapped.y()
            else:
                mx, my = float(local_pos.x()), float(local_pos.y())
        else:
            mx, my = float(local_pos.x()), float(local_pos.y())

        if mx < 0.0 or mx >= self.width() or my < 0.0 or my >= self.height():
            return False

        img = self._current_image
        iw, ih = img.width(), img.height()
        px = min(iw - 1, max(0, int(mx * iw / self.width())))
        py = min(ih - 1, max(0, int(my * ih / self.height())))

        x0 = max(0, px - ALPHA_HIT_RADIUS_PX)
        x1 = min(iw - 1, px + ALPHA_HIT_RADIUS_PX)
        y0 = max(0, py - ALPHA_HIT_RADIUS_PX)
        y1 = min(ih - 1, py + ALPHA_HIT_RADIUS_PX)

        for iy in range(y0, y1 + 1):
            for ix in range(x0, x1 + 1):
                if qAlpha(img.pixel(ix, iy)) >= ALPHA_HIT_THRESHOLD:
                    return True
        return False

    def nativeEvent(self, eventType, message):  # noqa: N802, N803
        if eventType == b"windows_generic_MSG" and message is not None:
            msg_id = ctypes.c_uint.from_address(int(message) + ctypes.sizeof(ctypes.c_void_p)).value
            if msg_id == WM_NCHITTEST:
                if self.click_through_enabled:
                    return True, HTTRANSPARENT
                if self._is_dragging:
                    return False, 0
                local_pos = self.mapFromGlobal(QCursor.pos())
                if not self._is_opaque_at(local_pos):
                    return True, HTTRANSPARENT
                return False, 0
        return False, 0

    def set_edge_dock_enabled(self, enabled: bool) -> None:
        self.edge_dock_enabled = enabled
        self._edge_dock_toggle_action.setChecked(enabled)
        self.config["edge_dock_enabled"] = enabled
        save_config(self.config)
        if not enabled and self._dock_side is not None:
            self._exit_dock(slide_back=True)
        self._sync_control_panel()

    def _compute_dock_target_pos(self, side: str, ratio: float) -> QPointF:
        ex_min, ex_max, ey_min, ey_max = self._window_bounds_for_entity()
        il, ir, _, _ = self._entity_insets_px()
        ent_w = max(1, self.width() - il - ir)
        cy = max(ey_min, min(ey_max, float(self.y())))
        if side == "left":
            return QPointF(ex_min - round(ent_w * ratio), cy)
        return QPointF(ex_max + round(ent_w * ratio), cy)

    def _dock_tilt_for(self, side: str | None, hovered: bool) -> float:
        if side == "left":
            key = "dock_hover_tilt_deg" if hovered else "dock_tilt_deg"
            return float(self.config.get(key, 38.0 if hovered else 45.0))
        if side == "right":
            key = "dock_hover_tilt_deg" if hovered else "dock_tilt_deg"
            return -float(self.config.get(key, 38.0 if hovered else 45.0))
        return 0.0

    def _detect_snap_edge(self) -> str | None:
        """Only detect left or right wall proximity; top/bottom never dock."""
        if not self.edge_dock_enabled:
            return None
        ex_min, ex_max, _, _ = self._window_bounds_for_entity()
        margin = float(self.config.get("dock_snap_margin_px", 20))
        d_left = self.x() - ex_min
        d_right = ex_max - self.x()
        if d_left <= margin and d_left <= d_right:
            return "left"
        if d_right <= margin:
            return "right"
        return None

    def _cancel_pending_dock(self) -> None:
        self._pending_dock_side = None
        self._dock_delay_timer.stop()

    def _schedule_dock(self, side: str) -> None:
        self._pending_dock_side = side
        delay_ms = max(50, round(float(self.config.get("dock_delay_sec", 2.0)) * 1000))
        self._dock_delay_timer.start(delay_ms)

    def _on_dock_delay_timeout(self) -> None:
        side = self._pending_dock_side
        self._pending_dock_side = None
        if not self.edge_dock_enabled or self._is_dragging or self._roaming_active or self._is_throwing:
            return
        if side in ("left", "right") and self._detect_snap_edge() == side:
            self._enter_dock(side)

    def _enter_dock(self, side: str) -> None:
        self._stop_roaming()
        self._stop_throwing()
        self._dock_side = side
        self._dock_hovered = False
        self._dock_hover_leave_timer.stop()
        tucked_ratio = float(self.config.get("dock_tucked_ratio", 0.72))
        self._dock_target_pos = self._compute_dock_target_pos(side, tucked_ratio)
        self._dock_pos_x = float(self.x())
        self._dock_pos_y = float(self.y())
        self._dock_impact_pending = True
        self._tilt_target = self._dock_tilt_for(side, hovered=False)
        self._dock_poll_timer.start()
        self._ensure_physics_running()

    def _exit_dock(self, slide_back: bool = True, pending_action: tuple[str, int] | None = None) -> None:
        self._dock_side = None
        self._dock_hovered = False
        self._dock_hover_leave_timer.stop()
        self._dock_poll_timer.stop()
        self._dock_impact_pending = False
        self._tilt_target = 0.0
        self._pending_after_undock = pending_action
        if slide_back:
            ex_min, ex_max, ey_min, ey_max = self._window_bounds_for_entity()
            tx = max(ex_min, min(ex_max, float(self.x())))
            ty = max(ey_min, min(ey_max, float(self.y())))
            self._dock_pos_x = float(self.x())
            self._dock_pos_y = float(self.y())
            self._dock_target_pos = QPointF(tx, ty)
        else:
            self._dock_target_pos = None
        self._ensure_physics_running()

    def _clear_dock_state(self) -> None:
        self._dock_side = None
        self._dock_hovered = False
        self._dock_target_pos = None
        self._dock_impact_pending = False
        self._pending_after_undock = None
        self._tilt_angle = 0.0
        self._tilt_target = 0.0
        self._dock_hover_leave_timer.stop()
        self._dock_poll_timer.stop()

    def _set_dock_hovered(self, hovered: bool) -> None:
        if self._dock_side is None or self._dock_hovered == hovered:
            return
        self._dock_hovered = hovered
        ratio = float(self.config.get("dock_hover_ratio" if hovered else "dock_tucked_ratio", 0.45 if hovered else 0.72))
        self._dock_target_pos = self._compute_dock_target_pos(self._dock_side, ratio)
        self._dock_pos_x = float(self.x())
        self._dock_pos_y = float(self.y())
        self._tilt_target = self._dock_tilt_for(self._dock_side, hovered=hovered)
        if hovered:
            self._trigger_spring(dq=0.06, dvq=-0.5, pivot=(0.5, 0.5))
        self._ensure_physics_running()

    def _on_dock_hover_poll(self) -> None:
        if self._dock_side is None or self._is_dragging:
            return
        local_pos = self.mapFromGlobal(QCursor.pos())
        inside = self._is_opaque_at(local_pos)
        if inside:
            self._dock_hover_leave_timer.stop()
            if not self._dock_hovered:
                self._set_dock_hovered(True)
        else:
            if self._dock_hovered and not self._dock_hover_leave_timer.isActive():
                delay_ms = max(50, round(float(self.config.get("dock_hover_leave_delay_sec", 0.45)) * 1000))
                self._dock_hover_leave_timer.start(delay_ms)

    def _on_dock_hover_leave_timeout(self) -> None:
        if self._dock_side is not None and not self._is_dragging:
            self._set_dock_hovered(False)

    def _build_render_transform(self) -> QTransform:
        """Build unified QTransform for rotation (tilt_angle) + jelly squash (sx, sy)."""
        t = QTransform()
        has_tilt = abs(self._tilt_angle) >= 0.05
        has_squish = self.squish_enabled and abs(self._q) >= 0.001
        if not has_tilt and not has_squish:
            return t

        if has_tilt:
            il, ir, it, ib = self._entity_insets_px()
            ent_cx = il + (self.width() - il - ir) * 0.5
            ent_cy = it + (self.height() - it - ib) * 0.5
            t.translate(ent_cx, ent_cy)
            t.rotate(self._tilt_angle)
            t.translate(-ent_cx, -ent_cy)

        if has_squish:
            sx = 1.0 + self._q
            sy = 1.0 / sx
            px = self._pivot_norm[0] * self.width()
            py = self._pivot_norm[1] * self.height()
            t.translate(px, py)
            t.scale(sx, sy)
            t.translate(-px, -py)

        return t

    def _ensure_physics_running(self) -> None:
        if not self._physics_timer.isActive():
            self._physics_last_tick = time.perf_counter()
            self._physics_timer.start()

    def _trigger_spring(self, dq: float = 0.0, dvq: float = 0.0, pivot: tuple[float, float] | None = None) -> None:
        if not self.squish_enabled or self._is_dragging:
            return
        if pivot is not None:
            self._pivot_norm = pivot
        self._wall_squishing = False
        self._q = max(-0.22, min(0.25, self._q + dq))
        self._vq = max(-12.0, min(12.0, self._vq + dvq))
        self._ensure_physics_running()
        self.update()

    def _stop_throwing(self) -> None:
        if self._is_throwing:
            self._is_throwing = False
            self._throw_vx = 0.0
            self._throw_vy = 0.0

    def _on_physics_tick(self) -> None:
        now = time.perf_counter()
        dt = min(0.033, max(0.001, now - self._physics_last_tick))
        self._physics_last_tick = now

        need_repaint = False

        # 1. Step 60 FPS damped jelly spring (zeroed out while dragging)
        if self._is_dragging:
            if self._q != 0.0 or self._vq != 0.0:
                self._q = 0.0
                self._vq = 0.0
                need_repaint = True
        elif self.squish_enabled and not self._wall_squishing:
            if abs(self._q) >= 0.001 or abs(self._vq) >= 0.001:
                k = float(self.config.get("spring_stiffness", 260.0))
                d = float(self.config.get("spring_damping", 14.0))
                a = -k * self._q - d * self._vq
                self._vq += a * dt
                self._q = max(-0.22, min(0.25, self._q + self._vq * dt))
                if abs(self._q) < 0.001 and abs(self._vq) < 0.001:
                    self._q = 0.0
                    self._vq = 0.0
                need_repaint = True

        # 2. Step smooth tilt_angle toward _tilt_target
        if abs(self._tilt_target - self._tilt_angle) >= 0.05:
            tilt_blend = 1.0 - math.exp(-12.0 * dt)
            self._tilt_angle += (self._tilt_target - self._tilt_angle) * tilt_blend
            if abs(self._tilt_target - self._tilt_angle) < 0.05:
                self._tilt_angle = self._tilt_target
            need_repaint = True
        elif self._tilt_angle != self._tilt_target:
            self._tilt_angle = self._tilt_target
            need_repaint = True

        # 3. Step smooth dock slide / undock slide
        if self._dock_target_pos is not None and not self._is_dragging:
            slide_blend = 1.0 - math.exp(-12.0 * dt)
            tx, ty = self._dock_target_pos.x(), self._dock_target_pos.y()
            self._dock_pos_x += (tx - self._dock_pos_x) * slide_blend
            self._dock_pos_y += (ty - self._dock_pos_y) * slide_blend
            if math.hypot(tx - self._dock_pos_x, ty - self._dock_pos_y) < 0.8:
                self._dock_pos_x, self._dock_pos_y = tx, ty
                self.move(round(tx), round(ty))
                self._dock_target_pos = None
                if self._dock_impact_pending:
                    self._dock_impact_pending = False
                    self._trigger_spring(dq=0.05, dvq=-0.4, pivot=(0.5, 0.5))
                if self._pending_after_undock is not None:
                    act, loops = self._pending_after_undock
                    self._pending_after_undock = None
                    if loops > 1:
                        self.play_action(act, loops=loops, reset_idle_timer=True)
                    else:
                        self._execute_menu_action(act)
            else:
                self.move(round(self._dock_pos_x), round(self._dock_pos_y))
            need_repaint = True

        # 4. Step inertia throw / glide & entity-bound wall bounce
        if self._is_throwing:
            self._step_throw(dt)

        if need_repaint:
            self.update()
        if self._speech_bubble.isVisible():
            self._update_speech_bubble_position()

        spring_active = (
            self.squish_enabled
            and not self._is_dragging
            and not self._wall_squishing
            and (abs(self._q) >= 0.001 or abs(self._vq) >= 0.001)
        )
        tilt_active = abs(self._tilt_target - self._tilt_angle) >= 0.05
        dock_sliding = self._dock_target_pos is not None and not self._is_dragging
        if not spring_active and not tilt_active and not dock_sliding and not self._is_throwing:
            self._physics_timer.stop()

    def _step_throw(self, dt: float) -> None:
        air_drag = float(self.config.get("throw_air_drag", 1.35))
        decay = math.exp(-air_drag * dt)
        self._throw_vx *= decay
        self._throw_vy *= decay

        min_x, max_x, min_y, max_y = self._window_bounds_for_entity()
        rest = float(self.config.get("throw_restitution", 0.75))

        new_x = self._throw_pos_x + self._throw_vx * dt
        new_y = self._throw_pos_y + self._throw_vy * dt

        if new_x <= min_x and self._throw_vx < 0 and self._throw_pos_x >= min_x:
            new_x = min_x
            self._throw_vx = abs(self._throw_vx) * rest
            self._trigger_spring(dq=-0.14, dvq=-0.8, pivot=(self._inset_left, 0.5))
        elif new_x >= max_x and self._throw_vx > 0 and self._throw_pos_x <= max_x:
            new_x = max_x
            self._throw_vx = -abs(self._throw_vx) * rest
            self._trigger_spring(dq=-0.14, dvq=-0.8, pivot=(1.0 - self._inset_right, 0.5))

        if new_y <= min_y and self._throw_vy < 0 and self._throw_pos_y >= min_y:
            new_y = min_y
            self._throw_vy = abs(self._throw_vy) * rest
            self._trigger_spring(dq=0.14, dvq=0.8, pivot=(0.5, self._inset_top))
        elif new_y >= max_y and self._throw_vy > 0 and self._throw_pos_y <= max_y:
            new_y = max_y
            self._throw_vy = -abs(self._throw_vy) * rest
            self._trigger_spring(dq=0.14, dvq=0.8, pivot=(0.5, 1.0 - self._inset_bottom))

        # Only clamp once inside screen bounds (allow gliding out from an embedded edge)
        if self._throw_pos_x >= min_x and new_x < min_x:
            new_x = min_x
        if self._throw_pos_x <= max_x and new_x > max_x:
            new_x = max_x
        if self._throw_pos_y >= min_y and new_y < min_y:
            new_y = min_y
        if self._throw_pos_y <= max_y and new_y > max_y:
            new_y = max_y

        self._throw_pos_x = new_x
        self._throw_pos_y = new_y
        self.move(round(self._throw_pos_x), round(self._throw_pos_y))

        if math.hypot(self._throw_vx, self._throw_vy) < 12.0:
            self._stop_throwing()
            if not self._is_dragging and self.state == "held_dangle":
                self.play_action("idle_float", reset_idle_timer=True)
            else:
                self._reset_idle_timer()

    def paintEvent(self, event) -> None:  # noqa: N802
        if self._current_image.isNull():
            return
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)
        if self.allow_edge_embed or self._dock_side is not None:
            painter.setClipRect(self._visible_clip_rect())
        t = self._build_render_transform()
        if not t.isIdentity():
            painter.setTransform(t, combine=False)
        painter.drawImage(self.rect(), self._current_image)

    def _begin_press_interaction(self, event: QMouseEvent) -> None:
        self._stop_throwing()
        self._cancel_pending_dock()
        self._press_global_pos = event.globalPosition()
        self._drag_offset = event.globalPosition() - QPointF(self.frameGeometry().topLeft())
        self._is_dragging = False
        self._wall_squishing = False
        self._drag_history.clear()
        if self.throw_bounce_enabled:
            self._drag_history.append((time.perf_counter(), float(self.x()), float(self.y())))
        self._trigger_spring(dq=0.08, dvq=0.0, pivot=(0.5, 1.0 - self._inset_bottom))
        self._play_click_sound()

    def mousePressEvent(self, event: QMouseEvent) -> None:  # noqa: N802
        if event.button() == Qt.MouseButton.LeftButton:
            if not self._is_opaque_at(event.position().toPoint()):
                event.ignore()
                return
            self._begin_press_interaction(event)
            event.accept()

    def mouseMoveEvent(self, event: QMouseEvent) -> None:  # noqa: N802
        if event.buttons() & Qt.MouseButton.LeftButton:
            if not self._is_dragging:
                if (event.globalPosition() - self._press_global_pos).manhattanLength() >= DRAG_THRESHOLD_PX:
                    self._is_dragging = True
                    self._suppress_next_single_click = False
                    self._single_click_timer.stop()
                    self._stop_roaming()
                    self._stop_throwing()
                    self._q = 0.0
                    self._vq = 0.0
                    self._wall_squishing = False
                    self.update()
                    self.play_action("held_dangle", reset_idle_timer=True)
            if self._is_dragging:
                raw_target = event.globalPosition() - self._drag_offset
                min_x, max_x, min_y, max_y = self._window_bounds_for_drag()
                clamped_x = max(min_x, min(max_x, raw_target.x()))
                clamped_y = max(min_y, min(max_y, raw_target.y()))
                self._q = 0.0
                self._vq = 0.0
                self._wall_squishing = False
                self.move(round(clamped_x), round(clamped_y))

                if self.throw_bounce_enabled:
                    self._drag_history.append((time.perf_counter(), clamped_x, clamped_y))

                # If docked and dragged back well inside screen, undock & straighten
                if self._dock_side is not None:
                    ex_min, ex_max, ey_min, ey_max = self._window_bounds_for_entity()
                    margin = float(self.config.get("dock_snap_margin_px", 20))
                    if (
                        (ex_min + margin) < clamped_x < (ex_max - margin)
                        and (ey_min + margin) < clamped_y < (ey_max - margin)
                    ):
                        self._exit_dock(slide_back=False)

                self._reset_idle_timer()
            event.accept()

    def _compute_drag_release_velocity(self) -> tuple[float, float]:
        if not self.throw_bounce_enabled or len(self._drag_history) < 2:
            return 0.0, 0.0
        now, x1, y1 = self._drag_history[-1]
        # Find earliest sample within ~80ms window
        ref = self._drag_history[0]
        for sample in self._drag_history:
            if now - sample[0] <= 0.09:
                ref = sample
                break
        dt = now - ref[0]
        if dt <= 0.005:
            return 0.0, 0.0
        vx = (x1 - ref[1]) / dt
        vy = (y1 - ref[2]) / dt
        max_spd = float(self.config.get("throw_max_speed", 900.0))
        spd = math.hypot(vx, vy)
        if spd > max_spd > 0:
            scale = max_spd / spd
            vx *= scale
            vy *= scale
        return vx, vy

    def mouseReleaseEvent(self, event: QMouseEvent) -> None:  # noqa: N802
        if event.button() == Qt.MouseButton.LeftButton:
            if self._is_dragging:
                self._is_dragging = False
                self._suppress_next_single_click = False
                self._q = 0.0
                self._vq = 0.0
                self._wall_squishing = False
                launched_throw = False
                if self.throw_bounce_enabled:
                    vx, vy = self._compute_drag_release_velocity()
                    min_spd = float(self.config.get("throw_min_speed", 140.0))
                    ex_min, ex_max, ey_min, ey_max = self._window_bounds_for_entity()
                    in_wall_push = (
                        (self.x() < ex_min and vx <= 0)
                        or (self.x() > ex_max and vx >= 0)
                        or (self.y() < ey_min and vy <= 0)
                        or (self.y() > ey_max and vy >= 0)
                    )
                    if not in_wall_push and math.hypot(vx, vy) > min_spd:
                        if self._dock_side is not None:
                            self._exit_dock(slide_back=False)
                        self._is_throwing = True
                        self._throw_vx = vx
                        self._throw_vy = vy
                        self._throw_pos_x = float(self.x())
                        self._throw_pos_y = float(self.y())
                        self.play_action("idle_float", reset_idle_timer=True)
                        self._ensure_physics_running()
                        launched_throw = True

                if not launched_throw:
                    snap_side = self._detect_snap_edge()
                    if snap_side is not None:
                        self.play_action("idle_float", reset_idle_timer=True)
                        if self._dock_side == snap_side:
                            self._enter_dock(snap_side)
                        else:
                            self._schedule_dock(snap_side)
                    else:
                        self._cancel_pending_dock()
                        if self._dock_side is not None:
                            self._exit_dock(slide_back=False)
                        self.play_action("idle_float", reset_idle_timer=True)
            else:
                self._trigger_spring(dq=0.14, dvq=-1.8, pivot=(0.5, 1.0 - self._inset_bottom))
                self._show_random_speech(bypass_cooldown=False)
                if self._suppress_next_single_click:
                    self._suppress_next_single_click = False
                else:
                    delay = min(QApplication.doubleClickInterval(), 220)
                    self._single_click_timer.start(delay)
            event.accept()

    def mouseDoubleClickEvent(self, event: QMouseEvent) -> None:  # noqa: N802
        if event.button() == Qt.MouseButton.LeftButton:
            if not self._is_opaque_at(event.position().toPoint()):
                event.ignore()
                return
            self._single_click_timer.stop()
            self._suppress_next_single_click = True
            self._begin_press_interaction(event)
            self._stop_roaming()
            self._reset_idle_timer()
            sing_loops = max(1, int(self.config.get("double_click_sing_loops", 2)))
            if self._dock_side is not None:
                self._exit_dock(slide_back=True, pending_action=("sing_hum", sing_loops))
                event.accept()
                return
            if self.state in CRESCENT_SLEEP_STATES:
                self.wake_from_sleep("sing_hum", sing_loops)
            elif self.state == "sleep_wake":
                self._post_wake_action = "sing_hum"
                self._post_wake_loops = sing_loops
            else:
                self.play_action("sing_hum", loops=sing_loops, reset_idle_timer=True)
            event.accept()

    def _handle_single_click(self) -> None:
        self._stop_roaming()
        self._reset_idle_timer()
        if self._dock_side is not None:
            # Keep docked on single click; jelly bounce already fired on release
            return
        if self.state in CRESCENT_SLEEP_STATES:
            self.wake_from_sleep("idle_float", 1)
        elif self.state == "sleep_wake":
            return
        elif self.state == "doze_nod":
            self.play_action("idle_float", reset_idle_timer=True)
        else:
            self.play_action("wave_hello", loops=1, reset_idle_timer=True)

    def contextMenuEvent(self, event) -> None:  # noqa: N802
        if not self._is_opaque_at(event.pos()):
            event.ignore()
            return
        self._control_panel.popup_at(event.globalPos())
        event.accept()

    def moveEvent(self, event) -> None:  # noqa: N802
        super().moveEvent(event)
        self._update_speech_bubble_position()

    def closeEvent(self, event) -> None:  # noqa: N802
        self._stop_roaming()
        self._stop_throwing()
        self._cancel_pending_dock()
        self._fullscreen_timer.stop()
        self._speech_idle_timer.stop()
        self._speech_bubble.hide_immediately()
        self._dock_poll_timer.stop()
        self._dock_hover_leave_timer.stop()
        self._physics_timer.stop()
        self._worker.stop()
        super().closeEvent(event)


def main() -> int:
    mutex_handle = acquire_single_instance_mutex()
    if mutex_handle is None:
        print("[ColumbinaPet] Another instance is already running; exiting.", flush=True)
        return 0
    try:
        app = QApplication(sys.argv)
        app.setQuitOnLastWindowClosed(False)
        icon_path = resolve_icon_path()
        if icon_path.exists():
            app.setWindowIcon(QIcon(str(icon_path)))
        config = load_config()
        pet = ColumbinaPet(config)
        pet.show()
        pet.raise_()
        print(
            f"[ColumbinaPet] Started: pos=({pet.x()}, {pet.y()}), "
            f"size=({pet.width()}x{pet.height()}), dpr={pet.devicePixelRatioF():.2f}, "
            f"insets=({pet._inset_left:.3f}, {pet._inset_right:.3f}, {pet._inset_top:.3f}, {pet._inset_bottom:.3f}), "
            f"fps={pet._native_fps:.2f}, always_on_top={pet.always_on_top}, "
            f"auto_chain={pet.auto_chain_enabled}, roam_enabled={pet.roam_enabled}, "
            f"squish={pet.squish_enabled}, throw_bounce={pet.throw_bounce_enabled}, "
            f"clips={len(pet.video_paths)}, visible={pet.isVisible()}",
            flush=True,
        )
        return app.exec()
    finally:
        ctypes.windll.kernel32.CloseHandle(mutex_handle)


if __name__ == "__main__":
    sys.exit(main())
