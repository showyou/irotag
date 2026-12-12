# irotag 0.8.1 ビルド手順

対象版はversionName `0.8.1`、versionCode `9`。**この版のビルド・自動テスト・APK監査は成功済みです。**[TEST.md](TEST.md) に実行結果を記録してください。

## 前提
- JDK 17、Gradle Wrapper 8.11.1、Android Gradle Plugin 8.9.2、Kotlin 2.1.20。
- minSdk 26 / compileSdk 35 / targetSdk 35、SDK Build Tools 35.0.0。
- SDKは既定で`.tools/android-sdk`、Gradleキャッシュは`.gradle-user-home`。既存環境のSDKやシステムPythonを上書きしないでください。
- Wrapperを使用するためシステムへのGradle導入は不要です。初回のSDK・Maven依存取得にはネットワーク接続が必要です。

AGP互換性表：<https://developer.android.com/build/releases/past-releases/agp-8-9-0-release-notes>

## 通常のビルド
プロジェクトルートで実行します。

```sh
./tools/build.sh
```

このスクリプトはユニットテスト・Lint・debug APK作成・セキュリティ検証を実行します。`.tools/debug.keystore`がない場合は開発用署名鍵を作成します。**既存版への更新用には元の鍵が必要です。鍵の紛失・再生成を避けてください。** 既定パスワードは`android`で、本番用の安全な署名管理ではありません。秘密鍵は公開しないでください。

SDK・署名鍵が準備済みの場合の個別実行：

```sh
ANDROID_HOME="$PWD/.tools/android-sdk" GRADLE_USER_HOME="$PWD/.gradle-user-home" ./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug
python3 tools/verify_security.py
sha256sum app/build/outputs/apk/debug/app-debug.apk
```

applicationIdは`jp.showyou.nfcapdutool`のままです。表示名の変更とapplicationId変更を混同せず、最終APKで名称・versionName・versionCode・証明書の一致を確認してください。

## 出力と確認
- APK：`app/build/outputs/apk/debug/app-debug.apk`
- JUnit XML：`app/build/test-results/testDebugUnitTest/TEST-*.xml`
- JUnit HTML：`app/build/reports/tests/testDebugUnitTest/index.html`
- Lint：`app/build/reports/lint-results-debug.txt`／`.html`
- セキュリティ検証出力：`verification/security-results.txt`／`verification/SHA256SUMS`

生成物が残っていても0.8.1の実行結果とは限りません。ソース状態・実行日時・終了コードと最終APKのSHA-256を照合してください。画像準備・wire回帰のコマンドは[TEST.md](TEST.md)を参照してください。画像の生成元や方式は`tools/image_prep/prepare_portrait.py`の現行実装を確認し、内部名`PortraitImage`から旧写真や旧変換条件を推測しないでください。

## 端末への導入
USBデバッグを許可した対象端末が接続されている場合のみ実行します。複数端末では`adb -s SERIAL`で対象を指定します。

```sh
.tools/android-sdk/platform-tools/adb devices
.tools/android-sdk/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
```

APKを端末で開く場合は、使用するファイル管理アプリ等の「不明なアプリのインストール」許可が必要です。同じapplicationIdと署名証明書の一致は実APKで確認済みです。上書きインストール・実機動作は未実施です。
