# PulseShare • نبض شير

تطبيق أندرويد حديث ومفتوح المصدر لنقل الملفات بسرعة فائقة **بدون إنترنت** و**بدون إعلانات**، مستوحى من فكرة **SHAREit** مع معالجة جذرية لعيوبه في الخصوصية والأمان والإعلانات المزعجة.

A modern, open-source, **offline**, **zero-ads**, **end-to-end encrypted** P2P file transfer Android app inspired by SHAREit — rebuilt from scratch with Kotlin, Jetpack Compose, Material 3, Wi-Fi Direct, mDNS, and an embedded WebShare HTTP server.

---

## لماذا نبض شير؟ (مقارنة سريعة مع SHAREit)

| الميزة | SHAREit التقليدي | نبض شير (PulseShare) |
|---|---|---|
| الإعلانات والتتبع | إعلانات كثيفة ومحتوى متطفل | **0% إعلانات — لا يوجد أي تتبع** |
| الأذونات والخصوصية | أذونات واسعة جداً (مخاطر خصوصية) | **أقل أذونات ممكنة (Android 13+ Scoped)** |
| أمان النقل | ثغرات معروفة سابقاً (MITD / RCE) | **تشفير AES-256-GCM + تحقق SHA-256 + عزل staging** |
| الاتصال بدون إنترنت | Wi-Fi Direct / Hotspot | **Wi-Fi Direct + mDNS LAN + Local Hotspot + اتصال يدوي IP** |
| مشاركة مع PC و iOS | WebShare | **خادم HTTP محلي محمي برمز PIN وواجهة عربية للرفع والتنزيل** |
| الاستقرار | انقطاع متكرر | **خدمة أمامية Foreground Service + استئناف البث Chunked** |
| دعم اللغة العربية | جزئي | **دعم كامل RTL عربي + إنجليزي** |

---

## الخدمات والمزايا الكاملة المدمجة

- **محرك نقل ثنائي مخصّص (`FileTransferEngine` + `TransferProtocol`)** عبر TCP بسرعات عالية (حزم قابلة للتعديل من `64 KB` إلى `512 KB`) مع عرض السرعة الفعلية والوقت المتبقي `ETA`، واستئناف تلقائي بعد انقطاع الاتصال (يتطلب تفعيل تحقق `SHA-256`).
- **تشفير كامل (`TransferCrypto`)**: اشتقاق مفتاح `AES-256-GCM` عبر `PBKDF2WithHmacSHA256` من رمز الاقتران `PIN` المكون من 6 أرقام، مع `nonce` فريد لكل حزمة وتحقق `SHA-256` قبل حفظ الملف.
- **اكتشاف مزدوج للأجهزة**:
  - `WifiDirectManager`: عبر `WifiP2pManager` بدون راوتر أو إنترنت.
  - `LanDiscoveryManager`: عبر `NsdManager` (`_pulseshare._tcp.`) لاكتشاف الأجهزة على نفس شبكة الواي فاي.
  - `LocalHotspotManager`: إنشاء نقطة اتصال محلية (`LocalOnlyHotspot`) مع عرض بيانات الاتصال ورمز `QR`.
