# نشر إصدار PrintRev

هذا الملف يشرح ثلاثة أشياء: صنع مفتاح التوقيع الخاص بك، وإضافته إلى GitHub حتى يُبنى الإصدار ويُنشر وحده عند وضع وسم (tag)، ثم تقديم التطبيق إلى IzzyOnDroid وF-Droid.

المفتاح لا يدخل المستودع أبداً. الملفان `keystore.properties` و`*.jks` موجودان في `.gitignore`.

## 1. صنع مفتاح التوقيع (مرة واحدة فقط)

أسرع طريقة هي تشغيل السكربت المرفق في المشروع، فهو يجد أداة `keytool` تلقائياً، وينشئ المفتاح (RSA 4096-bit) خارج المستودع في `~/keys/printrev-release.jks`، ويكتب ملف `keystore.properties`، وينسخ نص `PRINTREV_KEYSTORE_BASE64` إلى الحافظة مباشرة:

- في ويندوز (PowerShell):
  ```powershell
  .\scripts\make-release-key.ps1
  ```
- في لينكس أو ماك:
  ```sh
  sh ./scripts/make-release-key.sh
  ```

أو يدوياً في أي مجلد خارج مجلد المشروع (مثلاً `C:\keys` أو `~/keys`):

```
keytool -genkeypair -v -keystore printrev-release.jks -alias printrev -keyalg RSA -keysize 4096 -validity 10000
```

- `keytool` يأتي مع Android Studio داخل مجلد `jbr\bin`. في ويندوز غالباً:
  `"C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe"`
- سيسألك عن كلمة سر للمخزن وعن اسمك. اختر كلمة سر قوية واحفظها.
- انسخ ملف `printrev-release.jks` وكلمة السر إلى مكانين آمنين على الأقل (مثلاً فلاشة ومدير كلمات سر).
  إذا ضاع المفتاح فلن تستطيع تحديث التطبيق عند المستخدمين بعدها، وسيضطرون لحذفه وتثبيته من جديد.

ملاحظة: الإصدارات القديمة كانت موقعة بمفتاح debug. قبل حذف النسخة القديمة لتثبيت أول إصدار موقّع بالمفتاح الرسمي، افتح داخل التطبيق **الإعدادات ← النسخ الاحتياطي والاستعادة ← تصدير نسخة** لحفظ طابعاتك ومعايراتك، ثم استعدها بعد تثبيت النسخة الجديدة.

## 2. البناء الموقّع على حاسبتك

1. انسخ `keystore.properties.example` إلى `keystore.properties` في جذر المشروع.
2. ضع فيه مسار الملف وكلمتي السر والاسم المستعار `printrev`.
3. في Android Studio شغّل مهمة Gradle: `app > Tasks > build > assembleRelease`
   أو من الطرفية: `gradlew :app:assembleRelease`
4. الملف يظهر في `app/build/outputs/apk/release/`.

بدون `keystore.properties` يُبنى الإصدار بمفتاح debug كما كان سابقاً، وهذا يصلح لهاتفك فقط.

## 3. النشر التلقائي من GitHub

### إضافة الأسرار (مرة واحدة)

1. حوّل ملف المفتاح إلى نص base64:
   - في ويندوز (PowerShell، داخل مجلد المفتاح):
     ```
     [Convert]::ToBase64String([IO.File]::ReadAllBytes("printrev-release.jks")) | Set-Clipboard
     ```
     النص صار في الحافظة.
   - في لينكس أو ماك: `base64 -w0 printrev-release.jks`
2. افتح المستودع على GitHub: Settings ثم Secrets and variables ثم Actions ثم New repository secret.
3. أضف أربعة أسرار بهذه الأسماء بالضبط:

| الاسم | القيمة |
|---|---|
| `PRINTREV_KEYSTORE_BASE64` | نص base64 من الخطوة 1 |
| `PRINTREV_KEYSTORE_PASSWORD` | كلمة سر المخزن |
| `PRINTREV_KEY_ALIAS` | `printrev` |
| `PRINTREV_KEY_PASSWORD` | كلمة سر المفتاح (نفس كلمة المخزن إن لم تختر غيرها) |

### نشر إصدار

```
git tag v0.8.0
git push origin v0.8.0
```

سير العمل `Release` يشغّل الاختبارات، يبني APK موقّعاً، يرفض النشر إن كان موقّعاً بمفتاح debug أو إن نقص سرّ، ثم ينشئ إصداراً في صفحة Releases باسم `PrintRev-0.8.0.apk` مع ملف `.sha256`. ملاحظات الإصدار تؤخذ من `fastlane/metadata/android/en-US/changelogs/8.txt`.

قبل كل إصدار جديد: ارفع `versionCode` و`versionName` في `app/build.gradle.kts`، وأضف ملف `changelogs/<versionCode>.txt` بالعربية والإنجليزية (500 حرف كحد أقصى)، وحدّث `CHANGELOG.md`.

## 4. IzzyOnDroid

IzzyOnDroid يأخذ ملف APK من صفحة Releases في GitHub مباشرة، فلا يحتاج بناءً خاصاً.

1. تأكد أن الإصدار v0.7.0 منشور في GitHub وفيه ملف APK.
2. افتح طلب ضم (inclusion request) في مستودع IzzyOnDroid على GitLab: https://gitlab.com/IzzyOnDroid/repo
   واختر قالب الطلب الموجود هناك، واذكر رابط المستودع.
3. الوصف والصور تؤخذ من مجلد `fastlane/metadata/android/` الموجود أصلاً في المشروع.

## 5. F-Droid

F-Droid يبني التطبيق بنفسه من الكود ويوقّعه بمفتاحه هو، لذلك نسخة F-Droid ونسخة GitHub لا تحدّث إحداهما الأخرى.

1. أنشئ حساباً في GitLab وانسخ (fork) مستودع `fdroiddata`.
2. أضف الملف `metadata/com.printrev.app.yml`. مسودة جاهزة في `docs/fdroid/com.printrev.app.yml`.
3. افتح طلب دمج (merge request) واتبع القالب. دليل F-Droid الرسمي:
   https://f-droid.org/docs/Submitting_to_F-Droid_Quick_Start_Guide/
4. المشروع لا يستعمل مكتبات Google المغلقة (لا ML Kit ولا Play Services)، وكشف حواف الورقة مكتوب بالكامل داخل التطبيق، وهذا شرط عند F-Droid.

### الصور المطلوبة لصفحة المتجر

الموجود حالياً: الأيقونة و8 لقطات في `fastlane/metadata/android/en-US/images/phoneScreenshots/`. يُستحسن إضافة لقطات للميزات الجديدة بالأرقام 9 وما بعدها:

1. شاشة قص المستند بعد التصوير (الزوايا ظاهرة).
2. ودجت الطابور على الشاشة الرئيسية.
3. قائمة الطابعات في نافذة الطباعة من تطبيق آخر (مثل معرض الصور).
4. رسم قلب الورق في دليل الوجهين.
5. إعدادات المسح والحفظ في مجلد.

انسخ اللقطات نفسها إلى `ar/images/phoneScreenshots/` إن أردت لقطات بالواجهة العربية.

ما يقدّمه هذا الملف خطوات فقط: إرسال الطلبات ووضع الأسرار في GitHub يكونان من حسابك أنت.
