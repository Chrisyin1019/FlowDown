<p align="center">
  <img src="docs/flowdown.svg" width="86" alt="FlowDown 圖示">
</p>

<h1 align="center">FlowDown</h1>

<p align="center">
  Android 多線下載器，內建可登入的瀏覽器。<br>
  貼上連結、播放影片或捲動網頁，選好檔案再下載。
</p>

<p align="center">
  <a href="https://github.com/Chrisyin1019/FlowDown/releases/download/v1.4.0/FlowDown-1.4.0.apk"><strong>下載 APK　1.4.0</strong></a>
  · <a href="https://github.com/Chrisyin1019/FlowDown/releases/tag/v1.4.0">發布說明與校驗碼</a>
  · <a href="DEPLOY.md">自架離線代抓</a>
  · <a href="LICENSE">GPL-3.0-only</a>
</p>

<p align="center">
  <img src="docs/screenshots/downloads.png" width="30%" alt="下載佇列中的檔名、進度、速度與暫停按鈕">
  <img src="docs/screenshots/browser.png" width="30%" alt="內建瀏覽器的網址列、貼上按鈕及媒體數量">
  <img src="docs/screenshots/media.png" width="30%" alt="播放中的影片優先顯示，可同時勾選影片與圖片">
</p>

<p align="center"><sub>實際介面，媒體清單為 1.4.0，使用本機測試內容　·　<a href="docs/screenshots/dark.png">查看窄螢幕深色模式</a></sub></p>

## 安裝與第一筆下載

支援 **Android 10 以上**，同一個 APK 包含 `arm64-v8a` 和 `x86_64`。介面採用繁體中文與 Material Design 3，支援深色模式及自適應圖示。只使用手機下載時，無需註冊或設定伺服器。

