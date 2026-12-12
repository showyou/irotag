# irotag 0.8.1 検証記録

**状態：ホスト自動検証済み。実機検証は未実施。** versionName `0.8.1`、versionCode `9`を対象とします。旧0.8.0のJUnit 126件等は過去版の結果であり、この版のPASSとして扱いません。

## 今回の結果記入欄
|検証|結果・証跡|
|---|---|
|対象ソース／実行日時／コマンド終了コード|development/irotag-publication／2026-12-12T05:04:05.575245+00:00／最終検証すべて0|
|JUnit件数・failure/error/skip|126件／0・0・0（XML集計）|
|Lint error/warning・APKビルド|0／0・成功|
|画像準備Python回帰|7件成功（image-tests-0.8.1.log）|
|新サンプル生成・画素・wire回帰|57600画素一致、128パケット／16 LZOブロックnative復号一致|
|PNG編集・任意減色の独立画素照合|編集3方式・減色3方式×ディザ有無の6組で全画素一致|
|APK表示名irotag・versionName 0.8.1・versionCode 9|実APKのaapt2 badgingで一致|
|applicationId・権限・backup・SDK監査|jp.showyou.nfcapdutool／NFCのみ／backup無効／min26・target35|
|既存APKとの署名証明書一致・最終APK SHA-256|既存開発署名と一致／50aa47db6895e006f70a08bc3b6efc36a8a139b9b800793f36d5379dbbcc33ae|
|Android上の導入・編集UI・NFC転送・実発色|PENDING|

## 自動検証の再実行手順
既存の専用SDK・Gradle home・画像用venvを使用します。以下は手順であり実行済みを示すものではありません。

```sh
./tools/build.sh > verification/build-0.8.1.log 2>&1
python3 tools/poc_validation/verify_outputs.py
.tools/image-venv/bin/python tools/poc_validation/verify_local_image.py
.tools/image-venv/bin/python tools/poc_validation/verify_edited_image.py
.tools/image-venv/bin/python tools/poc_validation/verify_quantized_image.py
.tools/image-venv/bin/python -m unittest discover -s tools/image_prep -p "test_*.py"
python3 tools/poc_validation/summarize_results.py
sha256sum app/build/outputs/apk/debug/app-debug.apk
```

各コマンドの終了コードと、どのソース・APKを検証したかを記録します。集計レポートに過去版の結果が残っていないことも確認してください。生成PNGのfixtureはAndroid画面や実パネル表示の証拠ではありません。ホスト画素照合・wire復号と実機成功は区別します。

## 実機確認gate（すべてPENDING）
1. 既存版に上書き導入でき、表示名irotag・0.8.1を確認できること。applicationId維持と署名一致も実APKで確認すること。
2. 新しい内蔵写真が選択・表示でき、旧写真に差し戻らないこと。実物の絵・向き・発色を確認すること。
3. 準備済み6色PNGを新規選択し、初期減色OFF・ディザOFFで編集・採用できること。一般色PNGはOFFで採用不可、明示ONでプレビュー・採用が有効になること。
4. 減色ON→OFFで古いプレビューが残らず、ディザを明示ON/OFFできること。再編集は同じ画像の設定を復元し、新規画像はOFFへ戻ること。
5. キャンセル・不正PNG・透過・メモリ不足で前の採用画像が維持され、失敗したプレビューを採用できないこと。
6. 回転・画面再生成・再起動で選択が解除されること。背景復帰・通信終了後の保留編集が正しく開き、古い転送確認が残らないこと。
7. 画像の選択・編集・採用・タグ検出だけでは画像送信されないこと。タグをかざし直し、「選んだ画像を転送する（確認画面へ）」→「転送を実行」でのみ開始すること。
8. 終了／停止・タグ離脱・上書き注意とログの扱いを確認すること。実NFC転送とパネル表示をホストテスト結果から推定しないこと。

## 公開前の別確認
写真・第三者素材の再配布権と個人情報、公開予定のGit履歴に残る旧画像・私的情報、最終配布APKとハッシュの一致は別途確認が必要です。MITは任意の画像の利用・再配布権を保証しません。

## 独立レビュー後の修正
MIT・依存ライセンス本文のAPK収録とソースとのバイト一致を確認。旧画像専用preview_saturation.pyを廃止案内へ変更して実行確認、VIVID.mdも廃止資料とした。
旧素材は現行ツリーから削除済み。ただし旧Git履歴には残るため、その履歴をそのまま公開しない。
