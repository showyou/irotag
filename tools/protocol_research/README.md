# protocol_research：オフライン仕様

## 目的と範囲
Einky 6色モデルの情報応答を厳密な1byte-tag/1byte-length TLVとして分解し、DITHR由来の解釈候補を検証する。ネットワーク、NFCアクセス、APDU生成・送信、画像更新は実装しない。Python3標準ライブラリのみ。Android APK本体とは独立。

## 入出力
- 入力: 1件のRX記録を含むUTF-8ログ。末尾9000を期待する研究専用プロファイル。
- 出力: CLI指定のJSON。全ての寸法/符号化はcandidateとして明示。C1は長さを保持して値を伏せる。
- C1だけを伏せるため、未知のフィールド内の識別子を汎用検出する機能ではない。原ログはresearch/private/でGit除外・mode600。
- TLV途中切れ/重複、不整合なA0/E0、未知色、不正packed-indexは例外で拒否。A1のFFなどを既知色制御情報として補完しない。
- encode_candidateは色ID配列から候補のMSB-firstストリーム分割を返す純粋関数。APDUは返さない。合成テスト専用で、実機対応済みの画像エンコーダではない。

## 検証
```sh
python3 -m unittest discover -s tools/protocol_research -p "test_*.py" -v
```
19件成功をresearch/offline-tests.txtに記録。6色単色の合成入力と混合走査の独立ループ実装比較を含む。実タグ応答の捏造や、実機へ送信したとの主張はしない。

## 根拠
research/EINKY_6COLOR_PROTOCOL.mdとresearch/SOURCE_MANIFEST.json参照。DITHRのpacked-index分岐を意味的に再現した検証コードであり、メーカー仕様の保証ではない。元資料の取得は別途リモートで実施済み。ダウンロード済み参考コードはresearch/sources/に置きGit除外。
