# 0.7.0-poc / versionCode 7

## 変更範囲
- 6色の端末PNGを可変寸法で取り込み、ドラッグ位置調整と100〜800%ズームで正方形トリミング。
- 白余白付きfit、縦横比を変えるstretch、出力240×240。
- 元画像保持・採用済み画像の再編集・編集キャンセルで前の画像維持。
- メモリ不足時の入力拒否／編集採用停止、プレビューrasterの再利用。
- 入力8 MiB／各辺8192／4,194,304画素の制限。減色・新形式対応はしない。
- NFC転送・codec・走査・INFO/ACK・内蔵画像は変更しない。転送確認ダイアログのライフサイクル処理のみ追補。

## 検証
JUnit106件、Python回帰5件成功、Lint0/0。crop/fit/stretchを独立Pillow照合して各57,600画素一致。crop送信は128パケット／16 native復号ブロック／57,600画素一致。静的独立再レビュー済み。

APK SHA-256: `e8ce390ec969f50b4cba2d36c4568d7120e347a1468caace320d43518d9f6293`

署名証明書 SHA-256: `ab42460a05f5c845ecfd4d12813c50f7ea9985d84cea597716dc5f5402fd7e89`（従来の開発署名と同じ）。

Android実機／エミュレータのUI・PNG復号・インストール・NFC・実表示は未検証。操作は [LOCAL_IMAGES.md](LOCAL_IMAGES.md)、詳細は [TEST.md](TEST.md)。

## Git
`development/image-editor` 上に0.6.0の基準点 `90ba6b3` を作り、機能追加を別コミットにする。鍵・keystore・SDK・キャッシュ・APK・生トレース・生成ログは除外。remote作成、push、mainへのmergeは行わない。コミットIDとAPK対応の記録は納品側のrelease-manifest.jsonを参照。
