# Sürüm Geçmişi (Changelog)

## v0.6.1 — 2026-12-06
Hata düzeltme sürümü (`versionCode = 7`, `versionName = "0.6.1"`). Mevcut telefon verilerinin üzerine doğrudan kurulabilir (`applicationId` ve Room şeması `v1` korundu).

### Düzeltmeler
- **Gece 00:00 Otomatik Off-Day Sıfırlama**: `syncDayRolloverIfNeeded()` içine gün devrinde (`lastActiveDateKey < todayKey`) `setOffDayMode(false)` ve `WidgetUpdater.refreshAll()` çağrısı eklendi; ilk kurulumda (`null`) Off-Day modu korunur.
- **Birim Testi**: `DayRolloverLogicTest` ile gece yarısı gün devri, ilk kurulum ve aynı gün senaryoları test edildi.

## v0.6 — 2026-12-05
Altıncı sürüm (`versionCode = 6`, `versionName = "0.6"`). Mevcut telefon verilerinin üzerine doğrudan kurulabilir (`applicationId` ve Room şeması `v1` korundu).

### Yenilikler ve İyileştirmeler
- **TaskCard Düzeni**: `Pas` aksiyonu direnç halkasının altına kompakt, çerçevesiz gri metin butonu olarak taşındı; alt satırda yalnızca eşit genişlikli `Başla` ve `Tik` butonları kaldı.
- **Nilüfer Yaprağı Off-Day İkonu**: Pil ikonları tamamen kaldırıldı; özel çizim tek parçalı Nilüfer Yaprağı (`ic_off_day_lilypad`) üst barda, görev kartında ve Doable Island'da kullanıldı.
- **VSYNC Senkron Kurbağa Göz Animasyonu**: `DoableFrogMascot` sürekli `eyeOrbitDegrees` yörüngesi (0°/360° doğal konum) ve Choreographer senkron göz kırpma kazandı; üst barda `Doable` başlığının yanına `28.dp` mini kurbağa eklendi.
- **Alta Alma Senkronizasyonu**: `onUserLeaveHint()` ile uygulama alta alınırken gözler 280 ms içinde tek tur döner, geri dönüşte temiz başlangıç konumuna oturur.
- **Predictive Back (Küçülerek Kapanma)**: `enableOnBackInvokedCallback` ve `PredictiveBackHandler` ile geri kaydırma ilerlemesine kilitli küçülme/köşe yuvarlama (`graphicsLayer`) ve parmakla senkron göz dönüşü; iptalde `spring` ile yumuşak geri dönüş.

## v0.5 — 2026-12-05
Beşinci sürüm (`versionCode = 5`, `versionName = "0.5"`). Mevcut telefon verilerinin üzerine doğrudan kurulabilir (`applicationId` ve Room şeması `v1` korundu).

### Yenilikler ve Düzeltmeler
- **Ayarlar -> Performans Hedefleri Layout Düzeltmesi**: `TactileButton` genişlik yayılımı düzeltildi; Günlük, Haftalık, Aylık, Yıllık hedef satırları sabit `40.dp` `-`/`+` butonları ve ortada dokunulabilir `76.dp` puan kutusuyla tek satırda taşmasız hizalandı.
- **Yeni Zümrüt Kurbağa Uygulama İkonu**: Düz mat zümrüt (`#2EB872`) arka plan üzerinde `#121619` kurbağa siluetli yeni Adaptive Vector ikon ve Android 13+ `<monochrome>` katmanı eklendi.
- **Canlı Kurbağa Maskotu (`DoableFrogMascot`)**: `CALM`, `PROUD`, `FOCUSED`, `SLEEPY` ve `EMPATHETIC` mimikleriyle **Doable Island**, **FocusTimerDialog**, **Boş/Tamamlanan Liste** ve **Performans Özeti** kartlarına entegre edildi.

