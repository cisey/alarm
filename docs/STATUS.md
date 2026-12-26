# Durum – 1.0.1-qa denetim adayı

[Denetim düzeltmeleri](AUDIT_FIXES.md) yeni adayın durumudur. Aşağıdaki aşama 1–4 CI ölçüleri tarihsel 1.0.0-qa sürümüne aittir; yeni adayın kendi CI paket raporu geçerlidir.

# Durum — Aşama 1–4 Tamamlandı (Cihaz QA ve Onay Bekleniyor)

## Teknik Kırmızı Çizgi Kontrolü
- **Mimari:** Kotlin, klasik XML ve View Binding. Compose, Room, AppCompat, AndroidX Core, RecyclerView, Coroutines, `desugar_jdk_libs`, Robolectric veya Mockito **yok**.
- **Bağımlılıklar (`RUNTIME: 4`):** `androidx.annotation:annotation:1.0.0`, `androidx.databinding:viewbinding:9.5.3`, `org.jetbrains.kotlin:kotlin-stdlib:2.5.0`, `org.jetbrains:annotations:13.0`.
- **Test bağımlılıkları (`TEST: +2`):** `junit:junit:4.13.2`, `org.hamcrest:hamcrest-core:1.3`.
- **Derleme araçları (`BUILDSCRIPT: 112`):** Gradle Wrapper `9.6.0` (`distributionSha256Sum` doğrulamalı), AGP `9.5.3`, yerleşik Kotlin KGP `2.5.0` ve sabitlenmiş geçişli bağımlılıklar (`guava:33.7.2-jre`, `commons-lang3:3.18.0`, `jose4j:0.9.6`, `bcpkix/bcprov/bcutil-jdk18on:1.85`, `jdom2:2.0.6.1`).
- **SDK / Küçültme:** `minSdk = 23` (Android 6.0), `compileSdk = 37`, `targetSdk = 37` (Android 17). R8 `isMinifyEnabled = true`, `isShrinkResources = true`, Lint `warningsAsErrors = true`.
- **Boyut:** APK **68.519 bayt** (~67 KB), AAB **110.891 bayt** (~108 KB) — 3.000.000 bayt sınırının onlarca kat altında.
- **Gizlilik / Ağ:** `INTERNET` izni **yok**; reklam, analitik, sunucu, üyelik veya ücretli servis **yok**. `vcsInfo.include = false`, `dependenciesInfo.includeInApk = false`, `allowBackup="false"`, `fullBackupContent="false"`, `dataExtractionRules` tüm alanları dışlar.
- **İzin Beyaz Listesi (APK + AAB):** `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`, `SCHEDULE_EXACT_ALARM`, `USE_FULL_SCREEN_INTENT`, `VIBRATE`, `WAKE_LOCK`.

## Aşama Özeti ve Yığılmış Taslak PR'lar

