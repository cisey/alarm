# Durum — Aşama 1

## Kapsam
- Kotlin, klasik XML, View Binding; harici uygulama kütüphanesi yok.
- Android 6+ (minSdk 23), Android 17 (compile/target 37); AGP 9.5.3, yerleşik Kotlin KGP 2.5.0, Gradle 9.6.0 (`distributionSha256Sum` doğrulamalı). R8 ve kaynak temizleme etkin; Lint `warningsAsErrors = true` (sürüm bildirimi kontrolleri hariç).
- Tek geçici QA alarmı, 10 saniye sonra `AlarmManager.setAlarmClock` ile bir kez tetiklenir. Her yeni test eski testi tek atomik `SharedPreferences.commit()` ile değiştirip önceki planı iptal eder; `SecurityException` ve `IllegalStateException` güvenli `"error"` durumuna düşürülür.
- Alarm durum makinesi (`TestAlarmEngine`) Android çerçeve sınıflarından ayrıştırılmış saf Kotlin yapısındadır; JVM birim testleriyle tüm geçişleri doğrulanır.
- Benzersiz UUID içeren explicit, immutable `PendingIntent`; non-exported `TestAlarmReceiver`. `MainActivity` `singleTop` başlatma modunda çalışır ve `showIntent` çift aktivite yığını oluşturmaz.
- `cancelButton` yalnızca `state == "pending"` iken etkindir; tetiklenmiş (`fired` / `blocked`) sonuçlar sonradan `cancelled` olarak ezilmez.
- Geçici token, hedef zaman ve sonuç `SharedPreferences` ile süreç ölümünde saklanır. Bu veri gerçek alarm veritabanı değildir (Aşama 3).
- Bildirim sesi ve titreşim bilerek kapalı; gerçek ses servisi, tam ekran, Gentle Wake Aşama 2.
- `SCHEDULE_EXACT_ALARM` (Android 12+) seçildi; izin reddi ve iptali test edilebilir. `USE_EXACT_ALARM` kullanılmadı.
- Android 13+ `POST_NOTIFICATIONS` (`"asked"` bayrağı yalnızca kullanıcı izin diyaloğuna yanıt verdiğinde kaydedilir); Android 7–12 `areNotificationsEnabled()`; Android 6.0 (API 23) `AppOpsManager` üzerinden gerçek bildirim engeli kontrolü; Android 8+ kanal önemi kontrolü. `EXTRA_CHANNEL_ID` yalnız kanal ayarları intent'ine eklenir.
- `ExactAlarmPermissionReceiver`, `ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` yayınında eski `"pending"` test kaydını `"lost"` durumuna çekerek kapat-aç sonrasında yanlış bekleme durumunu önler.
- Paket sertleştirmesi: `vcsInfo.include = false`, `dependenciesInfo.includeInApk = false` (`includeInBundle = true`), `META-INF/*.version` ve `kotlin/**` dışlamaları, `android:allowBackup="false"`, `android:fullBackupContent="false"` ve Android 12+ `android:dataExtractionRules`.
- Test alarmı yeniden başlatma, zorla durdurma, saat değişikliği ve Direct Boot durumlarını henüz desteklemez. Süresi geçmiş kayıt doğrulanmadı olarak işaretlenir, sessizce yeniden planlanmaz.
- QA ID: `com.cisey.alarm.qa`. Nihai uygulama kimliği/imzası dağıtım öncesi kararlaştırılacak.
- Gerçek cihaz testleri: kalan senaryolar bekleniyor. Aşama 2: kilitli.

