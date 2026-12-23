<p align="center">
  <img src="docs/flowdown.svg" width="86" alt="FlowDown 圖示">
</p>

<h1 align="center">FlowDown</h1>

<p align="center">
  Android 多線下載器，內建可登入的瀏覽器。<br>
  貼上連結、播放影片或捲動網頁，選好檔案再下載。
</p>

<p align="center">
  <a href="https://github.com/Chrisyin1019/FlowDown/releases/download/v1.7.4/FlowDown-1.7.4.apk"><strong>下載 APK　1.7.4</strong></a>
  · <a href="https://github.com/Chrisyin1019/FlowDown/releases/tag/v1.7.4">發布說明與校驗碼</a>
  · <a href="DEPLOY.md">自架離線代抓</a>
  · <a href="LICENSE">GPL-3.0-only</a>
</p>

<p align="center">
  <img src="docs/screenshots/downloads.png" width="30%" alt="下載佇列中的檔名、進度、速度與暫停按鈕">
  <img src="docs/screenshots/browser.png" width="30%" alt="瀏覽器的網址與搜尋欄、搜尋引擎選擇及媒體數量">
  <img src="docs/screenshots/media.png" width="30%" alt="播放器顯示目前一部影片、解析度和儲存按鈕">
</p>

<p align="center"><sub>實際介面，媒體清單使用本機測試內容　·　<a href="docs/screenshots/dark.png">查看窄螢幕深色模式</a></sub></p>

## 安裝與第一筆下載

支援 **Android 10 以上**，同一個 APK 包含 `arm64-v8a` 和 `x86_64`。介面採用繁體中文與 Material Design 3，支援深色模式及自適應圖示。只使用手機下載時，無需註冊或設定伺服器。

