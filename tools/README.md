# 検証ツール仕様

`verify_security.py` はビルド済みのMVPを対象とするPython標準ライブラリのみの監査ツール。
開発作業は指定のリモートプロジェクト内で実行する。

```sh
export ANDROID_HOME="$PWD/.tools/android-sdk"
python3 tools/verify_security.py
```

入力: マージ済みmanifest、debug APK、Android SDK公式apkanalyzer/aapt2/apksigner。
出力: `verification/` 以下へmanifest抽出、権限、APKメタデータ、署名、SHA-256と検証結果。
NFC以外の権限、backup有効化、追加の公開コンポーネント、署名不正で非ゼロ終了する。
本ツールは実機インストール・UI・NFC通信・実行時パケット測定を行わない。
`security-results.txt` は全チェックに成功した実行時だけ生成される。

## ビルド補助

`./tools/build.sh` は専用ディレクトリ内にデバッグ署名鍵（未作成時のみ）を生成し、Wrapperでユニットテスト・Lint・APKビルド・セキュリティ検証を順に実行する。先にSDK環境をBUILD.mdに従って用意すること。`.tools/debug.keystore` はGit管理対象外で、公開用・本番用の鍵ではない。削除・再生成すると既存インストールへの上書き更新ができなくなるので保持する。
