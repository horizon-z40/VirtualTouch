# 通信协议（VirtualTouch v1）

Mac 端与 Android 端通过 **WebSocket** 通信，消息体为 UTF-8 编码的 JSON。

- 默认端口：`8765`
- 角色：Android = Server，Mac = Client
- 每条请求需带 `id`（建议 UUID），服务端回执使用相同 `id` 便于客户端关联。

---

## 1. 握手（Server → Client）

连接建立后，Android 立即推送：

```json
{
  "type": "hello",
  "device": "Pixel 7",
  "screen": { "w": 1080, "h": 2400 },
  "version": 1
}
```

Mac 端收到后可据此校准坐标范围。

---

## 2. 点击（Client → Server）

```json
{
  "type": "tap",
  "x": 540,
  "y": 1200,
  "id": "8f1c-...."
}
```

字段：
- `x`, `y`：Android 物理像素坐标，`0 ≤ x ≤ screen.w`，`0 ≤ y ≤ screen.h`。
- `id`：可选但推荐，UUID 字符串。

---

## 3. 长按（可选，Client → Server）

```json
{
  "type": "long_press",
  "x": 540,
  "y": 1200,
  "duration": 800,
  "id": "..."
}
```

- `duration`：毫秒，缺省 `600`。

---

## 4. 心跳（Client → Server）

```json
{ "type": "ping", "id": "..." }
```

服务端回：
```json
{ "type": "pong", "id": "..." }
```

---

## 5. 回执（Server → Client）

成功：
```json
{ "type": "ack", "id": "...", "ok": true }
```

失败：
```json
{ "type": "ack", "id": "...", "ok": false, "error": "ACCESSIBILITY_NOT_ENABLED" }
```

常见 `error`：
- `ACCESSIBILITY_NOT_ENABLED`：用户尚未开启无障碍服务；
- `INVALID_COORDINATE`：坐标越界；
- `BAD_REQUEST`：JSON 解析失败 / 字段缺失；
- `INTERNAL_ERROR`：dispatchGesture 调用失败。
