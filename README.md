# FlowDown

Android 原生多連線下載器，繁體中文介面。支援 Android 10 以上的 arm64-v8a 與 x86_64。程式碼採 GNU GPL 第 3 版（GPL-3.0-only）。授權全文見 LICENSE，第三方聲明見 app/src/main/assets/licenses.txt。

## 開始使用

1. 點「新增」貼上連結，或從瀏覽器分享文字到 FlowDown。可改檔名，指定每檔 1 至 16 條連線。設定可調整同時處理的檔案數量（1 至 5 筆）。
2. 點右側按鈕暫停或繼續。點檔名查看傳輸資訊，已完成的區段會以綠色顯示。過期的 HTTP(S) 連結可在暫停後更換。
3. 完成檔透過 MediaStore 存入 Download/FlowDown。未完成檔保存在 App 私有目錄，匯出期間需容納暫存和成品兩份資料。多檔任務按名稱放入子目錄，開啟按鈕會開第一個檔案。移除完成紀錄會保留成品。
4. 手機斷網時可以排隊。有網路後，前景服務會恢復工作。若系統終止服務或裝置重開，請重開 App。Android 15 以上有背景資料同步時限，收到系統逾時通知後會停止服務，回到前景可手動繼續。

## 內建瀏覽器（1.3.0）

1. 點底部的「瀏覽器」，在網址列輸入網站或點「貼上並開啟」。從其他 App 分享網址到 FlowDown 也可以在「新增」選擇「瀏覽器」。瀏覽使用系統網路，若已勾選下載 Proxy，請先取消勾選再開啟網頁。
2. 確認網址和 HTTPS 連線，再於網頁登入。播放影片或捲動頁面後，下方會顯示偵測到的影片與圖片數量。點數量開啟選取清單，能識別的播放中影片會排在前面。若新媒體在清單開啟後才載入，請關閉清單再點一次。
3. 勾選檔案並按「下載」。圖片清單會讀取縮圖。已設定 Proxy 時可另外勾選讓下載經過 Proxy，瀏覽與縮圖仍使用原本的連線。瀏覽器任務由本機處理，使用單線傳輸，其他直接連結仍支援 aria2 多線。一般檔案以已寫入磁碟的進度、Range、If-Range、來源長度及版本資訊恢復。無法安全續傳時會詢問是否重抓。
4. 瀏覽器選單可關閉網頁或清除網站資料。關閉網頁保留登入 Cookie。清除 Cookie 和網站儲存空間可能讓需要登入的任務無法繼續。網址過期請重新登入、播放並選取新的連結。

瀏覽器使用 Android System WebView，會執行網站的 JavaScript。偵測器在瀏覽器開啟時讀取媒體元素和資源網址，並觀察 WebView 的 GET 請求。它不讀登入表單、不注入 Java 介面，也不會自行提交下載。請只儲存有權下載的內容。

網站資料由本機 WebView 管理，與外部瀏覽器分開。選取媒體後，下載與預覽僅向同來源的網址提供適用的登入 Cookie 和來源根網址。跨來源轉址不轉送這些標頭。佇列只保存下載所需的連結和來源，Cookie 不寫入任務或交給 VPS。只對可信任的來源使用 HTTP，未加密連線可能外洩資料。

網站可能拒絕內嵌瀏覽器登入，或依賴第三方 Cookie、跨站登入、特殊授權標頭。只存在於記憶體的 blob、部分動態串流、加密或受保護影片及直播無法直接下載。若播放時載入一般影片或可辨識的 HLS 清單，仍可在清單中選取。偵測結果也可能包含封面、廣告或其他頁面資源。

## 解析影片與圖片（1.2.0）

1. 點「新增」，貼上 HTTP(S) 網頁，或從瀏覽器分享連結。需要代理時先勾選「使用 Proxy」。按「解析媒體」才讀取網頁。這是手機端功能，勾選 VPS 代抓時不顯示。
2. 選「影片」或「圖片」。可跨頁勾選，也可全選同一類型，按「下載」加入佇列。每類最多列出 120 項。切到圖片時會連線讀取當頁縮圖，超過 2 MiB 或無法預覽的圖片仍可勾選。一般媒體檔沿用 aria2 與 HTTP 續傳機制，網站回應決定檔名。
3. 網頁解析使用 jsoup 1.24.1，辨識 HTML 影片與圖片、延遲載入、srcset、封面、中繼資料、樣式中的圖片與部分內嵌媒體網址。沒有代登入、匯入 Cookie 或執行網頁 JavaScript。需要網站授權或動態播放才能建立的連結可能無法取得。只下載有權儲存的內容。
4. 可直接貼上 .m3u8 下載未加密、音畫合流的 HLS 點播。按「解析媒體」讀取主清單時可選畫質。直接開始下載主清單時使用最高標示頻寬。HLS 依序讀取分段，保存為 .ts 或分段式 .mp4，中斷時從最後完整分段繼續。若清單變更，會先要求確認重抓。直播、加密、分離音訊、位元組區間式 HLS 與不連續分段目前不支援。

## 瀏覽器整合（1.1.0）

