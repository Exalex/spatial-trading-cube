# 💎 仿真交易室 MR · 官方空间 MR 多窗口 3D 盯盘 × 2006 证券营业部仿真大厅彩蛋（V13.2）

> **【PICO Space Program 参赛作品】**  
> **PICO Space Pro (PICO OS 6) 原生 Shared Space MR 多窗口盯盘 + 沉浸彩蛋** · Package: `com.picoapp.spatialtradingcube` (`13.2.0`)  
> **技术栈**: PICO CLI + **PICO Spatial SDK `6.3.4`** (`Kotlin` + `Jetpack Compose Spatial` + `Form.Volumetric` 多窗 3D ECS PBR + `ObjectAudioComponent` 空间音频 + `WorldAnchor` 6DoF 持久化)  
> **主体功能**: PICO 官方 Shared Space 空间里的 MR 多窗口盯盘（桌边控台 + 4 扇独立 3D 立体 K 线体积挂件窗 + 异动归因副窗）
> **沉浸彩蛋（COS 游戏）**: 一键切入 2006 中国证券营业部黑底红绿 LED 仿真大厅（5.53m×1.61m 大屏 + 前排看盘座双 CRT + 夜间大屏）
> **合规声明**: 纯公开行情三维可视化与财经资讯聚合工具 · 不提供交易下单 · 免填私钥 · 非投资建议（*Read-only public market data visualization only, not financial advice.*）

---

## 🌟 为什么重构为 V10（对标 PICO Space Program 核心评审维度）

在真实的混合现实办公场景里，用户**正眼前 0° 永远是电脑串流、浏览器或代码编辑器等主工作窗口**——盯盘工具绝不能一启动就用 Full Space 霸占正中视野。

V10 基于 PICO Spatial SDK `6.3.4` 原生多窗口容器体系重构为 **「Shared Space 分布式多窗口 + 3D 体积排阵 + 按需沉浸大厅」**：

1. **默认 Shared Space 共生（不遮挡 0° 主工作区）**
   - **`DeskDockWindow`（`DefaultWindowContainer`, `Form.Planar`, `780×290 dp`）**：轻薄贴手边的黑曜石微缩控台，放桌角即可一键总览全球 12 标的、切换多周期与召唤 3D 体积窗。
   - **独立 3D K 线体积挂件（`Form.Volumetric`, 最多同时展开 4 扇）**：每只标的都是一扇独立的无框 3D 立体 K 线雕塑窗（44 根 PBR 翡翠/宝石红蜡烛 + 铂金影线 + 液态金 `MA5` + 枪灰 3D 成交量 + 冰川青现价激光 + 琥珀金预警脉冲光环 + 3D 定向预警音）。
   - **一键「上方摆一排 (3D×3)」**：基于 `Placement.top / left / right` 自动将 `NVDA`、`BTC-USDT`、`TSLA` 三扇独立 3D 体积窗横向并排展开在主屏上方，全交由 PICO OS 6 原生抓手条 + `WorldScale.Dynamic`（推远自动等视角清晰）自由拖放，**永不锁死、永不飞走**。
   - **独立「AI 异动归因 & 价位预警」副窗（`Form.Planar`, `Placement.right`）**：实时计算 60 根 K 线 `RSI(14)`、`MA5/MA20` 金叉死叉、量能放大倍数、`VPVR POC` 筹码峰与 20 根支撑/阻力，支持一键设 `±1%` 突破警戒线与光环+空间音演练。
2. **V13 Stage-first 启动直达 2006 营业部仿真交易室 MR 主界面**
   - 移除与主界面冲突的 Shared Space 浮窗入口，启动即进入 3.92m 挑高仿真营业部大厅；
   - 5.53m×1.61m（1920×560dp）黑底红绿点阵 LED 大屏（18 标的均可眼控点选拉出前景 3D K 线）+ 立体红字「证券交易大厅」+ 红底白字「股市有风险 入市需谨慎」标语；
   - 三形态自由切换：**营业厅(彩蛋)**（全景）、**前排看盘座**（木纹柜台 + 刷卡复古键盘 + 白瓷茶杯 + 双 CRT）、**夜间大屏**（关灯压暗，专注中枢屏与 3D K 线），全场统一红涨绿跌。
3. **100% 真实全球 18 标的公开行情（多源冗余 · 稳）**
   - **加密 2 标的（`BTC-USDT` / `ETH-USDT`）**：OKX Public V5 → Gate.io Public V4 → Binance Public V3 三源自动热备，多周期真实 OHLCV K 线；
   - **美股 8 大巨头（`NVDA / AAPL / MSFT / TSLA / META / AMZN / GOOGL / AVGO`）+ 3 大美股指数（`SPX 标普500 / IXIC 纳斯达克 / DJI 道琼斯`）**：腾讯财经 `qt.gtimg.cn` + `usfqkline/get` 真实 60 根日 K 与盘中实时报价，新浪财经 `hq.sinajs.cn` 与东方财富 Push API 作为二级/三级冗余；
   - **港股与指数（`HSI 恒生指数 / 00700.HK 腾讯控股`）+ A 股指数（`000001.SH 上证指数 / 399001.SZ 深证成指 / 000300.SH 沪深300`）**：腾讯财经 `kline/kline` + 新浪财经 CN K 线 + 东方财富 冗余兜底；
   - 弱网/离线自动零崩溃降级本地仿真，界面真实标注数据源。

