# PdfBox-Android: بيحمّل الخطوط والموارد بالاسم، فلازم يفضل زي ما هو
-keep class com.tom_roush.** { *; }
-dontwarn com.tom_roush.**
# دعم JPEG2000 اختياري في PdfBox ومش مضاف
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
-dontwarn javax.xml.**
-dontwarn org.w3c.dom.**
# Tesseract: الكود الـ native بينادي على الكلاسات دي بالاسم
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }
