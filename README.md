# GameSpace Turbo — Android APK (Full UI Offline)

Ứng dụng Android gốc (Kotlin + WebView Full UI) tích hợp sẵn giao diện GameSpace Turbo, icon mới và tự động build file `.apk` qua GitHub Actions — **không cần Render hay server**.

## Tính năng
- Giao diện giống bản web `http://127.0.0.1:8765` (Game Space, Game Turbo Engine, Cloud Save, Phụ huynh, Admin).
- Quét & mở game thật đã cài trên Android (`PackageManager`).
- Dọn RAM nền thật (`ActivityManager`), đo nhiệt độ pin/mức pin/RAM thật (`BatteryManager`).
- Thanh nổi Game Turbo (`SYSTEM_ALERT_WINDOW`), bật/tắt Không làm phiền (DND) và Tâm ngắm (Crosshair).
- Icon app đầy đủ mọi độ phân giải (`mdpi` → `xxxhdpi`, vuông & bo tròn).

## Cách tải file `.apk`
Vào tab **Actions** trên GitHub → chọn **Build Android APK** → tải **`GameSpaceTurbo-Android-APK`** ở mục **Artifacts**, giải nén lấy **`app-debug.apk`** để cài đặt.
