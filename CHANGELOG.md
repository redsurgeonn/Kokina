# Sürüm Geçmişi (Changelog)

## v1.9.0 — 2026-12-17
Android sürümü (`versionCode = 23`, `versionName = "1.9.0"`). Mevcut kurulumun üzerine sıfır veri kaybıyla kurulabilir (`applicationId = "com.kisisel.maruzkalma"` ve Room şeması `version = 1` korundu).

### Yenilikler ve İyileştirmeler
- **Basılı Tutarak Görev & Rutin Düzenleme (`TactileCard`, `TaskEditorSheet`, `HomeScreen`, `SocialRepository`)**:
  - Hem kişisel (`Room`) hem ortak (`shared_items`) görev ve rutin kartlarına basılı tutma (`combinedClickable` + hafif dokunsal titreşim) eklendi.
  - Basılı tutulduğunda `TaskEditorSheet` seçili öğenin başlık ve türüyle dolu açılır; ortak öğelerde `PATCH /rest/v1/shared_items?id=eq.<id>` ile Supabase + `SocialCacheStore` güncellenir ve ana ekran widget'ları yenilenir.
- **Ortak Rutin Yanlış İşaretleme Düzeltmesi (`SharedTaskCard`, `WidgetRemoteViewsService`, `BaseDoableWidgetProvider`)**:
  - Ortak rutin kartındaki tek dokunuşla sessizce `skipped` işaretlenmeye yol açan ikili buton ve kart tıklaması kaldırıldı; ortak rutinler kişisel rutinlerle birebir aynı **Tik (`done`)** etkileşimine geçirildi ve `Pas` aksiyonu açık onay diyaloğuna bağlandı.
- **Android Kar Yağışı Kesin Düzeltmesi (`KokinaMascot`, `WinterSnowEngine`, `SystemMotionPolicy`)**:
  - `Canvas` `DrawScope` içinde koşulsuz `snowFrameTick.longValue` okumasıyla 0 recomposition / kesin 60 FPS draw invalidation sağlandı; `SystemMotionPolicy` içindeki Pil Tasarrufu yanlış pozitif kilidi kaldırıldı, tanecik yarıçapı ve tema kontrastı güçlendirildi. 17.5 sn hareketsizlikte 0 FPS LTPO uykusu ve statik kar birikimi korundu.
- **Odak vs. Yorgunluk İfade Ayrımı & Gece Uyku Animasyonu (`KokinaMoodResolver`, `KokinaMascot`, `FriendsTabContent`)**:
  - `UserProfile` içine `last_active_at` ve `focus_ends_at` alanları eklendi (`ON_RESUME`, görev/rutin aksiyonları ve odak sayacı başlangıç/bitişinde güncellenir).
  - Odak (`FOCUSED`) modunda gözler tamamen açık ve keskin olup kaşlar göz çemberinin üstüne taşındı; `FriendsTabContent` kartlarında odaklanan arkadaşlar için kehribar çerçeve ve `"Odakta"` rozeti eklendi.
  - Saat `23:00–04:59` arasında 2+ saat hareketsizlikte `SLEEPING` modu (~4 sn nefes esnemesi + süzülen vektör `z` harfleri) eklendi.
- **Uygulama İçi 6 Haneli Kodla "Şifremi Unuttum" (`SupabaseSyncClient`, `KokinaSyncManager`, `SettingsScreen`)**:
  - `POST /auth/v1/recover` -> 6 haneli kod (`POST /auth/v1/verify`, `type: "recovery"`) -> `PUT /auth/v1/user` ile şifre güncelleme ve otomatik giriş akışı eklendi.
- **Platform Bazlı Akıllı Güncelleyici (`GitHubUpdateChecker`)**:
  - `/repos/redsurgeonn/Kokina/releases?per_page=10` üzerinden yalnızca `.apk` asset'i barındıran kararlı sürümler kabul edilir; yalnızca Windows `.exe` içeren sürümler Android'de güncelleme bandı çıkarmaz.
- **Birim Testleri & R8**: `KokinaMoodResolverTest`, `GitHubUpdateCheckerTest` ve `SocialAndOtpLogicTest` genişletildi; `proguard-rules.pro` güncellendi.

## v1.8.2 — 2026-12-14
Android sürümü (`versionCode = 22`, `versionName = "1.8.2"`). Mevcut kurulumun üzerine sıfır veri kaybıyla kurulabilir (`applicationId = "com.kisisel.maruzkalma"` ve Room şeması `version = 1` korundu).

