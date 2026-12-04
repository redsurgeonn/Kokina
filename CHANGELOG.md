# Sürüm Geçmişi (Changelog)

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
