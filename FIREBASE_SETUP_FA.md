# راه‌اندازی اعلان‌های عمومی نور

مدیر اصلی تعیین‌شده در کد سرور:
- imohammadiofficial@gmail.com

شناسه بسته اندروید:
- com.noor.quran

## وضعیت فعلی
کد اولیه امن سمت سرور برای ارسال اعلان همگانی و قوانین محدودکننده Firestore به مخزن اضافه شده است. این به‌تنهایی به معنی فعال‌شدن اعلان نیست؛ تا وقتی پروژه Firebase ساخته و به اپ وصل نشود، هیچ اعلانی ارسال نمی‌شود.

## مراحل لازم در Firebase Console
1. با حساب **imohammadiofficial@gmail.com** وارد https://console.firebase.google.com/ شوید.
2. یک پروژه با نام Noor بسازید.
3. در Project settings یک Android app با شناسه دقیق `com.noor.quran` ثبت کنید.
4. فایل `google-services.json` را دانلود کنید. آن را در مسیر `app/google-services.json` پروژه قرار دهید؛ این فایل باید متعلق به همین پروژه Firebase باشد.
5. در Authentication، روش ورود Google را فعال کنید و همین حساب مدیر را به‌عنوان حساب مجاز نگه دارید.
6. Firestore Database را ایجاد کنید.
7. Firebase CLI را نصب و با همان پروژه وارد کنید؛ سپس از ریشه مخزن اجرا کنید:
   ```bash
   firebase use --add
   cd functions
   npm install
   cd ..
   firebase deploy --only functions,firestore:rules
   ```

## اتصال اندروید هنوز لازم است
پس از افزودن فایل پیکربندی، اپ باید Firebase BoM، Firebase Auth، Firestore و Firebase Messaging را دریافت کند؛ ورود کاربر، ثبت توکن FCM در مسیر `pushTokens/{uid}` و صفحه مدیریت ارسال اعلان نیز باید به رابط کاربری اضافه شوند. توکن‌های FCM یا کلیدهای مدیریتی را در کد عمومی قرار ندهید.

## امنیت
- تابع `sendBroadcast` فقط درخواست احراز هویت‌شده‌ای را می‌پذیرد که ایمیل آن دقیقاً با مدیر بالا برابر باشد.
- پیام اعلان محدود به عنوان ۸۰ و متن ۱۰۰۰ نویسه است.
- کلید Service Account نباید در APK یا مخزن Git قرار بگیرد.
- برای جلوگیری از سوءاستفاده، قبل از انتشار عمومی App Check و محدودیت نرخ ارسال نیز فعال شود.
