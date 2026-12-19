# 建置與驗證

請使用 JDK 17、Android SDK platform 35 / build-tools 35.0.0，以及倉庫內附的 Gradle 8.9 wrapper。SDK 路徑請寫在不納入版本控制的 `local.properties`（`sdk.dir=...`），或設定環境變數 `ANDROID_HOME`。

```sh
./gradlew --dependency-verification=strict clean assembleDebug lint
./gradlew --dependency-verification=strict :app:dependencies
```

除錯版輸出位置：`app/build/outputs/apk/debug/app-debug.apk`。公開的應用程式 ID 為 `io.github.billy85276.btmicswitch`。最低 SDK 為 31（Android 12）；target 與 compile SDK 固定為 35。Lint 會把警告視為錯誤，只有 `OldTargetApi` 因這是固定版本的側載建置而被停用。

應用程式程式碼只使用 Android 與 Java 平台 API，**沒有任何第三方執行期相依套件**。建置期使用的 Android Gradle Plugin 8.7.3 及其間接工具，會從宣告的 Google、Maven Central 與 Gradle plugin 儲存庫取得。相依套件的檢查碼（checksum） 已固定在 `gradle/verification-metadata.xml`；驗證失敗時，請勿悄悄重新產生這個檔案。

Wrapper 從官方 Gradle 發行站下載，並固定了發行檔的檢查碼（checksum）。上游 1.0.0 稽核時記錄的 wrapper JAR SHA-256：`498495120a03b9a6ab5d155f5de3c8f0d986a449153702fb80fc80e134484f17`。若本分支更換過 wrapper，請自行重新核對。

不需要 Android 裝置或額外函式庫，即可在主機上執行政策測試（測試檔為 `tests/SessionPolicyTest.java`）：

```sh
mkdir -p /tmp/bmr-policy-tests
javac -d /tmp/bmr-policy-tests app/src/main/java/com/btmicfix/SessionDeadline.java app/src/main/java/com/btmicfix/AutomaticPolicy.java app/src/main/java/com/btmicfix/RoutePhase.java tests/SessionPolicyTest.java
java -cp /tmp/bmr-policy-tests com.btmicfix.SessionPolicyTest
```

正式版（release）：除非設定了本機簽章，否則 `assembleRelease` 只會產生未簽章的 APK。請在**倉庫之外**自行產生金鑰，將 `BMR_SIGNING_STORE` 設為金鑰庫的絕對路徑，並將 `BMR_SIGNING_PASSWORD_FILE` 設為存放密碼的私人檔案。金鑰別名必須是 `bluetooth-mic-router`。維護者的正式簽章金鑰由維護者私下保管，不包含在原始碼或 CI 中。

```sh
./gradlew --dependency-verification=strict clean assembleRelease lint
apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
apkanalyzer manifest permissions app/build/outputs/apk/release/app-release.apk
apkanalyzer manifest print app/build/outputs/apk/release/app-release.apk
sha256sum app/build/outputs/apk/release/app-release.apk
jadx -d /tmp/bmr-jadx app/build/outputs/apk/release/app-release.apk
unzip -l app/build/outputs/apk/release/app-release.apk
```

預期的權限只有 `BLUETOOTH_CONNECT`、`MODIFY_AUDIO_SETTINGS`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_CONNECTED_DEVICE` 與 `POST_NOTIFICATIONS`，不應出現 `INTERNET` 或 `RECORD_AUDIO`。`QuickStartActivity`、`DictationActivity`、`SettingsActivity` 與 `RoutingService` 都應為不對外開放。請用上述 `apkanalyzer` 指令核對。

除錯版與正式版的簽章憑證不同，自行建置的除錯版 APK 無法覆蓋更新已安裝的正式版。若要蓋過以其他應用程式 ID 安裝的舊測試版，可用 `-PlocalApplicationId=<舊的應用程式 ID>` 建置，並使用相同的除錯金鑰簽章。

請對照發行版附帶的驗證報告，核對 APK 的檢查碼（checksum） 與簽章憑證。不同環境建置出的檔案可能因封裝或簽章中繼資料而有位元組差異；調查差異時，請比對 manifest、DEX 與資源。
