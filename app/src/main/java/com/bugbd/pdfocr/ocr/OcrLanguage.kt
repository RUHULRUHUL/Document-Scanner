package com.bugbd.pdfocr.ocr

/** ML Kit Text Recognition v2 models. Every non-Latin model also reads English (Latin) text. */
enum class OcrScript { LATIN, CHINESE, DEVANAGARI, JAPANESE, KOREAN }

enum class OcrLanguage(val label: String, val script: OcrScript) {
    ENGLISH("English / Latin", OcrScript.LATIN),
    BANGLA("বাংলা (Bangla) *", OcrScript.DEVANAGARI),
    CHINESE("中文 (简体/繁體)", OcrScript.CHINESE),
    HINDI("हिन्दी (Hindi)", OcrScript.DEVANAGARI),
    JAPANESE("日本語 (Japanese)", OcrScript.JAPANESE),
    KOREAN("한국어 (Korean)", OcrScript.KOREAN),
    MARATHI("मराठी (Marathi)", OcrScript.DEVANAGARI),
    NEPALI("नेपाली (Nepali)", OcrScript.DEVANAGARI);
}

/** Distinct models needed for a selection. Latin is dropped when another model already covers it. */
fun scriptsFor(languages: Collection<OcrLanguage>): List<OcrScript> {
    val scripts = languages.map { it.script }.distinct()
    return scripts.filter { it != OcrScript.LATIN }.ifEmpty { listOf(OcrScript.LATIN) }
}
