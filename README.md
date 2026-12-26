# 流量杀手 Android

使用 JDK 17、Android SDK 34 和 Build Tools 34.0.0。通过 ANDROID_HOME 或 local.properties 配置 SDK 路径。项目使用 Gradle Wrapper 8.9，首次运行需要联网下载构建依赖。根目录旧的 gradle.zip 不参与构建。

在 Windows PowerShell 中运行

```powershell
.\gradlew.bat :app:clean testDebugUnitTest assembleDebug lintDebug
```

macOS 和 Linux 使用 ./gradlew 替代 .\gradlew.bat。调试安装包位于 app/build/outputs/apk/debug/app-debug.apk。正式分发前需单独配置发布签名。

## 测试与计量

- 请选择自有或获授权的 HTTP/HTTPS 测试地址。下载会反复进行。建议先填写较小的流量上限。
- 沿用原有二进制换算，1 GB 按 1,073,741,824 字节计。留空或填 0 表示不限量。上限针对应用读取的响应正文，网络缓冲、请求头、握手、重传等可能使实际流量更高。
- 用本地服务验证时，可通过 adb reverse tcp:18721 tcp:18721 映射端口，选择自定义地址 http://127.0.0.1:18721/test。让本机该端口持续返回测试数据。上限为 0.005 GB 时，预期显示 5.1 MB，速度归零，按钮恢复为“开始测试”。
- 单元测试位于 app/src/test，覆盖并发额度、短读与异常、取消、地址和上限校验。测试无需访问公网节点。

## 国内测速节点

预设包含百度 CDN、腾讯云、华为云、网易和火山引擎。后四个镜像使用相同版本的软件包索引，便于比较。实际 CDN 路由由运营商和服务商调度。参考 [speedtest-cn](https://github.com/sanqiushu/speedtest-cn) 的国内镜像选择方式。请遵守镜像站使用规则，避免持续占用公共资源。
