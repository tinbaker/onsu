# Chạy app Onsu trên máy này (không cần điện thoại)

> ✅ **CẬP NHẬT 2026-11-29 (buổi chiều) — toolchain đã được cài lại, ở vị trí MỚI.**
> Sau khi dọn ~11 GB buổi sáng, toolchain tối thiểu đã được dựng lại để sửa lỗi phát
> nhạc, đặt tại **`C:\onsu-tools`** (ổ ASCII — không cần `subst` nữa):
>
> | Thành phần | Đường dẫn |
> |---|---|
> | JDK 23 (Temurin) | `C:\onsu-tools\jdk-23` — `JAVA_HOME` (user env) đã `setx` trỏ vào đây |
> | Android SDK | `C:\onsu-tools\android-sdk` — platform 36.1, build-tools 36.1.0, platform-tools, emulator, image `system-images;android-34;google_apis;x86_64` |
> | AVD | `onsu_api34` (Pixel 6, API 34) ở `~/.android/avd` như mặc định |
> | `onsu/local.properties` | `sdk.dir=C:\onsu-tools\android-sdk` (đường dẫn thuần ASCII, khỏi subst) |
>
> Build từ **ổ `P:`** (`subst P: <thư mục onsu>` — đã tạo lại bằng đường dẫn 8.3):
> `subst` mất sau khi reboot, tạo lại bằng
> `cmd /c "subst P: C:\Users\YUKIHU~1\Desktop\TILIUI~1\Mobile\BTL\onsu"`.
> Chạy test: `./gradlew :app:testDebugUnitTest -I roboinit.gradle` (Robolectric offline
> qua `robo-m2/`, mục 10 bên dưới vẫn đúng).
> Nội dung bên dưới giữ nguyên làm tham chiếu.

> ⚠️ **Lịch sử 2026-11-29 (buổi sáng) — toolchain đã bị xoá khỏi máy.**
> `.android-sdk`, `.android-avd` và `.jdk` trong `BTL/` đã được dọn (giải phóng ~11 GB),
> và các ổ `subst` `S:` / `J:` / `Q:` đã gỡ.
> Nội dung bên dưới giữ nguyên làm tham chiếu cách dựng lại.

Tài liệu này ghi lại đúng những gì đã làm để dựng **Android Emulator** trên chính máy
này, kèm các bẫy đã gặp. Dùng lại nguyên xi để build/test tiếp.

---

## 1. Yêu cầu & thứ đã cài

| Thứ | Trạng thái |
|---|---|
| Tăng tốc phần cứ emulator | ✅ WHPX đã bật (`emulator -accel-check` → *"WHPX(10.0.26300) is installed and usable"*) |
| Android Studio | ✅ 2026.2.2.10 (`C:\Program Files\Android\Android Studio`) |
| JDK | ✅ Temurin 23 (`C:\Program Files\Eclipse Adoptium\jdk-23.0.2.7-hotspot`), `JAVA_HOME` đã set ở user scope |
| Android SDK | ✅ trong workspace: `<BTL>\.android-sdk` (emulator 37.3.10, platform-tools 37.0.3, platforms;android-36.1, build-tools;36.1.0, system-images;android-34;google_apis;x86_64) |
| AVD | ✅ `onsu_api34` (Pixel 6, Android 14, Google APIs) — thư mục: `<BTL>\.android-avd` |

Không cần JDK/Android Studio nếu chỉ chạy emulator: SDK đã nằm trong workspace.

---

## 2. Vì sao phải dùng `subst` (đừng bỏ qua bước này)

Đường dẫn project có dấu tiếng Việt (`Tài liệu đại học`). PowerShell 5.1 đọc script
`.bat` theo codepage hệ thống nên **mangle** ký tự đó:

- `gradlew.bat` → *"Unable to access jarfile ...T?i li?u d?i h?c..."*
- `avdmanager.bat` → *"Could not find or load main class com.android.sdklib.tool.AvdManagerCli"*

Giải pháp: `subst` ra ổ **ASCII** rồi làm việc trên ổ đó.

```powershell
# BTL = C:\Users\Yuki Huynh\Desktop\Tài liệu đại học\Mobile\BTL
subst J: "$BTL\.jdk"            # JDK portable (dự phòng)
subst S: "$BTL\.android-sdk"    # Android SDK
subst P: "$BTL\onsu"             # project Onsu
```

> `subst` **mất sau khi reboot** — chạy lại 3 lệnh trên nếu ổ đĩa biến mất.
>
> Không gõ trực tiếp chuỗi có dấu tiếng Việt vào lệnh PowerShell: chúng sẽ thành `?`.
> Lấy đường dẫn thật từ filesystem (`(Get-Location).Path`) thay vì gõ tay.

