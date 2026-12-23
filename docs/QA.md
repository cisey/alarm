# Aşama 1 — gerçek telefon QA

APK'yı indirip kur; gerekirse sadece indirdiğin dosyayı açan uygulama için geçici bilinmeyen kaynak izni ver. Bu sürüm sesli alarm değildir. Önceki QA APK'sı farklı CI imzasıyla kuruluysa kaldırıp yeni APK'yı kur.

| No | Senaryo | Beklenen | Sonuç |
|---|---|---|---|
| 1 | İlk açılış, tam alarm izni kapalıyken 10 saniye düğmesine dokun | Kurulmaz; izin uyarısı | Bekliyor |
| 2 | Tam alarm iznini aç, bildirim iznini reddet | Kurulmaz | Bekliyor |
| 3 | İki izni aç, 10 saniye düğmesine dokun, ekranda kal | Yaklaşık 10 sn sonra tek bildirim ve tetiklenme saati; iptal düğmesi pasif kalır | Bekliyor |
| 4 | Tekrar kur, hemen ekranı kilitle | Bildirim gelir; tekrar açınca sonuç görünür | Bekliyor |
| 5 | Tekrar kur, Home ile çık | Bildirim gelir | Bekliyor |
| 6 | Tekrar kur, son uygulamalar listesinden kaydır | Standart Android'de bildirim beklenir; üretici davranışını kaydet | Bekliyor |
| 7 | Kur, 3 sn içinde iptal et, 15 sn bekle | Bildirim gelmez; iptal durumu | Bekliyor |
| 8 | 3 sn arayla iki defa kur | İlk plan iptal, yalnız son dokunuştan yaklaşık 10 sn sonra bildirim | Bekliyor |
| 9 | Kur, tam alarm iznini sistem ayarından kapatıp tekrar aç, uygulamaya dön | Eski test `"lost"` (geçersiz) olarak görünür; yeniden manuel kur | Bekliyor |
| 10 | Bildirim kanalını kapat, tekrar kurmayı dene | Kurulmaz; izin uyarısı | Bekliyor |
| 11 | Android 13+ cihazda bildirim izni penceresini Geri ile kapat, düğmeye tekrar bas | Ayarlara atlamadan izin penceresi tekrar açılır | Bekliyor |
| 12 | Uygulama açıkken gelen bildirime dokun, Geri'ye bas | Çift `MainActivity` açılmadan mevcut ekrana dönülür | Bekliyor |

Her denemede cihaz markası/modeli, Android sürümü, planlanan/tetiklenen saat ve bildirim görünüp görünmediğini kaydet. 10 sn testi derin Doze'u ispatlamaz; özel Doze ve reboot testleri sonraki aşamalarda yapılacak. Zorla durdurma normal uygulamadan çıkışla aynı değildir. Android 6–12 cihazlarda uygulanamayan izin adımlarını N/A olarak işaretle. (Android 6.0 cihaz varsa bildirimleri uygulama ayarlarından kapatıp durumun `Kapalı` göründüğünü ayrıca doğrula.)

## Kabul
- Açık ekran, ekran kapalı, Home ve iptal başarılı olmalı.
- Reddedilen izinle yanlış başarı mesajı çıkmamalı.
- Tekrardan planlama eski bildirimi tetiklememeli.
- Tetiklenmiş alarmın sonucu iptal düğmesiyle ezilememeli.
- APK/AAB ayrı ayrı 3.000.000 bayttan küçük ve imzalı olmalı; APK ve AAB izin beyaz listesinde yalnız `SCHEDULE_EXACT_ALARM` ve `POST_NOTIFICATIONS` olmalı.
- PM onayı alınmadan Aşama 2 veya `main` ile birleştirme yok.

## CI kanıtı — 23 Aralık 2026 (`ac9df93`)
- PR CI: https://github.com/cisey/alarm/actions/runs/51424259264 (**Başarılı / Yeşil**, 1 dk 49 sn)
- 21 JVM birim testi: **21 geçti**, `0` atlanan, `0` hata, `0` başarısız (`TestTriggerPolicyTest`: 5, `TestAlarmEngineTest`: 16).
- Android Lint: **0 hata, 0 uyarı** (`warningsAsErrors = true`).
- Release, imza ve kesin 2-izin beyaz listesi (APK + AAB) başarılı; APK **24.870 bayt**, AAB **31.635 bayt**.
- OSV: **117** koordinat (`RUNTIME: 4`, `TEST: 6`, `BUILDSCRIPT: 112`) — **0 bulgu**.
- [Doğrulanmış test arşivi](https://github.com/cisey/alarm/actions/runs/51424259264/artifacts/17701506305) — ZIP içinde `alarm-stage1-qa.apk`.

## Önceki PM cihaz testi — 23 Aralık 2026 (`0fc1428` APK ile ara sonuç)

| Senaryo (8 maddelik kısa liste) | PM bildirimi |
|---|---|
| APK kurulumu ve açılış | Başarılı (`0fc1428`) |
| Tam alarm izni kapalıyken kurma | Bekliyor |
| İki iznin açılması | Başarılı (`0fc1428`) |
| Ekran açıkken 10 saniyelik alarm | Başarılı (`0fc1428`) |
| Kilit ekranında alarm | Başarılı (`0fc1428`) |
| Uygulamadan çıktıktan sonra alarm | Başarılı (`0fc1428`, çıkış yöntemi belirtilmedi) |
| Süresi dolmadan iptal | Başarılı (`0fc1428`) |
| Arka arkaya iki kurulumda yalnız sonuncusunun tetiklenmesi | Bekliyor |

Not: Yukarıdaki 6/8 sonuç `0fc1428` paketine aittir. Güncellenen yeşil CI QA APK'sı (`ac9df93` / yeni düzeltme paketi) ile kalan 2 senaryo ve yeni davranışların (`pending`-only iptal, kapat-aç izin değişikliği, `singleTop`) gerçek cihazda doğrulanması beklenmektedir. Birleştirme, yayın ve Aşama 2 için PM onayı henüz yoktur.
