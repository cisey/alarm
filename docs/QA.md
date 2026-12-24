# Nihai Gerçek Telefon QA Listesi (Sürüm `1.0.0-qa`)

[Doğrulanmış yeşil final QA arşivi](https://github.com/cisey/alarm/actions/runs/51537643708/artifacts/17748201441) içindeki `alarm-qa.apk` dosyasını kur. Eski QA sürümü farklı CI imzasıyla kuruluysa kaldırıp yeniden kur.

| No | Senaryo | Beklenen | Sonuç |
|---|---|---|---|
| 1 | İlk açılış ve izin kartı | Eksik izinler (tam alarm, bildirim, Android 14+ tam ekran) uyarı kartında görünür; izinler açılınca uyarı kartı kaybolur | Bekliyor |
| 2 | Alarm sesi sıfırken ana ekran | Sarı alarm sesi sıfır uyarısı görünür | Bekliyor |
| 3 | `+ Yeni alarm` ile 1 dk sonraya alarm kurma | `AlarmEditActivity` açılır, saat varsayılan `+1 dk` gelir; kaydedince geri sayım Toast'ı ve ana listede kart görünür | Bekliyor |
| 4 | Kilitli ekranda alarm tetiklenmesi | Ekran uyanır, `AlarmAlertActivity` kilit ekranında açılır, ses ve titreşim başlar; Geri tuşu alarmı kapatmaz | Bekliyor |
| 5 | Yumuşak uyandırma (Gentle Wake) | Ses kısık başlayıp 30 sn içinde kademeli yükselir | Bekliyor |
| 6 | Erteleme (kilit ekranı + bildirim) | `Ertele` düğmesi sesi durdurur, kartta `Ertelendi • HH:mm` görünür ve seçilen süre sonunda tekrar çalar | Bekliyor |
| 7 | Tekrarlanan alarm (Pzt–Cum vb.) | Gün çipleri seçilir; alarm kapatıldığında silinmez/kapanmaz, sonraki uygun güne ilerler | Bekliyor |
| 8 | Zil sesi seçici ve önizleme | `Ses seç` sistem seçicisini açar; `Sesi önizle` sesi çalar ve `Önizlemeyi durdur` / ekrandan çıkışta durur | Bekliyor |
| 9 | Sessiz + titreşim kapalı uyarısı | Kaydet'te kullanıcıya uyarı Toast'ı gösterilir | Bekliyor |
| 10 | Home / Son Uygulamalar sonrası alarm | Standart Android'de alarm zamanında çalar (üretici pil kısıtı davranışını not et) | Bekliyor |
| 11 | Düzenleme, aç/kapa ve silme | Mevcut alarm kartına dokunup etiket/saat değişebilir; Switch açıp kapatır; `Alarmı sil` (şeffaf kırmızı düğme) kaydı siler (çalıyorsa susturur) | Bekliyor |
| 12 | Yeniden başlatma ve Direct Boot | Alarm kurulu iken telefonu yeniden başlat; kilit açılmadan veya açıldıktan sonra alarm korunur; 2 dk'dan eski kapalı kalınan alarm için kaçırılan bildirimi gelir | Bekliyor |
| 13 | Saat dilimi / saat değişikliği | Sistem saati değişince aktif tekrarlanan alarmların sıradaki tetiklenmesi yeniden hesaplanır | Bekliyor |
| 14 | 10 dakika otomatik susturma | Yanıt verilmeyen alarm 10 dk sonra susar, sessize alındı bildirimi bırakır ve aktif çalma durumunu temizler | Bekliyor |
| 15 | Tam alarm izni kapat-aç | İzin kapalıyken alarm kaydedildiğinde uyarı Toast'ı ve ana ekranda `Tam alarm izni bekleniyor (HH:mm)` görünür; kayıt SQLite'ta silinmez ve izin verilince otomatik yeniden planlanır | Bekliyor |
| 16 | Arka arkaya / aynı dakika iki alarm | Aynı dakikaya iki farklı etiketli alarm (örn. `A` ve `B`) kurulduğunda birlikte tetiklenir ve `A • B` başlığıyla çalar | Bekliyor |
| 17 | Ekran döndürme (düzenleme ekranı) | Yeni/mevcut alarm düzenlenirken etiket, gün seçimi, ses ve anahtar değişiklikleri ekran döndürülünce kaybolmaz | Bekliyor |
| 18 | TalkBack ve dokunma hedefleri | Tüm düğme/Switch/gün çiplerinde en az 48dp dokunma alanı (kartın tüm sol/üst/alt alanı dahil) ve anlaşılır sesli etiket okunur | Bekliyor |

Her denemede cihaz markası/modeli, Android sürümü ve gözlenen sonucu kaydet. Android 6–13 cihazlarda uygulanamayan izin adımlarını N/A olarak işaretle.

## CI Kanıtı — 24 Aralık 2026 (`ae5b5fe`)
- PR CI: https://github.com/cisey/alarm/actions/runs/51537643708 (**Başarılı / Yeşil**)
- 54/54 JVM birim testi (`0` atlanan, `0` hata, `0` başarısız); Android Lint **0 hata, 0 uyarı**.
- APK **68.519 bayt**, AAB **110.891 bayt**, 8 izinli APK/AAB beyaz listesi geçti (`INTERNET` yok).
- OSV: **117** koordinat (`RUNTIME: 4`, `TEST: 6`, `BUILDSCRIPT: 112`) — **0 bulgu**.

## Önceki Ara Test Kaydı (`0fc1428` Aşama 1 APK)
- PM, eski bildirim-yalnız Aşama 1 APK'sı ile 8 kısa senaryonun 6'sını başarılı olarak bildirmişti. Nihai `1.0.0-qa` paketiyle yukarıdaki kapsamlı liste doğrulandıktan sonra PR #1–#4 sırayla birleştirilebilir.
