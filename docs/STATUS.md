# Durum — Aşama 1

## Kapsam
- Kotlin, klasik XML, View Binding; harici uygulama kütüphanesi yok.
- Android 6+ (minSdk 23), Android 17 (compile/target 37); AGP 9.4, Gradle 9.6. R8 ve kaynak temizleme etkin.
- Tek geçici QA alarmı, 10 saniye sonra AlarmManager.setAlarmClock ile bir kez tetiklenir. Her yeni test eski testi iptal eder.
- Benzersiz UUID içeren explicit, immutable PendingIntent; non-exported receiver. Aynı süreçte UI/receiver sıralanır; token iptal veya teslim anında geçersizleştirilir.
- Geçici token, hedef zaman ve sonuç SharedPreferences ile süreç ölümünde saklanır. Bu veri gerçek alarm veritabanı değildir (Aşama 3).
- Sonuçta planlanan ve tetiklenen saatler gösterilir. Bildirim gönderiminin sistem tarafından kabul edilmesi kullanıcıya gösterildiğinin garantisi değildir.
- Bildirim sesi ve titreşim bilerek kapalı; gerçek ses servisi, tam ekran, Gentle Wake Aşama 2.
- SCHEDULE_EXACT_ALARM (Android 12+) seçildi; izin reddi ve iptali test edilebilir. USE_EXACT_ALARM kullanılmadı.
- Android 13+ POST_NOTIFICATIONS; ayrıca bildirim kanalı ve uygulama genel izni kontrolü. İki izin yoksa yeni test planlanmaz.
- İzin geri alındığında Android planı iptal eder; UI bunu gözlemlediğinde testi geçersiz kılar. İznin tekrar verilmesi geçici testi otomatik kurmaz; tekrar manuel test gerekir. Kalıcı kayıtların yeniden planlanması Aşama 3.
- Test alarmı yeniden başlatma, zorla durdurma, saat değişikliği ve Direct Boot durumlarını henüz desteklemez. Süresi geçmiş kayıt doğrulanmadı olarak işaretlenir, sessizce yeniden planlanmaz.
- QA ID: com.cisey.alarm.qa. Nihai uygulama kimliği/imzası dağıtım öncesi kararlaştırılacak.
- Derleme, ölçüm ve izin kontrolü: CI özeti/artifact içindeki build-report.txt gerçek değerleri kaydeder.
- Gerçek cihaz testleri: bekleniyor. Aşama 2: kilitli.

