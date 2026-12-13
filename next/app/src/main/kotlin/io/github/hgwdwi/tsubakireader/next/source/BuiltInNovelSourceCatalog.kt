package io.github.hgwdwi.tsubakireader.next.source

/**
 * Native static-only ESJ Zone adapter.
 *
 * Selector patterns were checked against the public ESJ Zone DOM and short CSS-rule patterns
 * in jiwangyihao/source-j-legado (MPL-2.0):
 * https://github.com/jiwangyihao/source-j-legado/blob/main/esjzone.json
 * This file does not redistribute that complete source pack or any of its JavaScript rules.
 * Search is tag-based, not unrestricted full-text search. Only HTTPS GET and CSS are used.
 */
object BuiltInNovelSourceCatalog {
    private val sourcePack = """
        [
          {
            "bookSourceName": "ESJ Zone 标签搜索（内置）",
            "bookSourceUrl": "https://www.esjzone.one",
            "bookSourceType": 0,
            "bookSourceGroup": "内置轻小说",
            "bookSourceComment": "内置静态 CSS/GET 适配。选择器参考公开页面结构及 jiwangyihao/source-j-legado 的短 CSS 规则片段（MPL-2.0）；不转载完整书源包或 JavaScript。关键词按标签查询；部分章节可能要求登录或受站点访问限制。不绕过登录或付费内容。",
            "enabled": false,
            "searchUrl": "/tags/{{key}}/{{page}}.html",
            "ruleSearch": {
              "bookList": "@css:div.col-xl-9.col-lg-8.p-r-30 > div.row > div || .product-item",
              "name": "@css:.card-title a, .product-title@text",
              "author": "@css:.card-author a@text",
              "bookUrl": "@css:div > div > div > h5 > a, .product-title > a@href",
              "coverUrl": "@css:.main-img img@data-src",
              "lastChapter": "@css:div > div > div[class=card-ep mt-2]@text||@css:.book-ep a@text",
              "checkKeyWord": "魔法"
            },
            "ruleBookInfo": {
              "name": "@css:div.col-md-9.book-detail > h2@text",
              "author": "@css:.list-unstyled.mb-2.book-detail > li:nth-child(2) a@text",
              "intro": "@css:div.description@text",
              "coverUrl": "@css:div.col-md-3 > div > a > img@src"
            },
            "ruleToc": {
              "chapterList": "@css:#chapterList a[data-title]",
              "chapterName": "@css:@text",
              "chapterUrl": "@css:@href"
            },
            "ruleContent": {
              "content": "@css:div.forum-content.mt-3,div.d_post_content.j_d_post_content@all"
            }
          }
        ]
    """.trimIndent()

    fun records() = LegadoSourcePackImporter.parse(sourcePack.encodeToByteArray()).first

    fun isBuiltIn(sourceId: String): Boolean = records().any { it.id == sourceId }
}
