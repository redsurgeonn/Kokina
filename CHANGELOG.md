# Sürüm Geçmişi (Changelog)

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
