# 使用指南

## 一、Android 端

### 1. 安装

- 用 Android Studio 打开 `android/` 工程；
- 连接手机（建议 Android 7.0 / API 24 及以上）→ Run。

### 2. 开启无障碍服务（关键步骤）

App 主界面会显示「无障碍服务：未开启」，点击「Open Settings」→
进入系统：**设置 → 无障碍 → 已下载的服务 → VirtualTouch → 开启**。

> 部分国产 ROM 路径可能是「设置 → 更多设置 → 无障碍 → VirtualTouch」。
> 开启后 App 主界面状态会变成「已开启」。

### 3. 后台保活

- 在系统「电池 / 自启动管理」中允许 VirtualTouch 自启；
- 关闭对该 App 的「省电策略 / 后台冻结」。

### 4. 确认局域网信息

主界面会显示当前 WiFi IP 与端口（默认 `8765`），形如：

```
ws://192.168.1.23:8765
```

## 二、Mac 端

### 1. 安装

- 用 Xcode 14+ 打开 `mac/VirtualTouch/VirtualTouch.xcodeproj`；
- 第一次会自动通过 SPM 拉取 KeyboardShortcuts、Starscream；
- Run（菜单栏会出现一个图标）。

### 2. 连接 Android

- 菜单栏图标 → Settings；
- 「Server」分区填入 Android 显示的 IP 与端口 → Connect；
- 成功后菜单栏图标会变成绿色。

### 3. 配置预设

- 「Presets」分区点「+」新增一行：
  - **Name**：预设名（任意）；
  - **X / Y**：Android 屏幕坐标（物理像素）；
  - **Shortcut**：点击 Record，按下你想绑定的快捷键组合（如 ⌃⌥⌘1）。
- 保存后即可使用：随时随地按下该快捷键，Android 端会在 (X, Y) 执行一次点击。

### 4. 测试

- 每行右侧的「▶」按钮可手动触发该预设，无需快捷键；
- 「Send Test Tap」按钮可向 Android 发送 (100, 100) 测试点。

## 三、常见问题

| 现象 | 排查 |
| --- | --- |
| Mac 显示「Disconnected」一直重连 | 检查 Android 是否同一 WiFi、是否被防火墙拦截 |
| 已连接但点击无反应 | Android 主界面看「无障碍服务」是否已开启 |
| 坐标点错了 | 用 Android 「开发者选项 → 指针位置」查看真实像素坐标 |
| 关屏后失效 | 部分 ROM 锁屏会冻结无障碍，请保持亮屏或调整电源策略 |
