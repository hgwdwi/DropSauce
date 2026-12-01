package org.koitharu.kotatsu.legado

/** Browser-only shortcuts; these are not represented as executable Legado rules. */
internal data class ExternalNovelSource(
    val name: String,
    val url: String,
)

internal object ExternalNovelSourceCatalog {
    val sites = listOf(
        ExternalNovelSource("小説家になろう", "https://syosetu.com/"),
        ExternalNovelSource("カクヨム", "https://kakuyomu.jp/"),
        ExternalNovelSource("ノベルアップ＋", "https://novelup.plus/"),
        ExternalNovelSource("青空文庫", "https://www.aozora.gr.jp/"),
        ExternalNovelSource("Project Gutenberg", "https://www.gutenberg.org/"),
        ExternalNovelSource("哔哩轻小说", "https://www.bilinovel.com/"),
        ExternalNovelSource("轻小说文库 / Wenku8", "https://www.wenku8.cc/"),
        ExternalNovelSource("Novelia · 轻小说机翻机器人", "https://n.novelia.cc/"),
        ExternalNovelSource("Novalpie · 韩轻机翻站", "https://novalpie.cc/"),
        ExternalNovelSource("ESJ Zone", "https://www.esjzone.cc/"),
        ExternalNovelSource("真白萌", "https://masiro.me/"),
        ExternalNovelSource("轻之国度", "https://www.lightnovel.fun/"),
        ExternalNovelSource("轻书架", "https://www.lightnovel.app/"),
        ExternalNovelSource("Z-Library", "https://zh.z-library.sk/"),
        ExternalNovelSource("刺猬猫", "https://www.ciweimao.com/"),
        ExternalNovelSource("菠萝包 / SF轻小说", "https://book.sfacg.com/"),
        ExternalNovelSource("番茄小说", "https://fanqienovel.com/"),
        ExternalNovelSource("百度贴吧", "https://tieba.baidu.com/"),
    )
}
