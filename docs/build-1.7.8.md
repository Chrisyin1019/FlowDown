# FlowDown 1.7.8 跨年編譯紀錄

**RUST編譯真的慢，2026編譯到2027**

台北時間 2026-12-31 23:59:38 開始編譯，2027-01-01 00:00:06 完成第二個架構的 Rust 核心。FlowDown 使用 Rust，兩次 Cargo 建置依序產出 x86_64 和 arm64-v8a 的靜態函式庫。核心負責下載分段、斷點續傳判斷、重試及進度計算，傳輸引擎採用 aria2。

## 台北時間（UTC+8）

| Android 架構 | Cargo 開始 | Cargo 完成 |
| --- | --- | --- |
| `x86_64` | 2026-12-31 23:59:38 | 2026-12-31 23:59:52 |
| `arm64-v8a` | 2026-12-31 23:59:53 | 2027-01-01 00:00:06 |

本次使用 rustc 1.93.1，搭配 Android NDK 28.0.13004108。建置使用獨立的 Cargo 目標目錄，連同 Rust 核心標準函式庫一起編譯。以下時間來自建置主機對各個 rustc 行程的起訖記錄，各編譯工作可能重疊。時間取自已同步的系統時鐘。

| Rust 目標 | crate | 開始 | 完成 |
| --- | --- | --- | --- |
| x86_64 | `core` | 2026-12-31 23:59:38.189 | 2026-12-31 23:59:52.236 |
| x86_64 | `compiler_builtins` | 2026-12-31 23:59:50.424 | 2026-12-31 23:59:52.443 |
| x86_64 | `flow` | 2026-12-31 23:59:52.455 | 2026-12-31 23:59:52.558 |
| aarch64 | `core` | 2026-12-31 23:59:53.311 | 2027-01-01 00:00:06.236 |
| aarch64 | `compiler_builtins` | 2027-01-01 00:00:04.448 | 2027-01-01 00:00:06.410 |
| aarch64 | `flow` | 2027-01-01 00:00:06.427 | 2027-01-01 00:00:06.538 |

## 第一次啟動

<p align="center"><img src="screenshots/new-year.png" width="300" alt="跨年版的首次啟動對話框，顯示台北煙火和兩個實際編譯時間"></p>

首次開啟後會記住已顯示的狀態。從「設定 → 關於 FlowDown → 跨年編譯紀錄」可以再次查看。

## 核對正式版

從 [GitHub Release](https://github.com/Chrisyin1019/FlowDown/releases/tag/v1.7.8) 下載 APK。簽章內的建置紀錄以 Unix 秒儲存 Cargo 起訖時間，並列出 APK 中兩個原生函式庫的 SHA-256。

```sh
apk=FlowDown-1.7.8.apk
apksigner verify --print-certs "$apk"
unzip -p "$apk" assets/native-build.properties
unzip -p "$apk" lib/x86_64/libflow.so | sha256sum
unzip -p "$apk" lib/arm64-v8a/libflow.so | sha256sum
```

| 檔案 | SHA-256 |
| --- | --- |
| APK | `0115348546905d73400479f66c067c315c623916d363a8a3e77e011f313b5aff` |
| x86_64 · libflow.so | `5e8dfec79e9cab4dee9ecd9b0a58f5d22a04c5bbc80cfcc878fa26c967c4f587` |
| arm64-v8a · libflow.so | `c6c20ccf1ad2cba67d81cdb0e915cac68bc7a9a8f6a2b471d5915a3d138421c3` |

調整跨年標題後重新打包 Android 介面，兩份原生函式庫及編譯紀錄均與跨年建置逐位元組一致。APK 簽章保障紀錄隨發行檔保存。建置時間由發布者記錄，沒有第三方時間戳認證。

## 自行建置

依照 [README](../README.md#從原始碼建置) 準備環境。執行 `FLOWDOWN_RECORD_BUILD=1 ./gradlew assembleRelease` 可用新的 Cargo 目標目錄編譯並記錄自己的時間。一般建置不附紀錄。App 只在紀錄確實跨越台北 2026 年底的午夜時顯示一次紀念彈窗，手機日期不影響判斷。
