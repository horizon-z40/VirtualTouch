# VirtualTouch — Android

> WebSocket 服务端 + 无障碍服务，接收 Mac 端指令并在屏幕指定坐标执行点击。

## 构建

```bash
cd android
# 首次需要生成 Gradle Wrapper（仅一次，需本地有 Gradle）
gradle wrapper --gradle-version 8.5
./gradlew assembleDebug
# 或在 Android Studio 中直接打开此目录并 Run（IDE 会自动准备 Wrapper）
```

要求：
- Android Studio Hedgehog (2023.1) 或更新
- JDK 17
- Android Gradle Plugin 8.2+

## 运行

1. 安装 APK → 启动 App；
2. 主界面点击「Open Accessibility Settings」开启无障碍服务；
3. 主界面会显示 WebSocket 监听地址，例如 `ws://192.168.1.23:8765`；
4. Mac 端使用该地址连接即可。

## 模块结构

```
app/src/main/java/com/virtualtouch/
├── MainActivity.kt              UI 主界面
├── WsServerService.kt           前台服务（持有 WebSocketServer）
├── TapAccessibilityService.kt   无障碍服务（dispatchGesture）
├── TapBus.kt                    单例总线
└── NetUtils.kt                  获取本机 WiFi IP
```

## 自测

```bash
# 安装 wscat: npm i -g wscat
wscat -c ws://<手机IP>:8765
> {"type":"tap","x":540,"y":1200,"id":"test"}
```
