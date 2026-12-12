# 0.8.0-poc: 任意6色減色

## 追加
- 一般色の不透明PNGを原色のまま保持し、明示的に選んだ場合だけ6色へ減色。
- 新画像は減色OFF・ディザOFF。再編集ではその画像の採用設定を復元。
- ディザなし最近色／任意Floyd–Steinbergディザ。プレビューと同じ画素を採用。
- OFFでは従来の6色厳密経路を維持。中間色の黙った変換は禁止。
- 元画像は不変。再編集は原画から処理し、前の減色結果を原画にしない。

## 非変更
- 内蔵画像、走査、色ID、LZO/APDU、機器INFO・ACK・期限・転送確認。
- Android標準Activity、runtime依存と権限。JPEG/WebP・透過・16bit/chの追加はしない。

## 検証
JUnit126件・Python回帰5件成功、Lint error/warning0。
3編集方式×2減色方式の全57,600画素を独立oracleと照合。
減色2方式それぞれの128パケットをnative liblzo2で復号し、各57,600画素一致。
従来の準備済みPNG・編集・内蔵画像・transport hash回帰も成功。
Android実機UI・NFC・発色は未実施。詳細はTEST.md。

## Git
0.7.0基準からdevelopment/optional-quantizationブランチで変更を管理。
秘密・鍵・APK・生成ログを除外。push/main mergeは別操作で未実施。
