# iml-deskclock

Minimalist Bento desk clock & Linux companion deck for Android, styled after **iml-shell** (`#15171B` dark charcoal surface with `#FF786F` coral accents). Built with Kotlin & Jetpack Compose (`minSdk 29`).

## Features

- **AMOLED Burn-in Protection:** Subtle random pixel shift every 60 seconds with full-bleed display cutout support (`SHORT_EDGES`).
- **Adaptive Brightness:** Vertical swipe on the left half of the screen for smooth dimming, plus a one-tap **Night Dim** toggle (`2%` brightness).
- **Focus Timer (Pomodoro):** Quick-cycle presets (`25M`, `50M`, `5M`, `15M`) with visual progress bar and haptic completion alert.
- **Dual-Source Media Deck (`SRC: PC` / `SRC: PHONE`):**
  - **PC Mode:** Displays active track metadata and controls Linux MPRIS players (`playerctl`) over Wi-Fi.
  - **Phone Mode:** Reads local media sessions via `NotificationListenerService` with scrolling marquee titles.
- **Live PC Telemetry:** Real-time CPU and RAM usage pill streamed from Linux alongside device battery/charging status.
- **Zero-Config Wi-Fi Auto-Discovery:** Automatically finds the Linux host over local Wi-Fi (UDP `8766` + HTTP `8765`), with manual IP override and `adb reverse` fallback.

---

## 1. Android App Installation

### Option A: Install Prebuilt APK
1. Download the latest `iml-deskclock-v0.4.0.apk` from the **Releases** page onto your Android device and install it.
2. *(Optional — for `SRC: PHONE` local track titles)* Tap the **`GRANT`** pill on the **MEDIA** card to enable Notification Access for `iml-deskclock`.
   - **HyperOS / MIUI note:** If the toggle is grayed out for sideloaded APKs, open *Settings -> Apps -> Manage apps -> iml-deskclock -> top-right menu (3 dots) -> Allow restricted settings*, then enable Notification Access.

### Option B: Build from Source (CLI)
Requires **JDK 17** and **Android SDK** (`compileSdk 35` / `minSdk 29`).

```bash
git clone https://github.com/<your-username>/iml-deskclock.git
cd iml-deskclock
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

---

## 2. Linux Companion Bridge Setup

The companion script (`bridge/iml-bridge.py`) uses only the Python 3 standard library plus `playerctl` for MPRIS media control.

### Install Dependencies (Arch / CachyOS)
```bash
sudo pacman -S --needed python playerctl
```

### Run the Bridge Daemon
```bash
mkdir -p ~/.local/bin
cp bridge/iml-bridge.py ~/.local/bin/iml-bridge.py
chmod +x ~/.local/bin/iml-bridge.py
python3 ~/.local/bin/iml-bridge.py
```

#### Autostart with Quickshell (`iml-shell`)
Create `services/Bridge/Bridge.qml` and register it inside `core/Shell.qml`:

```qml
import QtQuick
import Quickshell
import Quickshell.Io

QtObject {
    id: service
    readonly property string homeDir: Quickshell.env("HOME") ?? ""
    property Process bridgeProcess: Process {
        command: ["python3", service.homeDir + "/.local/bin/iml-bridge.py"]
        running: service.homeDir !== ""
    }
}
```

#### Autostart with Hyprland (`execs.lua`)
```lua
hl.exec_cmd([[
    bash -c '
        lock="${XDG_RUNTIME_DIR:-/tmp}/iml-bridge.lock"
        exec 9>"$lock"
        flock -n 9 || exit 0
        exec python3 "$HOME/.local/bin/iml-bridge.py"
    '
]])
```

---

## 3. Connecting Phone & PC

### Wi-Fi Mode (Recommended)
1. Connect both your Android device and Linux PC to the same Wi-Fi network (or mobile hotspot).
2. Open `iml-deskclock` — it broadcasts a discovery packet on UDP `8766` and connects to HTTP `8765` automatically within 1–2 seconds.
3. If your network blocks UDP broadcast (e.g., VPN / Tailscale), tap the **`PC OFFLINE`** pill at the top to enter your PC IP manually.
4. **Firewall note:** If using `ufw` or `firewalld`, allow ports `8765/tcp` and `8766/udp`:
   ```bash
   sudo ufw allow 8765/tcp && sudo ufw allow 8766/udp
   ```

### USB Cable Fallback (`adb reverse`)
If Wi-Fi is unavailable, connect via USB with USB Debugging enabled and run:
```bash
adb reverse tcp:8765 tcp:8765
```