<p align="center">
  <img src="docs/images/btmic/v2/hero.jpg" alt="手機主畫面與桌面快速啟用面板，綠色代表藍牙耳機麥克風使用中" width="100%">
</p>

<h1 align="center">藍牙麥克風切換</h1>

<p align="center">
  讓 Android 語音輸入改用藍牙耳機的麥克風。<br>
  支援 Typeless・不錄音、不收集資料・不用 root
</p>

<p align="center">
  <b>繁體中文</b>｜<a href="README.en.md">English</a>
</p>

<p align="center">
  <b><a href="https://bt-mic-switch.vercel.app/download/latest.apk">下載最新版 APK</a></b>
  ・
  <a href="https://bt-mic-switch.vercel.app/">介紹網頁</a>
  ・
  <a href="#快速開始">快速開始</a>
  ・
  <a href="docs/技術方案.md">為什麼做得到</a>
  ・
  <a href="#授權">開源授權</a>
</p>

## 這在解決什麼

戴著藍牙耳機或安全帽耳機，用 Typeless 說話打字時，手機收音的常常還是**手機內建麥克風**。手機放在口袋裡，就聽不清楚你說什麼。

這個小工具會把收音切到**藍牙耳機麥克風**，Typeless 不需要任何修改。

## 有什麼

- **一鍵切換**：點大按鈕就啟用，綠色代表正在使用。
- **桌面快速啟用**：點桌面圖示直接切換，不用先打開 App。
- **通知欄控制**：不用展開，直接暫停、繼續或結束。
- **直接輸入**：一鍵打開輸入框，Typeless 懸浮球跟著出現。
- **連上耳機就啟用**：指定的耳機一連上，就自動切過去（預設關閉）。
- **接自動化**：三星「模式與日常行程」等工具可以直接觸發。
- **自動通知更新**：有新版會通知你，在 App 裡按一下就能更新。
- **缺什麼說什麼**：藍牙沒開、耳機沒連，都有按鈕帶你處理。

**四種顏色，一眼看懂**
綠色使用中、橘色暫停或需要處理、藍色等待或待命、灰色還沒啟用。

![主畫面的四種狀態：還沒啟用、使用中、已暫停、藍牙未開啟](docs/images/btmic/v2/states.jpg)

## 快速開始

需要 Android 12 以上，以及能講電話的藍牙耳機。

1. 用手機[下載 APK](https://bt-mic-switch.vercel.app/download/latest.apk)，打開檔案安裝。
2. 連上藍牙耳機，打開 App，允許「附近的裝置」。
3. 點中間的大按鈕，變成綠色就是切換好了。
4. 打開 Typeless 說話，或按「開始語音輸入」直接輸入。

想更快啟用，到右上角「設定」按「新增桌面快速啟用圖示」。

**不用打開 App 也能控制**
左邊是點桌面圖示後的面板，中間是通知欄，右邊是語音輸入頁。

![桌面快速啟用面板、通知欄控制按鈕、語音輸入頁](docs/images/btmic/v2/quick.jpg)

> 以上畫面取自模擬器與虛擬耳機，不含真實帳號或個人畫面。

## 資料去哪裡？

- **只為了更新才連網**
  - 只會向下載網站讀取版本資訊與安裝檔，不送出個人資料。
  - 可以在設定關閉自動檢查。
- **不錄音**：App 沒有麥克風權限，只知道「有 App 在錄音」，聽不到內容。
- **留在手機裡**：設定與輸入頁的草稿都存在本機，不會備份到雲端。

## 限制（請先看）

- **音樂會變成通話音質**
  - 使用期間走的是通話線路，結束後恢復。
  - 也會多耗一點電，不用時記得按結束。啟用後會一直開著，沒有時間限制。
- **「錄音時才切換」可能漏掉開頭**
  - 這個模式能保留音樂音質，但切換約需 1 秒。
- **不是每支手機、每個 App 都測過**
  - 已在 Samsung Galaxy S24+、安全帽藍牙耳機與 Typeless 上使用成功，測的是較早的版本。
  - 1.3.0 的新功能，目前只在模擬器測過。
- **不能替你按錄音**
  - 仍要自己點 Typeless 的懸浮球。

## 為什麼 Typeless 原本不能用

常見的切換工具會讓手機進入「通話模式」。Typeless 一看到通話模式就拒絕錄音，顯示「麥克風正在使用中 (-30002)」。

這個版本只指定藍牙耳機，**不進入通話模式**，所以兩邊都能正常運作。完整的實驗過程與數據，見[技術方案](docs/技術方案.md)。

## 自己建置與參與

- [建置與驗證](docs/BUILDING.md)
- [運作原理](docs/HOW-IT-WORKS.md)
- [安全與隱私審查](docs/SECURITY-REVIEW.md)
- [參與貢獻](CONTRIBUTING.md)

## 來源與致謝

- **底座**：Roberto Jr Dev 的 [Bluetooth Mic Router](https://github.com/robertojrdev/bluetooth-mic-router)（Apache 2.0），更早的來源是 Doug Lynch（Endda）的 [BTMicFix](https://github.com/Endda/BTMicFix)。
- **這個版本新增的**：不進入通話模式、全新繁體中文介面、桌面快速啟用、通知欄暫停與繼續、語音輸入頁、連上耳機自動啟用、App 內更新。
- GitHub 圖示來自 [Octicons](https://github.com/primer/octicons)（MIT）。

本專案與 Typeless、三星及原作者沒有合作或隸屬關係。

## 授權

[Apache License 2.0](LICENSE)。

- 可以自由使用、修改、散布，也可以商用。
- 散布時要保留授權全文與 [NOTICE](NOTICE)，並註明你改了什麼。
