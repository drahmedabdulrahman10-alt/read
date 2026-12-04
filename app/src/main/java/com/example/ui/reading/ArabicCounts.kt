package com.example.ui.reading

internal fun arabicSentenceCount(n: Int): String = when (n) {
    0 -> "بدون جمل"
    1 -> "جملة واحدة"
    2 -> "جملتان"
    in 3..10 -> "$n جمل"
    else -> "$n جملة"
}