## Kaynaklar ve kararlar
- [Android exact alarms](https://developer.android.com/develop/background-work/services/alarms): kullanıcı niyeti, setAlarmClock ve özel izin kontrolü.
- [Android 14 exact alarm defaults](https://developer.android.com/about/versions/14/changes/schedule-exact-alarms): yeni kurulumda izin reddi davranışı.
- [Notifications](https://developer.android.com/develop/ui/views/notifications/notification-permission): runtime izni.
- [Android 17 SDK](https://developer.android.com/about/versions/17/setup-sdk); [AGP 9.4](https://developer.android.com/build/releases/agp-9-4-0-release-notes).
- [AOSP DeskClock AlarmStateManager](https://android.googlesource.com/platform/packages/apps/DeskClock/+/refs/heads/main/src/com/android/deskclock/alarms/AlarmStateManager.kt): tetik durumu, PendingIntent kimliği, planlama/iptal ayrımı.
- [Fossify Clock AlarmController](https://github.com/FossifyOrg/Clock/blob/main/app/src/main/kotlin/org/fossify/clock/helpers/AlarmController.kt): alarm kimliğiyle merkezi planlama, iptal ve tekrar durum yönetimi. İki projeden kod veya varlık kopyalanmadı; yalnız mimari örüntüler incelendi.

## PR ve güvenlik protokolü
- Her aşama ayrı dal ve kendi taslak PR'ında. PR CI tetikler; aynı push ve PR için yinelenen workflow yok. Gerçek cihaz testi ve PM'nin açık onayı olmadan merge veya yayın yok.
- İlgili JVM birim testleri, lint, küçültülmüş APK/AAB, gerçek bayt boyutları, imza ve paket manifesti kontrol edilir.
- Ücretsiz OSV API, çözümlenmiş release/test ve Gradle buildscript Maven bağımlılıklarını (geçişliler dahil) kontrol eder. Bulgu veya tarama hatasında CI başarısız olur; rapor saklanır. Bu kontrol Android işletim sistemi ya da tüm kaynak kodu güvenliği için garanti değildir.
- CodeRabbit kurulmadı; bağımsız incelemeye uygun küçük, açıklanmış değişiklikler ve PR'lar kullanılır. Ücretli hizmet yok.
- Aşama 1 PR: https://github.com/cisey/alarm/pull/1
- İlk derleme: 51180527222, SDK aracı yok (Ubuntu 26); düzeltme ubuntu-24.04.
- İlk başarılı derleme: 51180642553, APK 34895 bayt, AAB 36533 bayt, lint/manifest/imza geçti; yalnız QA debug sertifikası. Sonraki derleme yeni QA protokolünü doğrulayacak.
- PR CI 51181610883 başarısız: AGP 9 varsayılan olarak sadece test edilen build type (debug) için JVM unit test task'ı oluşturuyor. Bu nedenle testReleaseUnitTest yerine testDebugUnitTest ve debugUnitTestRuntimeClasspath kullanılacak. İlk başarısızlık testlerin çalıştığı anlamına gelmiyor. Raporlardan en az 5 testin gerçekten çalıştığı ayrıca doğrulanacak.

## Son QA sonucu (23 Aralık 2026)
- Kaynak commit: `0fc14287e98877f458c406ac3e743bcfbf5c974d`; PR CI: https://github.com/cisey/alarm/actions/runs/51181970698
- Artifact: https://github.com/cisey/alarm/actions/runs/51181970698/artifacts/17599197510 (geçici QA paketi; 30 Aralık 2026 01:07 TSİ civarında sona erer).
- Android Lint, release APK, AAB, R8, paket manifesti ve imza kontrolleri geçti. 5 JVM testi çalıştı, 0 hata, 0 başarısız, 0 atlanan (XML raporu doğrulandı).
- APK: 35.064 bayt, SHA-256 `7783a3652955cdeceb68b7411363e26c8fb2d5d734370afd8964283ffca280e4`.
- AAB: 36.884 bayt, SHA-256 `84ba6bd1693a5fb605de0a91cbca42694a4f5146494d46974a4eae0759061eb3`.
- APK'da yalnız SCHEDULE_EXACT_ALARM ve POST_NOTIFICATIONS var; paket minSdk 23, target/compileSdk 37. APK imzası ayrıca indirilen paketten doğrulandı. Debug imzası ve jarsigner self-signed uyarıları: yalnız QA, üretim imzası değil.
- AAB bağımlılık metadata incelemesi: kotlin-stdlib 2.2.10, JetBrains annotations 13.0, AndroidX viewbinding 9.4.0, AndroidX annotation 1.0.0. Aşağıdaki 7 koordinat bu listede yer almıyor; derleme/test grafiği bulguları. Bu, kaynak veya cihaz güvenliği garantisi değildir.
- **CI BAŞARISIZ (OSV):** 118 koordinat tarandı, 7 koordinatta 8 bildirim. Aşağıdaki bulgular çözülmedi, gizlenmedi, yok sayılmadı.

| Bağımlılık | Güvenlik bildirimi |
|---|---|
| com.google.guava:guava:33.4.0-jre | GHSA-xxph-c9ww-hj94 |
| org.apache.commons:commons-lang3:3.16.0 | GHSA-j288-q9x7-2f5v |
| org.bitbucket.b_c:jose4j:0.9.5 | GHSA-3677-xxcr-wjqv |
| org.bouncycastle:bcpkix-jdk18on:1.80.2 | GHSA-wg6q-6289-32hp |
| org.bouncycastle:bcprov-jdk18on:1.80.2 | GHSA-9pwp-9qqc-pr26; GHSA-qp49-qgx5-5m26 |
| org.jdom:jdom2:2.0.6 | GHSA-2363-cqg2-863c |
| org.jetbrains.kotlin:kotlin-gradle-plugin:2.2.10 | GHSA-r937-wjx7-w2jp |

Önce desteklenen AGP/Kotlin yamaları ve transitive uyumluluğu araştırılmalı. Guava bildirimi JRE/Android varyant ayrımı içeriyor; yama sürümüne körlemesine geçilmeyecek. CI'da uzaktan build cache etkinleştirilmedi. Bulgular çözülmeden veya PM tarafından ayrı teknik risk değerlendirmesi onaylanmadan PR hazır olarak işaretlenmeyecek. QA APK sadece telefon işlev testine yöneliktir; genel dağıtım yok.
