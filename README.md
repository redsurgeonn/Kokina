# Maruz Kalma (Doable)

Tamamen offline çalışan, yargısız, sade ve bilimsel maruz bırakma (exposure) mekaniklerine dayalı yerel Android uygulaması.

## Özellikler (v0.1 Beta)

- **Tamamen Offline & Sade Tasarım**: İnternet izni içermez, veriler yalnızca cihazdaki SQLite (Room) veritabanında saklanır. Kırmızı "Gecikti!" uyarıları olmadan sakin Material 3 arayüz sunar.
- **Görev Türleri**: **Tek Seferlik** ve **Günlük Rutin** görevler; başlık, başlangıç direnç puanı (1–10), opsiyonel **En küçük ilk adım** metni, **Off-Day Görevi** ve **Haftanın Odak Maruz Bırakması** seçenekleri.
- **Sabit Odak Kartı & İlerleme Özeti**: Odak seçilen görev ana ekranın en üstünde sabit kalır ve son 5 tamamlanan kaydın gerginlik değişimini (`Son gerginlik: 8 → 6 → 4`) gösterir.
- **Off-Day (Düşük Enerji) Modu**: Tek dokunuşla ağır görevleri gizleyip yalnızca hafif Off-Day görevlerini listeler.
- **Sistematik Maruz Bırakma & Beklenti İhlali**:
  - **Başla** akışında anlık gerginlik puanı (1–10) ve isteğe bağlı **2 dk / 5 dk "Sadece Başla"** sayacı.
  - Doğrudan **Tik** veya sayaç sonrası tamamlamada **Öncesi gerginlik** ve **Aslında ne kadar zorladı?** puanlarının birlikte kaydı.
  - Yapılamayan görevler için yargısız **Bugün Pas** seçeneği (`Yorgunluk`, `Kaygı/Gerginlik`, `Gözümde Büyüdü`, `Vakit Kalmadı`).
- **Gece 00:00 Otomatik Sıfırlama & Soft-Delete**: Tamamlanan tek seferlik görevler gün devrinde arşivlenir, rutinler ertesi güne temiz başlar; tüm geçmiş `task_logs` tablosunda korunur.
- **Yedekleme & Yapay Zeka Özeti**: Ayarlar ekranından Android SAF ile `.json` dışa/içe aktarım ve **Son 7 Günü Kopyala** ile AI analizine hazır Türkçe özet metni.
- **Opsiyonel Bildirimler**: Android 13+ `POST_NOTIFICATIONS` izin akışı ile günlük görev hatırlatması ve gün sonu kapanış bildirimi.

## Kurulum ve Güncelleme

- İmzalı APK dosyalarını [Releases](../../releases) sayfasından indirip doğrudan Android cihazınıza kurabilirsiniz.
- Gelecek sürümler aynı keystore ile imzalandığı sürece mevcut uygulamanın üzerine veri kaybı olmadan doğrudan güncellenebilir.

## Derleme (Geliştirici)

1. `keystore.properties.example` dosyasını `keystore.properties` olarak kopyalayıp kendi keystore bilgilerinizi girin.
2. Release APK üretmek için:
   ```bash
   ./gradlew assembleRelease
   ```
