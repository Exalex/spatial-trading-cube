# 《仿真交易室 MR》V13.1 上传与宣发文案清单

- 应用名称：`仿真交易室 MR`
- 包名：`com.picoapp.spatialtradingcube`
- 版本：`versionName = 13.1.0` / `versionCode = 15`
- 平台：PICO Vibe Lab / PICO Store 中国大陆（Android Spatial · `PICO OS 6 Spatial SDK 6.3.4`）
- GitHub 仓库：`https://github.com/Exalex/spatial-trading-cube`

## 1. 一句话宣传语（Slogan）
PICO 官方空间 MR 多窗口 3D 盯盘不挡主屏，外加 2006 证券营业部 LED 大屏彩蛋！

## 2. 商店简介（短文案）
《仿真交易室 MR》的核心主体是 **PICO OS 6 官方 Shared Space 空间 MR 多窗口盯盘**：启动默认显示桌边 3×6 微缩控台（DeskDock），与浏览器/电脑串流/文档 0° 主工作屏完全共存；一键「上方摆一排 (3D×3)」横向展开最多 4 扇独立 `Form.Volumetric` 3D 立体 K 线体积挂件窗（44 根红涨绿跌立体蜡烛 + 琥珀金 MA5 + 3D 成交量 + 脉冲光环与定向预警音）；配独立「AI 技术归因 & 突破预警」副窗。隐藏彩蛋（COS 游戏）：点控台「仿真营业厅(彩蛋)」一键切入 1:1 PBR 复刻的 2006 中国证券营业部大厅，正前方 5.53m×1.61m 黑底红绿黄点阵 LED 大屏实时跳动 18 个全球核心标的，可切「营业厅(彩蛋)/前排看盘座双 CRT/夜间大屏」。18 标的全球实时行情（腾讯财经主源 + 新浪/东财/OKX/Gate/Binance 冗余），100% 纯公开行情只读可视化，不提供交易下单。

## 3. 核心卖点五条
1. **官方 Shared Space MR 主体 · 不挡主屏**：桌边控台 + 原生系统抓手条，与任意 PICO OS 6 应用自由共存。
2. **最多 4 扇 Form.Volumetric 3D 立体 K 线挂件窗**：一键「上方摆一排」自动排布，`WorldScale.Dynamic` 远距清晰，永不飞走。
3. **隐藏彩蛋 · 2006 证券营业部 COS 大厅**：5.53m 黑底红绿 LED 巨屏 + 3.92m 挑高 PBR 营业部大厅 + 前排看盘座双 CRT + 夜间大屏。
4. **AI 技术归因 & 突破预警副窗**：15m / 1H / 4H / 日K 60 根真实 K 线，RSI(14)、MA5/MA20 金叉、VPVR POC、±1% 突破预警。
5. **18 标的全球实时行情多源冗余**：上证/深证/沪深300/恒生/腾讯 + 8 美股巨头 + SPX/IXIC/DJI + BTC/ETH。

## 4. 素材清单（`store-assets/`）
- `icon_1024.png` / `icon_1024.jpg` — 1024×1024 作品图标
- `poster_wide_2560x1440.jpg` / `.png` — 2560×1440 主视觉海报（MR 主界面 + 营业厅彩蛋角标）
- `screenshot_01_shared_space_mr_main.png` — 主体：Shared Space MR 多窗口主界面
- `screenshot_02_hall_easter_egg_led.png` — 彩蛋：2006 营业部黑底红绿 LED 大厅
- `screenshot_03_night_dark_focus.png` — 彩蛋夜间大屏专注形态
- `screenshot_04_hall_wide_easter_egg.png` — 彩蛋广角全景
- `promo_demo_1080p.mp4` — **720 帧逐帧 WebGL2 实时 3D 渲染** 24s 空间宣传动画（MR 主体环绕 / 挂件窗特写 / 营业厅彩蛋推进 / 夜间专注）
- `promo_cover_2560x1440.jpg` — 视频封面
- `video_check_*.jpg` — 6 个分镜抽检帧（`qa_trailer_report.txt`）