### Yenilikler ve İyileştirmeler
- **Ana Ekran Widget'larına Ortak Görev & Rutin Desteği (`WidgetRowBuilder`, `WidgetRemoteViewsService`, `BaseDoableWidgetProvider`)**:
  - **Görevler** ve **Rutinler** ana ekran widget'ları `Room` + `SocialCacheStore` önbelleğinden birleşik beslenir (`item_type == "task"` Görevler'e, `item_type == "routine"` Rutinler'e).
  - Ortak öğeler kişisel satırlarla aynı stilde görünür; sağ uçta partnerin durumunu gösteren vektörel **mini Kokina** (`status == "done"` iken canlı, aksi halde soluk) yer alır.
  - Widget üzerinden doğrudan ortak öğe **Tik (`done`)** ve **Pas (`skipped`)** etkileşimi eklendi; `SocialCacheStore` anında güncellenir ve `goAsync()` üzerinden Supabase `shared_completions` + `profiles` puan senkronu tetiklenir.
  - `SocialRepository` önbelleği güncellendiğinde `WidgetUpdater.refreshAll` otomatik tetiklenerek ana ekran widget'ları anında yenilenir.
  - `WidgetRowBuilderTest` birim testi eklendi.

## v1.8.1 — 2026-12-14
Android hata düzeltme sürümü (`versionCode = 21`, `versionName = "1.8.1"`). Mevcut kurulumun üzerine sıfır veri kaybıyla kurulabilir (`applicationId = "com.kisisel.maruzkalma"` ve Room şeması `version = 1` korundu).

### Düzeltmeler
- **Açılış Çökmesi (NPE) Giderildi (`HomeViewModel`)**: `init` bloğu içinde `Dispatchers.Main.immediate` üzerinde çalışan `uiState` toplama akışı, `uiState` alanı henüz başlatılmadan çalıştığı için temiz veri dahil ilk açılışta `NullPointerException` üretiyordu. `init` bloğu `uiState` tanımından sonraya alınarak açılış çökmesi tamamen giderildi ve `HomeStartupRegressionTest` eklendi.

## v1.8.0 — 2026-12-14
Android sürümü (`versionCode = 20`, `versionName = "1.8.0"`). Mevcut kurulumun üzerine sıfır veri kaybıyla kurulabilir (`applicationId = "com.kisisel.maruzkalma"` ve Room şeması `version = 1` korundu).

### Yenilikler ve İyileştirmeler
- **Ortak Görev & Rutinlerin Birebir Bütünleştirilmesi (`HomeScreen`, `MiniPartnerKokina`)**:
  - Eski ayrı `"Ortak · İsim"` alt yazılı ve harfli daire rozetli satır kaldırıldı; ortak `routine` öğeleri doğrudan **Rutinler**, ortak `task` öğeleri doğrudan **Görevler** listesinde kişisel kartlarla aynı kart tasarımı, tipografi, hiza ve **Tik (Tamamla) + Pas Geç** mekaniğiyle yer aldı.
  - Ortak öğede Tik (`status = 'done'`) veya Pas (`status = 'skipped'`) yapıldığında `shared_completions` güncellenir ve günlük Enerji Barı puanına tutarlı şekilde yansır.
  - Satırın sağında yalnızca partnerin saf vektörel `MiniPartnerKokina` göstergesi yer alır; partner tamamlamadığında soluk/mat görünür, tamamladığında Realtime üzerinden anında parlak kırmızı ve zümrüt yeşile 60 FPS yay ile geçer.
- **Dinamik Kokina Yüz İfadeleri (`KokinaMoodResolver`, `KokinaMascot`)**:
  - Off-Day (`SLEEPY`), Gece Yorgunu (`23:00–04:59` `NIGHT_TIRED`), Enerji >= %80 (`PROUD`), Enerji %30–%79 (`FOCUSED`), Sabah Dinç (`05:00–11:59` `MORNING_FRESH`) ve Gün İçi Nötr (`CALM`) öncelik sırasıyla 60 FPS yay geçişli yüz ifadeleri eklendi.
  - Günlük puan (`daily_points`), hedef (`daily_target`), `is_off_day` ve `stats_date` (`YYYY-MM-DD`) debounced olarak `profiles` tablosuna senkronlanır; `mascot_config` JSON alanı güvenli biçimde ayrıştırılıp saklanır.
- **Yeni 4. Sekme: Arkadaşlar (`FriendsTabContent`, `FluidFourTabBar`)**:
  - Ana sekme çubuğu yumuşak **pastel kırmızı** (`#E57373` / `#EC7B7B`) vurgulu 4. **`Arkadaşlar`** sekmesiyle genişletildi (`Görevler` · `Rutinler` · `Odak` · `Arkadaşlar`).
  - Arkadaş kodu kopyalama, kodla arkadaş ekleme, bekleyen istekler (`Kabul Et` / `Reddet`) ve kabul edilmiş arkadaşlar için günlük puan barı veya `"Off-Day'de"` rozeti + canlı `KokinaMood` maskot kartları eklendi; `profiles` tablosu ön plan Realtime (`ON_RESUME` → `ON_PAUSE`) hattına bağlandı.
- **Birim Testleri**: `KokinaMoodResolverTest` (öncelik sırası) ile `SocialAndOtpLogicTest` (`stats_date` gün devri sıfırlama, `mascot_config` ayrıştırma ve `done`/`skipped` durum eşleştirmesi) eklendi.

