package com.comicstream.app.data.streaming

/**
 * 만화책 파일 및 내부 페이지 번호 정렬(1.jpg, 2.jpg, 10.jpg)을 위한 자연어 숫자 정렬기.
 */
object NaturalOrderComparator : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var ia = 0
        var ib = 0
        while (ia < a.length && ib < b.length) {
            val ca = a[ia]
            val cb = b[ib]

            if (ca.isDigit() && cb.isDigit()) {
                var za = ia
                while (za < a.length && a[za] == '0') za++
                var zb = ib
                while (zb < b.length && b[zb] == '0') zb++

                var endA = za
                while (endA < a.length && a[endA].isDigit()) endA++
                var endB = zb
                while (endB < b.length && b[endB].isDigit()) endB++

                val lenA = endA - za
                val lenB = endB - zb
                if (lenA != lenB) return lenA.compareTo(lenB)

                for (i in 0 until lenA) {
                    val diff = a[za + i].compareTo(b[zb + i])
                    if (diff != 0) return diff
                }

                // 선행 0 개수로 2차 비교
                val zerosA = za - ia
                val zerosB = zb - ib
                if (zerosA != zerosB) return zerosA.compareTo(zerosB)

                ia = endA
                ib = endB
            } else {
                val diff = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (diff != 0) return diff
                ia++
                ib++
            }
        }
        return (a.length - ia).compareTo(b.length - ib)
    }
}
