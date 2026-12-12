# PICO Vibe Lab 提审检查清单 & 商店上架文案

> 适用于 **PICO OS 6 / PICO Vibe Lab** 空间应用提交及 **PICO × TRAE「圣诞空间奇境」** 赛事申报。

---

## 1. 上架与技术合规自查清单（Submission Checklist）

### A. 包体与构建合规
- [ ] **唯一包名**：`com.picoapp.christmaswonderland`（无示例包名残留）
- [ ] **版本号与构建类型**：Release APK 签名正常，`versionCode ≥ 1`、`versionName = "1.0.0"`
- [ ] **分层空间图标**：已通过 `pico-cli project icon` 导入 `assets-src/icons/icon_bg.png`（1024×1024）与 `icon_fg.png`（1024×1024 透明前景），PICO 启动器视差边缘无裁切
- [ ] **最低权限原则**：仅声明 MR 透视与空间交互所需权限，不申请通讯录/短信/位置等无关敏感权限
- [ ] **离线可运行**：全部 11 枚 `.glb` 模型与 10 条 `.wav` 音频均打包在本地 `assets/` 内，无外部网络强依赖

### B. MR 空间体验与性能合规
- [ ] **首帧透视正常**：启动后默认开启彩色透视（Passthrough），真实房间与水晶球自然融合
- [ ] **舒适度与防眩晕**：无强制位移、无高频闪烁；长时间注视空间文字清晰锐利
- [ ] **帧率达标**：真机实测稳定 ≥ 72 FPS（总模型三角面仅 `14,530` tris，远低于移动 XR 预算）
- [ ] **双输入可用**：手势（Pinch/Poke）与 PICO 手柄（Trigger/Grip）均可完整走通装扮、点灯、小游戏闭环
- [ ] **空间音频**：所有 9 条交互 SFX 均为 `48kHz Mono` 点声源空间音频，BGM 峰值规范 `-3.0 dBFS` 无破音

### C. 版权与合规（100% 原创证明）
- [ ] **3D 资产**：全部 11 个 `.glb` 由项目内 `assets-src/generate_glb.py` 程序化生成（CC0 1.0），无任何第三方商用模型
- [ ] **音频资产**：全部 10 个 `.wav` 由 `assets-src/synth_audio.py` 纯 DSP 合成；BGM 采用公版传统圣诞曲目《Jingle Bells》与《We Wish You a Merry Christmas》原创八音盒编曲（CC0 1.0）
- [ ] **图标素材**：`icon_bg.png` / `icon_fg.png` 由 `assets-src/generate_icons.py` 原创绘制（CC0 1.0）
- [ ] **内容健康度**：全年龄合家欢节日氛围，无暴力、血腥或敏感符号

### D. 真机录屏与提审材料
- [ ] 5 张 16:9 高清 MR 真机实拍截图（桌面魔盒、亲手挂装饰、点灯仪式+烟花、客厅巨树模式、雪球打雪怪）
- [ ] 15–30 秒竖屏/横屏真机 MR 演示视频（见 `docs/viral-shoot-guide.md`）
- [ ] 隐私政策说明（纯本地单机体验，不收集、不上传任何个人或空间扫描数据）

---

## 2. 商店上架文案（中英双语）

### 中文商店信息（CN）

