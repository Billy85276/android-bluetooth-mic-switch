# 參與貢獻

請先閱讀[建置與驗證](docs/BUILDING.md)、[運作原理](docs/HOW-IT-WORKS.md)與[安全與隱私審查](docs/SECURITY-REVIEW.md)。

本專案是 robertojrdev/bluetooth-mic-router 1.0.0（Apache 2.0）的繁體中文分支，上游再往前追溯為 Endda/BTMicFix。請保持應用程式精簡、權限最小化。新增任何相依套件、權限、對外開放（exported）的元件、錄音資料用途或背景行為時，都必須說明並接受審查。請勿為了解決音訊路由問題而加入分析工具、更新以外的網路存取、提權執行 shell、root、Shizuku 或音訊擷取。

另外有兩項設計約束，修改前請先確認：

- 本應用不呼叫 `setMode(MODE_IN_COMMUNICATION)`，只使用 `setCommunicationDevice` 搭配靜音的語音播放來維持路由。原因是 Typeless 等語音輸入應用在通話模式下會拒絕錄音。請勿重新引入通話模式。
- `QuickStartActivity`（桌面捷徑）、`DictationActivity`（文字輸入頁）與 `SettingsActivity` 目前都是不對外開放的元件。若要改為對外開放，請先說明理由並更新安全審查文件。

送出變更前，請執行 lint、組出 APK，並執行 `tests/SessionPolicyTest.java`（類別名稱 `SessionPolicyTest`）。變更相依套件或元件時，請檢查最終合併後的 manifest 與 APK 內的 manifest。變更逾時或重新啟動行為時，請補上有意義的政策測試。私人簽章金鑰、SDK 路徑、已建置的 APK 與裝置記錄檔不得提交到 Git。

回報錯誤時，請附上手機型號、Android 版本、耳機型號、應用程式版本、手動或自動模式、計時時長，以及失敗前後觀察到的音訊路由。請區分「系統回報的路由狀態」與「實際麥克風收音測試」。請勿公開藍牙位址、錄音檔或未經遮蔽的裝置記錄檔。

貢獻內容依本倉庫的 Apache 2.0 授權提供。請保留上游的著作權與出處聲明。
