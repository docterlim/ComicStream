package com.comicstream.app.data.streaming

/**
 * 파일/폴더명에서 좌측 인덱스 바(한글 초성 / 알파벳 / #)용 대표 키를 추출합니다.
 */
object HangulIndexHelper {
    private val CHOSUNG = charArrayOf(
        'ㄱ', 'ㄲ', 'ㄴ', 'ㄷ', 'ㄸ', 'ㄹ', 'ㅁ', 'ㅂ', 'ㅃ', 'ㅅ',
        'ㅆ', 'ㅇ', 'ㅈ', 'ㅉ', 'ㅊ', 'ㅋ', 'ㅌ', 'ㅍ', 'ㅎ'
    )

    private val BASE_CHOSUNG_MAP = mapOf(
        'ㄲ' to 'ㄱ',
        'ㄸ' to 'ㄷ',
        'ㅃ' to 'ㅂ',
        'ㅆ' to 'ㅅ',
        'ㅉ' to 'ㅈ'
    )

    val ALL_INDEX_KEYS: List<String> = listOf(
        "#",
        "ㄱ", "ㄴ", "ㄷ", "ㄹ", "ㅁ", "ㅂ", "ㅅ", "ㅇ", "ㅈ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ",
        "A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M",
        "N", "O", "P", "Q", "R", "S", "T", "U", "V", "W", "X", "Y", "Z"
    )

    fun extractIndexKey(name: String): String {
        val trimmed = name.trimStart()
        if (trimmed.isEmpty()) return "#"
        val ch = trimmed[0]
        return when {
            ch.code in 0xAC00..0xD7A3 -> {
                val choIdx = (ch.code - 0xAC00) / (21 * 28)
                val cho = CHOSUNG[choIdx]
                (BASE_CHOSUNG_MAP[cho] ?: cho).toString()
            }
            ch in 'ㄱ'..'ㅎ' -> (BASE_CHOSUNG_MAP[ch] ?: ch).toString()
            ch in 'a'..'z' || ch in 'A'..'Z' -> ch.uppercaseChar().toString()
            else -> "#"
        }
    }
}
