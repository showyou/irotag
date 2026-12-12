# 0.5.0-poc: Saturation 1.8

NFC APDU Tool 0.5.0-poc / Saturation 1.8

元画像の彩度を1.8倍→LANCZOSで240×240→固定6色Floyd-Steinberg減色。
ユーザー採用の比較右下のPNGと、内蔵画像・実JVMプレビューが全57600画素一致。
部位別の肌・髪の色補正は削除。通常の減色ディザはあり。
0.4.0の独自着色版は不採用。今回の選択画像とは別物。

更新インストール対象: nfc-apdu-tool-0.5.0-poc-debug.apk
versionCode=5、前版と同じ署名。Android API26以上。
起動時の「添付イラスト・Saturation 1.8」を確認し、所有するEinkyに接続→画像転送の確認→実行。
汎用画像選択機能ではなく、この画像を内蔵した版。

今回の実測: Androidテスト53件成功、画像変換テスト5件成功、Lintエラー0/警告0。
APK署名検証成功、NFC権限のみ、INTERNET権限なし。
実JVM128パケット・16LZOブロックを独立liblzo2で復号し全57600画素一致。
通信・走査・ガード・更新手順の4ソースSHA-256は不変。
PNGは実機写真ではなく送信画像。3xは同じ画素の最近傍拡大。
0.3.0の転送・向きはユーザー実機で確認済み。今回の実機発色・新APK導入は未確認。
元表示の読出し・自動復元不可。転送ログには画像復元可能なデータを含むため公開注意。
送信専用キーのためアップロード後の読戻しは未実施。


実測: verification/poc-test-summary.json
ログ: verification/build-0.5.0-poc.log
APK SHA-256: 7f5b94fe120b1c0b6acb9eda2c91e3872aa811273f32fdd80c2b84b8664c73f9
再生成: .tools/image-venv/bin/python tools/image_prep/prepare_portrait.py
変換テスト: .tools/image-venv/bin/python -m unittest discover -s tools/image_prep
ビルド: ./tools/build.sh
独立復号: python3 tools/poc_validation/verify_outputs.py
Git commit/pushは未実施。
