# Third-party notices / 第三者ライセンス

本アプリの独自コードはMIT（LICENSE）。次の同梱依存物の権利・ライセンスは独立して維持されます。
実際のdebugRuntimeClasspathはKotlin Stdlib 2.1.20とJetBrains Annotations 13.0です。

- Kotlin Stdlib 2.1.20: JetBrainsおよび各著作者。Apache License 2.0。
  https://github.com/JetBrains/kotlin/tree/v2.1.20/license
- JetBrains Annotations 13.0: JetBrainsおよび各著作者。Apache License 2.0（配布POMの宣言を確認）。
  https://repo1.maven.org/maven2/org/jetbrains/annotations/13.0/annotations-13.0.pom
- Kotlin Stdlibのcollections（GWT由来）、UnsignedJVM（Guava由来）：Apache 2.0。
- Kotlin Stdlibのtime（ThreeTen由来）：3-clause BSD。
- Kotlin StdlibのMathJVM（Boost由来）：Boost Software License 1.0。

各ライセンス本文・著作権表記はlicenses/に同梱。APKにもassets/licenses/として同一の本文を収録します。
Kotlin-UPSTREAM-LICENSES.mdは上流リポジトリ全体の説明です。そこに列挙されたコンパイラ・JS・Native・テスト依存物すべてを本APKが同梱するという意味ではありません。
ビルド専用のGradle/AGP/JUnit/Python変換ツールはAPKへ同梱していません。配布する場合はそれぞれのライセンスに従ってください。
