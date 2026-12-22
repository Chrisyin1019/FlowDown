# 自行部署離線代抓

FlowDown 可以在手機離線時交給自己的伺服器代抓。需先用手機成功送出，顯示「VPS」後才代表遠端已接手。手機沒有網路時新增的任務會留在本機等候連線。

## 伺服器

準備獨立非特權使用者、專用下載目錄及 aria2c 1.37。設定檔只允許該使用者讀取。以亂數產生 RPC 密鑰，例如執行 openssl rand -hex 32，填入下列設定。範例中的大寫占位字必須更換。

```ini
dir=/srv/flowdown/data
enable-rpc=true
rpc-listen-all=false
rpc-listen-port=6800
rpc-secret=REPLACE_WITH_RANDOM_SECRET
continue=true
always-resume=true
file-allocation=none
auto-save-interval=5
max-concurrent-downloads=3
max-download-result=1000
input-file=/srv/flowdown/state/session
save-session=/srv/flowdown/state/session
save-session-interval=30
follow-torrent=false
follow-metalink=false
```

事先建立空白 session 檔與上述目錄，讓執行帳號可寫。以 aria2c --conf-path=/path/to/aria2.conf 啟動並由系統服務管理。設定容量上限、保留期限與防火牆，避免代抓主機連到不應存取的內網或雲端管理位址。

## HTTPS 與取檔

建議置於自己的 VPN 內，限制只有授權裝置能連入，並使用手機信任的 HTTPS 憑證。RPC 具有操作伺服器的權限，請勿公開其監聽埠。取檔請勿使用公開目錄列表。檔案網址本身可用於取檔，請限制存取、避免記錄網址，也不要分享它。

以下是專用、已限制存取的 HTTPS 虛擬主機內的 Nginx 片段。替換成自己的路徑。取檔只允許完成的隨機名稱檔案。代理與 RPC 皆不應把密鑰、來源網址或請求本文寫入日誌。

```nginx
location = /jsonrpc {
    limit_except POST { deny all; }
    proxy_pass http://127.0.0.1:6800/jsonrpc;
    client_max_body_size 64k;
    access_log off;
}
location ~ "^/files/([0-9a-f]{32}\.bin)$" {
    alias /srv/flowdown/data/$1;
    if (-f /srv/flowdown/data/$1.aria2) { return 404; }
    limit_except GET HEAD { deny all; }
    default_type application/octet-stream;
    access_log off;
}
location / { return 404; }
```

先檢查設定語法並自行驗證取檔站可回傳正確的 206、Content-Range 以及 ETag 或 Last-Modified。請勿將下載目錄同步到公開網站。避免讓其他使用者共用同一組 RPC 密鑰。

## 手機設定

在「設定 → VPS 代抓」填入自己的 HTTPS RPC 完整網址、密鑰與 HTTPS 取檔根網址。舉例可使用 https://downloads.example.org/jsonrpc 和 https://downloads.example.org/files/，此網域僅為示意。三欄清空可刪除設定。「測試 RPC 連線」只測 getVersion，仍需以小檔走完一次取回流程。

新增 HTTP、HTTPS 或 FTP 任務時勾選「交給 VPS 離線下載」。來源網址會交給伺服器，包含其中的查詢參數。App 不會把手機 Proxy 或 RPC 密鑰轉發給下載來源。完成後開啟「離線」，點取回按鈕存入手機。可選擇取回時使用手機 Proxy。

手機移除代抓紀錄或取回成功均保留遠端檔案。請自行定期清理。重啟伺服器或淘汰已完成的 RPC 紀錄可能導致 App 無法查詢狀態，請在伺服器端確認成品。伺服器無法續傳時，確認重抓會使用新檔名，原本的遠端暫存需另行清理。

