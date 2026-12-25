package com.keepconnect.pro.ui.theme

import androidx.compose.runtime.Composable
import com.keepconnect.pro.model.AppLanguage

@Composable
fun tr(fa: String, en: String): String {
    return if (LocalAppLanguage.current == AppLanguage.FA) fa else en
}

object L10n {
    fun pick(lang: AppLanguage, fa: String, en: String): String =
        if (lang == AppLanguage.FA) fa else en
}
