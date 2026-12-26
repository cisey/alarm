# Alarm – denetim sonrası düzeltmeler (1.0.1-qa)

Taban: `asama-4` / `61b798bb09c9dfa2693c54b01feb29d75683a833`. Önceki dört taslak ve main değişmeden, ayrı aday. Yayın/onay yok.

| Bulgu | Uygulanan çözüm | Kalan doğrulama |
|---|---|---|
| B01 P1 | Eşzamanlı/ardışık oturumda tüm kimlikler; ilk sesli ton tercih edilir, titreşim birleşir, herhangi bir sesli kayıt hızlı başlama istiyorsa Gentle Wake kapatılır. Her üye kendi erteleme süresini kullanır. | İki ekleme sırası, farklı zil/titreşim, tekrarlı alarm, gerçek cihaz ses testi. |
| B02 P1 | Sağlıklı aynı erken plan yeniden kurulmaz; yeni benzersiz token önceden kaydedilir, eski token OS kabulü + kalıcı terfiden önce iptal edilmez. İki token'dan ilk teslim ikisini tüketir, yinelenen teslim etkisiz. Kayıt ve plan sonucu ayrılır, plan başarısız uyarısı/tekrar deneme. | OS alarm izni ve hata senaryosu cihaz; prefs/OS işlemi tam atomik değil, süreç ölümü aradaki durumda eski veya bekleyen token ile toparlanma öngörülür. |
| B03 P2 | SQLite pozitif insert/tek satır update, toplu işlem rollback, başarısız kayıt sonucu ve kullanıcı bildirimi. Başarısız ertelemede çalma durdurulmaz. | Cihazda disk dolu, v1→v2 migrasyonu. |
| B04 P2 | Monoton erteleme sonu + boot sayısı, UTC fallback (SQLite v2 ek sütunlar, veri silme yok); saat olayı ve eski teslim yarışı. Geçmiş erteleme normal tek seferi yarına kaydırmaz. | Reboot, API23 boot olayları, DST, cihazın saat atlama yayın sırası. |
| B05 P2 | Her ses oturumu benzersiz token, URI ve kimlik doğrulama; eski bildirim/çift dokunuş yeni oturumu susturamaz; yalnız süreçte yaşayan servis/handoff birleşir, süreç ölümünden kalan kimlik yeni oturuma taşınmaz. | Sistem bildirim eylemleri gerçek cihazda. |
| B06 P2 | LOW/DEFAULT kanal öneminde ayrı uyarı/ayar düğmesi. Kapalı bildirim ve tam ekran izin kontrolü korunur. | Android 26+/34+ gerçek izin ve kilit ekranı. |
| B07 P2 | Titreşim + otomatik susturma sayacı önce; zil sesi hazırlığı 2 işçili sınırlı havuzda, 3 sn sonunda yerel ses, nesil kimliğiyle geç sonuç iptali. Ses odağı/yerel yedek başarısızlığında açık uyarı. | Yavaş sağlayıcı, Bluetooth, DND, çıkış ve gerçek ses. Sistem çağrısı iptali garanti edilemez ancak işçi sayısı sınırlı. |
| B08 P2 | Kilit ekranı içerik kaydırılabilir, başlık max 3 satır. | Küçük yatay ekran, 200% yazı. |
| B09 P3 | Gün çipleri 4+3 iki satır, 48dp yükseklik. | En dar desteklenen ekran, TalkBack. |
| B10 P3 | Kaçırılan alarm bildiriminde tam Long ID metin etiketi; eski modulo çakışması yok. | İki çakışan id ile Android bildirim kontrolü. |
| B11 P3 | Aşama 4 zaten iki servis başlatma istisnasını kapsıyordu; yeni aday stale alıcı yayınının etkin servisin kilidini bırakmasını da önler. | Aşama 2/3 tarihsel dallar değiştirilmedi; eski sürümlerle ayrı QA yapılmamalı. |
| B12 P3 | Yeni README/QA, adayın kendi CI paketi ve commit/tree/özet doğrulamasını ister. Eski CI verileri açıkça tarihsel. | Önceki dört dalın geçmiş belgeleri değişmedi; nihai adayın CI sonucu ve gerçek telefon testi beklenir. |

## Paket kanıtı ve sınırlar

- Derleme, JVM testleri, Lint, APK ve AAB boyut/imza/izin beyaz listesi, OSV taraması GitHub QA işinde. `build-report.txt` checkout commit ve tree içerir. PR geçici merge commit'i yapılsa bile tree adayla eşleşmeli.
- Çalışma zamanı bağımlılığı ya da INTERNET izni eklenmedi. APK/AAB <3.000.000 bayt şartı korunur. Gerçek donanım/Android emülatörü yürütmesi CI'dan bağımsızdır.
- Fiziksel QA sonuçları önceki prototipten taşınmaz. Eski imzalı QA APK'sını kaldırmak veri kaybına yol açar; gerçek kayıt olan cihazda aynı imzalı test paketi veya ayrı test cihazı gerekir. Açık cihaz onayı ve PR birleşme onayı olmadan birleştirmeyin.