## v1.7.0 — 2026-12-13
Android sürümü (`versionCode = 19`, `versionName = "1.7.0"`). Mevcut kurulumun üzerine sıfır veri kaybıyla kurulabilir (`applicationId = "com.kisisel.maruzkalma"` ve Room şeması `version = 1` korundu).

### Yenilikler ve İyileştirmeler
- **60 FPS Sabit Akış + 0-FPS LTPO Uykusu (`WinterSnowEngine`, `KokinaMascot`)**:
  - Yapay ~27 FPS (`delay(36L)`) kısıtlaması kaldırıldı; aktifken 60 FPS VSYNC akışında sabit `dt <= 0.033f` clamp ile kare hızı bağımsız fizik ve 0 GC (`FloatArray` havuzu + `remember` / `.reset()` `Path`) sağlandı.
  - 16–18 sn hareketsizlikte kar tanecikleri yumuşakça sönüp `withFrameNanos` döngüsünü tamamen durdurur (0 FPS uyku, birikmiş kar statik kalır); `ON_PAUSE`, Pil Tasarrufu (`isPowerSaveMode`) ve "Animasyonları Kaldır"da anında durur.
- **Sensörden Bağımsız 60 FPS iOS Yay Fiziği (`SpringAngleSolver`, `PomPomPhysics`)**:
  - `SENSOR_DELAY_UI` ivmeölçer hedefi 60 FPS hız-koruyan sönümlü yay çözücüsüne (`dampingRatio ~0.80–0.82`) beslenir; fark `< 0.05°` altına indiğinde otomatik uyur.
- **iOS Tarzı Yay Geçişleri (`HomeScreen`, `TactileComponents`, `KokinaIsland`)**:
  - Sekme geçişleri, Enerji Barı, ortak tik animasyonu, Ada açılış/kapanış ve basma tepkileri `spring(dampingRatio = 0.85f..1.0f)` ve GPU katmanlı `graphicsLayer` (`translationY`, `scaleX/Y`, `alpha`) ile güncellendi.

## v1.6.0 — 2026-12-11
Android sürümü (`versionCode = 18`, `versionName = "1.6.0"`). Mevcut kurulumun üzerine sıfır veri kaybıyla kurulabilir (`applicationId = "com.kisisel.maruzkalma"` ve Room şeması `version = 1` korundu).

### Yenilikler ve Düzeltmeler
- **Android Kar Yağışı Kök Neden Düzeltmesi (`KokinaMascot`, `WinterSnowEngine`, `HomeScreen`, `SystemMotionPolicy`)**:
  - `HomeScreen` üst barındaki Material3 `TopAppBar` (`clipToBounds`) kaynaklı kar alanı/bere kesilmesi giderildi; `52.dp` maskot yerleşimi korunarak unclipped üst bar ve `zIndex` ile dış %25 `smoothstep` (`edgeFadeAlpha`) erimesi garanti altına alındı.
  - `SystemMotionPolicy` içindeki Pil Tasarrufu (`isPowerSaveMode`) ve tekil ölçek yanlış pozitifleri kaldırıldı (yalnızca gerçek sistem "Animasyonları Kaldır" durumunda kısıtlanır).
  - R8 full-mode güvenli `snowFrameTick` okuması, aydınlık/karanlık tema kontrast iyileştirmesi (`#6B849E` / `#F8FAFC`), ~7 sn mat beyaz kar birikmesi ve 18–20 sn hareketsizlikte 0 FPS uykuya geçerken birikmiş karın statik kalması doğrulandı.
- **6 Haneli OTP E-posta Doğrulamalı Hesap Açma & Giriş**: Ayarlar ekranı **"Hesap ve Arkadaşlar"** kartına dönüştürüldü (`Giriş Yap` / `Kayıt Ol`, `/auth/v1/signup`, 6 haneli `/auth/v1/verify` ve 60 sn geri sayımlı `/auth/v1/resend`). İlk girişte mevcut yerel görev ve rutinler silinmeden korunup eşitlenir.
- **Kokina Kodu (`XXX-XXX`) ile Arkadaş Eşleşmesi**: `profiles` tablosundan görünen ad ve tek tıkla kopyalanabilir 6 haneli Kokina Kodu, tek satırlık `Arkadaş Kodu Gir` (`lookup_profile_by_code`), gelen isteklerde vektör ikonlu `Kabul Et` / `Reddet` ve arkadaş listesi yönetimi eklendi.
- **İkili Tikli Ortak Görev & Rutinler (Sıfır Room Migration)**: Profil, arkadaş, `shared_items` ve `shared_completions` önbelleği ayrı hafif yerel JSON dosyasında saklanır. Yeni görev/rutin ekleme formunda tek satırlık paylaşım seçicisi (`Sadece Ben` veya kabul edilmiş arkadaşlar), mevcut Görevler/Rutinler listelerinde sol kendi tiki (`1970-01-01` / yerel `YYYY-MM-DD`) ve sağda minimal partner halkası/mat zümrüt rozeti eklendi. Realtime aboneliği yalnızca ekrandayken (`ON_RESUME` → `ON_PAUSE`) açıktır.
- **Birim Testleri**: OTP yanıt çözümleme, `FriendCodeFormatter`, ikili tik (`shared_completions`) eşleştirme ve kar politikası testleri eklendi.

