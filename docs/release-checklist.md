# DRIFT · 发布检查清单（S7）

每次准备侧载发布或对外分发前，必须逐条核对并记录证据；未实际执行的项必须明确标注「未验」，不得勾为通过。

## 1. 版本与构建配置

- [ ] 核对 [version.properties](../version.properties) 中的 `VERSION_CODE`（严格递增）与 `VERSION_NAME`（单一来源）。
- [ ] 确认 `keystore.properties` 位于本地且未被 git 跟踪（`git status` 不含任何 `.jks` / `.keystore` / `keystore.properties`）。
- [ ] 确认 release 签名密钥与离线备份一致（丢失后只能更换 `applicationId` 重发）。
- [ ] 确认 [app/build.gradle.kts](../app/build.gradle.kts) 中 `release` 启用了 `isMinifyEnabled = true` 与 `isShrinkResources = true`。
- [ ] 确认 [gradle/verification-metadata.xml](../gradle/verification-metadata.xml) 存在且 SHA-256 校验通过。

## 2. 自动化构建与测试门槛

- [ ] 运行 `.\gradlew.bat :app:assembleRelease :app:testReleaseUnitTest :app:lintRelease` 全部通过（Lint 0 error）。
- [ ] 运行 `.\build.cmd`（`:app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest`）全绿。
- [ ] 运行仪器测试（含 Room 全部迁移链 `v1→v2→v3→v4→v5→v6`、回收站、备份导出导入、雾规则、语义契约、50 任务不堆叠与逾期冗余编码），日志记录 `OK (N tests)` 且 0 失败。
- [ ] 运行 `git diff --check` 无空白/格式错误。

## 3. 权限与隐私一致性

- [ ] 核对合并后的 Release `AndroidManifest.xml`：仅声明 `INTERNET`、`ACCESS_COARSE_LOCATION` 与 `REQUEST_INSTALL_PACKAGES`（无 `ACCESS_FINE_LOCATION`），`android:allowBackup="false"` 且保留 `backup_rules.xml` 与 `data_extraction_rules.xml`，`FileProvider` 仅暴露 `cache/updates/`。
- [ ] 核对 [docs/privacy-policy.md](privacy-policy.md)、[README.md](../README.md) 与应用内「使用指引」描述一致，无未实现承诺（不承诺通知/提醒、云同步、加密备份或后台周期任务）。

## 4. 真机与兼容性验收

- [ ] 在最低支持版本 **Android 8.0（API 26）** 上安装 Release APK 并完成冒烟（新建/编辑/整天与截止逾期/完成/回收站找回/放进雾与转正/导出与导入 JSON）。
- [ ] 在高版本 **Android 15/16（API 35/36）** 或真机上安装 Release APK 并完成上述冒烟，确认边缘安全区与系统返回手势正常。
- [ ] 真机开启 TalkBack 完成一次实机无障碍走查（分类气泡、任务气泡自定义操作、清晰视图与减少动效开关）。
- [ ] 确认系统「移除动画」或省电模式开启时星场动效自动静止。

## 5. 侧载交付物（阶段 1）

- [ ] 记录已签名 Release APK 文件名与大小。
- [ ] 计算并公布 APK 的 `SHA-256` 校验值（`certutil -hashfile <apk> SHA256` 或 `sha256sum`），在上传至 GitHub Releases 时一并附上 `.sha256` 校验文件（或在 Release 正文写明 `SHA-256: <64位十六进制>`），以便客户端自动完成 SHA-256 校验。
- [ ] 使用 `apksigner verify --print-certs <apk>` 记录并公布签名证书 SHA-256 指纹。
- [ ] 在发布说明与 README 中注明：**从开发调试包（`app-debug.apk`）切换到正式签名发布包需要卸载重装**（先通过「备份与迁移」导出 JSON，重装后再导入）。
- [ ] 确认根目录 [LICENSE](../LICENSE) 随版本一并发布，并打好 git tag。
