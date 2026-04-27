package com.eb19.parteb.domain

import java.text.Normalizer
import java.util.Locale

fun slugId(value: String): String {
    val ascii = Normalizer.normalize(value.trim(), Normalizer.Form.NFD)
        .replace("\\p{Mn}+".toRegex(), "")
        .lowercase(Locale.US)
    return ascii
        .replace("[^a-z0-9]+".toRegex(), "_")
        .trim('_')
}

fun normalizeVoice(value: String?): String = value?.trim().orEmpty()

fun displayVoice(value: String?): String = normalizeVoice(value).ifEmpty { "Default" }

fun partId(songId: String, instrument: String, voice: String?, pdfArchivePath: String): String =
    listOf(songId, slugId(instrument), slugId(normalizeVoice(voice)), pdfArchivePath).joinToString("|")
