package io.github.hgwdwi.tsubakireader.next.source

/**
 * First-party authored, static-rule light-novel source presets.
 *
 * ESJ Zone is exposed as a tag-search source, not a claim of unrestricted full-text search.
 * Its source rules use only HTTPS GET and CSS selectors; imported JavaScript is never executed.
 */
object BuiltInNovelSourceCatalog {
    private val sourcePack = """
        [
          {
            "bookSourceName": "ESJ Zone 标签搜索（内置）",
            "bookSourceUrl": "https://www.esjzone.one",
            "bookSourceType": 0,
            "bookSourceGroup": "内置轻小说",
            "bookSourceComment": "内置静态 CSS/GET 适配。搜索关键词按 ESJ Zone 标签查询；部分章节可能要求登录或受站点访问限制。不会执行站点脚本、绕过登录或访问付费内容。",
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
              "content": "@css:div.forum-content.mt-3@text||@css:div.d_post_content.j_d_post_content@text"
            }
          }
        ]
    """.trimIndent()

    fun records() = LegadoSourcePackImporter.parse(sourcePack.encodeToByteArray()).first
}