## v1.5.3 — 2026-12-11
Android sürümü (`versionCode = 17`, `versionName = "1.5.3"`). Mevcut kurulumun üzerine sıfır veri kaybıyla kurulabilir (`applicationId = "com.kisisel.maruzkalma"` ve Room şeması `version = 1` korundu).

### Düzeltmeler ve İyileştirmeler
- **Kafaya Tam Oturan Yılbaşı Beresi (`KokinaMascot`)**: Beyaz pelüş şerit aşağı çekilip kırmızı gövdenin üst ~%22'sini tam saracak şekilde oturtuldu; gövde + yüz çizildikten sonra üst katmanda çizilerek pelüş şerit altında kırmızı boşluk veya ikinci kontur oluşumu giderildi.
- **Android Kar Yağışı Düzeltmesi**: Aydınlık/karanlık tema kontrastına uyumlu mikro kar taneleri (`1.0.dp`–`1.8.dp`), `edgeFadeAlpha` (`smoothstep`, dış %25 kenar erimesi) ve ~27 FPS döngüsü ile 18–20 sn hareketsizlikte 0 FPS uyku doğrulandı.
- **Bere Üstü ve Yapraklarda Temiz Kar Birikmesi**: Kış efekti açıkken ~7 sn içinde `snowAccumulation` (`0f → 1f`) ile bere üst dış kavisinde ve iki zümrüt yaprağın üst kenarında (yaprak açısıyla birlikte hareket eden) mat beyaz, önbellekli (`remember` + `.reset()`, 0 GC) ince kar tabakası oluşur. Hareketsizlik uykusunda yağış dururken birikmiş kar statik kalır.
- **Zarif Savrulma**: Sekme kaydırma hızı veya `TYPE_ACCELEROMETER` sallama darbesiyle `snowAccumulation` yumuşakça azalır, mevcut parçacık havuzundan tanecikler rüzgarla kenarlara savrulup erir ve ardından yeniden birikir.
- **Birim Testleri**: `edgeFadeAlpha`, `snowAccumulation` büyüme, uyku statikliği ve savrulma/yeniden birikme testleri eklendi.

## v1.5.2 — 2026-12-11
Android sürümü (`versionCode = 16`, `versionName = "1.5.2"`). Mevcut kurulumun üzerine sıfır veri kaybıyla kurulabilir (`applicationId = "com.kisisel.maruzkalma"` ve Room şeması `version = 1` korundu).

### Yenilikler ve İyileştirmeler
- **Eski kar birikmesi kaldırıldı**: `KokinaMascot` tepe kar şapkası, yaprak üstü `snowDepth` birikintisi ve parçacık dökülme animasyonu tamamen silindi.
- **Hareketli Ponponlu Mat 3D Yılbaşı Beresi**: Kış efekti açıkken gövde kavisini örten, ~12° yana eğik, `1.5.dp` koyu konturlu düz kırmızı bere, kırık beyaz pelüş şerit ve sarkan ponpon çizilir (`Path` nesneleri `remember` + `.reset()`; blur/gradient yok). Ponpon, `TYPE_ACCELEROMETER` eğimine ve sekme kaydırma hızına bağlı yay gecikmeli (`PomPomPhysics`) sallanır.
- **Görünmez Kenardan Eriyen Mikro Kar**: Layout `52.dp` kalır; çizim `graphicsLayer { clip = false }` ile ~1.75x hayali kare alana taşar. 14 parçacıklık sabit `FloatArray` havuzu, `edgeFadeAlpha` (`smoothstep`, dış %25 şeritte `1f → 0f`) ile kenarlarda sessizce erir; sekme kaydırma/eğim/sallama kısa rüzgar savrulması üretir.
- **Pil Koruması**: ~27 FPS sınırı; 18–20 sn hareketsizlikte kar sönüp 0 FPS uykuya geçer, hareketle anında uyanır. `ON_PAUSE`, Pil Tasarrufu ve "Animasyonları Kaldır" durumunda tamamen durur.
- **Ayarlar**: Anahtar etiketi **"Kış Efekti (Bere & Kar)"** oldu (Aralık–Şubat varsayılan açık).
- **Birim Testleri**: `edgeFadeAlpha` sınırları, rüzgar, uyku/uyanma ve ponpon fiziği testleri.
## v1.3 — 2026-12-11
On dördüncü sürüm (`versionCode = 15`, `versionName = "1.3"`). Mevcut `v1.2` kurulumunun üzerine sıfır veri kaybıyla doğrudan kurulabilir (`applicationId = "com.kisisel.maruzkalma"` ve Room şeması `version = 1` korundu).