- **خادم مشاركة الويب (`WebShareServer`)**: خادم HTTP/1.1 مدمج بواجهة ويب عربية/إنجليزية داكنة تسمح لأي كمبيوتر أو آيفون بتنزيل الملفات ورفعها مباشرةً إلى مجلد `Download/PulseShare` بعد إدخال رمز `PIN`.
- **مولد QR دون إنترنت (`QrCodeGenerator`)**: عبر `ZXing Core` دون الاعتماد على خدمات Google Play.
- **متصفح ملفات متكامل (`DeviceMediaRepository`)**: الصور، الفيديو، الصوت، التطبيقات المثبتة `APK`، المستندات، منتقي النظام `SAF`، واستقبال المشاركات من أي تطبيق آخر (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`).
- **قاعدة بيانات سجل النقل (`Room`)**: حفظ تلقائي لجميع العمليات مع البحث والفلترة وفتح الملفات مباشرةً عبر `FileProvider` آمن.
- **إعدادات متقدمة (`DataStore`)**: اسم الجهاز، تفعيل/إيقاف التشفير، التحقق من `SHA-256`، حجم الحزمة، والوضع الداكن/الفاتح.
- **خدمة أمامية (`TransferForegroundService`)**: لاستمرار النقل والخادم في الخلفية مع شريط تقدم في الإشعارات وزر إيقاف فوري.

---

## طريقة الاتصال

1. على الجهاز المستقبل افتح «استلام»: يُنشئ التطبيق مجموعة Wi-Fi Direct ويعرض باركود.
2. على المرسل اختر الملفات ثم امسح الباركود. إذا كان الجهازان على شبكة واحدة يُرسل مباشرة، وإلا ينضم المرسل إلى شبكة المستقبل (Android 10+).
3. بدون باركود: اختر الجهاز من القائمة أو أدخل عنوان IP، مع رمز PIN الظاهر على المستقبل.

بروتوكول النقل الإصدار 2: يتحقق المستقبل من رمز PIN قبل قبول أي بيانات، ويقفل دقيقة بعد 5 محاولات خاطئة. يجب تحديث التطبيق على الجهازين. رمز من 6 أرقام لا يحمي من مهاجم يسجّل حزم الشبكة ويخمّن الرمز لاحقاً.

## هيكلة المشروع

```text
PulseShare/
├── .github/workflows/android-build.yml   # بناء تلقائي APK/AAB + اختبارات + Lint
├── gradle/libs.versions.toml             # إدارة الإصدارات المركزية
└── app/src/main/java/com/pulseshare/app/
    ├── core/
    │   ├── crypto/       # AES-256-GCM + SHA-256 + PIN
    │   ├── discovery/    # Wi-Fi Direct, mDNS NsdManager, LocalOnlyHotspot
    │   ├── net/          # Address selection, socket binding, Wi-Fi join
    │   ├── protocol/     # Wire protocol & TCP transfer engine
    │   ├── qr/           # Offline ZXing QR generator
    │   ├── service/      # TransferForegroundService
    │   ├── util/         # Formatters, sanitizer, PermissionHelper
    │   └── webshare/     # Embedded HTTP/1.1 server (Arabic/English Web UI)
    ├── data/
    │   ├── db/           # Room Database, Entity, DAO
    │   ├── model/        # DevicePeer, ShareableFile, TransferModels, AppSettings
    │   ├── prefs/        # Preferences DataStore
    │   └── repo/         # MediaStore/APK scanner & history repo
    └── ui/
        ├── components/   # Radar animation, transfer progress card, QR card
        ├── navigation/   # Compose Navigation & Bottom Bar
        ├── screens/      # Home, Picker, Connect, Receive, WebShare, History, Settings
        ├── theme/        # Material 3 Dark/Light Obsidian-Cyan-Violet theme
        └── viewmodel/    # MainViewModel (StateFlow)
```

---

## البناء التلقائي على GitHub Actions

1. أنشئ مستودعاً جديداً على GitHub (مثلاً `PulseShare`).
2. ارفع الملفات إلى المستودع:
   ```bash
   git add .
   git commit -m "Initial commit: PulseShare Android app"
   git branch -M main
   git remote add origin https://github.com/<USERNAME>/PulseShare.git
   git push -u origin main
   ```
3. سيبدأ سير العمل `Android CI & Build` تلقائياً:
   - تشغيل اختبارات الوحدة (`testDebugUnitTest`)
   - تشغيل الفحص (`lintDebug`)
   - بناء `PulseShare-debug-apk` ورفعه في قسم **Artifacts** للتنزيل المباشر
   - بناء `assembleRelease` و `bundleRelease` (APK + AAB)
4. **(اختياري) توقيع نسخة Release رسمية**: أضف المتغيرات التالية في **Settings → Secrets and variables → Actions**:
   - `KEYSTORE_BASE64`: محتوى ملف `.jks` مشفراً بصيغة Base64
   - `KEYSTORE_PASSWORD`
   - `KEY_ALIAS`
   - `KEY_PASSWORD`
5. لنشر إصدار رسمي على صفحة **Releases**، ادفع وسم إصدار:
   ```bash
   git tag v1.0.0
   git push origin v1.0.0
   ```

## البناء محلياً

يتطلب **Android Studio (JDK 17+)** و **Android SDK 35**:

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

سيتم إنتاج ملف التثبيت في:
`app/build/outputs/apk/debug/app-debug.apk`

## الترخيص

موزّع تحت رخصة [MIT](LICENSE).