## v0.4 — 2026-12-05
Dördüncü sürüm (`versionCode = 4`, `versionName = "0.4"`). Mevcut telefon verilerinin üzerine doğrudan kurulabilir (`applicationId` ve Room şeması `v1` korundu).

### Yenilikler ve İyileştirmeler
- **Sadeleştirilmiş Tema & 3 Renkli Semantik Palet**: Tema seçimi `Karanlık` (AMOLED `#000000`) ve `Aydınlık` modlarına indirildi; **Görevler** için Mat Mavi, **Rutinler** için Olgun Zümrüt, **FAB / Odak / Performans** için Sıcak Kehribar semantik renkleri tanımlandı. Widget başlık ve tik ikonları da bu renklere uyarlandı.
- **Bağımsız Performans Hedefleri**: DataStore ve Ayarlar ekranına Günlük (`150`), Haftalık (`850`), Aylık (`3500`) ve Yıllık (`40000`) bağımsız hedefler, tavsiye aralıkları ve **Önerilenlere Sıfırla** eklendi.
- **Doable Island**: Ana ekranın üstünde `statusBarsPadding()` ile güvenli konumda açılıp kapanan yay animasyonlu canlı kapsül eklendi (beklenti ihlali özeti, pas sonrası tek tık Off-Day önerisi, küçültülmüş sayaç).
- **Canlı Odak Sayacı Bildirimi (`FocusTimerService`)**: Android 14/15/16 `specialUse` Foreground Service ile uygulama dışına çıkılsa bile çalışan geri sayım bildirimi ("Tamamla" ve "Durdur" aksiyonları + desteklenen cihazlarda Live Updates / Promoted Ongoing desteği) eklendi.
- **Dokunsal Geri Bildirim & Liste Animasyonları**: `CircularResistanceDial` kademe değişimlerinde ince tik, butonlarda dokunuş, tamamlamada onay titreşimi ve görev kartlarında `animateItem()` eklendi.

## v0.3 — 2026-12-05
Üçüncü sürüm (`versionCode = 3`, `versionName = "0.3"`). Mevcut `v0.1` / `v0.2` verilerinin üzerine doğrudan kurulabilir (`applicationId` ve Room şeması `v1` korundu).

### Yenilikler ve İyileştirmeler
- **Dokunsal (Tactile) Tasarım Dili**: Dynamic Color / Monet kaldırıldı; 3D alt kenarlı `TactileCard`, mekanik basış hissiyatlı `TactileButton` ve dokunsal sekme seçici eklendi.
- **Yeni Tema & Vurgu Paletleri**: `AMOLED` (saf `#000000` zemin, varsayılan), `DARK` (`Slate Pro`), `LIGHT` (`Crisp Light`), `SYSTEM` modları ve `Zümrüt`, `Kobalt`, `İndigo`, `Kehribar`, `Monokrom` paletleri eklendi.
- **Ana Ekran Yeniden Tasarımı**: Üst barda günlük puan rozeti (`⚡ puan / hedef`), kompakt Off-Day ikonu, Performans ve Ayarlar ikonları; altında **Görevler | Rutinler** sekmesi; `+` butonu aktif sekmenin görev türünü varsayılan açar.
- **Sade Görev Kartları & 10 Kademeli Yuvarlak Direnç Skalası**: Metin etiketleri kaldırıldı; sağ üstte 10 parçalı `CircularResistanceBadge`, `TaskEditorSheet` içinde dokunarak/sürükleyerek seçilen `CircularResistanceDial` eklendi.
- **Puanlama Motoru & Performans Ekranı**: `ScoreCalculator` ile dinamik skor hesaplama, **Haftalık / Aylık / Yıllık** özetler, Pzt–Paz bar grafiği + hedef çizgisi + performans tablosu ve 50–400 arası günlük puan hedefi ayarı eklendi.
- **İki Ana Ekran Widget'ı**: Klasik `AppWidgetProvider` + `RemoteViewsService` ile **Doable • Görevler** ve **Doable • Rutinler** widget'ları eklendi (yalnızca tik kutucuğuna basıldığında hızlı tamamlama/geri alma, göreve veya başlığa dokununca uygulamayı açma).

