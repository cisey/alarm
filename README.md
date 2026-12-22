# Alarm

Küçük, ücretsiz, reklamsız, çevrimdışı Android alarmı. Bu dal yalnızca Aşama 1 (bildirim ile test) içindir; gerçek uyandırma alarmı olarak kullanılmamalıdır.

## Kurulum

- [CI test paketleri](https://github.com/cisey/alarm/actions): Aşama 1 dalının başarılı çalıştırmasındaki `alarm-stage1-qa` artifact'ını indir, ZIP içindeki qa-output/alarm-stage1-qa.apk dosyasını aç. [Son doğrulanmış QA arşivi](https://github.com/cisey/alarm/actions/runs/51181970698/artifacts/17599197510). OSV derleme/test bağımlılığı bulguları nedeniyle CI kırmızı; yalnız cihaz testi, yayın değil.
- Android 6.0+ hedeflenir; gerçek cihaz doğrulaması bekleniyor.
- QA APK'sı minify + shrink açık release derlemesidir; yalnız test için Android debug sertifikasıyla imzalanır. CI imzası her çalıştırmada değişebilir; yeni APK kurulamazsa eski QA sürümünü kaldırıp tekrar kur. Nihai dağıtım imzası değildir.

## Geliştirme

JDK 17+, Android SDK 37.0, Build Tools 36.0.0, Gradle Wrapper 9.6.0, AGP 9.4.0 (yerleşik Kotlin). Android Studio'da depo kökünü aç.

```sh
./gradlew :app:assembleRelease :app:bundleRelease :app:lintRelease :app:testDebugUnitTest :app:exportAuditDependencies
python3 scripts/audit-dependencies.py
```

Çıktılar: `app/build/outputs/apk/release/` ve `app/build/outputs/bundle/release/`.

- [Durum ve mimari](docs/STATUS.md)
- [Cihaz QA adımları](docs/QA.md)
- Main dalıyla birleştirme, Aşama 2 ve genel dağıtım ürün yöneticisinin cihaz onayı beklenmeden yapılmaz.

[Taslak Aşama 1 PR](https://github.com/cisey/alarm/pull/1) — cihaz testi ve açık onay bekleniyor.
