# 内蔵サンプル写真の6色変換

0.8.1では公開用にユーザーが指定した写真へ差し替えた。
入力 `artwork/source/user-portrait.png` は受領したJPEGをEXIFの向きに合わせ、メタデータを除去したRGB PNG。内部のPortraitという名前は互換性のため維持する。

処理は彩度1.0（補正なし）→縦横比を保持して240×240へ収容（白余白）→固定6色Floyd–Steinberg。
`.tools/image-venv/bin/python tools/image_prep/prepare_portrait.py` で生成する。依存の固定はrequirements.txt参照。
`artwork/generated/portrait-6color.png` と57600byteの `.ids`、generated/PortraitImage.ktは同一論理画素。
RGBは実パネル校正色ではない。元の構図は切り抜かず、上下反転は素材でなく既存codecが扱う。
旧イラスト・比較画像は現行ツリーから削除。過去Git履歴には残るため、その履歴を新公開リポジトリへそのままpushしない。
写真の提供者指定を記録したもので、第三者の権利不存在やパブリックドメインを保証するものではない。
