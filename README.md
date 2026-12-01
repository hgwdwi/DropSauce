# 椿阅 · Tsubaki Reader

基于 [DropSauce](https://github.com/HuzaifaKhalid1311/DropSauce) 的 Android 小说与漫画阅读器分支，面向中文阅读体验、本地藏书、受限在线小说书源及统一书库管理。

**当前处于 Preview 候选验证阶段，尚未正式发布。** Android 8.0（API 26）及以上；实际设备兼容性仍需验收。

[本项目构建记录](https://github.com/hgwdwi/DropSauce/actions) · [使用指南](docs/USER_GUIDE_ZH.md) · [安装与升级](docs/INSTALL_ZH.md) · [隐私和备份](docs/PRIVACY_BACKUP_ZH.md)

## 功能范围

- 本地小说：EPUB 导入，TXT 转 EPUB（自动或指定编码），章节目录、位置跳转、书签/高亮及阅读设置。
- 漫画：本地漫画与受支持扩展的漫画阅读、横向/纵向/Webtoon 布局、页码跳转；PDF 导入转换为 CBZ。
- 实验性在线小说：导入并审查 Legado JSON 书源，受限规则解析、同源搜索与章节读取、在线收藏、阅读位置、书签和有限离线缓存。不是完整 Legado 兼容实现。
- 书库：本地与在线入口、书名及作者查询、分类、分组、在线标签、智能书架、批量管理。
- 阅读统计：阅读日历、目标、原生及匿名在线阅读时长、相关桌面组件。
- 阅读体验：简体中文、日语及英语资源，阅读主题、排版、目录导航与窄屏适配。
- 数据管理：原生选择性备份与恢复，明确选择的在线便携备份，恢复前归档审查。
- 继承自上游的 Mihon/Tsundoku APK 扩展、LNReader JS 插件、跟踪、应用锁、Google Drive 同步（GitHub flavor）等功能，具体第三方兼容性未全部重新验证。

以上为代码范围，不等于所有功能均已通过真机验收。未集成 GenieReader 或本地自定义 TTS 模型。

## 安装和下载

请从本分支对应的 GitHub Actions 成功运行记录下载 exact-SHA Preview 构建产物（若尚未过期）。压缩包应包含 APK、COMMIT.txt 和 SHA256SUMS.txt。使用前核对提交和 SHA-256，并检查 APK 签名。CI 通过不等于实际安装或长期运行验证通过。

Preview 包名为 `io.github.hgwdwi.tsubakireader.preview`；正式包名计划保留 `io.github.hgwdwi.tsubakireader`。不同包名独立安装；不同签名不可直接覆盖。不要为了安装而卸载仍保存阅读数据的旧版本。

本项目的正式签名证书尚未确认。上游项目的 APK 与证书不是本分支的安装或升级凭据。RC20 暂停应用内版本发现，扩展更新不受此项变更影响。

## 隐私与限制

系统备份排除在线书源、Cookie、在线书架、书签和进度；在线匿名统计使用免备份目录。主动便携备份不包含书源规则、Cookie、标签或含查询参数/片段/凭据的 URL；恢复需要预先登记的精确匹配书源。归档不是加密保险箱，恢复不是全局事务。请参阅[隐私与备份说明](docs/PRIVACY_BACKUP_ZH.md)。

本应用不内置小说或漫画内容。用户应只导入自己有权访问的文件和来源；扩展、书源及其服务的可用性、隐私政策和内容权利由各自提供方决定。

## 开发与验收

```sh
git submodule update --init --recursive
./gradlew :app:testGithubDebugUnitTest
./gradlew :app:lintGithubPreview
./gradlew :app:assembleGithubPreview
```

Windows 下使用 gradlew.bat。具体 SDK/NDK/CMake/JDK 要求以当前 Gradle 配置与候选 CI 为准。Preview 构建不自动发布。发布范围见 [RC20-A](docs/RC20_A_RELEASE_SCOPE.md)，验收证据规则见 [RC19-F](docs/RC19_F_ACCEPTANCE.md)。

## 来源与许可

本项目是独立分支，不代表上游官方发布。感谢 [DropSauce](https://github.com/HuzaifaKhalid1311/DropSauce)、[Kotatsu](https://github.com/KotatsuApp/Kotatsu)、[LNReader](https://github.com/LNReader/lnreader) 和 [Mihon](https://github.com/mihonapp/mihon) 开发者及社区。原始代码、资源及其版权声明应保留；上游截图不能当作本分支最新界面证据。

项目采用 [GNU GPL v3](LICENSE)。第三方依赖及素材可能具有各自的许可，正式分发前须完成对应源码、许可和归属审查。详见[分发与许可清单](docs/DISTRIBUTION_NOTICES.md)。