### Yenilikler ve İyileştirmeler
- **Tek Sensörlü Yerçekimi Yaprak Fiziği & Sallama Algılama (`TYPE_ACCELEROMETER`)**:
  - Jüroskop kullanılmadan yalnızca `TYPE_ACCELEROMETER` (`SENSOR_DELAY_UI`) dinlenir ve dinleyici yalnızca `HomeScreen` görünürken (`ON_RESUME` → `ON_PAUSE`) aktif kalır.
  - Low-pass filtre telefonun yatay eğiminden zümrüt papyon yapraklara `±28°` sınırlı, `0.5°` ölü bölgeli (deadzone) yay sarkaç hareketi üretir; mevcut `v1.2` sekme kaydırma darbe açısıyla toplanarak çalışır ve hedefe oturunca animasyon durur (LTPO 1–10 Hz uyku koruması).
  - High-pass filtre ani ivme sıçramalarını kısa cooldown ile yakalayıp kar dökülmesini tetikler.
- **"Yağ–Birik–Dur" (Burst-and-Settle) Kış Karı Efekti (`KokinaMascot`)**:
  - Açılışta (veya karlar tamamen silkelenip döküldükten 3.5 sn sonra) yalnızca 5 saniyelik hafif bir kar yağışı çalışır; `snowDepth` (`0f → 1f`) dolup kar şapkası/yaprak birikintisi oluşunca animasyon tamamen durur (0 FPS).
  - Sekme kaydırma hızı veya sallama darbesiyle `snowDepth` azalır ve önceden ayrılmış 16 parçacıklık sabit `FloatArray` havuzundan (0 GC, önbellekli `Path`) mat beyaz kar tanecikleri ~700 ms içinde dökülüp kaybolur.
  - Tüm fizik, `snowDepth` ve parçacık okumaları yalnızca `KokinaMascot` `Canvas` DrawScope içinde yapılır (sıfır Recomposition).
- **Ayarlar & Sistem Uyumu**:
  - Görünüm bölümüne **"Maskot Hareketi (Yerçekimi)"** ve **"Kış Karı Efekti"** (Aralık–Şubat varsayılan açık, diğer aylarda varsayılan kapalı) anahtarları eklendi.
  - Pil Tasarrufu (`PowerManager.isPowerSaveMode`) veya "Animasyonları Kaldır" (`ANIMATOR_DURATION_SCALE == 0f`) açıkken sensör ve kar parçacıkları otomatik devre dışı kalır.
- **Birim Testleri**: `MascotMotionEngineTest` ve `WinterSnowEngineTest` eklendi.

## v1.2 — 2026-12-09
On üçüncü sürüm (`versionCode = 14`, `versionName = "1.2"`). Mevcut `v1.1` kurulumunun üzerine sıfır veri kaybıyla doğrudan kurulabilir (`applicationId = "com.kisisel.maruzkalma"` ve Room şeması `version = 1` korundu).

### Yenilikler ve İyileştirmeler
- **Kokina Repo Hizalaması & Limitsiz Güncelleme Kontrolü**: `GitHubUpdateChecker` depo adresi `redsurgeonn/Kokina` olarak güncellendi (`User-Agent: Kokina-Android/1.2`). GitHub API 403/429 (rate-limit) yanıtlarında `https://github.com/redsurgeonn/Kokina/releases/latest` adresine yönlendirmesiz `HEAD` isteğiyle `Location` başlığından son sürüm etiketi okunur.
- **Çapraz Cihaz Kör Değerlendirme Senkronu & Ön Plana Dönüş Çekimi**:
  - Uygulama ön plana döndüğünde (`ON_RESUME`) 4 saniyelik debounce ile otomatik hızlı Supabase çekimi yapılır.
  - `KokinaSyncMerger` ve `HomeViewModel`, başka cihazda tamamlanıp henüz çıkış puanı verilmemiş görevler için veriye dayalı kör değerlendirme tetikleyicisi sunar; puanlı kayıtların `null`'a dönmesini engelleyen LWW/`evalKey` yankı koruması ve başka cihazdan puan indiğinde açık modalın otomatik kapanması eklendi.
- **`KokinaMascot` Yaprak Sallanma Fiziği Onarımı (`v1.1` Regresyonu)**: Sekme kaydırma hızından (delta) zümrüt papyon yapraklarına darbe üretip yay ile sönümleyen dinamik salınım geri getirildi. Animasyon yalnızca `pagerState.isScrollInProgress` aktifken ve yay sönümlenene kadar çalışır; boşta 0 FPS / LTPO uyku ve sıfır Recomposition korunur.

## v1.1 — 2026-12-09
On ikinci sürüm (`versionCode = 13`, `versionName = "1.1"`). Mevcut `v1.0` kurulumunun üzerine sıfır veri kaybıyla doğrudan kurulabilir (`applicationId = "com.kisisel.maruzkalma"` ve Room şeması `version = 1` korundu).

