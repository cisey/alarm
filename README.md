# Alarm

Küçük, ücretsiz, reklamsız, çevrimdışı Android alarmı. Bu dal yalnızca Aşama 1 (bildirim ile test) içindir; gerçek uyandırma alarmı olarak kullanılmamalıdır.

## Kurulum

- [CI test paketleri](https://github.com/cisey/alarm/actions): Aşama 1 dalının başarılı çalıştırmasındaki `alarm-stage1-qa` artifact'ını indir, ZIP içindeki `alarm-stage1-qa.apk` dosyasını aç. [Doğrulanmış yeşil QA arşivi](https://github.com/cisey/alarm/actions/runs/51424259264/artifacts/17701506305) (`alarm-stage1-qa`, `ac9df93`; raporlar: `alarm-stage1-reports` #17700542684).
- Android 6.0+ (API 23–37) hedeflenir; kalan gerçek cihaz doğrulamaları bekleniyor.
- QA APK'sı minify + shrink açık release derlemesidir; yalnız test için Android debug sertifikasıyla imzalanır. CI imzası her çalıştırmada değişebilir; yeni APK kurulamazsa eski QA sürümünü kaldırıp tekrar kur. Nihai dağıtım imzası değildir.

## Geliştirme

JDK 17+, Android SDK 37.0, Build Tools 36.0.0, Gradle Wrapper 9.6.0 (`distributionSha256Sum` doğrulamalı), AGP 9.5.3, yerleşik Kotlin KGP 2.5.0. Android Studio'da depo kökünü aç.

```sh
./gradlew :app:assembleRelease :app:bundleRelease :app:lintRelease :app:testDebugUnitTest :app:exportAuditDependencies
python3 scripts/audit-dependencies.py
```

Çıktılar: `app/build/outputs/apk/release/` ve `app/build/outputs/bundle/release/`.

- [Durum ve mimari](docs/STATUS.md)
- [Cihaz QA adımları](docs/QA.md)
- Main dalıyla birleştirme, Aşama 2 ve genel dağıtım ürün yöneticisinin cihaz onayı beklenmeden yapılmaz.

[Taslak Aşama 1 PR](https://github.com/cisey/alarm/pull/1) — cihaz testi ve açık onay bekleniyor.
