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
