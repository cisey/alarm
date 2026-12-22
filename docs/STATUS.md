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