1. 從 [GitHub Releases](https://github.com/Chrisyin1019/FlowDown/releases/tag/v1.7.4) 下載 `FlowDown-1.7.4.apk`，在 Android 開啟安裝。已有相同簽章的舊版可直接覆蓋更新。
2. 點 **下載 → ＋ 新增**，貼上連結。檔名可留空，按 **開始下載**。也可以從其他 App 選 **分享 → FlowDown**。
3. 點任務右側的按鈕暫停或繼續。點檔名查看進度與續傳狀態，完成後到 **已完成** 開啟檔案。

成品存入 `Download/FlowDown`。移除完成紀錄會保留檔案。下載期間會使用 App 私有暫存，匯出大型檔案時請預留一份成品的額外空間。

### 下載通知與背景執行

第一次新增任務時，請允許通知。下拉通知欄可查看百分比、大小、速度，或點 **全部暫停**。同時下載的一般檔案依總位元組計算，HLS 依已完成的分段計算。混合兩種任務或無法得知總量時，通知顯示動態進度條、已傳輸大小與速度。

打開 **設定 → 背景下載與通知** 可檢查權限。Android 16 以上可以切換 **即時更新**，只在手機正在下載時請求顯示。狀態列是否顯示即時進度取決於系統、機型與使用者設定，沒有獲准時仍可查看一般進度通知。

如果鎖屏後經常中斷，點 **電池最佳化設定**，在所有應用程式中選 FlowDown，改為「不要最佳化」或「不受限制」。這可能增加耗電，系統仍可限制背景執行時間。請保留續傳暫存檔。

### 更新與開啟 APK

在 **設定 → 檢查更新** 查詢 GitHub 最新正式版，確認版本、大小與更新說明後再下載。查詢和下載都可取消。FlowDown 會核對 APK 大小、GitHub 提供的 SHA-256、套件名稱、版本及簽章，通過才會儲存並提供安裝按鈕。這些核對僅適用於內建更新。

一般 APK 請在 **已完成** 點右側的開啟按鈕，或點檔名選 **安裝 APK**。第一次安裝會引導到 Android 的「安裝未知應用程式」。確認信任檔案後，為 FlowDown 開啟「允許來自這個來源」，返回後再由系統詢問是否安裝。取消不會刪除已下載的檔案。

<details>
<summary>核對 1.7.4 安裝檔</summary>

將發行頁的 APK 和 `SHA256SUMS` 放在同一個目錄，執行以下指令。

```sh
sha256sum -c SHA256SUMS
apksigner verify --print-certs FlowDown-1.7.4.apk
```

| 核對項目 | 預期值 |
| --- | --- |
| 套件名稱 | `org.flowdown.android` |
| APK 大小 | 9,641,415 bytes |
| APK SHA-256 | `69669c68c647cdf62b13181a8e03a0fb5b7544a71fdf8758d507e1013ec58bc7` |
| 簽章憑證 SHA-256 | `6dec3ec92ee4433463e07382f21b9d2a748b13f5affd7205b2cf88d9dec19afb` |

</details>

## 選擇下載方式

| 手上的內容 | 從這裡開始 | 會發生什麼事 |
| --- | --- | --- |
| 檔案直連 | **新增 → 開始下載** | HTTP(S) 每檔可設 1 到 16 線。網站不支援分段時改用單線。 |
| 公開網頁 | **新增 → 解析媒體** | 讀取 HTML，只保留主要播放器或網頁指定的一部影片，也支援圖片。 |
| 抖音分享文案、短網址或單篇連結 | **新增 → 解析作品** | 選取影片、封面或圖集。影片與封面可以分開儲存。 |
| TikTok 影片 | **分享 → FlowDown → 前往播放** | 單篇連結開啟官方播放器。短網址先經網站轉址。 |
| 需要登入或播放才出現的內容 | **瀏覽器** | 網頁可執行 JavaScript。播放或捲動後，點下方媒體數量開啟選取清單。 |
| 磁力連結、種子或 Metalink | **新增** | 貼上 Magnet，或點 **開啟種子或 Metalink** 選取本機檔案。 |
| 手機即將離線 | **離線** | 先把任務交給自己的 aria2 伺服器，之後回到手機取檔。 |

### 搜尋與抖音分享

瀏覽器的網址列可直接輸入關鍵字。點首頁的搜尋引擎名稱，或進入 **設定 → 搜尋引擎**，可選 Google、Bing、DuckDuckGo、Yahoo 奇摩、百度，或自訂含一個 `{query}` 的 HTTPS 網址。只有按下前往或選擇貼上並開啟後，才會向搜尋引擎送出關鍵字。

從抖音選 **分享 → FlowDown**，或把整段文案貼到 **新增**，按 **解析作品**。手機會先讀取公開分享頁，核對作品 ID 後取出標題、影片或圖集。請核對結果後再選 **下載**。FlowDown 不會改寫浮水印連結。

**行動端備援**　如果已確認是單篇影片，但分享頁缺少影片，FlowDown 會自動向抖音的行動端 Feed 查詢，最多查詢兩個端點，每個端點只查一次。查詢只帶作品 ID 和固定的應用程式代號，沿用選取的 Proxy，不附帶分享文案或瀏覽器 Cookie。解析期間可按 **取消**。

行動端可能只回傳推薦內容。FlowDown 只接受 ID 相符的原作品，不會翻頁、下載推薦影片或把它們的封面列入清單。分享頁已有影片、連結無法確認、作品明確禁止下載，或已設定自架解析服務時，都不會啟用備援。

**儲存抖音封面**　作品有提供靜態封面時，「選擇下載項目」會顯示封面縮圖。影片預設勾選，勾選 **封面** 可一起下載。只想存圖時，取消勾選 **影片** 即可。若分享頁只提供封面，畫面會標明沒有取得影片。

封面會另外存到 `Download/FlowDown/`，檔名如 `作品名 - 封面.webp`。副檔名依實際圖片格式決定。同一張封面的不同下載網址只顯示一筆。內建瀏覽器開啟抖音單篇作品時，也會查看目前播放器提供的封面。若網站沒有提供封面，就不顯示此選項。

**在抖音看得到，為什麼解析不到？** 抖音 App、行動端 Feed、分享頁和網頁播放器可能提供不同的內容。看到「未取得原作品」或「分享頁未提供媒體」時，可以這樣試。

1. 按 **重新解析**，或按 **返回** 保留連結。手機直讀分享頁時，遇到逾時或連線中斷會自動重試一次。
2. 若已辨識出作品且未勾選 Proxy，按 **開啟作品頁**。內建瀏覽器使用系統網路。確認是原作品，按播放，等畫面出現後點下方的 **影片**。
3. 若網站跳到其他作品或推薦頁，下方會顯示 **已離開原作品**，並暫停偵測。可按上一頁返回，或在網址列開啟新網頁。

**只有抖音 App 能播放時**，若同一個 Android 使用者下有可接收作品連結的抖音或抖音極速版，可按 **用抖音 App 開啟**，在原作品的分享選單查看是否提供「保存本地」。若找不到可接收的 App，則可按 **複製作品連結**。兩個選項都只使用已核對的作品 ID，且只在未使用 Proxy 時提供。

FlowDown 不會讀取其他 App 的播放快取或登入資料。網站沒有提供原作品的可用媒體、明確限制下載或需要額外驗證時，仍可能無法下載。

可選用自架的 [Hybrid API](https://github.com/Evil0ctal/Douyin_TikTok_Download_API)。在 **設定 → 抖音分享解析** 填入完整 HTTPS 端點，例如 `https://example.org/api/hybrid/video_data`。服務須支援 GET 參數 `url`、`minimal=false`，在 `data` 或 `data.aweme_detail` 回傳原始作品欄位。只傳送去除查詢參數的作品連結，不附帶文案或 WebView Cookie。請只設定信任的服務，留空即回到本機解析。

### 只儲存正在看的影片

1. 在 **瀏覽器** 開啟網頁，需要登入時先核對網址。也可以從 TikTok 分享單篇作品到 FlowDown，或在 **新增** 貼上作品網址，點 **前往播放**。
2. **點網頁上的播放鍵，等畫面開始動。** 底部只會顯示 0 或 1 部影片，旁邊的圖片數量分開計算。換片時會移除上一部的勾選。
3. 點底部媒體數量，確認解析度和網域。清單會即時更新，按右上角的重新整理可立即檢查。
4. 優先選 **下載**。任務進入佇列後，可以離開瀏覽器。完成後到 **已完成** 點播放，右上角可選其他播放器。

**背景下載**　FlowDown 會嘗試從正在播放的影片元素或對應的 hls.js、Video.js、JW Player 取得單一來源。使用 **設定 → 下載佇列 → 每檔連線上限** 設定 1 到 16 線，預設 8 線。設定會套用於新任務，也會取代舊版瀏覽器影片與 HLS 未完成任務原本固定的單線限制。可另選 HTTP Proxy。

- 網站接受 Range 時，影片可分段同時抓取。遇到單次回應只有幾 MB 的網站，會依伺服器回覆的實際範圍接續。網站忽略 Range 則使用單線。
- 未加密的 HLS 點播可並行下載分段。依播放順序寫入，完整寫好的連續分段可以續傳。畫面顯示的是目前正在執行的請求數，最後幾段會下降。

**儲存影片** 或 **改從播放器儲存**　如果網站只讓瀏覽器存取內容，或背景下載被網站拒絕，可回到網頁重新播放並選用這個方式。這條路徑直接讀取網頁資料，無法獨立多線、套用下載 Proxy、背景續傳或 VPS 代抓。保持頁面開啟並從頭播放，不要跳轉、切換畫質或拖動進度。若顯示等候下一段，代表網頁還沒提供新資料，進度可能會暫停。可隨時取消。

圖片分頁可全選、分頁或只勾選需要的圖片，最多顯示 120 筆。

<details>
<summary>為什麼能播放，卻沒有可儲存的影片？</summary>

- **播放器** 必須實際顯示影像。單看檔名、MIME 類型或網站發出的請求都不足以判定影片。背景預載、縮圖、播放清單和分段不另列成影片。
- **Blob** 可以直接讀取部分網頁建立的完整影片。支援 Media Source Extensions 的網頁若在主執行緒載入相容的 MP4 或 WebM，可以從播放器取得內容。音畫分開時會嘗試在本機合併，不重新編碼。為限制記憶體用量，每個網頁框架的分段緩衝上限為 20 MiB。若已錯過片頭，請重新載入網頁，開始播放後盡早按儲存。
- **TikTok** 使用[官方單片播放器](https://developers.tiktok.com/docs/en/embed-player)。實際可用性取決於地區、內容權限及網頁是否允許存取影片資料。播放權限和檔案存取權限可能不同。
- **靜態解析** 使用 jsoup，不執行 JavaScript 或讀取瀏覽器 Cookie。直接貼上未加密、音畫合流的 HLS 點播清單時，會選最高標示頻寬的一組，支援從完整分段續傳。直接解析清單不支援分離音訊、位元組區間或不連續的分段。
- **相容性** 建議更新 Android System WebView。直播、DRM、加密內容、由 Worker 組裝的媒體和部分特殊播放器目前無法儲存。請只儲存有權下載的內容。

</details>

### 斷網、重開機與離線代抓

**抖音影片卡在「來源已變更或不支援安全續傳」時**，請保留原任務並直接覆蓋安裝新版。點任務右側的 **重試 → 寬鬆續傳**，或點檔名，在任務詳情選 **寬鬆續傳**。這筆影片之後暫停或重新開啟 App 也會沿用這項選擇。選 **保留進度** 會關閉提示。選 **從頭下載** 並再次確認才會清除舊進度。

若常遇到這種情況，可到 **設定 → 下載佇列 → 影片寬鬆續傳** 勾選後儲存。預設關閉，只影響之後從抖音分享或內建瀏覽器加入的直接影片下載。一般檔案、封面、HLS 播放清單和 VPS 任務不受影響。

寬鬆續傳允許不同分段的版本標記和轉址改變。中斷後會從已寫入的連續進度接續，先比對接點前最多 16 KiB 的資料，再檢查回應範圍與已知總長度。**即使接點相同，來源換片仍可能造成影片損壞。** 網站若忽略 Range、回傳錯誤位置或接點內容不同，FlowDown 會停下並保留暫存。下載連結失效時仍需重新解析。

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
- 播放器偵測不讀取登入表單。WebView 訊息通道在你選擇儲存後，才會接收對應框架的影片資料。網頁內的請求由 WebView 管理 Cookie。原生下載僅為同源請求提供適用的 Cookie，HTTPS 影音 CDN 的初次請求可能帶上來源網站根網址。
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

自行發行時請修改 [AndroidManifest.xml](app/src/main/AndroidManifest.xml) 的 `org.flowdown.android.UPDATE_REPOSITORY`，值為 GitHub 的 `owner/repo`。建立正式 Release，標籤採 `vX.Y.Z`，上傳相同簽章的 `FlowDown-X.Y.Z.apk`，並遞增 `versionCode`。更新檢查只讀取公開資訊，不需要 GitHub Token。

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
