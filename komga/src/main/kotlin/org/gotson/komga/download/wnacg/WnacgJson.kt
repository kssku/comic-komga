package org.gotson.komga.download.wnacg

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper

/** 极小的 JSON 助手：把字符串解成 JsonNode，失败时给出可读错误 */
object WnacgJson {
  private val mapper = ObjectMapper()

  fun parse(text: String): JsonNode =
    try {
      mapper.readTree(text)
    } catch (e: Exception) {
      throw IllegalStateException("响应不是 JSON：${text.take(200)}", e)
    }

  fun toMap(node: JsonNode): Map<String, Any?> = mapper.convertValue(node, Map::class.java) as Map<String, Any?>
}
