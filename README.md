# VirtualTouch

> Mac 按一个快捷键，Android 屏幕上指定坐标就被点了一下 —— 即使你正在用别的 App。

VirtualTouch 由两端组成：

| 端 | 形态 | 角色 |
| --- | --- | --- |
| **Mac** | 菜单栏 SwiftUI 小应用 | WebSocket 客户端 + 全局快捷键监听 |
| **Android** | 普通 App（无需 Root） | WebSocket 服务端 + 无障碍服务执行点击 |

---

## 工作原理

```
┌─────────────────────────┐     WebSocket(JSON)     ┌──────────────────────────┐
│  Mac 菜单栏 App         │  ───────────────────►   │  Android App             │
│  - 全局快捷键            │   {type:"tap",x,y}      │  - WebSocket Server      │
│  - 多预设(快捷键↔坐标)   │                          │  - AccessibilityService  │
│  - WebSocket Client     │                          │  - dispatchGesture(x,y)  │
└─────────────────────────┘                          └──────────────────────────┘
```

- Mac 与 Android 在**同一局域网**下通信；
- Android 端依托系统的「无障碍服务（AccessibilityService）」，使用 `dispatchGesture` API 在任意 App 之上执行模拟点击，**无需 Root**；
- Mac 端通过菜单栏小应用管理多组「快捷键 ↔ 坐标」预设。

详见 [docs/protocol.md](docs/protocol.md) 与 [docs/setup.md](docs/setup.md)。

---

## 仓库结构

```
VirtualTouch/
├── android/                    # Android Studio 工程（Kotlin）
├── mac/VirtualTouch/           # Xcode SwiftUI 工程（Swift）
├── docs/                       # 协议与使用文档
└── README.md
```

---

## 快速开始

### 1. Android

1. 用 Android Studio 打开 `android/` 工程，连接手机 → Run；
2. 首次启动后进入「设置 → 无障碍 → VirtualTouch」开启服务；
3. App 主界面会显示当前 IP 与端口（默认 `8765`）。

### 2. Mac

1. 用 Xcode 打开 `mac/VirtualTouch/VirtualTouch.xcodeproj`，Run；
2. 在菜单栏点击图标 → 输入 Android 端的 IP / 端口 → Connect；
3. 在 Settings 中添加预设：名称、X、Y、绑定快捷键；
4. 在任意位置按下快捷键，Android 屏幕上对应坐标就会被点击。

---

## 注意事项

- Mac 与 Android 必须在同一局域网；公司/酒店 WiFi 若启用 AP 隔离会断网；
- (x, y) 是 **Android 物理像素坐标**，不同设备分辨率不同，需要分别配置；
- 部分国产 ROM 会强制结束后台服务，请把 Android App 加入「自启动 / 后台保活」白名单；
- 全局快捷键由 [KeyboardShortcuts](https://github.com/sindresorhus/KeyboardShortcuts) 注册，不需要 macOS 辅助功能权限。

---

## License

MIT
