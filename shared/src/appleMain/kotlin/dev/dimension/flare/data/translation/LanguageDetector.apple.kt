package dev.dimension.flare.data.translation

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.autoreleasepool
import platform.NaturalLanguage.NLLanguageRecognizer

@OptIn(BetaInteropApi::class)
internal actual fun detectPlatformLanguage(
    cleanedText: String,
    script: TextScript,
): String? {
    if (script == TextScript.Latin && cleanedText.count(Char::isLetter) < MIN_LATIN_LETTERS) {
        return null
    }
    val recognized =
        autoreleasepool {
            NLLanguageRecognizer.dominantLanguageForString(cleanedText)
        }
    val sanitized = LanguageDetector.sanitizeLanguageTag(recognized)
    if (script == TextScript.Han && (sanitized == null || sanitized.startsWith("zh"))) {
        return detectByScript(cleanedText, TextScript.Han)
    }
    if (sanitized != null) {
        return sanitized
    }
    return if (script != TextScript.Latin) {
        detectByScript(cleanedText, script)
    } else {
        null
    }
}
