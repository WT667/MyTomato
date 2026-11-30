<div align="center">

# 我的番茄 🍅

番茄畅听 / 番茄免费小说 / 红果短剧 — 三合一净化 LSPosed 模块

![API](https://img.shields.io/badge/libxposed-API%20102-3B7CF6?style=flat-square)
![minSdk](https://img.shields.io/badge/minSdk-26-34B96F?style=flat-square)
![Android](https://img.shields.io/badge/Android-8.0%2B-34B96F?style=flat-square)
![Release](https://img.shields.io/github/v/release/WT667/MyTomato?style=flat-square&color=E5534B)

[**下载最新版**](https://github.com/WT667/MyTomato/releases/latest)

</div>

## 功能

| 应用 | 包名 | 净化内容 |
| --- | --- | --- |
| 番茄畅听 | `com.xs.fm` | VIP 免听、语音广告拦截、金币与促销浮层、"我的"页净化、畅听时长伪装 |
| 番茄免费小说 | `com.dragon.read` | 首页/书架/底栏精简、阅读页净化、广告与弹窗拦截、开屏自动跳过 |
| 红果免费短剧 | `com.phoenix.read` | 精简底部 tab、去悬浮球、沉浸清屏、默认画质与倍速 |

## 适配与兼容

| 应用 | 实测版本 | 为什么还能跨版本 |
|---|---|---|
| 番茄免费小说 | `7.4.7.32` | 首页、书架、底栏、阅读页的定位靠视图结构与文案，不背资源 id；广告行按方法形状认（非静态、返回 View、单参数） |
| 番茄畅听 | `6.8.0.32` | 40+ 处 hook；语音广告等关键项在候选类名全落空时，按「业务包前缀 + 方法形状」扫描 dex 兜底 |
| 红果免费短剧 | — | 按底栏 tab 枚举名（`VideoSeriesFeedTab` / `BookStore` / `MyProfile`）识别 |

番茄每版都会重新混淆类名与资源 id，所以不承诺"全版本通杀"：

- 视图 / 文案类净化通常换小版本照样生效
- 混淆类名 / 资源 id 类会失效，日志里会点名（成功 `✅ 已挂载`，失败 `❌ + 类名`），按日志补候选名即可
- 主界面状态卡会显示**实际注入的宿主版本号**（如 `番茄畅听 6.8.0.32 · 12-01 10:11 完成注入`），报问题时一眼能看出差在哪

## 特性

- **无开关设计**：功能固定全开，只由 LSPosed 总开关控制，不写应用内配置
- **静态作用域**：三个包名随模块声明，安装后无需手动勾选
- **状态自证**：目标 App 启动即提示「MyTomato 已生效」，模块首页同步显示启用状态
- **多进程安全**：子进程不会重复打扰，提示只在主进程出现一次
- **极简界面**：模块状态、三张应用卡、构建时间，没有多余入口

## 使用

1. 安装 APK（Android 8.0 及以上，需 LSPosed 框架 API ≥ 102）
2. 在 LSPosed 中启用本模块
3. 强制停止目标 App（不是切后台，要彻底结束进程）
4. 重新打开目标 App，看到「MyTomato 已生效」即表示注入成功

> 模块首页的绿勾代表已成功注入过；若为橙色感叹号，请确认模块已启用并重新冷启动目标 App。

## 技术实现

- **框架**：libxposed API 102 现代模块，`META-INF/xposed/` 声明 `staticScope`、`scope.list`、`java_init.list`
- **Hook 分发**：`onPackageReady` 后按包名分发到各自的 Hook 集合，宿主 ClassLoader 直连
- **净化方式**：宿主方法层返回 null/false 让 View 不创建；反射 `AcctUserModel` 解除会员限制；Activity 生命周期 + 文本过滤拦广告
- **跨进程通信**：`ContentProvider`（authority `com.tomatocleaner.config`）回写注入状态，模块首页读取展示
- **构建时间**：编译期注入 `BuildConfig.BUILD_TIME`（`Asia/Shanghai`），随包展示真实打包时刻

## 构建

```bash
./gradlew :app:assembleDebug
```

推送到 `main` 会自动触发 GitHub Actions 构建，产物在 Actions 页面下载。

## 目录结构

```
app/src/main/
├── java/com/tomatocleaner/
│   ├── hook/          # 按目标 App 拆分的 Hook 实现
│   ├── api/           # libxposed 兼容层
│   ├── ui/            # 模块界面
│   └── ConfigProvider.java
├── res/               # 布局、图标、文案池
└── resources/META-INF/xposed/   # 模块声明
```

## 声明

本项目仅供个人学习与研究使用，请于下载后 24 小时内删除，不得用于任何商业用途。使用产生的任何后果由使用者自行承担。

---

<div align="center">

幸福没有定义，满足即是真谛 —— by 梧桐鸭

</div>
