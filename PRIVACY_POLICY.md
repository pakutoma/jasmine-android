# プライバシーポリシー / Privacy Policy

**最終更新日 / Last updated: 2026-12-03**
**公開ページ / Published URL**: https://pakutoma.github.io/jasmine-privacy/

本プライバシーポリシーは、Android 向け日本語入力アプリ **Jasmine**（アプリケーション ID: `net.pakutoma.jasmine`、リポジトリ: `pakutoma/jasmine-android`）におけるユーザーデータの取り扱いについて説明するものです。

This Privacy Policy explains how **Jasmine** (Application ID: `net.pakutoma.jasmine`, repository: `pakutoma/jasmine-android`), a Japanese Input Method Editor (IME) for Android, handles user data.

---

## 日本語 (Japanese)

### 1. データの収集・送信について
- **すべての入力・変換処理は端末内で完結します。** Jasmine は、キー入力、変換中の文字列、確定した文字列、パスワード入力、ユーザー辞書、変換学習履歴、定型文、クリップボード履歴を、開発者や第三者のサーバーへ一切送信しません（Android OS によるバックアップ・端末移行の扱いについては第 5 節を参照してください）。
- **広告・トラッキング SDK は含みません。** Jasmine には広告 SDK、解析（アナリティクス）SDK、ユーザー追跡 SDK は一切組み込まれていません。

### 2. ネットワーク権限の利用目的
Jasmine が要求する `INTERNET` および `ACCESS_NETWORK_STATE` 権限は、**ユーザーが明示的に操作して開始する「Jasmine 変換」用データファイルのダウンロードのみ**に使用します。

- 配布元リポジトリ: `https://huggingface.co/pakutoma/jasmine-conversion`

変換データのダウンロード時に、ユーザーの入力内容や個人情報が送信されることはありません。通信はすべて HTTPS を使用します。

### 3. 端末内ストレージへの保存
- ユーザー辞書、変換学習履歴、NG ワード、定型文、クリップボード履歴、アプリ設定、およびダウンロードした変換データは、すべて端末内のアプリ専用領域にローカル保存されます。
- キーボード背景に画像を設定した場合、選択した画像への読み取り参照は端末内での背景描画にのみ使用され、外部へ送信されることはありません。

### 4. データの保持期間および削除方法
- **保持期間**: ユーザー辞書、変換学習履歴、NG ワード、定型文、クリップボード履歴、アプリ設定、および変換データなどのアプリデータはすべて端末内にのみ保持され、ユーザーご自身で削除するかアプリをアンインストールするまで保持されます。開発者のサーバー上には一切保存されません。
- **アプリ内からの削除**:
  - **ユーザー辞書**: 「ユーザー辞書」画面から個別削除または全削除ができます。
  - **変換学習履歴**: 「学習辞書」画面から個別削除または全削除ができます。
  - **NG ワード・クリップボード履歴・変換モデル**: 各管理画面から削除できます（変換モデルは設定画面のモデル管理から削除可能です）。
- **一括削除**: Android の端末設定（アプリ情報 ＞ ストレージ ＞ データを削除）またはアプリのアンインストールにより、端末内に保存されたすべてのアプリデータを削除できます。
- **OS バックアップデータの削除**: Android の自動バックアップに保存されたアプリ設定は、端末の Google アカウント設定（バックアップ管理）から削除または無効化できます。

### 5. Android 自動バックアップおよび端末移行について
- **クラウドバックアップ**: Android のクラウド自動バックアップの対象は **アプリ設定のみ** に限定しています。**ユーザー辞書、変換学習履歴、クリップボード履歴、ダウンロード済みの変換データ本体はクラウドバックアップの対象外** です。
- **端末間直接移行（Android 12 以降）**: ケーブルやローカル通信による端末間直接移行（`JasmineBackupAgent`）では、アプリ設定に加え、設定画面で有効にしている場合に限りユーザー辞書を含めます（設定画面からいつでもオフにできます）。変換学習履歴、クリップボード履歴、変換データ本体は常に除外されます。
- 自動バックアップおよび端末移行の保存・管理は Android OS およびユーザーの Google アカウント設定に従って行われ、開発者がこれらのデータへアクセスすることはありません。

### 6. ポリシーの変更
本プライバシーポリシーは、アプリの機能変更等に応じて改定されることがあります。変更後の内容は本ページにて公開します。

### 7. お問い合わせ
- サポート用メールアドレス: tairi0717@gmail.com
- 一般的なご質問・不具合報告: https://github.com/pakutoma/jasmine-android/issues
- セキュリティ脆弱性の非公開報告: https://github.com/pakutoma/jasmine-android/security/advisories/new

---

## English

### 1. Data Collection and Processing
- **All typing and conversion processing runs locally on your device.** Jasmine does not collect or send your keystrokes, composing text, committed text, password input, user dictionary entries, learned conversion history, reusable templates, or clipboard history to any developer or third-party server. (See Section 5 for Android OS backup and device transfer behavior.)
- **No advertising or tracking SDKs.** Jasmine does not include advertising, analytics, or user-tracking SDKs.

### 2. Network Access
Jasmine requests the `INTERNET` and `ACCESS_NETWORK_STATE` permissions **solely** for optional, user-initiated downloads of Jasmine Conversion data files over HTTPS from Hugging Face:

- Repository: `https://huggingface.co/pakutoma/jasmine-conversion`

No user input or personal data is transmitted during conversion data downloads.

### 3. Local Storage
- User dictionaries, learned conversion history, NG words, templates, clipboard history, app settings, and downloaded conversion models are stored locally in app-private storage on your device.
- If you select a custom keyboard background image, read access to that image is used strictly for local rendering on your device and is never uploaded.

### 4. Data Retention and Deletion
- **Retention**: All app data (including user dictionaries, learned conversion history, NG words, templates, clipboard history, app settings, and downloaded conversion models) is retained solely on your device until you delete it or uninstall the app. No user data is stored on developer servers.
- **In-app deletion**:
  - **User dictionary**: Delete individual entries or clear all entries from the User Dictionary screen.
  - **Learned conversion history**: Delete individual entries or clear all entries from the Learned Dictionary screen.
  - **NG words, clipboard history, and conversion models**: Delete from their respective management screens in the app.
- **Full deletion**: Clear app storage from Android system settings or uninstall Jasmine to remove all locally stored data.
- **OS-managed backups**: App settings backed up by Android Auto Backup can be managed or deleted from your device's Google account backup settings.

### 5. Android Auto Backup and Device Transfer
- **Cloud backup**: Android cloud Auto Backup is strictly limited to **app preferences only**. **User dictionaries, learned conversion history, clipboard history, and downloaded conversion models are excluded from cloud backup.**
- **Device-to-device transfer (Android 12+)**: Direct device-to-device transfer (`JasmineBackupAgent`) includes app preferences and—only when enabled in Backup settings—user dictionary entries (which can be disabled at any time). Learned conversion history, clipboard history, and conversion models are always excluded.
- Backup and transfer are managed by Android OS and your Google account settings; the developer has no access to these backups.

### 6. Changes to This Policy
This Privacy Policy may be updated as the application evolves. Any changes will be published on this page.

### 7. Contact
- Support email: tairi0717@gmail.com
- General questions and bug reports: https://github.com/pakutoma/jasmine-android/issues
- Private security vulnerability reports: https://github.com/pakutoma/jasmine-android/security/advisories/new
