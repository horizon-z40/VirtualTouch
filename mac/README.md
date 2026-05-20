# VirtualTouch — Mac

> 菜单栏小应用：注册全局快捷键，按下后通过 WebSocket 通知 Android 在指定坐标点击。

## 构建

需要：
- macOS 13+
- Xcode 14+
- [XcodeGen](https://github.com/yonaskolb/XcodeGen)（用于一键生成 `.xcodeproj`）

```bash
# 1. 安装 XcodeGen（仅需一次）
brew install xcodegen

# 2. 生成 Xcode 工程
cd mac
xcodegen generate

# 3. 打开
open VirtualTouch.xcodeproj
```

Xcode 第一次打开时会自动通过 SPM 拉取 `KeyboardShortcuts` 与 `Starscream`。

## 直接 swift run？

本工程是 **SwiftUI macOS App + 菜单栏 MenuBarExtra**，目前依赖 AppKit 与 macOS app bundle，所以**不能**用 `swift run` 直接运行，必须通过 Xcode。

## 运行

1. Cmd+R 启动 → 菜单栏右上角出现 VirtualTouch 图标；
2. 点击图标 → Settings → 填入 Android 端显示的 IP / 端口 → Connect；
3. Presets 中点 + 添加预设：名称、X、Y、快捷键；
4. 在任意应用中按下快捷键即可完成远程点击。

## 项目结构

```
mac/
├── project.yml                       XcodeGen 配置
├── VirtualTouch/
│   ├── VirtualTouchApp.swift         @main + MenuBarExtra
│   ├── AppState.swift                ObservableObject (连接/预设状态)
│   ├── WSClient.swift                Starscream 客户端
│   ├── HotkeyManager.swift           KeyboardShortcuts 绑定
│   ├── Preset.swift                  数据模型
│   ├── PresetStore.swift             UserDefaults 持久化
│   ├── ContentView.swift             菜单栏面板
│   ├── SettingsView.swift            设置窗口
│   ├── Info.plist
│   └── VirtualTouch.entitlements
└── README.md
```
