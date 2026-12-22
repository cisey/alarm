# Aşama 1 — gerçek telefon QA

APK'yı indirip kur; gerekirse sadece indirdiğin dosyayı açan uygulama için geçici bilinmeyen kaynak izni ver. Bu sürüm sesli alarm değildir.

| No | Senaryo | Beklenen | Sonuç |
|---|---|---|---|
| 1 | İlk açılış, tam alarm izni kapalıyken 10 saniye düğmesine dokun | Kurulmaz; izin uyarısı | Bekliyor |
| 2 | Tam alarm iznini aç, bildirim iznini reddet | Kurulmaz | Bekliyor |
| 3 | İki izni aç, 10 saniye düğmesine dokun, ekranda kal | Yaklaşık 10 sn sonra tek bildirim ve tetiklenme saati | Bekliyor |
| 4 | Tekrar kur, hemen ekranı kilitle | Bildirim gelir; tekrar açınca sonuç görünür | Bekliyor |
| 5 | Tekrar kur, Home ile çık | Bildirim gelir | Bekliyor |
| 6 | Tekrar kur, son uygulamalar listesinden kaydır | Standart Android'de bildirim beklenir; üretici davranışını kaydet | Bekliyor |
| 7 | Kur, 3 sn içinde iptal et, 15 sn bekle | Bildirim gelmez; iptal durumu | Bekliyor |
| 8 | 3 sn arayla iki defa kur | İlk plan iptal, yalnız son dokunuştan yaklaşık 10 sn sonra bildirim | Bekliyor |
| 9 | Tam alarm iznini sistem ayarından kaldır, tekrar aç | Önceki planın çalışacağına dair garanti yok; yeniden manuel kur | Bekliyor |
| 10 | Bildirim kanalını kapat, tekrar kurmayı dene | Kurulmaz; izin uyarısı | Bekliyor |

Her denemede cihaz markası/modeli, Android sürümü, planlanan/tetiklenen saat ve bildirim görünüp görünmediğini kaydet. 10 sn testi derin Doze'u ispatlamaz; özel Doze ve reboot testleri sonraki aşamalarda yapılacak. Zorla durdurma normal uygulamadan çıkışla aynı değildir. Android 6–12 cihazlarda uygulanamayan izin adımlarını N/A olarak işaretle.

## Kabul
- Açık ekran, ekran kapalı, Home ve iptal başarılı olmalı.
- Reddedilen izinle yanlış başarı mesajı çıkmamalı.
- Tekrardan planlama eski bildirimi tetiklememeli.
- APK/AAB ayrı ayrı 3.000.000 bayttan küçük ve imzalı olmalı; birleştirilmiş APK manifestinde INTERNET olmamalı.
- PM onayı alınmadan Aşama 2 veya main ile birleştirme yok.

## CI kanıtı — 23 Aralık 2026
- 5 JVM birim testi: 5 geçti, 0 hata, 0 atlanan. Yalnız token kimliği ve tekrar/iptal koruması; gerçek AlarmManager işleyişi cihazda test edilmeli.
- Release ve Lint başarılı; APK 35.064, AAB 36.884 bayt; iki imza/manifest kontrolü geçti.
- OSV: 118 bağımlılık, 8 bulgu (bkz. STATUS.md). CI genel sonucu başarısız; PR taslak kalır.
- [Test arşivi](https://github.com/cisey/alarm/actions/runs/51181970698/artifacts/17599197510) — ZIP içinde qa-output/alarm-stage1-qa.apk.
- Fiziksel telefon testleri: PM, 8 kısa senaryonun 6'sını başarılı olarak bildirdi; 2'si henüz doğrulanmadı. Genel kullanım veya Aşama 2 için onay yok.

## PM cihaz testi — 23 Aralık 2026 (ara sonuç)

| Senaryo (8 maddelik kısa liste) | PM bildirimi |
|---|---|
| APK kurulumu ve açılış | Başarılı |
| Tam alarm izni kapalıyken kurma | Bekliyor |
| İki iznin açılması | Başarılı |
| Ekran açıkken 10 saniyelik alarm | Başarılı |
| Kilit ekranında alarm | Başarılı |
| Uygulamadan çıktıktan sonra alarm | Başarılı (çıkış yöntemi belirtilmedi) |
| Süresi dolmadan iptal | Başarılı |
| Arka arkaya iki kurulumda yalnız sonuncusunun tetiklenmesi | Bekliyor |

PM ekran görüntüsü: tam alarm izni ve bildirim izni açık; test alarmı iptal edildi, iptal düğmesi pasif. Sonuçlar PM beyanıdır; ayrı ayrıntılı senaryolardaki Home/son uygulamalar ve bildirim reddi davranışları ayrıca doğrulanmış sayılmaz. Cihaz modeli ve Android sürümü henüz PM tarafından belirtilmedi. Birleştirme, yayın ve Aşama 2 için onay yok.