### Yenilikler ve İyileştirmeler
- **Üst Bar Sadeleştirmesi & Tıklanabilir Günlük Enerji Barı**: `HomeScreen` üst barındaki Performans çubuk grafiği ikonu kaldırıldı; üst bar sol tarafta `52.dp` `KokinaMascot`, sağ tarafta yalnızca `Off-Day` kapsülü ve `Ayarlar` çark ikonuyla sadeleşti. Sekmelerin hemen üstündeki `DailyEnergyBar` sağ ucuna `KokinaIcons.ChevronRight` eklendi ve zarif dokunsal basılma tepkisi (`2.dp` basılma derinliği + `0.988x` ölçek + haptik) kazandırıldı.
- **LITTLE Çekirdek & LTPO Dostu Sıfır Takılmalı UI**:
  - `HorizontalPager` kaydırma ofsetleri (`pagePositionProvider`, `swipeProgressProvider`) Composition fazından çıkarılıp `Modifier.graphicsLayer`, `Canvas` DrawScope ve `snapshotFlow` içine taşındı (sekme kaydırırken sıfır Recomposition).
  - `KokinaMascot` göz kırpma animasyonu sonsuz `rememberInfiniteTransition` döngüsünden `3–5 sn` rastgele aralıklarla tetiklenip duran `Animatable` akışına geçirildi; `ON_STOP` ile arka planda tüm animasyon coroutine'leri durdurulur ve `Path` nesneleri `remember` + `.reset()` ile yeniden kullanılarak sıfır GC çöpü üretir.
- **Düşük Öncelikli Arka Plan Senkronizasyonu & R8 Kuralları**: `BackgroundSyncDispatcher` (`Process.THREAD_PRIORITY_BACKGROUND`) ile Supabase WebSocket, JSON birleştirme (`KokinaSyncMerger`) ve arka plan Room yazma işleri verimlilik çekirdeklerine yönlendirildi; [proguard-rules.pro](proguard-rules.pro) içinde Kotlinx Serialization ve Room için tam R8 `-keep` kuralları doğrulandı.

## v1.0 — 2026-12-08
Kararlı v1.0 sürümü (`versionCode = 12`, `versionName = "1.0"`). Mevcut v0.9.1 kurulumunun üzerine sıfır veri kaybıyla doğrudan kurulabilir (`applicationId = "com.kisisel.maruzkalma"` ve Room şeması `version = 1` korundu).

### Yenilikler ve İyileştirmeler
- **Üst Bar Temizliği & 52.dp `KokinaMascot`**: `HomeScreen` üst barındaki "Kokina" metin başlığı kaldırıldı; sol köşedeki `KokinaMascot` **`52.dp`** boyutuna büyütülerek yüz ifadesi, göz bebekleri, göz kırpma, sekme kaydırma takibi ve zümrüt papyon yaprak salınımı belirginleştirildi. Sağ tarafta `Off-Day` kapsülü, `Performans` çubuk grafiği ikonu ve `Ayarlar` çark ikonu dengeli hizalandı.
- **Yeni Yatay Günlük Enerji Barı**: Eski üst bar puan kapsülü kaldırılıp **Görevler · Rutinler · Odak** sekme çubuğunun hemen üstüne tam genişlikte, mat 3D dokunsal `DailyEnergyBar` yerleştirildi. Gün içi dolum yumuşak animasyonla kehribar renkte ilerler, günlük hedef (`>= 100%`) tamamlandığında zümrüt yeşile döner ve dokunulduğunda Performans ekranına geçer.
- **Odak Sekmesi 5 Hazır Başlangıç Preset'i (`5 / 25 / 45 / 60 / 90 dk`)**: `OdakTabContent` hızlı başlangıç alanı dakika etiketli 5 mat 3D dokunsal preset butonuyla (`5 dk Başla`, `25 dk Başla`, `45 dk Başla`, `60 dk Başla`, `90 dk Başla`) yenilendi; altındaki özel Odak/Mola/Döngü ve bitiş sesi/titreşim kontrolleri korundu.
- **Sıfır Emoji & Ortak Geometrik Vektör İkon Dili (`KokinaIcons`)**: Arayüzdeki tüm kalan sistem/metin sembolleri temizlenerek `2.dp`–`2.2.dp` çizgi kalınlıklı özel geometrik `ImageVector` ikon seti (`Bolt`, `SleepZz`, `BarChart`, `SettingsGear`, `Play`, `Check`, `Bell`, `Sync`, `Add`) tüm ekranlarda ortaklaştırıldı.

## v0.9.1 — 2026-12-08
Onuncu sürüm (`versionCode = 11`, `versionName = "0.9.1"`). Mevcut telefon verilerinin üzerine sıfır veri kaybıyla kurulabilir (`applicationId = "com.kisisel.maruzkalma"` ve Room şeması `v1` korundu).

