# PoC実出力の検証ツール

## 実行条件
指定リモートのプロジェクト内で、JUnitを実行した後に使用する。Python3標準ライブラリと開発ホストのliblzo2を使う。Androidアプリへのnative library追加はしない。

```sh
./tools/build.sh
python3 tools/poc_validation/verify_outputs.py
```

Kotlinのテストが実際に出力した.lzoを、ホストのliblzo2の安全な解凍関数で復元して.rawとバイト一致を確認する。長さ境界4/18/19/238/239/273/274/528/1200/2000を必須にする。前回の成功レポートは開始時に無効化し、失敗時に古いPASSを残さない。

さらに、KotlinのDemoImageがテストで出力したPPMをPNGにする。原画データの添付用であり、Android画面キャプチャではない。liblzo2との一致も、タグ内ファームウェアの受理や実画面更新を証明しない。

出力はverification/poc-native-codec.txtとeinky-poc-{icon,calibration}.png。外部通信・NFC送信・Git操作なし。