---

## 🧩 开源模块分层与二次开发指南 | Open-Source Architecture & 5-Minute Extension Guide

本项目采用严格的单向数据流（MVI）+ 纯 JVM 可测核心引擎 + 原生 Spatial 容器解耦架构，欢迎开发者 Fork 并二次开发为个人空间仪表盘、IoT 监控台或量化数据工作台：

```text
app/app/src/main/java/com/picoapp/spatialtradingcube/
├── Main.kt                         # SpatialAppScope 多窗口 DSL 注册（Dock + Volumetric + Intel + Stage）
├── contract/TradingContract.kt     # 纯 JVM 状态契约、容器 ID、多周期枚举与资产清单
├── core/
│   ├── LiveMarketFeedClient.kt     # 公开只读行情拉取器（Gate.io V4 + 腾讯财经，支持 15m/1H/4H/1D）
│   ├── TechnicalSignalAnalyzer.kt  # 纯 JVM 技术结构引擎（RSI14 / MA5-20 / VPVR POC / 支撑阻力 / 归因简报）
│   ├── AlertRuleEngine.kt          # 价格突破 & 量能异动规则引擎（含冷却防抖）
│   └── TradingStore.kt             # 跨窗口共享单例 MVI Store（零重复拉网 + 原子持久化）
├── content/
│   ├── DeskDockWindow.kt           # Shared Space 默认桌边黑曜石微缩控台
│   ├── VolumetricTickerWindow.kt   # 独立可多开 3D K 线体积窗（Form.Volumetric）
│   ├── IntelAlertWindow.kt         # 独立技术归因与突破预警副窗（Form.Planar）
│   └── HomeStage.kt                # Full Space 三模态沉浸复盘大厅（Stage）
├── scene/
│   ├── VolumetricTickerController.kt # 3D 体积窗 ECS PBR 渲染器 + 琥珀金光环 + 3D HRTF 预警音
│   ├── VolumetricChartMath.kt      # 纯 JVM 3D K 线坐标映射与比例数学（单测全覆盖）
│   ├── TradingStageController.kt   # 沉浸大厅三模态 ECS 控制器（按需懒加载 + 刚体拖拽）
│   └── VaultAnchorManager.kt       # Layer-2 PICO WorldAnchor 硬件锚点管理与安全解绑
└── audio/SpatialAudioController.kt # 空间音频池（ChannelAudio + ObjectAudioComponent）
```

### ⚡ 5 分钟接入自定义数据源 / 新增 3D 体积挂件

1. **接入自定义行情或监控数据源（如 Prometheus / IoT / 自建行情 API）**
   - 在 `core/LiveMarketFeedClient.kt` 新增只读 `fetchCustomSeries(symbol, timeframe): KlineSeriesData?`，按 `RealKlineBar(timestampMs, open, high, low, close, volume)` 返回 44~60 根数据即可自动驱动全部 3D 蜡烛、MA5 曲线、VPVR POC、RSI14 与突破预警。
2. **注册全新 3D 体积挂件窗口（`Form.Volumetric`）**
   - 在 `contract/TradingContract.kt` 的 `SpatialContainerIds` 新增唯一容器 ID；
   - 在 `Main.kt` 中声明 `WindowContainer(id = YOUR_ID, form = Form.Volumetric, properties = { worldScale = WorldScale.Dynamic; ... })`；
   - 通过 `LocalSpatialNavigator.current.openWindowContainer(YOUR_ID, uniqueTag, args)` 即可在 Shared Space 中与主工作窗并行弹出并排布。

---

## 🛠️ 构建、测试与验证 | Build, Test & Verification

> **环境要求**：JDK 17（Vibe Lab 云端打包同口径）、Gradle Wrapper `8.13`、AGP `8.13.x`、Android SDK `35`、`compileSdk = 35`、`targetSdk = 35`、`minSdk = 35`、ABI `arm64-v8a`。  
> Release 构建无需本地 keystore（由 PICO Vibe Lab 平台统一签名）。

```powershell
# 1. 进入独立 Gradle 根目录
Set-Location d:\workspace\antiWorkspace\picoApp\projects\05-spatial-trading-cube\app

# 2. 运行全部纯 JVM 单元测试 + 构建 Debug & Release APK
.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease --no-daemon

# 3. 安装到 PICO OS 6.3 模拟器或真机（支持 demo_mode: 默认单3D窗 | row 三连排 | intel 异动副窗 | skyline/console/observatory 沉浸大厅）
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.picoapp.spatialtradingcube/.platform.LaunchActivity
# 一键直达「上方摆一排 (3D×3)」演示态：
adb shell am start -n com.picoapp.spatialtradingcube/.platform.LaunchActivity --es demo_mode row
```

---

## 📄 许可与原创声明 | License & Asset Provenance

- 本项目全部 3D PBR `.glb` 几何与材质资产、`vault_studio.hdr` 影棚环境光、48kHz 空间音频 `.wav` 与分层空间图标均由项目内 Python 脚本原创程序化生成，无第三方侵权素材。
- 纯公开数据只读可视化，绝不上传摄像头画面或眼动生物原始数据，绝不包含交易执行与私钥采集代码。
