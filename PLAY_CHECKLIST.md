# خطوات النشر على Google Play

أنا مقدرش أنشر بدالك. النشر بيتم من حسابك. ده الترتيب:

## 1. حساب المطوّر
- سجّل في [Google Play Console](https://play.google.com/console) (رسوم تسجيل لمرة واحدة، راجع قيمتها وقت التسجيل).
- **لو الحساب شخصي وجديد** (اتعمل بعد 13 نوفمبر 2023): لازم **اختبار مغلق (Closed testing) بـ 12 مختبر على الأقل، مختارين الاشتراك لمدة 14 يوم متواصلة**، وبعدها تقدّم على الإنتاج. (حسب [صفحة مساعدة Play](https://support.google.com/googleplay/android-developer/answer/14151465)). حساب المنظمات (Organization) مفيهوش الشرط ده بس محتاج إثبات منظمة.

## 2. غيّر اسم الحزمة
في `app/build.gradle.kts` غيّر `namespace` و`applicationId` من `app.sufyan` لاسم فريد بتاعك (مثال `com.ahmed.sufyan`). وغيّر `package app.sufyan` في كل ملفات `.kt` وفي مسار المجلد `app/src/main/java/app/sufyan` لنفس الاسم (الأسهل من Android Studio: Refactor ثم Rename).

## 3. الـ API المستهدف
Play بيطلب إن التطبيقات الجديدة والتحديثات تستهدف **أندرويد 16 (API 36) أو أعلى** (حسب [صفحة Play](https://support.google.com/googleplay/android-developer/answer/11926878)). المشروع متظبط على 36 بالفعل.

## 4. توقيع الإصدار (AAB)
1. اعمل مفتاح توقيع على كمبيوتر فيه Java:
   ```
   keytool -genkeypair -v -keystore release.jks -alias sufyan -keyalg RSA -keysize 2048 -validity 10000
   ```
   **احتفظ بالملف والباسوردات في مكان آمن. لو ضاعوا مش هتقدر تحدّث التطبيق.**
2. حوّل الملف لنص: `base64 -w0 release.jks`
3. في GitHub: Settings ثم Secrets and variables ثم Actions، وضيف 4 أسرار:
   `KEYSTORE_BASE64` (النص اللي فوق)، `KEYSTORE_PASSWORD`، `KEY_ALIAS` (sufyan)، `KEY_PASSWORD`.
4. شغّل Workflow وهيطلع كمان ملف `sufyan-release-aab`. ده اللي بترفعه في Play Console.
5. وافق على **Play App Signing** لما Play يسألك.

## 5. صفحة التطبيق في Play Console
- أيقونة 512×512 وصورة مميزة 1024×500 ولقطات شاشة (على الأقل 2).
- وصف عربي قصير وطويل.
- **رابط سياسة الخصوصية** (استخدم `PRIVACY_POLICY.md`: انشره كصفحة ويب مثلاً على GitHub Pages، وحط الرابط).
- **Data safety:** أعلن عن: جهات الاتصال، التقويم، الصوت، ومحتوى الأسئلة اللي بيتبعت لـ Gemini.

## 6. إقرارات صلاحيات حساسة (متوقعة المراجعة)
- `USE_FULL_SCREEN_INTENT`: مسموحة لتطبيقات المنبه والمكالمات. اشرح إن التطبيق منبه وإن الشاشة بتظهر وقت التنبيه بس.
- `USE_EXACT_ALARM`: مخصصة لتطبيقات المنبه والتقويم. اشرح إن وظيفة التطبيق الأساسية منبهات في مواعيد محددة.
- `FOREGROUND_SERVICE_MEDIA_PLAYBACK`: بتحتاج إقرار، وممكن فيديو قصير يوضح إن الخدمة بتشغل صوت المنبه والنطق وقت التنبيه.
- `READ_CONTACTS` و`READ_CALENDAR` و`RECORD_AUDIO`: اشرح كل واحدة (الرقم لما تقول "كلم أحمد"، مواعيد اليوم، والأوامر الصوتية).

## 7. نقطة مهمة قبل النشر للناس
مفتاح Gemini دلوقتي بيدخله المستخدم بنفسه. للجمهور العام، المفروض يكون في **سيرفر وسيط** بيحمل مفتاحك ويحدّ الاستخدام، عشان محدش يطلب منهم مفتاح API. ده مش مبني في المشروع ده.