| Aşama | Dal / PR | Kapsam | CI Sonucu |
|---|---|---|---|
| 1 | `asama-1` / [PR #1](https://github.com/cisey/alarm/pull/1) | Altyapı, OSV/CI sertleştirmesi, `Protect main` ruleset (`30359232`), API 23 `AppOpsManager` kontrolü, 21 test | Yeşil (`51424806283`) |
| 2 | `asama-2` / [PR #2](https://github.com/cisey/alarm/pull/2) | `AlarmRingingService` (`mediaPlayback`), `AlarmKlaxon`, `SynthesizedAlarmTone`, `AlarmWakeLock`, `GentleWakeController`, `AlarmAlertActivity`, 27 test | Yeşil (`51428897717`) |
| 3 | `asama-3` / [PR #3](https://github.com/cisey/alarm/pull/3) | `SQLiteOpenHelper` (device-protected storage), `AlarmTimeCalculator` (DST-güvenli), `AlarmCoordinator` (tek sıradaki alarm), `AlarmReceiver`, `AlarmInitReceiver`, erteleme, Direct Boot, 43 test | Yeşil (`51430064510`) |
| 4 | `asama-4` / [PR #4](https://github.com/cisey/alarm/pull/4) | Koyu OLED tema, vektör simge, `NextAlarmFormatter`, `AlarmListAdapter`, `MainActivity`, `AlarmEditActivity`, ses seçici/önizleme, QA öncesi sertleştirme (tekil DB, süreç içi kilit, durum koruma, izin kapalı uyarısı, eşzamanlı etiket birleştirme), 54 test | Yeşil (`51537643708`) |

`main` dalı `a82fd90` commit'inde korunmuştur; hiçbir PR birleştirilmemiştir ve tamamı Draft durumundadır.

## Nihai Doğrulanmış Yeşil CI Sonucu (`ae5b5fe`, 24 Aralık 2026)
- **PR CI:** https://github.com/cisey/alarm/actions/runs/51537643708 (**Başarılı / Yeşil**, 2 dk 30 sn)
- **Doğrulanmış QA paketi:** https://github.com/cisey/alarm/actions/runs/51537643708/artifacts/17748201441 (`alarm-qa`, 31 Aralık 2026 10:40 TSİ'ye kadar geçerli)
- **Teşhis raporları:** `alarm-qa-reports` (ID `17746859534`)
- **APK:** **68.519 bayt**, SHA-256 `790ee0b295e8a1c849fa9843b6d7a32180cc9300e497f9dd1571ff59a9a59b7d`
- **AAB:** **110.891 bayt**, SHA-256 `f4c5210af957203903ef86120d5fd41dcd57960783caf79acd26479387153568`
- **JVM birim testleri:** **54/54 çalıştı**, `0` atlanan, `0` hata, `0` başarısız (`TestTriggerPolicyTest`: 5, `GentleWakeControllerTest`: 6, `AlarmTimeCalculatorTest`: 12, `AlarmCoordinatorTest`: 22, `NextAlarmFormatterTest`: 9).
- **Android Lint:** **0 hata, 0 uyarı** (`warningsAsErrors = true`).
- **OSV güvenlik taraması:** **117** benzersiz koordinat (`RUNTIME: 4`, `TEST: 6`, `BUILDSCRIPT: 112`) — **0 bulgu**.
- **QA Öncesi Sertleştirme (`ae5b5fe`):**
  - `AlarmDatabaseHelper.getInstance(...)` ile tekil bağlantı havuzu ve `AlarmSystem.COORDINATOR_LOCK` ile süreç içi koordinatör kilidi.
  - Tam alarm izni kapalıyken `MainActivity` üzerinde `Tam alarm izni bekleniyor (HH:mm)` uyarısı ve `AlarmEditActivity` kaydında dürüst Toast mesajı.
  - `AlarmEditActivity` için `onSaveInstanceState` / `savedInstanceState` geri yüklemesi (ekran döndürme ve düşük RAM koruması).
  - 10 dk otomatik susturma ve bilinmeyen servis aksiyonunda `ringingAlarmId` sıfırlama, `startRinging` içinde `SecurityException` koruması, `AlarmAlertActivity.onNewIntent(...)`, çalan alarmı düzenleyip kaydettiğinde durdurma ve eşzamanlı alarmlarda etiket birleştirme (`"A • B"`).
  - `deleteAlarmButton` için `borderlessButtonStyle` kontrast iyileştirmesi ve `item_alarm.xml` kartında genişletilmiş dokunma alanı.
- **Not (Android 15–17 uyumu):** `AlarmRingingService`, ses çalmaya başlamadan önce `startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)` çağırır ve `USAGE_ALARM` kullanır. `AlarmInitReceiver` (`BOOT_COMPLETED`) doğrudan `mediaPlayback` FGS başlatmak yerine 2 dk içindeki alarmları `AlarmManager` ile 1 sn sonraya planlar.
- **Not (Nihai dağıtım öncesi):** QA paketi `com.cisey.alarm.qa` kimliği ve debug sertifikasıyla imzalanmıştır; mağaza/genel dağıtım öncesi nihai `applicationId` ve release imza anahtarı tanımlanacaktır. Ayrıca yalnızca çalar saat uygulaması olarak yayınlanacaksa Android 13+ için `USE_EXACT_ALARM` geçişi ürün kararı olarak değerlendirilebilir.

Bu belge güncellemesi de `[skip ci]` olmadan CI çalıştırır; en güncel çalıştırma için GitHub Actions ve PR #4 kontrollerine bakın.