### Yenilikler ve İyileştirmeler
- **Sade "Hesap ve Senkronizasyon" Ekranı**: RLS korumalı Supabase URL ve `sb_publishable_...` istemci sabitleri `SupabaseConstants` içine gömüldü; Ayarlar ekranındaki GitHub Gist kartı ve teknik URL/Key kutuları kaldırıldı. Giriş yapılmamışken yalnızca E-posta, göz ikonlu Şifre ve "Giriş Yap"; giriş yapılmışken bağlı e-posta, canlı durum rozeti ve "Şimdi Eşitle" / "Çıkış Yap" butonları gösterilir.
- **3 Sekmeli Akıcı Yatay Kaydırma (`HorizontalPager`) & Üst Bar Temizliği**: Üst bardaki kronometre ikonu kaldırıldı; **Görevler (Mavi) · Rutinler (Zümrüt) · Odak (Kehribar)** 3'lü sekmeli `HorizontalPager` eklendi. Aktif 3D dokunsal sekme kapsülü parmakla birlikte kayıp renk enterpolasyonu yapar, sayfalar hafif derinlik ölçeğiyle geçer ve `+` FAB `Odak` sekmesinde akıcı ölçekle gizlenir.
- **Doğrudan `Odak` 3. Sekmesi (`OdakTabContent`)**: Hızlı `2 dk / 5 dk`, standart `15 / 25 / 45 dk`, özel Odak/Mola/Döngü, ses/titreşim ayarları ve dairesel canlı geri sayım kadranı 3. sekme içine taşındı. Herhangi bir görev kartındaki `▷ Başla` butonu o görevi bağlayıp ekranı doğrudan `Odak` sekmesine kaydırır.
- **Kaydırmaya Tepki Veren `KokinaMascot` Fiziği**: Sekmeler arası kaydırmada göz bebekleri kaydırma yönüne bakar, gövde `±12°` eğilip hafif squash-stretch yapar, sap ve papyon yapraklar ikincil yay ataletiyle salınır ve `Odak` sekmesinde Kokina `FOCUSED` bakışa geçer.

## v0.9 — 2026-12-08
Dokuzuncu sürüm (`versionCode = 10`, `versionName = "0.9"`). Mevcut telefon verilerinin üzerine sıfır veri kaybıyla kurulabilir (`applicationId = "com.kisisel.maruzkalma"` ve Room şeması `v1` korundu; yeni ayarlar DataStore içinde saklanır).

### Yenilikler ve İyileştirmeler
- **"Çürümüş Kokina" (`KokinaMood.ROTTEN`) & Açılışta GitHub Güncelleme Kontrolü**: `KokinaMascot` bileşenine soluk çürük bordo-kahverengi gövde (`#7A3535`), 2 düz koyu leke (`#4F2020`), ~14° sarkık zeytin-kahverengi sap/yaprak (`#6E683B`), yarı düşmüş yorgun göz kapakları ve üzgün dalgalı ağızla `ROTTEN` mimik durumu eklendi. `GitHubUpdateChecker` yalnızca açılışta (`ON_START`) `If-None-Match` (`ETag`) ve 30 dk sınırıyla yeni sürümü kontrol eder; güncelleme varsa tek seferlik yerel bildirim gönderir ve ana ekranda `ROTTEN` maskotlu dokunsal güncelleme rozeti gösterir (tıklayınca GitHub Release sayfasını tarayıcıda açar).
- **Anlık Sunucu Entegrasyonu (Supabase Auth + REST + Ön Plan WebSocket Realtime)**: Hafif OkHttp tabanlı `SupabaseSyncClient` ve `SupabaseRealtimeClient` eklendi. `SupabaseUrlNormalizer` ile `/rest/v1/` son ekleri otomatik temizlenir; `sb_publishable_...` anahtarı yalnızca `apikey` başlığı ve WebSocket `?apikey=` parametresinde kullanılır (`Authorization: Bearer` yalnızca Auth JWT `access_token` taşır). Uygulama ön plandayken (`ON_START` → `ON_STOP`) WebSocket `postgres_changes` üzerinden başka cihazlardan gelen güncellemeleri anında `KokinaSyncMerger` ile birleştirir, alta alınınca soketi kapatır; yerel değişikliklerde 1.5 sn debounce ile `UPSERT` yapar.
- **Ayarlar → Anlık Sunucu (Supabase) & Manuel Güncelleme Kontrolü**: Project URL, Publishable Key, E-posta, Şifre alanları, canlı bağlantı durumu rozeti (`Canlı Bağlı` / `Çevrimdışı`), son eşitleme zamanı ve manuel "Güncellemeleri Kontrol Et" butonu eklendi.
- **Birim Testleri**: `VersionComparatorTest`, `SupabaseUrlNormalizerTest` ve `SupabasePayloadEnvelopeTest` eklendi.

## v0.8 — 2026-12-08
Sekizinci sürüm (`versionCode = 9`, `versionName = "0.8"`). Mevcut telefon verilerinin üzerine sıfır veri kaybıyla doğrudan kurulabilir (`applicationId = "com.kisisel.maruzkalma"` ve Room şeması `v1` korundu; yeni kalıcı veriler DataStore JSON alanlarında saklanır).

