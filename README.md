<p align="center">
  <img src="fastlane/metadata/android/en-US/images/icon.png" alt="Jasmine アイコン" width="96" />
</p>

<h1 align="center">Jasmine Android</h1>

<p align="center">
  高速・高精度な変換エンジンを搭載した Android 向け日本語キーボードアプリ
</p>

<p align="center">
  <a href="https://play.google.com/store/apps/details?id=net.pakutoma.jasmine">
    <img src="https://play.google.com/intl/ja_jp/badges/static/images/badges/ja_badge_web_generic.png" alt="Google Play で手に入れよう" height="64" />
  </a>
</p>

<p align="center">
  <a href="https://github.com/pakutoma/jasmine-android/releases">GitHub Releases</a>
  ·
  <a href="PRIVACY_POLICY.md">プライバシーポリシー</a>
</p>

---

## Jasmine Android について

**Jasmine Android** は、高速・高精度な独自のかな漢字変換エンジン **Jasmine 変換** を搭載した Android 向け日本語キーボード（IME）です。

### 高速・高精度な変換エンジン Jasmine 変換を搭載
- Jasmine 変換は、ニューラル変換並みの変換精度と軽快な変換速度を両立する新しい変換エンジンです。
- 端末の空き容量に合わせて、変換モデル（軽量版 1 GB／標準版 5 GB／大容量版 10 GB）を選択できます。

### 入力を外部に送信しないオフライン設計
- 変換処理はすべて端末内で完結します。入力内容は決して外部サーバーへ送信されません。
- インターネット接続は変換モデルのダウンロードにのみ使用します。

---

## Jasmine 変換について

Jasmine 変換は、Mozc・大規模な事前計算テーブル・軽量な機械学習を組み合わせたハイブリッド変換エンジンです。

事前計算テーブルと機械学習モデルを格納した変換モデルは Hugging Face で公開しています。

- **配布リポジトリ**: [pakutoma/jasmine-conversion (Hugging Face)](https://huggingface.co/pakutoma/jasmine-conversion)
- **学習・圧縮・ベンチマーク実装**: [pakutoma/jasmine-tools (GitHub)](https://github.com/pakutoma/jasmine-tools)

| 種類 | サイズ | 特徴 |
| :--- | :---: | :--- |
| **軽量版** | 1 GB | ストレージ容量を抑えつつ Jasmine 変換を利用できる構成 |
| **標準版** | 5 GB | 変換精度と容量のバランスを取った構成 |
| **大容量版** | 10 GB | 最も大規模な事前計算テーブルを搭載した構成 |

---

## ベンチマーク

### 変換精度

外部公開ベンチマーク 2 種（[`AJIMEE-Bench`](https://github.com/azooKey/AJIMEE-Bench) 200 問および [Anthy `corpus.1`](https://github.com/netsphere-labs/anthy/blob/master/corpus/corpus.1.txt) 1,745 問）での変換精度比較です。

| モデル | `AJIMEE-Bench` (`200`)<br>Acc@1 / CER | `Anthy corpus.1` (`1,745`)<br>Acc@1 / CER |
| :--- | :---: | :---: |
| Mozc | 55.00% / 4.99% | 63.67% / 5.69% |
| ニューラル変換モデル `zenz-v3.2-small` | 85.00% / 1.77% | 69.74% / 4.52% |
| **Jasmine 変換 軽量版** | **84.50%** / **1.60%** | **70.43%** / **4.35%** |
| **Jasmine 変換 標準版** | **88.50%** / **1.23%** | **71.06%** / **4.23%** |
| **Jasmine 変換 大容量版** | **88.50%** / **1.18%** | **70.43%** / **4.33%** |

### 変換速度

Galaxy S25（Snapdragon 8 Elite / Android 17）実機で、`AJIMEE-Bench` 200 問を変換した際の 1 打鍵あたりの処理時間比較です。

| モデル・エンジン | 平均 | 中央値 (`p50`) | `p95` |
| :--- | ---: | ---: | ---: |
| Mozc | 2.14 ms | 1.32 ms | 4.91 ms |
| ニューラル変換モデル `zenz-v3.2-small` | 71.71 ms | 52.19 ms | 189.26 ms |
| **Jasmine 変換 標準版** | **5.38 ms** | **4.40 ms** | **12.60 ms** |

詳細な評価条件・比較対象および再現手順は [pakutoma/jasmine-tools](https://github.com/pakutoma/jasmine-tools) を参照してください。

---

## 使い方・ビルド

### 初回セットアップ
1. アプリをインストールして起動します。
2. 画面の案内に従い、Android のシステム設定で **Jasmine** を有効化し、使用するキーボードに選択します。
3. 変換モデルのダウンロード画面から、端末の空き容量に合わせて変換モデル（1 GB / 5 GB / 10 GB）をダウンロードします（あとから設定画面で導入・切り替え・削除することも可能です）。

### ソースからのビルド
- **必要環境**: JDK 17、Android SDK 36、Build-Tools 36.0.0

```bash
./gradlew :app:assembleDebug
```

---

## ライセンス

[MIT License](LICENSE)

同梱ライブラリおよび拡張辞書に適用される Apache License 2.0 の全文は [LICENSE-APACHE-2.0](LICENSE-APACHE-2.0) に、コンポーネント・言語資源の帰属表示の詳細は [NOTICE](NOTICE) に収録しています。

## オープンソースライセンス・謝辞

Jasmine Android は [Sumire Japanese Keyboard](https://github.com/kazumaproject/japanesekeyboard)（Copyright (c) 2024 Kazuma Naka, MIT License）を元に作成しました。また、以下のソフトウェアおよび言語資源を利用しています。

### 変換基盤
- **[Sumire Japanese Keyboard](https://github.com/kazumaproject/japanesekeyboard)** — MIT License
- **[Mozc](https://github.com/google/mozc)** — BSD 3-Clause License

### 辞書および変換モデル
- **[SudachiDict](https://github.com/WorksApplications/SudachiDict)** — [Apache License 2.0](LICENSE-APACHE-2.0)（UniDic / NEologd 由来データを含む）
- **[mecab-ipadic-neologd](https://github.com/neologd/mecab-ipadic-neologd)** — [Apache License 2.0](LICENSE-APACHE-2.0)
- **[FineWeb-2](https://huggingface.co/datasets/HuggingFaceFW/fineweb-2)** — [ODC-By 1.0](https://opendatacommons.org/licenses/by/1-0/)
- **[English Speller Database (ESDB)](https://wordlist.aspell.net/)** — ESDB License（MIT-like, 詳細は [NOTICE](NOTICE)）
- **[FineWeb](https://huggingface.co/datasets/HuggingFaceFW/fineweb)** — [ODC-By 1.0](https://opendatacommons.org/licenses/by/1-0/)

---

Google Play および Google Play ロゴは、Google LLC の商標です。
