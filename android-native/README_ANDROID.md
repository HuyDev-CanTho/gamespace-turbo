# GameSpace Turbo — Native Android App (Kotlin)

Đây là mã nguồn **ứng dụng Android gốc (Kotlin)** có thể chạy thật trên điện thoại Android:

## Các tính năng hoạt động thật 100% trên Android
1. **Tự động quét & đồng bộ game đã cài (`GameScanner.kt`):** Đọc danh sách game thật qua `PackageManager` (`CATEGORY_GAME` + danh sách prefix nhà phát hành).
2. **Tự phát hiện khi tải game mới (`PackageInstallReceiver.kt`):** Lắng nghe `ACTION_PACKAGE_ADDED` / `ACTION_PACKAGE_REMOVED` để tự động đồng bộ ngay khi bạn cài/gỡ game mới.
3. **Thanh nổi Game Turbo bên cạnh khi đang chơi (`TurboOverlayService.kt`):**
   - `SYSTEM_ALERT_WINDOW` hiển thị tay cầm nổi cạnh trái ngay trên màn hình game thật.
   - Dọn tiến trình nền thật (`ActivityManager.killBackgroundProcesses`).
   - Bật/tắt **Không làm phiền (DND)** thật (`NotificationManager.setInterruptionFilter`).
   - Bật/tắt **Tâm ngắm (Crosshair)** nổi giữa màn hình.
   - Đo **nhiệt độ pin thật (°C)** và **mức pin (%)** (`BatteryManager`).
4. **Theo dõi thời gian chơi thời gian thực (`UsageTracker.kt`):** Đọc `UsageStatsManager` và đồng bộ mỗi 10 giây về backend `/api/device/sync-session`.
5. **Khởi chạy game thật:** Mở trực tiếp game bằng `packageManager.getLaunchIntentForPackage(pkg)`.

## Cách build file `.APK`
1. Cài **Android Studio** (có sẵn JDK 17 & Android SDK 34).
2. Mở thư mục `android-native/` này trong Android Studio.
3. Sửa `serverBaseUrl` trong `CloudSyncClient.kt` thành địa chỉ IP máy tính chạy `server.py` (ví dụ `http://192.168.1.10:8765`).
4. Chọn **Build → Build Bundle(s) / APK(s) → Build APK(s)** để xuất file `app-debug.apk` và cài lên điện thoại Android!

## Giới hạn hệ điều hành (minh bạch kỹ thuật)
- **Android 11+:** Android giới hạn không cho app thường tắt ứng dụng hệ thống hoặc can thiệp trực tiếp vào bộ nhớ/Anti-Cheat của game.
- **iOS:** Apple khóa hoàn toàn `PackageManager`, `UsageStatsManager`, và cửa sổ nổi `SYSTEM_ALERT_WINDOW`, nên iOS chỉ chạy được ở chế độ PWA / Web Companion.