## Kaynaklar ve kararlar
- [Android exact alarms](https://developer.android.com/develop/background-work/services/alarms): kullanıcı niyeti, `setAlarmClock` ve özel izin kontrolü.
- [Android 14 exact alarm defaults](https://developer.android.com/about/versions/14/changes/schedule-exact-alarms): yeni kurulumda izin reddi davranışı.
- [Notifications](https://developer.android.com/develop/ui/views/notifications/notification-permission): runtime izni.
- [Migrate to built-in Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin): AGP 9 `buildscript` KGP sürüm sabitleme yöntemi.
- [Android 17 SDK](https://developer.android.com/about/versions/17/setup-sdk); [AGP 9.5](https://developer.android.com/build/releases/agp-9-5-0-release-notes).
- [AOSP DeskClock AlarmStateManager](https://android.googlesource.com/platform/packages/apps/DeskClock/+/refs/heads/main/src/com/android/deskclock/alarms/AlarmStateManager.kt): tetik durumu, PendingIntent kimliği, planlama/iptal ayrımı.
- [Fossify Clock AlarmController](https://github.com/FossifyOrg/Clock/blob/main/app/src/main/kotlin/org/fossify/clock/helpers/AlarmController.kt): alarm kimliğiyle merkezi planlama, iptal ve tekrar durum yönetimi. İki projeden kod veya varlık kopyalanmadı; yalnız mimari örüntüler incelendi.

## PR ve güvenlik protokolü
- Her aşama ayrı dal ve kendi taslak PR'ında. Commit mesajlarında `[skip ci]` kullanılmaz. `main` dalı GitHub Ruleset (`Protect main`, ID `30359232`) ile korunur: silme, force-push ve doğrudan push kapalı; PR birleştirmesi için `qa` kontrolü zorunludur.
- Workflow (`Alarm Stage 1 QA`) hem `main` push hem PR olaylarında çalışır; tüm GitHub Action'ları tam commit SHA'larıyla sabitlenmiştir.
- Başarısız CI çalıştırmalarında kurulumluk APK/AAB yüklenmez: teşhis raporları `alarm-stage1-reports` (`if: always()`), doğrulanmış QA paketi ise `alarm-stage1-qa` (`if: success()`) olarak ayrılmıştır.
- `scripts/verify-build.sh`, kara liste yerine kesin 2-izin beyaz listesi (`SCHEDULE_EXACT_ALARM`, `POST_NOTIFICATIONS`) uygular ve hem APK hem AAB manifestini doğrular.
- JUnit XML doğrulaması `failures == 0`, `errors == 0`, `skipped == 0` ve en az 21 çalıştırılmış test şartı arar.
- Ücretsiz OSV API, çözümlenmiş `RUNTIME`, `TEST` ve `BUILDSCRIPT` Maven koordinatlarını kapsam etiketiyle kontrol eder; herhangi bir bulgu veya tarama hatasında CI başarısız olur.
- Bağımsız denetim bulgularının (YÜKSEK-1..2, ORTA-1..5, DÜŞÜK-1..5) tamamı `ac9df93` ile giderildi.
- Aşama 1 PR: https://github.com/cisey/alarm/pull/1 (Taslak)

## Geçmiş CI kayıtları
- İlk derleme: `51180527222` (SDK aracı yok — Ubuntu 26); düzeltme `ubuntu-24.04`.
- İlk başarılı derleme: `51180642553` (APK 34.895 B, AAB 36.533 B).
- `51181610883`: AGP 9 `testReleaseUnitTest` yerine `testDebugUnitTest` düzeltmesi.
- `51181970698` (`0fc1428`): APK 35.064 B, AAB 36.884 B, 5/5 JVM testi, 10 Lint uyarısı; OSV 118 koordinatta 8 `BUILDSCRIPT` bulgusu nedeniyle kırmızı.

## Son doğrulanmış yeşil QA sonucu (23 Aralık 2026)
- Kaynak commit: `ac9df93fdf502f696a25f84d126f3544b9658a5b`; PR CI: https://github.com/cisey/alarm/actions/runs/51424259264 (**Başarılı / Yeşil**, 1 dk 49 sn)
- Doğrulanmış QA paketi: https://github.com/cisey/alarm/actions/runs/51424259264/artifacts/17701506305 (`alarm-stage1-qa`, 30 Aralık 2026 22:56 TSİ'ye kadar geçerli)
- Teşhis raporları: `alarm-stage1-reports` (ID `17700542684`)
- JVM birim testleri: **21/21 çalıştı**, `0` atlanan, `0` hata, `0` başarısız (`TestTriggerPolicyTest`: 5, `TestAlarmEngineTest`: 16).
- Android Lint: **0 hata, 0 uyarı** (`warningsAsErrors = true`).
- APK: **24.870 bayt**, SHA-256 `14c6e13218d434c0ee7381c86dbfb67a4466c0e40cdb12a71a51131d8fcbc7fa`.
- AAB: **31.635 bayt**, SHA-256 `f5bb7c5fcebd5ec142e5675df92f11023ebff6c941c195880a554a4ade2d9b75`.
- Paket içeriği: `META-INF/version-control-info.textproto`, `META-INF/*.version` ve `kotlin/**` dışlandı; APK ve AAB izin beyaz listesi doğrulandı (yalnız `SCHEDULE_EXACT_ALARM` ve `POST_NOTIFICATIONS`). Debug sertifikası: yalnız QA, üretim imzası değildir.
- **OSV güvenlik taraması (BAŞARILI):** **117** benzersiz Maven koordinatı tarandı (`RUNTIME: 4`, `TEST: 6`, `BUILDSCRIPT: 112`) — **0 bulgu**.
  - `RUNTIME` (4): `androidx.annotation:annotation:1.0.0`, `androidx.databinding:viewbinding:9.5.3`, `org.jetbrains.kotlin:kotlin-stdlib:2.5.0`, `org.jetbrains:annotations:13.0`.
  - `TEST` (+2): `junit:junit:4.13.2`, `org.hamcrest:hamcrest-core:1.3`.
  - `BUILDSCRIPT` (112): AGP `9.5.3` + `kotlin-gradle-plugin:2.5.0` ve sabitlenmiş `guava:33.7.2-jre`, `commons-lang3:3.18.0`, `jose4j:0.9.6`, `bcpkix/bcprov/bcutil-jdk18on:1.85`, `jdom2:2.0.6.1`.

Bu belge güncellemesi de `[skip ci]` olmadan CI çalıştırır; en güncel çalıştırma için GitHub Actions ve PR #1 kontrollerine bakın.