1. 從 [GitHub Releases](https://github.com/Chrisyin1019/FlowDown/releases/tag/v1.4.0) 下載 `FlowDown-1.4.0.apk`，在 Android 開啟安裝。已有相同簽章的舊版可直接覆蓋更新。
2. 點 **下載 → ＋ 新增**，貼上連結。檔名可留空，按 **開始下載**。也可以從其他 App 選 **分享 → FlowDown**。
3. 點任務右側的按鈕暫停或繼續。點檔名查看進度與續傳狀態，完成後到 **已完成** 開啟檔案。

成品存入 `Download/FlowDown`。移除完成紀錄會保留檔案。下載期間會使用 App 私有暫存，匯出大型檔案時請預留一份成品的額外空間。

<details>
<summary>核對 1.4.0 安裝檔</summary>

將發行頁的 APK 和 `SHA256SUMS` 放在同一個目錄，執行以下指令。

```sh
sha256sum -c SHA256SUMS
apksigner verify --print-certs FlowDown-1.4.0.apk
```

| 核對項目 | 預期值 |
| --- | --- |
| 套件名稱 | `org.flowdown.android` |
| APK 大小 | 9,559,103 bytes |
| APK SHA-256 | `0906b24daab373ee9e5eb0234592d11385b634b9d8ec85549cd033c1eb77c4e2` |
| 簽章憑證 SHA-256 | `6dec3ec92ee4433463e07382f21b9d2a748b13f5affd7205b2cf88d9dec19afb` |

</details>

## 選擇下載方式

| 手上的內容 | 從這裡開始 | 會發生什麼事 |
| --- | --- | --- |
| 檔案直連 | **新增 → 開始下載** | HTTP(S) 每檔可設 1 到 16 線。網站不支援分段時改用單線。 |
| 公開網頁 | **新增 → 解析媒體** | 讀取 HTML，列出影片、圖片、縮圖及可辨識的 HLS 清單。 |
| 需要登入或播放才出現的內容 | **瀏覽器** | 網頁可執行 JavaScript。播放或捲動後，點下方媒體數量開啟選取清單。 |
| 磁力連結、種子或 Metalink | **新增** | 貼上 Magnet，或點 **開啟種子或 Metalink** 選取本機檔案。 |
| 手機即將離線 | **離線** | 先把任務交給自己的 aria2 伺服器，之後回到手機取檔。 |

### 播放後才出現的影片

1. 在 **瀏覽器** 開啟網頁。需要登入時，請先確認網址和 HTTPS 連線。
2. **按下網頁播放器的播放鍵，等影片真的開始跑。** 有些網站此時才向伺服器要求影片。圖片則可能要捲到畫面上才會載入。
3. 點底部的 **影片／圖片數量**。清單開著時仍會更新。按右上角的重新整理可立即掃描，播放進度會保留。
4. 優先選 **播放中** 的影片，或 **已載入** 的 HLS 清單。勾選後按 **下載**。到 **已完成** 點播放，右上角也能改用其他播放器。

**播放中** 代表已對應到正在播放的來源，能讀到尺寸時會顯示解析度。**已載入** 代表播放器讀到了媒體或清單，仍可能有裝置或授權限制。**待確認** 是尚未驗證的候選網址。

切換影片和圖片分頁時會保留勾選，每類最多列出 120 筆。偵測到簽名網址更換時會移除舊勾選，請確認新來源後再選。需要從頭偵測時，選 **瀏覽器選單 → 清除舊資源並重新偵測**，再播放一次。

- **直接解析** 使用 jsoup 讀取靜態網頁，不執行 JavaScript，也不使用瀏覽器的登入 Cookie。
- **瀏覽器偵測** 觀察播放器事件與資源請求。在支援的 WebView 上，網頁程式啟動時就能觀察 Fetch 和 XHR 的 GET 回應網址與媒體類型。部分 `blob:` 可追溯到原始影片。瀏覽器下載使用單線，逐次檢查轉址與登入來源。
- **HLS 點播** 支援未加密、音畫合流的 `.m3u8`。解析主清單可選畫質，直接下載主清單會選標示頻寬最高的一組。成品為 MPEG-TS 或分段式 MP4，中斷後從最後完成的分段繼續。
- **檔案檢查** 會過濾常見的分段和錯誤回應。匯出媒體清單中的影片前，會檢查檔頭和影像軌。少數舊容器只能檢查檔頭。若播放失敗，請重新播放網頁上的影片並選取完整來源，或改用支援該編碼的播放器。

> [!NOTE]
> 部分網站會拒絕內嵌瀏覽器登入，或要求跨站 Cookie 和額外授權。只有記憶體中的 `blob:` 而沒有可取得的來源時，無法直接儲存。直播、DRM、加密或音畫分離的串流，以及位元組區間式或不連續的 HLS 分段目前不支援。請只下載有權儲存的內容。

### 斷網、重開機與離線代抓

**手機排隊**適合暫時斷網。任務留在手機，恢復連線後由前景服務繼續。裝置重新開機、系統終止服務或背景同步逾時後，請重新開啟 FlowDown，必要時點繼續。

**VPS 代抓**適合手機離線時仍需下載的檔案。在 **設定 → VPS 代抓** 填入自己的 HTTPS RPC 網址、密鑰和取檔根網址，測試連線後，在新增任務時勾選 **交給 VPS 離線下載**。等畫面顯示「VPS」才代表遠端已接手。完成後到 **離線** 點取回。遠端檔案會保留，請自行管理容量。

FlowDown 沒有預設代抓站。代抓支援 HTTP、HTTPS 和 FTP。詳見 [aria2 與 HTTPS 取檔設定](DEPLOY.md)。

<details>
<summary>中斷後，FlowDown 如何決定是否可以續傳？</summary>

一般 HTTP(S) 下載先以 `Range: bytes=0-0` 探測伺服器。恢復已知長度至少 20,000 bytes 的任務時，會用 `Range: bytes=10000-19999` 和可用的 `If-Range` 驗證來源。這一段是探測範圍，實際補傳位置由 aria2 的分段控制檔決定。

瀏覽器的一般檔案下載會保存已寫入磁碟的位移，以 Range、總長度和版本資訊確認能安全接續。若伺服器忽略 Range、來源版本改變或缺少必要的續傳資料，會保留暫存並詢問是否從頭下載。HLS 另以播放清單及已完成的分段記錄恢復。

</details>

## 協議與網路設定

| 來源 | 支援與限制 |
| --- | --- |
| HTTP、HTTPS | 可選 HTTP Proxy。每檔預設上限 8 線，預設同時 3 筆，可在 **設定 → 下載佇列** 調至 1 到 5 筆。 |
| FTP、SFTP | 手機直接連線。FTP 採明文。SFTP 使用網址中的帳密及另填的 SHA-256 主機指紋，支援 OpenSSH 格式或 64 位十六進位。 |
| BitTorrent | 支援 BT v1 Magnet 和 `.torrent`。會與節點互傳，對方可見 IP。完成後停止做種。 |
| Metalink | 支援 `.meta4`、`.metalink`。種子和 Metalink 檔案上限 8 MiB，會下載清單中的所有檔案。 |

在 **設定 → Proxy** 填入 HTTP 代理主機與連接埠，再按任務勾選。支援一般 HTTP(S) 下載、靜態解析、瀏覽器選取後的下載和 VPS 取回。瀏覽器網頁與其縮圖使用系統網路。勾選 Proxy 時「新增」會隱藏瀏覽器入口。此版不支援 SOCKS 或需要帳密的 Proxy。

## 常見問題

<details>
<summary>點下載時沒有出現 FlowDown？</summary>

先確認 **設定 → 瀏覽器整合 → 接收瀏覽器下載** 已開啟。Firefox 可在下載設定開啟「使用其他應用程式管理下載」，詳見 [Firefox 下載設定](https://support.mozilla.org/en-US/kb/downloads-firefox-android)。

Android 能否顯示選單取決於來源 App 送出的檔案類型。一般網頁仍由瀏覽器開啟。若瀏覽器直接處理下載，可長按連結選 **分享 → FlowDown**。外部瀏覽器的登入狀態不會一起轉交。

</details>

<details>
<summary>網址沒有副檔名，或連結過期了？</summary>

手機直接下載 HTTP(S) 時，手填檔名優先。留空時會檢查 `Content-Disposition`、轉址目的地和網址，再按可辨識的 MIME 類型補上副檔名。代抓使用指定檔名或來源網址檔名。

一般 HTTP(S) 任務暫停後，可以點任務選 **更新下載連結**。瀏覽器連結過期時，請回到網頁重新登入或播放，再選取新的來源。

</details>

<details>
<summary>網站登入、下載網址和檔案存在哪裡？</summary>

- 內建瀏覽器使用 Android System WebView。關閉網頁會保留登入 Cookie，從瀏覽器選單點 **清除網站資料** 可清除 Cookie、快取和網站儲存空間。
- 媒體偵測不讀登入表單，也不向網頁開放 Java 介面。預覽及下載只對同協議、同主機、同連接埠的請求提供適用的 Cookie 與網站根網址。跨來源轉址會停止傳送這些標頭。
- 登入 Cookie 不會寫入任務佇列或傳給 VPS。代抓會將完整來源網址交給你指定的伺服器，網址可能含有臨時授權參數。
- 任務與連線設定以 Android Keystore 保護的金鑰加密儲存。暫存檔和分段控制檔位於 App 私有目錄。完成檔位於系統下載目錄。App 沒有遙測或自有帳號系統。

</details>

## 從原始碼建置

使用 Linux x86_64、JDK 21、Android SDK Platform 36、Build Tools 36、NDK `28.0.13004108`、Rust 和 Cargo。另需 Perl、GNU Make、pkg-config、tar、xz 及 sed。建議將專案放在不含空白的路徑。

```sh
export ANDROID_HOME="$HOME/Android/Sdk"
rustup target add aarch64-linux-android x86_64-linux-android
(cd vendor && sha256sum -c SHA256SUMS)
./gradlew assembleDebug
```

Debug APK 位於 `app/build/outputs/apk/debug/`。使用 Linux 發行版的 rustc 時，可安裝同版本 rust-src，建置腳本會在目標標準庫缺少時使用 build-std。首次解析 Gradle 與 Cargo 相依套件需連網。

```sh
# 完整本機測試另需 Python 3、openssl 和 aria2c
bash tools/test-local.sh

# 產生未簽章的正式版並執行 Android lint
./gradlew assembleRelease lintRelease
```

正式版輸出至 `app/build/outputs/apk/release/`。自行發布需使用自己的簽章金鑰。不同簽章的 APK 無法直接覆蓋官方版。

### 程式碼導覽

| 路徑 | 用途 |
| --- | --- |
| [Android App](app/src/main/java/org/flowdown/android/) | 原生介面、任務佇列、前景服務、媒體解析、WebView、遠端 RPC 和 MediaStore |
| [Rust 核心](core/src/lib.rs) | 分段與續傳決策、重試和進度摘要 |
| [JNI 與 libaria2](core/src/bridge.cpp) | 管理原生下載工作與多線傳輸 |
| [建置與測試](tools/) | 交叉編譯、本機 HTTP 測試站和 aria2 RPC 測試 |
| [上游套件校驗碼](vendor/SHA256SUMS) | aria2、OpenSSL、libssh2 與 Expat 的原始發行包 |

回報問題時請附上 Android 版本、FlowDown 版本、來源協議及重現步驟。請遮蔽私人網址、帳號、Cookie、Proxy 和 RPC 密鑰。

## 授權

FlowDown 以 [GNU GPL 第 3 版](LICENSE)（`GPL-3.0-only`）發布。第三方元件依各自的授權散布，詳見 [第三方聲明](app/src/main/assets/licenses.txt)。[建置腳本](tools/deps.sh) 會調整 aria2 的 SFTP 主機指紋支援，原始發行包保持不變。
