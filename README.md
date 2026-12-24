# Alarm

Son derece küçük boyutlu, ücretsiz, reklamsız ve çevrimdışı Android çalar saat uygulaması. Aşama 1–4 kodu tamamlandı; tüm PR'lar ürün yöneticisinin gerçek cihaz testleri ve açık onayı beklenene kadar **taslak (Draft)** kalır.

## Kurulum (QA Test Paketi)

- [Doğrulanmış yeşil final QA arşivi](https://github.com/cisey/alarm/actions/runs/51431431073/artifacts/17703123397) (`alarm-qa`, `7995227`, sürüm `1.0.0-qa`; raporlar: `alarm-qa-reports` #17703952331).
- ZIP içindeki `alarm-qa.apk` dosyasını açıp kur. Önceki QA APK'sı farklı CI imzasıyla kuruluysa kaldırıp yeniden kur.
- Android 6.0–17 (API 23–37) hedeflenir. **66.586 bayt APK**, **107.134 bayt AAB**, **INTERNET izni yok**.
- QA sertifikası yalnız cihaz testi içindir; nihai dağıtım imzası değildir.

## Özellikler (Aşama 1–4)

- Kalıcı `SQLiteOpenHelper` alarm kaydı (Android 7+ cihaz korumalı depolama ile Direct Boot uyumlu).
- `AlarmManager.setAlarmClock()` ve tek-sıradaki-alarm (`AlarmCoordinator`) mimarisi; benzersiz UUID `PendingIntent` koruması.
- DST-güvenli tek seferlik ve haftanın günlerine göre tekrarlanan alarmlar.
- `AlarmRingingService` (`mediaPlayback` ön plan servisi, `USAGE_ALARM`), otomatik yerleşik ses yedeği (`SynthesizedAlarmTone`), titreşim ve 30 saniyelik Yumuşak Uyandırma (`GentleWakeController`).
- Kilit ekranı tam ekran alarm arayüzü (`AlarmAlertActivity`), geri tuşu kilidi, erteleme (5–30 dk) ve 10 dk otomatik susturma + kaçırılan alarm bildirimi.
- Sistem zil sesi seçici (`ACTION_RINGTONE_PICKER`) + Direct Boot / yedek diyalog + canlı ses önizleme.
- Yeniden başlatma, `LOCKED_BOOT_COMPLETED`, uygulama güncellemesi, saat/saat dilimi ve tam alarm izni değişikliklerinde otomatik uzlaştırma.

## Yığılmış Taslak Pull Request'ler

1. [PR #1 — Aşama 1](https://github.com/cisey/alarm/pull/1) (`asama-1` → `main`)
2. [PR #2 — Aşama 2](https://github.com/cisey/alarm/pull/2) (`asama-2` → `asama-1`)
3. [PR #3 — Aşama 3](https://github.com/cisey/alarm/pull/3) (`asama-3` → `asama-2`)
4. [PR #4 — Aşama 4](https://github.com/cisey/alarm/pull/4) (`asama-4` → `asama-3`)

## Geliştirme

JDK 17+, Android SDK 37.0, Build Tools 36.0.0, Gradle Wrapper 9.6.0 (`distributionSha256Sum` doğrulamalı), AGP 9.5.3, yerleşik Kotlin KGP 2.5.0.

```sh
./gradlew :app:assembleRelease :app:bundleRelease :app:lintRelease :app:testDebugUnitTest :app:exportAuditDependencies
bash scripts/verify-build.sh
python3 scripts/audit-dependencies.py
```

- [Durum ve mimari](docs/STATUS.md)
- [Gerçek telefon QA listesi](docs/QA.md)
