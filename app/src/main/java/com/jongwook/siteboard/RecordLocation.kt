package com.jongwook.siteboard

internal object RecordLocation {
    // Earlier versions sometimes saved GPS error text in the address column.
    private val invalidAddresses = setOf(
        "GPS 오류", "GPS 신호 없음", "주소 변환 실패", "위치 조작 감지됨", "GPS 위치 미입력"
    )

    fun addressOrNull(value: String?): String? =
        value?.trim()?.takeIf { it.isNotEmpty() && it !in invalidAddresses }
}
