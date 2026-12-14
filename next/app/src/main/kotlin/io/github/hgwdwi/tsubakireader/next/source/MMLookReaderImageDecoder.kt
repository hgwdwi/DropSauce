package io.github.hgwdwi.tsubakireader.next.source

import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.jsoup.Jsoup

/**
 * Decodes the packed image list used by MMLook-family readers.
 *
 * The page script is only unpacked as a string table; it is never evaluated.
 * The caller remains responsible for validating each resolved image URL.
 */
internal object MMLookReaderImageDecoder {
    private val keys = listOf(
        "smkhy258", "smkd95fv", "md496952", "cdcsdwq", "vbfsa256",
        "cawf151c", "cd56cvda", "8kihnt9", "dso15tlo", "5ko6plhy"
    )

    fun decode(
        html: String,
        maxHtmlChars: Int,
        maxPages: Int,
        resolveImage: (String) -> String
    ): List<String>? {
        require(html.length in 1..maxHtmlChars)
        val document = Jsoup.parse(html)
        val reader = document.selectFirst(".readerContainer") ?: return null
        val keyIndex = reader.attr("data-id").toIntOrNull()
            ?: error("漫画阅读器缺少有效解密编号")
        val script = document.selectFirst("script:containsData(eval)")?.data()
            ?: error("漫画阅读器缺少图片数据脚本")
        val unpacked = unpack(script)
        val encoded = Regex("""__c0rst96\s*=\s*["']([A-Za-z0-9+/=]+)["']""")
            .find(unpacked)?.groupValues?.get(1)
            ?: error("漫画阅读器图片数据字段缺失")
        val decoded = decrypt(encoded, keyIndex)
        val array = Json.parseToJsonElement(decoded) as? JsonArray
            ?: error("漫画阅读器图片列表不是 JSON 数组")
        val urls = array.map { element ->
            val raw = (element as? JsonPrimitive)?.contentOrNull
                ?: error("漫画阅读器图片地址不是字符串")
            resolveImage(raw)
        }.distinct()
        require(urls.isNotEmpty()) { "漫画阅读器没有返回图片" }
        require(urls.size <= maxPages) { "漫画阅读器图片数量超过安全上限" }
        return urls
    }

    private fun unpack(script: String): String {
        val left = script.indexOf("}('")
        require(left >= 0) { "漫画图片脚本不是受支持的打包格式" }
        val rightMarker = ".split('|'),0,{}))"
        val right = script.indexOf(rightMarker, left + 3)
        require(right > left) { "漫画图片脚本结构无效" }
        val packed = script.substring(left + 3, right).replace("\\'", "\"")
        val dataEnd = packed.indexOf("',")
        require(dataEnd >= 0) { "漫画图片脚本缺少数据表分隔符" }
        val data = packed.substring(0, dataEnd)
        val dictionaryStart = packed.indexOf('\'', dataEnd + 2)
        val dictionaryEnd = if (dictionaryStart >= 0) packed.indexOf('\'', dictionaryStart + 1) else -1
        require(dictionaryStart >= 0 && dictionaryEnd >= dictionaryStart) {
            "漫画图片脚本缺少词典"
        }
        val dictionary = packed.substring(dictionaryStart + 1, dictionaryEnd).split("|")
        return Regex("""\w+""").replace(data) { match ->
            val index = radix62Index(match.value)
            if (index !in dictionary.indices) match.value
            else dictionary[index].ifEmpty { match.value }
        }
    }

    private fun radix62Index(token: String): Int {
        var value = 0L
        for (character in token) {
            val digit = when (character) {
                in '0'..'9' -> character - '0'
                in 'a'..'z' -> character - 'a' + 10
                in 'A'..'Z' -> character - 'A' + 36
                else -> return -1
            }
            value = value * 62L + digit
            if (value > Int.MAX_VALUE) return -1
        }
        return value.toInt()
    }

    private fun decrypt(encoded: String, keyIndex: Int): String {
        require(keyIndex in keys.indices) { "漫画阅读器解密编号超出范围" }
        require(encoded.length in 1..512 * 1024) { "漫画阅读器加密数据长度无效" }
        val bytes = Base64.getMimeDecoder().decode(encoded)
        val key = keys[keyIndex].encodeToByteArray()
        for (index in bytes.indices) {
            bytes[index] = (bytes[index].toInt() xor key[index % key.size].toInt()).toByte()
        }
        return Base64.getMimeDecoder().decode(bytes).decodeToString()
    }
}
