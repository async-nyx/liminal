package app.tubehaus.ui

/** why listening ended with nothing to search for */
enum class VoiceProblem { Denied, Unavailable, Nothing }

/** speech to search words. Listens only between [start] and the answer; every call is on the main thread */
interface VoiceSearch {
    /** [heard] gets the words so far, and once with done = true at the end; or [failed] is called */
    fun start(locale: String, heard: (words: String, done: Boolean) -> Unit, failed: (VoiceProblem) -> Unit)
    /** stops listening; what was heard is still answered */
    fun finish()
    /** stops and answers nothing */
    fun cancel()
}

/** the app's language as a speech recognizer's locale */
fun voiceLocale(lang: String): String = when (lang) {
    "en", "" -> "en-US"; "vi" -> "vi-VN"; "ko" -> "ko-KR"; "es" -> "es-ES"; "ja" -> "ja-JP"; "de" -> "de-DE"
    "zh" -> "zh-CN"; "zh-TW" -> "zh-TW"; "pt" -> "pt-BR"; "fr" -> "fr-FR"; "ru" -> "ru-RU"; "hi" -> "hi-IN"
    "id" -> "id-ID"; "tr" -> "tr-TR"; "bn" -> "bn-IN"; "uk" -> "uk-UA"; "pl" -> "pl-PL"; "ar" -> "ar-SA"; "it" -> "it-IT"
    else -> lang
}
