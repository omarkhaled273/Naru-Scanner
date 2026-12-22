package com.naru.scanner

import android.app.Application
import com.naru.scanner.settings.Prefs
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class NaruApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // لازم قبل أي استخدام لـ PdfBox (الخطوط والموارد)
        PDFBoxResourceLoader.init(applicationContext)
        Prefs.init(applicationContext)
        com.naru.scanner.fonts.FontRegistry.init(applicationContext)
        com.naru.scanner.pdf.Branding.init(applicationContext)
        com.naru.scanner.pro.Pro.init(applicationContext)
        com.naru.scanner.pdf.TextLayer.init(applicationContext)
        com.naru.scanner.data.FileMeta.init(applicationContext)
        com.naru.scanner.data.Library.cleanOpened(applicationContext)
        com.naru.scanner.data.Trash.purge(applicationContext)
    }
}
