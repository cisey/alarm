# Alarm

Son derece küçük boyutlu, ücretsiz, reklamsız ve çevrimdışı Android çalar saat uygulaması. Aşama 1–4 kodu tamamlandı; tüm PR'lar ürün yöneticisinin gerçek cihaz testleri ve açık onayı beklenene kadar **taslak (Draft)** kalır.

## Kurulum (Denetim sonrası QA paketi)

- Bu dalın **1.0.1-qa** adayını yalnız [Alarm QA Actions](https://github.com/cisey/alarm/actions/workflows/qa.yml) içindeki bu PR'a ait başarılı çalışmanın `alarm-qa` arşivinden alın. `build-report.txt` içindeki Git commit/tree ve APK SHA-256 adayla eşleşmeli.
- ZIP içindeki `alarm-qa.apk` yalnız cihaz testi içindir. Önceki QA APK'sı farklı CI imzasıyla kuruluysa mevcut alarm verilerini silmeden aynı imzayla yeniden derleme gerekir; kaldırma işlemi verileri siler.
- Android API 23–37 hedefi, APK/AAB <3.000.000 bayt, 8 izin beyaz listesi ve INTERNET olmaması korunur. Bu sürümün boyutu ve test sonuçları kendi CI raporundan alınır.
- Ara aşama paketleri bağımsız güncel QA adayı değildir. Yeni fiziksel cihaz testleri ve açık Cihan onayı olmadan hiçbir PR birleşmeyecek.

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
- [Denetim bulguları ve kabul koşulları](docs/AUDIT_FIXES.md)
