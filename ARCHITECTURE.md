# Kokina Mimari Özeti (ARCHITECTURE.md)

## 1. Platform ve Koruma Kuralları
- **Android (`app/`)**:
  - `applicationId`: `com.kisisel.maruzkalma`
  - Room veritabanı şeması: `version = 1` (veri kaybı olmadan doğrudan güncelleme)
  - R8 / ProGuard (`app/proguard-rules.pro`): Kotlinx Serialization ve Room `-keep` kuralları korunur.
  - Güncelleme kontrolü: `redsurgeonn/Kokina` GitHub Releases (`GitHubUpdateChecker`, rate-limit fallback `HEAD`).
  - Senkronizasyon: Gömülü `SupabaseConstants` üzerinden REST + ön plan WebSocket (`KokinaSyncMerger` ile çapraz cihaz çıkış puanı senkronu).
- **Windows (`desktop/`)**: Ayrı hibrit saf Rust minimal dinamik widget mimarisi (~15–25 MB RAM); Android değişikliklerinden bağımsızdır.

## 2. Tasarım Dili
- Mat 3D düz renkler (`TactileCard`, `TactileButton`, `DailyEnergyBar`, `KokinaMascot`).
- Blur, gradient, glow ve sistem emojisi kullanılmaz; tüm ikonlar `KokinaIcons` vektör setindendir.
- Üst bar: sol tarafta `52.dp` `KokinaMascot`, sağ tarafta `Off-Day` kapsülü ve Ayarlar ikonu; sekmelerin üstünde tıklanabilir `DailyEnergyBar`; Odak sekmesinde `5/25/45/60/90 dk` hazır presetler.

## 3. v1.3 Maskot Fiziği & LTPO / Pil Koruma Mimarisi
- **Tek Sensör (`TYPE_ACCELEROMETER`, `SENSOR_DELAY_UI`)**:
  - `HomeScreen` içinde `ON_RESUME` → `ON_PAUSE` aralığında kayıtlıdır; arka planda 0 pil tüketir.
  - `AccelerometerMotionFilter` (`domain/mascot/MascotMotionEngine.kt`):
    - **Low-pass**: Yerçekimi vektöründen yatay eğim açısı (`±28°` sınırlı, `0.5°` ölü bölge).
    - **High-pass**: Doğrusal ivme sıçramasından sallama algılama (`450 ms` cooldown).
- **Sıfır Recomposition & 0 FPS Boşta Uyku**:
  - Eğim hedefi, `snowDepth` ve parçacık koordinatları Composition'da değil yalnızca `KokinaMascot` içindeki `Canvas` DrawScope ve `snapshotFlow` içinde okunur.
  - Yay hedefe oturduğunda veya kar birikimi `SETTLED` durumuna geçtiğinde `withFrameNanos` döngüsü tamamen sonlanır.
- **"Yağ–Birik–Dur" Kış Karı (`domain/mascot/WinterSnowEngine.kt`)**:
  - 16 elemanlı sabit `FloatArray` havuzu ve `remember { Path() }` + `.reset()` ile kare başına 0 GC.
  - Ayarlar → Görünüm altında **"Maskot Hareketi (Yerçekimi)"** ve **"Kış Karı Efekti"** (Aralık–Şubat varsayılan açık) anahtarları bulunur.
  - `SystemMotionPolicy.isSystemMotionRestricted` ile Pil Tasarrufu veya `ANIMATOR_DURATION_SCALE == 0f` durumunda sensör ve kar parçacıkları otomatik kapatılır.