- **应用名称**：冬日魔盒：空间圣诞奇境工坊
- **一句话标语（Tagline）**：把你的书桌变成会下雪的 MR 圣诞水晶球！亲手挂装饰、点亮极光树、打一场客厅雪仗。
- **详细简介（Description）**：
  欢迎来到《冬日魔盒：空间圣诞奇境工坊》——专为 PICO 混合现实打造的高颜值圣诞空间互动体验！
  打开应用，一座精致的桃花心木与暖金水晶球即刻降临你的真实书桌，里面藏着覆盖新雪的圣诞树、温暖透光的姜饼雪屋与缓缓飘落的冬日雪花。

  **核心特色**：
  - **亲手装扮你的圣诞树**：伸出双手或使用手柄，捏起金属红金彩球、发光五角星、薄荷拐杖糖与呆萌小雪人，磁吸挂上枝头，每一次轻触都会响起清脆的 3D 空间水晶铃声。
  - **一键盛大「点灯仪式」**：点亮全树暖金彩灯与极光夜空，召唤红金圣诞雪橇绕树盘旋，在真实客厅上空绽放绚丽圣诞烟花！
  - **桌面魔盒 ↔ 客厅奇境无缝切换**：既可作为书桌旁的治愈冬日摆件，也能一键放大至客厅等身尺度，步入梦幻雪夜。
  - **30 秒「雪球守护」趣味小游戏**：捣蛋雪怪悄悄探头啦！丢出雪球击退它们、接住雪橇空投的惊喜礼盒，赢取限定款**「璀璨金星树顶」**！
  - **100% 原创八音盒与空间声场**：伴随温暖的《铃儿响叮当》与《祝你圣诞快乐》八音盒旋律，享受零眩晕、全年龄段皆宜的节日治愈时光。

### English Store Listing (EN)

- **App Title**: SnowGlobe Room MR: Christmas Wonderland
- **Tagline**: Turn your real desk into a magical snowing MR Christmas globe—decorate, light up the aurora, and play snowball defense!
- **Description**:
  Step into **SnowGlobe Room MR: Christmas Wonderland**, a cozy, tactile Mixed Reality holiday diorama crafted for PICO OS 6.
  Place an ornate mahogany-and-gold crystal snow globe right onto your real desk—complete with a snow-dusted evergreen tree, glowing gingerbread alpine cabin, gentle snowfall, and spatial music-box chimes.

  **Key Features**:
  - **Hands-On Tree Decorating**: Pinch and snap glossy red-gold baubles, glowing stars, peppermint candy canes, and mini snowmen directly onto the branches with crisp 3D spatial sleigh-bell chimes.
  - **Grand Lighting Ceremony**: Trigger a magical tree-lighting crescendo with rising harp arpeggios, shimmering northern lights, a circling Santa sleigh, and festive indoor fireworks.
  - **Tabletop ↔ Room-Scale Magic**: Enjoy a charming desktop holiday keepsake or expand the wonderland to life-size room scale in a single tap.
  - **30-Second Snowball Defense Minigame**: Toss snowballs at mischievous glowing-eyed Snow Imps and catch falling sleigh gifts to unlock the ornate **Golden Star Tree Topper**.
  - **100% Original Cozy Audio & Comfort-First MR**: Warm music-box melodies and true mono point-source spatial SFX designed for effortless, motion-sickness-free holiday fun.

---

## 3. 玩家操作指南（Controls Guide）

| 操作目标 | 裸手手势（Hand Tracking） | PICO 手柄（Controllers） |
|---|---|---|
| **抓取并悬挂挂件** | 拇指+食指捏合（Pinch）挂件，移近树枝吸附点后松手 | 射线对准挂件按住扳机（Trigger）或侧握（Grip），移至树枝松开 |
| **操作空间控制面板** | 食指轻戳（Poke）或远距离捏合按钮 | 射线指向按钮轻按扳机（Trigger） |
| **切换桌面 / 客厅模式** | 点击控制面板「桌面魔盒 / 客厅奇境」按钮 | 同左 |
| **切换极光 / 飘雪 / 烟花天气** | 点击控制面板天气卡片即时切换 | 同左 |
| **触发圣诞点灯仪式** | 点击「点灯仪式」按钮（或挂满 6 枚挂件自动解锁） | 同左 |
| **雪球守护小游戏** | 捏合蓄力并朝捣蛋雪怪方向挥手松开丢出雪球 | 瞄准捣蛋雪怪按下扳机（Trigger）发射雪球 |
| **重新定位水晶球** | 拖拽底座边缘或点击面板「重置位置」 | 侧握键（Grip）拖动底座，或点击「重置位置」 |
