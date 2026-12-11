# Kokina Mimari Özeti (ARCHITECTURE.md)

## 1. Platform ve Koruma Kuralları
- **Android (`app/`)**:
  - `applicationId`: `com.kisisel.maruzkalma`
  - Room veritabanı şeması: `version = 1` (veri kaybı olmadan doğrudan güncelleme)
  - R8 / ProGuard (`app/proguard-rules.pro`): Kotlinx Serialization ve Room `-keep` kuralları korunur.
  - Güncelleme kontrolü: `redsurgeonn/Kokina` GitHub Releases (`GitHubUpdateChecker`, rate-limit fallback `HEAD`).
  - Senkronizasyon: Gömülü `SupabaseConstants` üzerinden REST + ön plan WebSocket (`KokinaSyncMerger` ile çapraz cihaz çıkış puanı senkronu).
- **Windows (`desktop/`) — v1.3.0 Hibrit Mimari (~15–25 MB Boşta RAM)**:
  - **Saf Rust Win32 + Direct2D/DirectWrite Native Widget'lar (`src-tauri/src/native_widgets/`)**:
    - `widget-tasks` (`Görevler`) ve `widget-routines` (`Rutinler`) WebView2 yerine tek bir adanmış Win32 UI thread üzerinde `WS_EX_LAYERED | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE` + Direct2D (`ID2D1DCRenderTarget`, `D2D1_TEXT_ANTIALIAS_MODE_GRAYSCALE`) ile çizilir; Per-Monitor DPI uyumludur ve DWM zorunlu 8px köşe kırpması/çerçevesi kapatılmıştır.
    - Minimal & soft tasarım: yalnızca `Görevler` / `Rutinler` başlığı + `6px` soluk semantik nokta, `1px` nötr ince çerçeve, `12px` köşe yuvarlama, kutucuksuz hayalet kilit/katman vektör ikonları, `15px` ince kenarlıklı onay kutusu.
    - Dinamik otomatik yükseklik (`native_widgets/layout.rs`): görev sayısına göre üst köşe sabit kalarak aşağı doğru büyür/küçülür (`minHeight = 84px`, `maxHeight = min(480px, çalışma_alanı * 0.65)`), aşarsa fare tekerleğiyle dikey kaydırma açılır.
    - Tekil durum deposu (`AppRuntime`): satır tıklandığında yerel state + `updated_at` UTC damgası güncellenir, anında Supabase'e push edilir ve açıksa `main-popover` event ile senkronize edilir.
  - **İsteğe Bağlı (Lazy) `main-popover` Yaşam Döngüsü (`src-tauri/src/popover_lifecycle.rs`)**:
    - Açılışta yalnızca Rust arka planı (`EcoQoS`, sistem tepsisi, Supabase Realtime/sync, odak zamanlayıcısı, bildirimler) ve 2 saf Rust native widget başlar; `main-popover` WebView2 penceresi oluşturulmaz.
    - Sistem tepsisine veya widget'a tıklandığında `main-popover` dinamik oluşturulur; gizlendikten **30 saniye** sonra (sabitlenmemişse) `win.destroy()` ile WebView2 belleği Windows'a iade edilir.
  - **Güncelleme & Senkron Sözleşmesi**:
    - `EcoQoS` (`eco_qos.rs`), gömülü Supabase sözleşmesi (`updated_at` ISO-8601 `text`, Realtime WS, çapraz cihaz çıkış puanı senkronu), `302 Location` tabanlı `redsurgeonn/Kokina` güncelleme kontrolü (`User-Agent: Kokina-Desktop/1.3`) korunur.

## 2. Tasarım Dili
- Mat 3D düz renkler (`TactileCard`, `TactileButton`, `DailyEnergyBar`, `KokinaMascot`).
- Blur, gradient, glow ve sistem emojisi kullanılmaz; tüm ikonlar `KokinaIcons` vektör setindendir.
- Üst bar: sol tarafta `52.dp` (`48px` masaüstü) `KokinaMascot`, sağ tarafta `Off-Day` kapsülü ve Ayarlar ikonu; sekmelerin üstünde tıklanabilir `DailyEnergyBar`; Odak sekmesinde `5/25/45/60/90 dk` hazır presetler.

## 3. v1.3 Maskot Fiziği & "Yağ–Birik–Dur" Kış Karı
- **Android Tek Sensör (`TYPE_ACCELEROMETER`, `SENSOR_DELAY_UI`)**:
  - `HomeScreen` içinde `ON_RESUME` → `ON_PAUSE` aralığında kayıtlıdır; low-pass (`±28°` eğim, `0.5°` ölü bölge) ve high-pass (`450 ms` cooldown sallama) filtreleri (`AccelerometerMotionFilter`) ile çalışır.
  - Sistem Pil Tasarrufu veya `ANIMATOR_DURATION_SCALE == 0f` durumunda sensör ve kar parçacıkları otomatik kapatılır.
- **0 FPS Boşta Uyku & Sıfır Recomposition / Re-render**:
  - Android: `Canvas` DrawScope + `remember { Path() }` + 16 parçacıklık `FloatArray` havuzu (`WinterSnowEngine`).
  - Windows `main-popover`: `KokinaMascot.tsx` içinde `Float32Array(16)` havuzu + yalnızca aktif animasyon/yağış/dökülme sırasında çalışan `rAF` döngüsü (gizliyken ve birikim tamamlanınca 0 FPS); Ayarlar → Tema altında **"Kış Karı Efekti"** (Aralık–Şubat varsayılan açık) anahtarı bulunur.
- **Android v1.5.2 Kış Efekti**: Eski kar birikmesi/dökülmesi kaldırıldı. `KokinaMascot` mat 3D yılbaşı beresi çizer; ponpon `PomPomPhysics` ile `TYPE_ACCELEROMETER` eğimi ve sekme kaydırma hızına yay gecikmeli tepki verir. Mikro kar `WinterSnowEngine` (14 parçacıklık `FloatArray` havuzu, ~27 FPS) ile `52.dp` layout dışına taşan ~1.75x hayali karede çizilir (`graphicsLayer { clip = false }`); opaklık `edgeFadeAlpha` (`smoothstep`) ile kenarlarda `0f`a erir. 18–20 sn hareketsizlikte 0 FPS uyku; `ON_PAUSE`, Pil Tasarrufu ve "Animasyonları Kaldır" durumunda durur. Ayar etiketi: **"Kış Efekti (Bere & Kar)"**.