- 在「設定 → 瀏覽器整合」可開關「接收瀏覽器下載」。預設開啟，接受附帶支援檔案類型的 HTTP(S) 下載請求。一般網頁與沒有檔案類型的網址仍由瀏覽器處理。
- 在 Firefox 的「設定」找到「進階」下的「下載設定」，開啟「使用其他應用程式管理下載」（Manage downloads with another app）。在支援的連結上選 FlowDown，確認網址、連線數和選項後點「開始下載」。詳見 [Firefox 下載設定](https://support.mozilla.org/en-US/kb/downloads-firefox-android)。
- 若來源 App 直接處理下載，可長按檔案連結，選「分享 → FlowDown」。關閉整合也保留分享功能。登入狀態、網頁表單和瀏覽器內部產生的連結無法保證轉交。
- 手機直接下載 HTTP(S) 時，手填檔名優先。留空會在開始後讀取伺服器回應的 Content-Disposition，優先採用 filename*，再讀 filename，去除路徑和不安全字元。如無建議檔名，會檢查轉址後的檔名和原始網址，缺副檔名時按可辨識的檔案類型補上。若網站沒有提供足夠資訊，可手動命名。完成清單顯示 Android 實際儲存的檔名。
- 舊版的既有任務保留原名。VPS 代抓維持手填名稱或來源網址檔名，手機不會為了查詢檔名而直連代抓來源。

## 協議

- HTTP、HTTPS 支援多連線和 Range。伺服器速度、檔案大小及分段能力會影響實際連線數。可在「設定」填入 HTTP Proxy 的主機及埠，再逐筆勾選。此版不支援 SOCKS 和需要帳密的 Proxy。
- FTP、SFTP 可直接輸入連結。FTP 使用明文，請避免傳送敏感資料。SFTP 輸入含帳號和密碼的網址，另填經可信管道核對的伺服器 SHA-256 主機指紋（OpenSSH SHA256 格式或 64 位 hex）。帳密中的保留字元需 URL 編碼。SFTP 不讀手機上的 SSH 金鑰。
- Magnet 支援 BT v1 info hash。可用「開啟種子或 Metalink」從 Android 檔案選擇器匯入 .torrent、.meta4 或 .metalink，清單限 8 MiB，下載所有檔案。BT 會與節點互傳，對方可見 IP，完成即停止做種。有 tracker 的磁力連結優先使用 tracker。上述協議均直接連線。只處理有權下載的內容。
- 「離線」分頁可設定自己的 aria2 RPC 和 HTTPS 取檔入口，詳見 [部署說明](DEPLOY.md)。沒有預設代抓站，不會自動讀取剪貼簿。手機 Proxy 僅影響本機 HTTP(S)，包括從代抓站取檔。遠端連線由自己的伺服器決定。

## 中斷與續傳

HTTP(S) 首次請求檢查 bytes=0-0；重開足夠長的檔案時用 bytes=10000-19999 檢查範圍、總長與 If-Range。真正補傳的起訖依 aria2 的分段控制檔決定。Rust 根據回應、檔案版本、控制檔與連線上限決定是否能接續。網路中斷採有限次數退避。若來源忽略 Range，首次下載自動使用單線。若部分檔案已有資料但缺乏可靠的版本資訊、控制檔遺失，或伺服器拒絕區間，會要求使用者確認是否重抓。使用者確認前保留暫存。BT、FTP、SFTP 和 Metalink 的恢復由 aria2 依協議和來源能力處理。

下載網址、任務紀錄、連線設定由 Android Keystore 保護的 AES-GCM 金鑰加密保存。未完成檔、種子資料及 aria2 控制檔為 App 私有檔案。已匯出檔位於公開下載目錄。此 App 無遙測與帳號系統。

## 編譯

需 Linux x86_64、JDK 21、Android SDK platform 36、Build Tools 36、NDK 28.0.13004108、Rust 及 Cargo（測試使用 1.93.1）、Perl、GNU make、pkg-config、tar、xz、sed。建議放在無空白字元的建置路徑。

```sh
export ANDROID_HOME="$HOME/Android/Sdk"
rustup target add aarch64-linux-android x86_64-linux-android
(cd vendor && sha256sum -c SHA256SUMS)
(cd core && cargo test --locked)
./gradlew assembleDebug
./gradlew assembleRelease lintRelease
```

使用 Linux 發行版的 rustc 時，可改裝相同版本的 rust-src，tools/native.sh 會以 build-std 交叉編譯 core。Gradle 和 Cargo 首次解析工具相依套件需連網。APK 位於 app/build/outputs/apk。發行包預設未簽章，請使用自己的發行金鑰和 Android SDK apksigner。重新建置原生第三方套件時先執行 ./gradlew clean 並使用全新 build/deps 目錄。

## 原始碼與測試

- app/src/main/java 為原生 Android UI、通知、排隊、版本探測、遠端 JSON-RPC 和 MediaStore。core/src/lib.rs 負責分段、續傳決策、錯誤重試與位圖摘要。core/src/bridge.cpp 是 JNI 與 libaria2 的介面，所有原生工作由單一序列執行器驅動，各連線並行傳輸。
- vendor 內附 aria2 1.37.0、OpenSSL 3.5.10、libssh2 1.11.1、Expat 2.11.0 原始發行包及校驗值。tools/deps.sh 在建置時調整 aria2 的 SFTP 主機指紋選項，以支援 libssh2 SHA-256。其餘上游檔案維持原樣。各套件依各自的授權散布。
- 本機測試可執行 bash tools/test-local.sh。另需 Python 3、openssl CLI、aria2c。測試只使用 loopback，不連正式服務。模擬器可用 adb reverse 連至 tools/fixture.py 的測試埠，使用 slow.zip、plain.zip、changed.zip 測結束程序、無 Range 及來源變更。
- 參考 [libaria2 API](https://aria2.github.io/manual/en/html/libaria2.html)、[aria2 選項](https://aria2.github.io/manual/en/html/aria2c.html) 及 [Android 前景服務時限](https://developer.android.com/develop/background-work/services/fgs/timeout)。

