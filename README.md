# Andrex

**简体中文** | [English](README.en.md)

Andrex（Android + Rex）是一个完全原生的 Android 客户端，通过 SSH 连接 [Rex](https://www.superlogical.com/rex/docs/what-is-rex) 服务端，用来在手机上做 vibe coding 和远程控制电脑。

- Kotlin + Jetpack Compose，不依赖 Flutter/WebView。
- 终端渲染使用 `org.connectbot:termlib`（libvterm）。
- SSH 使用 `sshj`，控制与终端数据 WebSocket 直接跑在 SSH 通道里。
- 支持 frp/NAT 中转：只要 SSH 端口能连上即可，例如 `ssh://user@example.com:6022`。
- 中英双语，跟随系统语言；手机与平板布局。

> 本项目是非官方第三方客户端，与 Superlogical / Rex 官方无关。

## 功能

- 主机管理：名称、地址、端口、用户名、密码，可自定义 `rex` 命令与 `REX_SERVER`。
- 主机密钥 TOFU 固定：`SHA256:` 指纹与 OpenSSH `ssh-keygen -lf` 一致。
- 密码使用 Android Keystore AES/GCM 加密保存。
- 会话列表、窗口与面板（分屏）切换、重命名、关闭、销毁。
- 终端：256 色/真彩色、光标、字体缩放、点击链接。
- 快捷键栏：Esc/Tab/Ctrl/方向键/PageUp/PageDown 等，可拖动自定义顺序。
- 提示词输入栏：一键把文本发给 agent 终端。
- 全屏 TUI（agent CLI、less、htop 等）支持触摸滑动滚动：应用开启鼠标上报时发送滚轮事件，否则回退为 PageUp/PageDown。
- 画面刷新：工具栏刷新按钮、回到前台自动刷新、进入会话后自动按本机尺寸重新同步，解决 PC/手机多端切换后的画面错乱。
- 端口转发（本地 `127.0.0.1`）、程序状态、连接 RTT、连接日志与分阶段耗时。
- 可选 Tailscale 提示与快捷入口。
- 应用退到后台 60 秒后断开连接；Rex 会话继续在服务端运行，回到前台自动重连。

## 环境要求

- Android 7.0（API 24）及以上。
- 远程机器可通过 SSH 登录，并且已安装/运行 Rex（`rex` 在 PATH、`~/.local/bin`、Homebrew 或 `Rex Server.app` 内均可，也可在主机里自定义命令）。
- 使用 frp 等中转时，只需要把 SSH 端口映射到公网；客户端把它当作普通 SSH 连接。

## 安装

从 `release/` 目录安装：

```sh
adb install -r release/andrex-1.0.apk
```

也可以把 APK 传到手机后直接打开安装。校验文件见 `release/SHA256SUMS`：

```sh
shasum -a 256 -c release/SHA256SUMS
```

> 当前发布包使用 debug 签名，便于直接安装体验。若要正式分发，请配置自己的 release 签名后再构建。

## 使用

1. 在主机页点击 `+`，填写地址、端口、用户名和密码；保存。
2. 首次连接会显示主机密钥指纹，确认与服务器一致后信任。
3. 连接成功后进入会话列表，选择会话和面板即可打开终端。
4. 终端页顶部浮动栏：返回、打开窗口/面板层级、刷新画面。
5. 底部为快捷键栏和提示词输入栏；快捷键顺序可在右侧调音图标中拖动调整。
6. 多端同时使用（例如 PC 与手机）时，回到手机会自动刷新；也可手动点刷新按钮。

## 构建

要求：

- JDK 21
- Android SDK Platform 37.1、Build-Tools 37.0.0
- Gradle Wrapper（仓库自带）

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
export ANDROID_HOME=$HOME/Library/Android/sdk
./gradlew :app:assembleRelease
```

产物：`app/build/outputs/apk/release/app-release.apk`。

运行单元测试：

```sh
./gradlew :app:testDebugUnitTest
```

## 工作原理

- `SshTransport` 建立一个 SSH 连接，自动探测远端 `rex` 并执行 `rex __internal dial-stdio`，在其上打开控制与终端数据两条 WebSocket 通道。
- `RawWebSocket` 实现 RFC 6455（掩码、分片、ping/pong、20 秒保活、RTT 测量）。
- `RexConnection` 实现 `rex.control.v1`：hello/welcome、请求响应、事件、`session.bootstrap`、重连令牌与指数退避重连。
- `RexDataConnection` 实现 `rex.data.terminal.v1`：ticket、二进制 HELLO、WELCOME nonce、`GHOSTSNP` 快照边界与后续增量 VT 字节。
- `TerminalSession` 用 `com.superlogical.terminal.format(format: "vt")` 重建屏幕，然后消费增量 VT；输入走 `terminal.write`，尺寸变化走 `terminal.resize`。
- 刷新时会先重新上报本机行列并重新 own_block，再拉取快照；刷新期间到达的增量字节会缓存后顺序补放，避免快照与增量交叉。
- `TerminalModeTracker` 解析 VT 流里的全屏/鼠标模式，决定触摸滑动是发送滚轮还是 PageUp/PageDown。
- `AppViewModel` 管理主机、会话、视图、面板状态、端口、日志、RTT 与阶段耗时。

## 安全说明

- 密码通过 Android Keystore 生成的 AES/GCM 密钥加密后保存在本机。
- 主机密钥首次信任后固定，后续指纹变化会要求重新确认。
- 应用没有统计、遥测或第三方上报，只主动连接你配置的 SSH 主机。

## 目录结构

```
app/src/main/java/com/hrex/rexnative/
  net/     SSH、WebSocket、Rex 控制/数据协议
  term/    终端会话、VT 模式跟踪
  state/   主机存储、凭据加密、AppViewModel
  ui/      Compose 页面与组件
  model/   数据模型
app/src/main/res/values{-zh}/  英文/中文字符串
release/   预构建 APK 与 SHA256
```

## 已知限制

- 仅支持密码认证，暂不支持私钥、跳板机和文件传输。
- 没有前台常驻服务；退到后台 60 秒后断开（服务端会话不中断）。
- 终端能力取决于 termlib/libvterm 的渲染支持。
- 发布 APK 使用 debug 签名。

## 许可证

本项目使用 [MIT License](LICENSE) 开源。

Copyright (c) 2026 hihu

## 致谢

- [Rex](https://www.superlogical.com/rex)
- [ConnectBot termlib](https://github.com/connectbot/termlib)（libvterm）
- [sshj](https://github.com/hierynomus/sshj)
- [Bouncy Castle](https://www.bouncycastle.org/)
