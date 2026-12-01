# 安装与升级（Preview）

## 下载与核验

从 [本仓库 Actions](https://github.com/hgwdwi/DropSauce/actions) 选择对应候选提交、成功工作流及尚未过期的 Preview artifact。解压到单独目录，核对 COMMIT.txt 与工作流的候选提交，再核对 SHA256SUMS.txt 中 APK 文件名及哈希。在 PowerShell 可运行：

```powershell
Get-Content .\COMMIT.txt
Get-Content .\SHA256SUMS.txt
Get-ChildItem -File *.apk | Get-FileHash -Algorithm SHA256
```

哈希一致只说明下载文件与记录一致，不证明来源或签名可信。通过 Android SDK Build Tools 的 apksigner verify --print-certs 和 aapt dump badging 检查实际 APK。不要把上游项目证书当作本分支证书。

## 包名与覆盖安装

| 类型 | 包名 |
|---|---|
| Production | io.github.hgwdwi.tsubakireader |
| Preview | io.github.hgwdwi.tsubakireader.preview |
| Debug | io.github.hgwdwi.tsubakireader.debug |

最低 Android 8.0；实际设备兼容性待验收。当前源码 versionName 1.2.0、versionCode 84，不能单靠名称判断是否更新。不同包名的数据不共享。不同签名不能直接覆盖，CI 临时 debug key 可能变化。

先备份有价值的数据并确认能恢复。在独立测试设备或测试资料空间使用可信的旧 APK 作为参考，运行 scripts/verify_rc20_upgrade.py。生产升级必须有更高 versionCode；Preview 等版本号比较需显式使用 --allow-equal-preview-version。具体命令与 SDK 配置见 [RC20-B](RC20_B_SIGNING_UPGRADE.md)。检查工具不执行安装，不验证所有系统安装约束，也不证明数据保留。遇到签名冲突请停止，不能以卸载或清数据绕过。

## 更新

RC20 暂停应用本身的版本发现，尚无独立生产签名及正式分发通道。扩展更新是另一机制。只使用本仓库明确标识的候选构建，实际发布时以经过签名核验的正式公告为准。不要从上游下载页误装其他项目 APK。

Preview 不是正式发布。实际覆盖安装及重要数据保留、真机测试仍需独立验收。
