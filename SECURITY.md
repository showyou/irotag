# 0.6.0-poc 確定監査

APK実物の権限はNFCのみ。SAFの一時read許可だけで永続URI権限を取得しません。URI・名前・任意例外messageをログに出さず固定理由を表示します。EXTRA_LOCAL_ONLYはproviderへの要求であり、外部providerの動作は保証しません。PNG自体を保存しなくてもTXログから画像を復元できます。確認画面でも警告。Android実機・通信パケット計測は未実施です。

## 以下は以前の設計・監査履歴

> 0.6.0: ローカルPNGをSAFから一時読込み。元ファイル名・URIは記録せず永続URI権限なし。転送データは従来の通信ログへ保存され画像復元可能。詳細はLOCAL_IMAGES.md。権限監査は最終APKで再実行する。

# セキュリティ設計と検証：0.2.0-poc

## 権限・外部通信

Android権限はNFCだけ。INTERNET/ストレージ/位置情報/アカウント/カメラ/WAKE_LOCKは不要です。画面自動消灯の抑止にはActivityのKEEP_SCREEN_ONフラグを使います。広告、Analytics、Telemetry、Crash Reporting、外部API、アカウント機能はありません。

全画像生成・符号化・通信・ログは端末内です。実行時依存はKotlin stdlibのみ。圧縮経路用LZO1X literal-onlyストリームは小さなKotlin実装で生成し、AndroidへJNI/native libraryを追加していません。liblzo2による照合は開発ホストでのみ実行する検証です。

SDK/Gradle/Maven取得などのビルド時通信と、Androidアプリ実行時の通信を区別します。実行時パケットキャプチャは未実施で、権限監査を通信測定済みとは扱いません。

## NFC操作の境界

Reader ModeのNFC-A/B、SKIP_NDEF_CHECK、IsoDepを使用。検出・プリセット・画像選択は送信しません。任意APDUは送信ボタンの1回だけ。新画像モードは、現在表示の置換/復元不可を告知して確認された場合だけ、文書化済み連続シーケンスを開始します。

PoCはfresh機器情報を厳密照合して対象を絞りますが、暗号学的な機器認証ではありません。設定変更/PIN/認証試行/総当たり/自動再試行/自動再開はしません。全応答を確認し不一致で停止。画像・更新コマンドは未確定プロトコルに基づく実験なので、実機の安全性や表示成功を保証しません。

通信は単一ワーカーとbusy/セッション世代で排他。画面離脱・回転・明示中断・ログ消去で世代無効化、接続中候補もIsoDep.close対象。古い応答をUI/ログへ再適用しません。各コマンドのI/Oタイムアウトは残り期限で短縮。中断と送信開始が競合すると確認済みの1コマンドが送られる場合があり、瞬時の停止や送信済みの効果取消しは保証しません。

## ログ・保存

- 内部ストレージ最大1MiB。専用ワーカー・世代管理・一時ファイル置換で保存。失敗を表示しメモリは維持。突然の終了時に直近分が未保存となる場合あり。
- UID項目はメモリのみ、既定はcopy/export対象外。明示チェックON時だけ現在メモリ分を含めます。
- 任意APDUの生TX/RXは自動匿名化しないため、UID OFFでもC1等が含まれ得ます。
- 新PoCの機器情報RXは識別子を含むため生バイト列全体を記録しません。長さ・SW候補・時間と失敗段階を記録。PoCの例外は固定文言の許可リストだけを表示・保存し、通信層からの任意エラーメッセージも生データ非記録にします。現在は非個人の内蔵画像のみ。
- copy/export/clearは明示操作。Android13以降のsensitive clipboardフラグ、SAFのEXTRA_LOCAL_ONLYを指定しますが、外部クリップボード/保存先の同期は別問題で利用者確認が必要です。
- 消去は内部だけ。外部へ出たコピーの回収、フォレンジックな完全消去は保証しません。

## Androidの隔離

allowBackup=false、fullBackupContent=false、dataExtractionRulesでcloud-backup/device-transferの全9domainを除外。外部公開はlauncher Activityだけで、service/provider/receiverなし。IntentからAPDUや画像送信を開始する機能なし。usesCleartextTraffic=falseも指定。root化/侵害端末/debuggable APKへのデバッグアクセスに対する暗号化保管保証はありません。

## 実物監査

`./tools/build.sh`の末尾でtools/verify_security.pyを実行。マージ済みManifest・APK内Manifest・aapt2権限・APK内バックアップルール・apksigner署名・APK SHA-256を検証します。失敗前の古い成功サマリー/ハッシュを消去する仕組みです。

最新結果はverification/security-results.txt、apk-manifest.xml、apk-permissions.txt、apk-backup-rules.txt、apk-signature.txt、apk-badging.txt、SHA256SUMS、runtime-dependencies.txt参照。次節には最終ビルド後の実測値を追記します。

開発署名鍵は.tools/debug.keystoreを維持し、公開/ソース配布/commitしません。SDK/キャッシュ/原ログ/ダウンロード参考資料もGit除外。本番用の信頼されたリリース署名ではありません。

## 未確認事項

この版のインストール・実UI・NFC転送・タグ内LZO受理・更新コマンド・6色/走査/領域分割・画面表示は実機未確認。旧MVPの利用者実機で情報取得できたこととは分離します。OS/OEMのバックアップ挙動、クリップボード/外部保存先UIも実機検証は別です。

## 0.2.0-poc 最終自動検証（実測）

- JUnit: 50件成功、失敗/エラー/skipすべて0。
- Lint: エラー0・警告0。
- Gradle: testDebugUnitTest / lintDebug / assembleDebug 成功。
- Kotlin生成LZOストリーム: 開発ホストliblzo2で10長さ境界の解凍・元バイト一致。
- マージ済みManifest / APK: NFC権限のみ、INTERNETなし、backup無効、launcherのみ公開。
- APK署名: 検証成功。0.1.0と同じ開発署名証明書を維持。
- APK SHA-256: `b4ab332337ba00bf4c92c104bf0479755f84fa5c9ad8d132c14cbacde1cc8361`
- APK bytes: 931788。
- 新APKの実機インストール/UI/NFC画像転送/表示更新: 未実施。
