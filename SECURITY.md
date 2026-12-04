# Security Policy

## Supported Versions

Jasmine supports the latest release version. Please update to the latest release to receive security fixes.

| Version | Supported |
| ------- | --------- |
| Latest | :white_check_mark: |
| Older versions | :x: |

## Reporting a Vulnerability

If you discover a security vulnerability in Jasmine, please report it privately through GitHub Security Advisories:

- https://github.com/pakutoma/jasmine-android/security/advisories/new

Please include a description of the vulnerability, steps to reproduce, and potential impact. Do not open a public GitHub issue for undisclosed security vulnerabilities.

---

# Privacy Policy

For the full bilingual (Japanese / English) Privacy Policy, see [PRIVACY_POLICY.md](PRIVACY_POLICY.md).

Jasmine (`net.pakutoma.jasmine`) is an offline-first Japanese Input Method Editor (IME) for Android developed and maintained in `pakutoma/jasmine-android`.

## Data Collection and Processing

- **All typing and conversion processing runs locally on your device.** Jasmine does not send your keystrokes, composing text, committed text, password input, user dictionary entries, learned conversion history, templates, or clipboard history to any developer or third-party server.
- **No advertising or user-tracking SDKs.** Jasmine does not include advertising, analytics, or user-tracking SDKs.

## Network Access

Jasmine requests `INTERNET` and `ACCESS_NETWORK_STATE` permissions **solely** for optional, user-initiated downloads of Jasmine conversion model files over HTTPS from Hugging Face:

- Repository: `https://huggingface.co/pakutoma/jasmine-conversion`

No user input or personal data is sent during model downloads.

## Local Storage, Retention, and Android Auto Backup

- User dictionaries, learned conversion history, NG words, templates, clipboard history, settings, and downloaded conversion models are stored locally within app-private storage on your device until deleted by the user (in-app deletion screens, clearing app data, or uninstalling).
- Android cloud Auto Backup is scoped strictly to **app settings only**; user dictionaries, learned conversion history, clipboard history, and downloaded conversion models are excluded from cloud backup. Android 12+ direct device-to-device transfer (`JasmineBackupAgent`) optionally includes user dictionary entries (configurable in Backup settings) while always excluding learned conversion history, clipboard history, and downloaded models. The developer has no access to OS-managed backups.

## Changes to This Policy

This Security & Privacy Policy may be updated as the application evolves. Changes will be published in this file in the repository.

## Contact

For general questions or non-security issues, please contact us via email or open an issue:

- Support email: tairi0717@gmail.com
- GitHub Issues: https://github.com/pakutoma/jasmine-android/issues