## v0.2 — 2026-12-04
İkinci sürüm (`versionCode = 2`, `versionName = "0.2"`). Mevcut `v0.1` verilerinin üzerine doğrudan kurulabilir (`applicationId` ve Room şeması değişmedi).

### Yenilikler ve İyileştirmeler
- **Uygulama İsmi -> Doable**: Başlatıcı ismi ve ana ekran üst bar başlığı **Doable** olarak güncellendi.
- **Beyaz Flash Sorunu Çözüldü**: `themes.xml` pencere arka planı koyulaştırıldı, `MainActivity` içinde `decorView` ve sistem çubukları dinamik senkronize edildi, `AppNavGraph` tam ekran opak `Surface` ve yumuşak geçiş animasyonlarıyla güncellendi.
- **Tema ve Renk Seçenekleri (AMOLED Dahil)**: Ayarlar ekranına **Görünüm ve Tema** bölümü eklendi:
  - Arka plan modları: `Sistem`, `Koyu`, `AMOLED Siyah` (`#000000` saf siyah zemin), `Açık`.
  - Vurgu renkleri: `Adaçayı`, `Okyanus`, `Lavanta`, `Kehribar`, `Monokrom` (anlık canlı önizleme, DataStore üzerinde saklanır).
- **Görev Ekle/Düzenle Klavye Senkronizasyonu**: `TaskEditorSheet` tam açılacak şekilde güncellendi; `imePadding()` + `ImeAction.Next`/`Done` + `BringIntoViewRequester` ile alt alan ve kaydet butonu Gboard'un üstünde kalacak şekilde düzeltildi.
- **Yeni Adaptive Vector İkon**: Koyu grafit (`#101513`) zemin üzerinde yükselen 3 minimalist basamak, adaçayı yeşili (`#86C5A9`) tik vurgusu ve Android 13+ `<monochrome>` desteği eklendi.

## v0.1 (Beta) — 2026-12-04
İlk beta sürümü (`versionCode = 1`, `versionName = "0.1"`).

### Eklenenler
- Kotlin + Jetpack Compose (Material 3) ile sade, yargısız, tamamen offline (`INTERNET` izni yok) arayüz.
- Room (SQLite) veritabanı altyapısı (`exportSchema = true`, `fallbackToDestructiveMigration()` olmadan migration desteği).
- Tek Seferlik ve Günlük Rutin görevleri; başlangıç direnç puanı (1–10), opsiyonel en küçük ilk adım, Off-Day bayrağı ve Haftanın Odak Maruz Bırakması sabit kartı.
- Odak kartında son 5 tamamlanan kayda ait `preTensionScore` değişim özeti.
- Ana ekranda tek dokunuşluk **Off-Day Modu** anahtarı.
- **Başla** akışı: anlık gerginlik puanı + 2 dk / 5 dk "Sadece Başla" geri sayım sayacı.
- **Beklenti İhlali** kaydı: doğrudan Tik veya sayaç sonrası öncesi gerginlik + gerçekleşen zorluk puanı.
- Yargısız **Bugün Pas** akışı ve tek tık neden etiketleri (`Yorgunluk`, `Kaygı/Gerginlik`, `Gözümde Büyüdü`, `Vakit Kalmadı`).
- Gece 00:00 otomatik gün devri (`MidnightRolloverWorker` + `ON_RESUME` senkronizasyonu) ve soft-delete arşivleme.
- Ayarlar ekranı: SAF ile `.json` yedekleme/geri yükleme (`withTransaction` ve `schemaVersion` kontrollü), **Son 7 Günü Kopyala** AI analiz özeti.
- Android 13+ `POST_NOTIFICATIONS` izin akışı ve `WorkManager` tabanlı opsiyonel günlük hatırlatma / gün sonu bildirimi.