### Yenilikler ve İyileştirmeler
- **Marka Geçişi (Doable → Kokina) & Yeni Maskot (`KokinaMascot`)**: Tüm kullanıcıya dönük başlıklar, widget etiketleri (`Kokina • Görevler`, `Kokina • Rutinler`), bildirimler, `KokinaIsland` ve yedek dosya öneki (`kokina-backup-...`) **Kokina** olarak güncellendi. Yeni mat kırmızı meyve (`#DC2626`), tamamen gövde içinde kalan büyük gözler, sade gülümseme, alt merkezden inen zümrüt sap ve papyon dikenli yapraklar (`#2EB872`) + `#14181C` zeminli Adaptive Launcher ikonu ve VSYNC senkron 360° göz dönüşü / 5 mimik animasyonları eklendi.
- **Sıfır Arka Plan Döngülü Odak Modu**: Mevcut 2–5 dk "Sadece Başla" akışı korunarak hem göreve bağlı hem bağımsız açılabilen **Odak Modu** eklendi (`5 / 15 / 25 / 45 dk` hazır süreler + özel odak/mola/döngü). Arka planda `delay(1000)` / WakeLock olmadan tek `AlarmManager.setAlarmClock` + Android sistem `Chronometer` bildirimiyle çalışır. Özel ses seçici (`OpenDocument`, `USAGE_ALARM`), titreşim ayarı ve süre dolunca kilit ekranını uyandıran `FocusCompleteActivity` (`FullScreenIntent`, "Sesi Sustur", "Molaya Geç", "Görevi Tamamla") eklendi.
- **Offline-First Android ↔ Windows Senkronizasyonu (Gizli GitHub Gist)**: `KokinaSyncPayload`, `KokinaSyncMerger` (öğe bazlı `updatedAtMillis` Last-Write-Wins + `deletedTaskIds` tombstone önceliği + `(taskId, dateKey)` log birleşimi) ve hafif `HttpURLConnection` tabanlı `GitHubGistSyncClient` yazıldı. Ayarlar ekranına **Cihaz Senkronizasyonu (Windows ↔ Android)** kartı (token, opsiyonel Gist ID, tek tık kopyalanabilir Gist ID, 3 sn debounced + `ON_RESUME` otomatik eşitleme) eklendi.
- **Birim Testleri**: `KokinaSyncMergerTest` ve `FocusScheduleCalculatorTest` eklendi.

## v0.7 — 2026-12-07
Yedinci sürüm (`versionCode = 8`, `versionName = "0.7"`). Mevcut telefon verilerinin üzerine doğrudan kurulabilir (`applicationId` ve Room şeması `v1` korundu; yeni kalıcı veriler DataStore JSON alanlarında saklanır).

### Yenilikler ve İyileştirmeler
- **Kör Zorluk Değerlendirmesi & Bilimsel Geri Bildirim**: Tamamlama penceresinden önceki direnç göstergesi ve değiştirme çubuğu kaldırıldı; kullanıcı çıpalama yanlılığı olmadan yalnızca 1–10 `CircularResistanceDial` ile gerçek zorluğu seçer. Onay sonrası `DoableIsland` 2 satıra yumuşakça genişleyerek 4.5 sn boyunca beklenti ihlali / öz-yeterlik / dayanıklılık geri bildirimi gösterir.
- **Widget FIFO Değerlendirme Kuyruğu**: Ana ekran widget'larından tik atılan görevler ve mezun olmamış rutinler `pendingEvaluations` FIFO kuyruğuna eklenir (widget'tan tiki geri alınca kuyruktan silinir). Uygulama açıldığında `1 / N` rozetiyle sırayla kör zorluk değerlendirmesi açılır ve puan güncellenir.
- **Akıllı Alışma Eğrisi & Otomatik Mezuniyet (`HabitGraduationEvaluator`)**: En az 14 tamamlanmış gün, ilk tamamlamadan bu yana ≥ 21 takvim günü, son 7 ortalaması ≤ 4.0 ve son 7'de ≥ 6 sıçrama olmayan rutinler otomatik mezun olup tek tıkla tamamlanır. İlk mezuniyette `DoableIsland` tek seferlik bildirim gösterir. `TaskEditorSheet` içine ilerleme özeti ve `Otomatik / Her zaman sor / Kapalı` kontrolü eklendi.
- **Off-Day Mat Mor Palet & Uyku (`Zzz`) İkonu**: Nilüfer yaprağı kaldırılıp minimalist tek renkli uyku (`ic_off_day_sleep`) vektörü eklendi; yalnızca Off-Day kapsülü, bilgi şeridi ve kart rozeti için mat mor semantik renk (`offDay` / `offDayEdge`) tanımlandı.
- **Rutinlere İki Aşamalı Bildirim Zamanlayıcısı**: `TaskEditorSheet` içine rutin hatırlatıcı saati ve takip kontrolü (`Kapalı`, `+1..+4 saat`) eklendi. `RoutineReminderScheduler` + `RoutineReminderReceiver` ile 1. aşama başlangıç ve yapılmadıysa 2. aşama takip bildirimi ("Tamamla" / "Uygulamayı Aç" aksiyonlarıyla), `BOOT_COMPLETED` yeniden kurulumu ve Android 13–16 güvenli alarm/izin uyumu sağlandı.
- **Birim Testleri**: `HabitGraduationEvaluatorTest` ve `PendingEvaluationQueueTest` eklendi.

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
