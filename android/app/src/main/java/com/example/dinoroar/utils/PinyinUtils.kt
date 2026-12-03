package com.example.dinoroar.utils

/**
 * 中文姓名拼音首字母缩写提取工具（基于 GBK 一级汉字区位边界查表）。
 */
object PinyinUtils {

    fun getAbbreviation(input: String): String {
        if (input.isBlank()) return ""
        val sb = StringBuilder()
        for (char in input) {
            val pinyin = getCharPinyin(char)
            if (pinyin.isNotEmpty()) {
                sb.append(pinyin[0].uppercaseChar())
            } else if (char.isLetterOrDigit()) {
                sb.append(char.uppercaseChar())
            }
        }
        return sb.toString()
    }

    private fun getCharPinyin(c: Char): String {
        val code = c.code
        if (code in 0x4E00..0x9FA5) {
            try {
                val bytes = c.toString().toByteArray(charset("GBK"))
                if (bytes.size == 2) {
                    val value = (bytes[0].toInt() and 0xFF) shl 8 or (bytes[1].toInt() and 0xFF)
                    return when (value) {
                        in 45217..45252 -> "a"
                        in 45253..45760 -> "b"
                        in 45761..46317 -> "c"
                        in 46318..46825 -> "d"
                        in 46826..47009 -> "e"
                        in 47010..47296 -> "f"
                        in 47297..47613 -> "g"
                        in 47614..48118 -> "h"
                        in 48119..49061 -> "j"
                        in 49062..49323 -> "k"
                        in 49324..49895 -> "l"
                        in 49896..50370 -> "m"
                        in 50371..50613 -> "n"
                        in 50614..50621 -> "o"
                        in 50622..50905 -> "p"
                        in 50906..51386 -> "q"
                        in 51387..51445 -> "r"
                        in 51446..52217 -> "s"
                        in 52218..52697 -> "t"
                        in 52698..52979 -> "w"
                        in 52980..53640 -> "x"
                        in 53641..54480 -> "y"
                        in 54481..55289 -> "z"
                        else -> ""
                    }
                }
            } catch (_: Exception) {
                // 忽略非常用字符编码异常
            }
        }
        return ""
    }
}

