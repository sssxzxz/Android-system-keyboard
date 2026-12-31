# 商品键盘 · 项目笔记（给继任者）

最后更新：2026-12-31，版本 0.2.2（versionCode 14）。接手先读本文，再读 `README.md`（功能说明）和 `docs/TESTING.md`（历次验证记录）。每次改动后请更新本文。

## 这是什么

店铺快速输入商品型号用的 Android 系统输入法。原生 Java，无第三方依赖，不联网。主要在 Google 表格里连续输入型号。最低 Android 8.0（API 26），目标 API 35。

用户最在意三件事：打字像原生计算器一样跟手且不丢字；升级后词库和设置不能丢；安装包可直接覆盖安装。

## 当前状态

- `main` 是最新代码。0.2.0 之前的 main 落后于 feature 分支，0.2.1 起已合并。
- 旧标签 0.1.6–0.1.10、1.2、测试1 都指向同一个旧提交，不能当作源码依据。各版本源码以 `app/build.gradle` 的版本号为准：0.1.10 = `137ba6c`，0.2.0 = `be6998d`。
- 预发布「测试1」实际是 0.2.0。
- 0.2.1 正式版对应 `a0262a8`。0.2.2 在长按全清打开的设置页顶部新增「使用老版布局」。开关立即保存，编辑器的换位、换侧、恢复默认只在点「保存」后写入。
- `SetupActivity` 把键盘占用的底部空间留在滚动区域外，防止切换布局或小屏试输时输入框被遮住。

## 流畅度规则（改代码前必读）

1. **打字时键盘高度不能变。** 键盘一变高，后面的应用就要整页重排。候选栏的 48dp 由 `modelBarHeight()` 按「开关打开、有型号库、非密码框」预留；没有匹配时用 INVISIBLE，不能用 GONE。
2. **切换单元格不能重建键盘。** 表格每进一个单元格都会触发 `onStartInputView`。`keyboardReusable()` 为真时直接复用。新增会影响键帽或尺寸的设置时，要在 `prefsListener` 里把 `keyboardDirty` 设为 true，否则改了设置不生效。
3. **主线程不解析型号库。** `loadModels()` 在后台解析一次并建立小写索引 `ModelMatcher.Index`，型号变化时才重建。
4. **按键路径不同步询问目标应用。** `getSelectedText` 一类调用要等对方回应。退格使用 `onUpdateSelection` 上报的选区；只有对方从未上报过时才询问。
5. **先输入，后震动。**
6. **顺序和落点。** 数字、减号、退格按下即输入；自定义键因为有长按，松手才输入。第二根手指按下时，`KeyboardGrid` 会先提交前一个等待松手的键，保证 `zp` 后接 `1` 不会变成 `1zp`。按键间隙画在按键内部，点缝隙也算数。滑出 12dp 以内仍有效。
7. **发布 release 版，不发布 debug 版。** debug 版可调试，系统不会充分优化。

## 数据兼容（不要改键名）

都在 SharedPreferences `keyboard` 里：

| 键 | 内容 |
|---|---|
| `models` | 型号库，JSON 数组 |
| `sharedCustom.items`、`sharedCustom.key0`–`key9` | 0.2.0 起的公共自定义库及十个键的固定内容 |
| `custom1.items`、`custom2.items`、`combo`、`letter`、`combos`、`letters` | 0.1.x 的自定义库，首次启动由 `CustomLibrary.migrate()` 合并 |
| `gridLayout.v1` | 5×5 布局 |
| `classicLayout` | 是否使用 0.1.10 的 3×4 数字区与五键功能列，默认 false |
| `functionsOnRight`、`functionOrder` | 沿用 0.1.x 功能列位置和顺序，存储 ID `combo`、`letter` 对应公共库自定义 1、2 |
| `scale`、`vibration`、`hideOnOutsideTouch`、`modelSuggestions` | 设置 |

两套排列独立保存，切换时不复制、重置或改写另一套。两套键盘和预览均使用 `KeyboardGrid`。老版的功能列分五行、数字区分四行，两部分共用触摸分发，保留跨区域多指按键顺序。候选栏仍按上述规则单独预留。

## 签名与发布

所有已发布安装包使用同一把签名密钥，证书 SHA-256 以 `0fc75895290a0f0d` 开头。它是开发者 Windows 电脑上 Android Studio 的 `~/.android/debug.keystore`。

- **务必备份这个文件。** 丢失后新版无法覆盖安装，用户只能卸载重装，词库会丢。
- 不要把它提交到仓库。
- GitHub Actions 产物用的是临时密钥，**不能直接发布**。

发布步骤：

1. 增加 `versionCode` 和 `versionName`，在 feature 分支提交并推送，等 `build` 和两个 `device-test` 任务通过。
2. 合并到 `main`。
3. 在有上述密钥的电脑上运行 `gradlew.bat assembleRelease`，产物在 `app/build/outputs/apk/release/app-release.apk`。也可下载 CI 的 release 产物，再用 `apksigner` 以该密钥重新签名。
4. 用 `apksigner verify --print-certs` 核对证书开头，再上传到 GitHub Releases。

## 测试

- `scripts/device-test.sh`：在模拟器上跑全部测试，验证从 0.1.10、0.2.0、0.2.1 覆盖升级，并与 0.2.0 对比流畅度。CI 在 Android 8 和 Android 15 上自动运行。**会清空键盘设置，不要在日用手机上跑。**
- `ClassicLayoutTest`：通过输入法窗口实际切换布局、收起重开、检查宽 0 和连续输入、编辑功能列及验证公共库。
- `TypingSmoothnessTest`：打字时后面的应用被迫改变大小的次数必须为 0；切换单元格后立即打字不能丢字。
- `UpgradeTest`：新增数据键时，请在这里补上旧版写入、新版读取的检查。

## 已知限制与待办

- 尚未在真实手机的 Google 表格里验收 0.2.2。模拟器数据不等于手机手感。
- 目标应用自身处理文字慢时，键盘无法弥补。
- 新安装用户若没导入型号，不会预留候选栏；导入后键盘会高出 48dp，这是有意为之。
- 没有长按连续退格，这是原有设计。
