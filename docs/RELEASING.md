# 自动发版

`.github/workflows/release.yml` 会在 GitHub Actions 上构建已签名的公开版 APK，并创建 GitHub Release。

## 触发方式

### 手动触发（日常使用）

1. 打开仓库的 **Actions → Android Release → Run workflow**
2. 填写 `tag`，格式必须是 `vX.Y.Z`，例如 `v1.1.1`
3. 按需要勾选 `pre-release` 或 `dry-run`
4. 运行

`dry-run` 只构建并上传 Actions artifact，不创建 Release，用于确认流水线可用。

### 推送 tag

```bash
git tag v1.1.1
git push origin v1.1.1
```

推送 `v*` tag 会触发同一套构建，并使用该 tag 创建 Release。

## 流水线内容

- JDK 17 + Android SDK 35 / Build Tools 35.0.0
- `testDebugUnitTest`
- `lintDebug`
- `assembleRelease`，公开版包名 `cn.qwenpaw.android.open`
- 校验 APK 的 v2/v3 签名;应用内更新只读取正式 Release 的 `QwenPaw-Android-<version>.apk` 和同名 `.sha256`
- 生成 `QwenPaw-Android-<version>.apk` 和对应 SHA-256 文件
- 上传 Actions artifact（保留 30 天）
- 创建 GitHub Release，自动生成 release notes

`tag` 去掉前缀 `v` 后作为应用的 `versionName`。Release 的 `versionCode` 现在由版本号确定映射：

```text
versionCode = 1,000,000 + major*10,000 + minor*100 + patch
```

例如 `v1.2.3` → `1,010,203`。1,000,000 的基数高于旧 debug 时间戳范围（100000..899999），因此新 Release 一定能覆盖旧 debug 包；同一 tag 重跑也得到同一个 versionCode。版本号每段限制为 0..99。

## 签名

使用专用 release keystore，密钥材料保存在仓库 Actions Secrets：

| Secret | 内容 |
| --- | --- |
| `QWENPAW_SIGN_STORE_BASE64` | keystore 文件的 Base64 |
| `QWENPAW_SIGN_STORE_PASSWORD` | keystore 密码 |
| `QWENPAW_SIGN_ALIAS` | key alias |
| `QWENPAW_SIGN_KEY_PASSWORD` | key 密码 |

keystore 和密码的本地备份在 `delivery/signing/`（已被 `.gitignore` 排除），**不要提交，也不要删除**。丢失 keystore 后无法再给已安装用户提供可覆盖升级的 APK。

当前签名证书 SHA-256：

```text
951f79104ea6d42cfd788f8128923282667e98797440ed0055f2fecba268117f
```

### 首次安装注意

这是新生成的签名证书，与之前的 debug 签名测试包，以及旧公开版 1.1.0 的签名（`5c978f...`）不同。首次安装这版 Release 前需要卸载旧包；之后同一签名的版本可以直接覆盖升级。

## 版本与产物

- 版本号来自 tag：`v1.2.0` → `1.2.0`
- APK 资产名：`QwenPaw-Android-1.2.0.apk`
- 校验文件：`QwenPaw-Android-1.2.0.apk.sha256`
- Release 默认是正式版本；勾选 `pre-release` 则标记为预发布
