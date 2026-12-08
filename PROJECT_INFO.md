# Acc_editor - متن‌خوان برای کاربران نابینا

## هدف
ویرایشگر متن برای کاربران نابینا ایرانی. پشتیبانی کامل TalkBack و آکسسیبیلیتی.

## ویژگی‌ها
- **متن‌خوانی**: خط به خط، پاراگراف به پاراگراف، هر حرف
- **استخراج متن**: 
  - فایل‌های متنی (txt، pdf)
  - تصاویر (OCR فارسی/انگلیسی)
  - صفحات وب
- **دو حالت صوتی**:
  - TalkBack تنها (برای ویرایش)
  - Combined: TTS در ویرایشگر + TalkBack سایجا
- **رابط**: یک خط بالایی (منو، تنظیمات، حالت خواندن)

## تنظیمات فنی
```
minSdk: 26
targetSdk: 34
Java: 17
Gradle: 8.9
AGP: 8.5.2
useAndroidX: true
```

## کتابخانه‌ها
- **OCR**: Tesseract4Android 4.9.0 (JitPack)
  - fas.traineddata برای فارسی
  - روش: تصویر مستقیم → Tesseract (بدون پیش‌پردازش)
- **PDF**: PDFBox (Apache)
- **TTS**: TextToSpeech (Android)
- **Networking**: OkHttp

## ساختار فایل‌ها
```
app/src/main/
├── java/com/hrrb/acceditor/
│   ├── MainActivity.java (کل لاجیک)
│   └── S.java (کلاس Helper: ترجمه، TTS)
├── res/
│   ├── layout/activity_main.xml (EditText + TopBar)
│   ├── values/strings.xml (فارسی/انگلیسی)
└── assets/tessdata/fas.traineddata
```

## تصمیمات طراحی
1. **Tesseract4Android**: تنها کتابخانه OCR فارسی فعال در JitPack
2. **بدون پیش‌پردازش**: OCR روی تصویر اصلی (نقاط فارسی محفوظ)
3. **EditText**: ساده‌ترین راه برای accessibility
4. **RTL**: TextDirection="rtl" در layout

## مشکلات حل شده
| مشکل | حل |
|------|---|
| tess-two منسوخ شده | Tesseract4Android 4.9.0 (JitPack) |
| tessApi.end() خطا | استفاده از tessApi.recycle() |
| JitPack 401 | افزودن JitPack به dependencyResolutionManagement |
| OCR حروف خراب | حذف پیش‌پردازش (خ→ح شد) |

## Workflow مورد انتظار
1. فایل zip + PROJECT_INFO.md بفرست
2. AI: unzip → درک پروژه (این فایل) → ادامه کار
3. Termux: `cd/unzip → git add -A/commit → git push --force`

## یادداشت‌ها
- لاگ‌های OCR برای debug: [OCR-1] تا [OCR-11]
- خروجی OCR: قابل قبول (کاما و فاصله‌گذاری مشکل دارد)
- RTL: آزمایش‌نشده روی دستگاه واقعی (تئوری صحیح)