> 📌 **2026-11-29 — máy này chỉ có ổ `C:` và `D:`, đã gỡ hết ổ `subst`.**
> Hiện **không còn** `J:` / `S:` / `P:` / `R:`. Nếu vẫn muốn dùng lại cách làm trong
> tài liệu này thì phải tạo lại `subst` như trên (đừng tạo quá nhiều ổ chỉ để gõ cho
> tiện — `roboinit.gradle` giờ đã tự tính đường dẫn, không cần `P:` nữa).

---

## 3. Build app

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-23.0.2.7-hotspot'
Set-Location 'P:\'                      # BẮT BUỘC dùng ổ ASCII
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
```

`local.properties` (git-ignored) trỏ SDK qua ổ alias để tránh lỗi codepage:

```properties
sdk.dir=S:/
```

---

## 4. Chạy emulator

**Emulator không nhận ổ `subst` làm SDK root** (nó báo *"S:/ is not a directory"*),
nên biến môi trường phải trỏ **đường dẫn thật**:

```powershell
$broot = (Get-Location).Path                 # = <BTL>
$sdk   = Join-Path $broot '.android-sdk'
$avdHome = Join-Path $broot '.android-avd'
$env:ANDROID_SDK_ROOT = $sdk
$env:ANDROID_HOME     = $sdk
$env:ANDROID_AVD_HOME = $avdHome
& (Join-Path $sdk 'emulator\emulator.exe') -avd onsu_api34 `
    -no-snapshot-load -no-boot-anim -gpu swiftshader_indirect -memory 3072
```

Vài điểm đã gặp:

- **`-gpu swiftshader_indirect`**: với `-gpu host`, launcher render ra màn hình đen trên
  máy này (Intel Iris Xe + gfxstream). Phần mềm chậm hơn một chút nhưng ổn định.
- **`ANDROID_SDK_ROOT` không được có dấu `\` cuối** (`S:\` bị cắt thành `S:`).
- File `.android-avd\onsu_api34.ini` phải trỏ **đường dẫn thật** (không phải `S:`):
  ```
  avd.ini.encoding=UTF-8
  path=<đường dẫn thật>\.android-avd\onsu_api34.avd
  target=android-34
  ```
  Ghi bằng .NET để không mất BOM/dấu:
  `[System.IO.File]::WriteAllText($ini, $content, (New-Object System.Text.UTF8Encoding($false)))`

---

## 5. Cài app & điều khiển từ adb

```powershell
$adb = 'S:\platform-tools\adb.exe'          # adb chạy được với ổ alias
Set-Location 'P:\'

& $adb install -r -t 'app\build\outputs\apk\debug\app-debug.apk'
& $adb shell am start -n com.onsu.music/com.onsu.MainActivity

& $adb shell input tap 540 2232        # tab Search
& $adb shell input text 'son%stung%sMTP'
& $adb shell input tap 292 390         # nút "Search on YouTube"
& $adb shell input tap 360 616         # bấm bài đầu tiên
```

Chụp màn hình (để xem app đang làm gì):

```powershell
& $adb shell screencap -p /sdcard/s.png
& $adb pull /sdcard/s.png shot.png     # dùng ĐƯỜNG DẪN TƯƠNG ĐỐI
& $adb shell rm /sdcard/s.png
```

Bẫy:

- `adb pull` với đường dẫn có ổ đĩa (`P:\shot.png`) đôi lúc báo *"cannot create file"*
  → `cd` vào thư mục đích rồi pull bằng tên file tương đối.
- PowerShell `>` ghi file **UTF-16**, làm hỏng PNG → luôn dùng `adb pull`.
- Toạ độ `input tap` theo **1080x2400** của thiết bị, còn ảnh `screencap` là **900x2000**
  → nhân với 1,2.

---

## 6. Trạng thái test trên máy này

| Lệnh | Kết quả |
|---|---|
| `:app:assembleDebug` | ✅ BUILD SUCCESSFUL, APK 23,7 MB |
| `:app:testDebugUnitTest` | ✅ **313 test, 0 fail** (29/11/2026, bản 1.0.4). Trước đây từng 23 fail vì `UnsatisfiedLinkError` SQLite khi chưa có kho Robolectric offline — dùng `-I roboinit.gradle` là hết |
| Test tay trên emulator | ✅ tìm kiếm + phát YouTube, có cảnh báo khi bài bị cap |

---

## 7. Checklist khi làm lại từ đầu

1. `subst J: / S: / P:`
2. `local.properties` → `sdk.dir=S:/`
3. Build từ `P:\` bằng JDK 23
4. Sửa `.android-avd\onsu_api34.ini` trỏ path thật
5. Chạy emulator với `-gpu swiftshader_indirect` + biến môi trường trỏ path thật
6. `adb install -r -t app\build\outputs\apk\debug\app-debug.apk`
