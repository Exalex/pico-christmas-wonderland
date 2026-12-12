<div align="center">

<img src="assets-src/icons/icon_preview_composite.png" alt="冬日魔盒空间图标" width="140" />

# 冬日魔盒：空间圣诞奇境工坊（SnowGlobe Room MR）

**PICO × TRAE「圣诞空间奇境」Vibe Coding 空间作品征集赛参赛作品**

![Platform](https://img.shields.io/badge/Platform-PICO%20OS%206%20%7C%20Space%20Pro-0066FF?style=flat-square)
![SDK](https://img.shields.io/badge/PICO%20Spatial%20SDK-6.3.4%20(Kotlin)-7F52FF?style=flat-square)
![Tests](https://img.shields.io/badge/Unit%20Tests-35%2F35%20PASSED-2EA043?style=flat-square)
![Assets](https://img.shields.io/badge/3D%20%26%20Audio-100%25%20Original%20CC0-E3B341?style=flat-square)

> 把你的真实房间变成一座可自由磁吸摆放、可手势装扮、可空投打雪仗、可一键切换 360° 极光雪原并触发烟花仪式的互动圣诞空间工坊。

</div>

---

## 一、 PICO OS 6.3.1 模拟器 1920×1080 实景渲染截图

> 以下为应用在 **PICO OS 6.3.1 Emulator** 中的 1920×1080 实机运行截图（已跑通 0 崩溃实时渲染与 3D 空间音效；V2 最新代码已进一步升级为北欧建筑画廊级磨砂玻璃 UI、真实平面磁吸及分步搓雪球玩法闭环）。

| 主界面 · 桌面水晶球与客厅 MR 透视 | 动态巡航 · 圣诞雪橇飞掠与立体飘雪 | 连续互动 · 多维度空间光影与挂件槽 |
| :---: | :---: | :---: |
| ![主界面实拍](docs/showcase/emulator_hero_02_ui.png) | ![动态巡航实拍](docs/showcase/emulator_interact_03.png) | ![连续轨道实拍](docs/showcase/emulator_ceremony_04.png) |

---

## 二、 核心互动与 V2 玩法闭环（拒绝静态展示）

1. **真实平面磁吸 + 无级缩放 + 眼动聚焦（MR 原生空间感）**
   - 接入 PICO OS 6 `PlaneTrackingManager` 识别真实客厅桌面与地面，自由拖拽底座/圣诞树靠近平面时触发极细磨砂磁吸环自动贴合。
   - 支持**双手捏合无级缩放（`0.45× ~ 2.60×`）**、空间看板精细滑杆及 `EyeTrackingProvider` 眼动聚焦微放大。
2. **0ms 无损双模切换：「现实透视 MR」↔「360° 雪夜极光幻境」**
   - 既能作为真实客厅的混合现实圣诞水晶球，也能一键切入 360° 极光星穹雪地虚拟幻境，不重建舞台、不丢失跟踪与音频状态。
3. **《圣诞空投打雪仗》赢挂饰装扮闭环**
   - 内置极简两步手势教学：**轻捏眼前造雪堆搓出发光雪球 → 沿抛物线虚线瞄准掷出** → 3-2-1 倒计时开启 30 秒空投挑战。
   - 圣诞雪橇沿房间上空 8 字巡航，空投礼盒与捣蛋雪怪；挑战赢得的挂饰与限定**璀璨金星树顶**可直接带回圣诞树，亲手裸手捏合/手柄抓取磁吸挂上枝头，触发物理阻尼晃动与 3D HRTF 铃铛音效。
4. **一键点灯烟花仪式 & 纯净打卡模式（天生适合短视频二创）**
   - 一键点亮全树流光彩灯并在客厅上空绽放 GPU 粒子烟花；悬浮北欧磨砂玻璃控台支持一键折叠隐藏 UI，方便玩家和创作者 15 秒拍出高颜值实景打卡短视频。

---

## 三、 技术栈、原创资产与自动化验收

| 维度 | 实测指标 / 说明 |
| :--- | :--- |
| **应用标识** | `com.picoapp.christmaswonderland`（`StageStyle.Mixed` MR 透视 + 真实双手叠加） |
| **核心技术栈** | **PICO CLI 1.0.0** + **Android Spatial SDK 6.3.4**（Kotlin + ECS + Jetpack Compose Spatial UI） |
| **原创 3D 资产** | **13 个**低饱和北欧质感 PBR `.glb` 圣诞模型（含 `christmas_tree`、`santa_sleigh`、`snow_cabin`、`snow_mound`、`virtual_sanctuary_dome` 等，由 `assets-src/generate_glb.py` 原创生成，100% CC0） |
| **原创空间音频** | **11 条** 48kHz 16-bit PCM 空间音效与公版八音盒旋律（`assets-src/synth_audio.py` 原创合成，18 路预分配音频池，100% 零版权风险） |
| **空间分层图标** | 2 层 1024×1024 SDF 空间图标（通过 `pico-cli project icon create` 生成） |
| **自动化验收** | `.\gradlew.bat testDebugUnitTest assembleDebug` 退出码 `0`；**35 / 35 单元测试全绿**；Debug APK = **40.17 MB**；`pico-cli project compat` 校验通过 |

---

## 四、 工程目录结构

```text
christmas-wonderland/
├── README.md                           # 项目展示与说明
├── assets-src/                         # 原创 CC0 3D模型/音频/图标生成与校验脚本
│   ├── generate_glb.py                 # 13 个 PBR .glb 资产生成器
│   ├── synth_audio.py                  # 11 条 48kHz 空间音频合成器
│   ├── generate_icons.py               # 分层空间图标生成器
│   └── validate_assets.py              # 资产完整性与 MD5 校验器
├── docs/                               # 策划案、QA 报告、Vibe Lab 检查单与展示截图
│   ├── showcase/                       # 模拟器实拍展示图
│   ├── design-spec.md                  # 玩法与场景规格书
│   ├── qa-report.md                    # 自动化 QA 与安全审计报告
│   ├── vibelab-checklist.md            # PICO Vibe Lab 过审检查单
│   └── viral-shoot-guide.md            # 15 秒短视频二创分镜指南
└── app/                                # PICO Spatial SDK (Android/Kotlin) 主工程
    ├── vibelab.yaml                    # Vibe Lab 发布配置
    └── app/src/main/java/com/picoapp/christmaswonderland/
        ├── contract/                   # 冻结状态与动作契约
        ├── core/                       # 单向数据流状态容器
        ├── scene/                      # 水晶球/全屋双模、平面磁吸、挂件物理、雪花烟花粒子
        ├── minigame/                   # 雪橇空投、雪球抛物线物理、计分连击引擎
        ├── ui/                         # 北欧磨砂玻璃空间控台与挑战 HUD
        └── audio/                      # 3D HRTF 空间音效与八音盒 BGM 控制器
```

---

## 五、 本地构建与运行

环境要求：JDK 17+ / 21、Android SDK API 35、`@picoxr/pico-cli` 1.0.0。

```powershell
cd app
# 1. 运行全量 35 项单元测试并构建 Debug APK
.\gradlew.bat testDebugUnitTest assembleDebug

# 2. PICO 运行时兼容性校验
pico-cli project compat --project .

# 3. 安装并启动到 PICO 真机或 Emulator
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.picoapp.christmaswonderland/.platform.LaunchActivity
```
