# 侧边栏底部账户区 + 应用内设置页方案

日期：2026-12-09
状态：**已实现（2026-12-09），待老板验收**；范围由老板问卷确认，12 项全做
参考图：`media/14882d231e174b1ab3cf450728b15a16_Screenshot_...jpg`（头像 + 账户名 + 版本徽标，右侧圆形齿轮按钮）

---

## 1. 目标

1. 侧边栏底部固定一块「账户区」，样式参考图片：左侧圆形头像（取账户名首字母）、中间账户名 + 版本徽标、右侧圆形齿轮按钮。
2. 点账户区主体：打开账户切换面板（复用现有 `accounts()` 逻辑）。
3. 点齿轮：进入**新的二级页面「应用设置」**——只管 App 本身，与现有「运行配置」（管服务端/智能体）彻底分开。
4. 应用设置至少包含：主题模式（默认跟随系统）、字体大小、以及一批建议项（见 §4）。
5. 设置即时生效并持久化，冷启动保持。

---

## 2. 现状调研（改动约束）

| 项目 | 现状 | 影响 |
|---|---|---|
| 侧边栏 | `MainActivity.sidePanel()` 里账户是一行 `sideItem("账户", ...)`，混在滚动列表末尾，版本文字贴在列表底部 | 需要把它从滚动区抽出来，做成固定 footer |
| 导航项 | 「运行配置」跳 `SettingsActivity(page=0)`，该 Activity 还有「环境变量 / Token 分析」两个 tab，全是**服务端配置** | 与「应用设置」概念冲突，必须分离；不改 `SettingsActivity` 现有行为 |
| 主题 | `values/styles.xml` 只有一个 `AppTheme.Base`，parent 是 `Theme.Material3.Light.NoActionBar`；所有容器色钉死为白色系 | 暗色模式需要新增一套 night 资源 + 代码层动态色 |
| 字号 | `Ui.ramp()` 单一固定映射（11/12/14/16/20/24/28），`Ui.text()` 统一调用 | 字体大小可做成一个 scale 因子，入口集中，改动小 |
| 色值 | `Ui` 里有语义色（INK/MUTED/ACCENT/BG/LINE/SOFT/TINT…）；但代码里另有 **44 处 0xff 字面量、26 处 `Color.WHITE`**（MainActivity 19 处） | 暗色模式最大工作量在把散落色值收敛到语义令牌 |
| 持久化 | `ChatController` 已有 `prefs`（`connection` SharedPreferences）和 `Accounts.settingPrefix` 按账号存设置 | 应用级设置（主题/字号）应存**应用级 key**，不跟账号走；沿用同一 prefs 文件即可 |
| Activity | 共 16 个 Activity，多为 `AppCompatActivity` 子类，统一 `@style/AppTheme` | 主题切换要全局生效，需 Application 层在 onCreate 前设置 |

---

## 3. 交互与视觉设计

### 3.1 侧边栏底部固定账户区

- 放在 `DrawerLayout` 的侧边栏里、滚动区**外**的底部（参考图的布局：整条区域独立成块）。
- 结构（横向）：
  - 左：圆形头像 48dp，浅灰底 + 账户名首字母（大写）；无账户时显示「?」。
  - 中：账户名（14sp medium，最多 1 行省略）+ 版本徽标「体验版 / v1.1.0」小胶囊（11sp）。
  - 右：圆形描边齿轮按钮 44dp 触控目标，图标 `settings` 24dp。
- 点击主体（头像+文字）：`closeDrawer()` → `accounts()`（现有切换面板）。
- 点击齿轮：`closeDrawer()` → 启动 `AppSettingsActivity`。
- 无障碍：主体 contentDescription =「当前账户：xxx，点击切换」；齿轮 =「应用设置」。

### 3.2 应用设置页（新 Activity）

- 与 `SettingsActivity` 一样沿用现有视觉语言（标题 + 分段/卡片 + 行 + 开关），但**全新文件**，不复用服务端配置逻辑。
- 顶栏：返回 + 标题「应用设置」+ 副标题「仅影响本机，与服务端无关」。
- 分组：外观 / 交互 / 数据（见 §4）。
- 所有开关即时生效（不需要「保存」按钮），底部不出现服务端配置页那套保存 bar。

---

## 4. 设置项清单（建议）

### A. 外观（本轮核心）
1. **主题模式**：跟随系统 / 浅色 / 深色，分段控件。默认跟随系统。
2. **字体大小**：跟随系统 / 小 / 标准 / 大 / 特大（对应 scale 0.9 / 1.0 / 1.1 / 1.2）。实时预览一行示例文字。
3. **强调色**：蓝（默认）/ 青 / 紫 / 橙 —— 低成本高感知，作为可选增强项。
4. **圆角与留白密度**（可选）：紧凑 / 标准 —— 影响卡片 padding 和间距令牌。

### B. 交互
5. **自动跟随最新消息**：已有行为 `c.autoFollow`，做成开关（默认值保持）。
6. **发送前确认**（可选）：避免误触发送。
7. **回车发送 vs 换行**：输入框键盘行为切换。
8. **回到底部按钮**：开关（现在常驻，可关）。

### C. 数据与隐私
9. **清除预览缓存**：显示占用大小，点击清理 `getCacheDir()/previews`（24h 自动清理已有）。
10. **清除图片/附件临时文件**（同上，归入一项即可）。
11. **退出登录**：危险操作，二次确认（现有能力）。

### D. 关于
12. 版本号、服务器地址、开源许可入口（纯展示）。

> **老板已拍板：12 项全做**（含 A3 强调色、A4 密度、B5-B8、C9-C11、D12），强调色第一版就上。

---

## 5. 技术实现要点

### 5.1 主题（跟随系统 / 浅 / 深）
- `values/styles.xml` 新增 `AppTheme.Dark`（parent `Theme.Material3.Dark.NoActionBar`），把容器色映射到暗色令牌（#11151A / #1B2027 / #232A33 等）。
- `values-night/` 不用新增：靠代码显式 `AppCompatDelegate.setDefaultNightMode(MODE_NIGHT_FOLLOW_SYSTEM / NO / YES)` 控制，设置页里切换后 `recreate()` 所有 Activity。
- Application 层（`PawApplication.onCreate`）先从 prefs 读取主题模式并设置，再做其他初始化。
- **代码层收口**：把 `Ui` 的颜色令牌改成「方法」而非常量（`Ui.ink()` / `Ui.bg()` / `Ui.line()` / `Ui.surface()`），内部按当前模式返回浅/深值；把 26 处 `Color.WHITE` 和各文件里的 44 处硬编码 0xff 值替换为语义令牌调用。这是本方案最大的一块工作量（预计 1-2 轮）。
- Material 组件（按钮/对话框/底部面板）由主题属性接管，`styles.xml` 里浅色已 pinned 的容器色需要在 dark style 里同步 pin 到暗色，避免对话框变回白。

### 5.2 字体大小
- `Ui.ramp(int size)` 乘上应用级 scale：`Math.round(base * scale * 10)/10f`。
- scale 存 prefs 应用级 key（`app.fontScale`），变更时 `recreate()` 当前 Activity 即可全局生效（因为 `Ui.text()` 在每次渲染时调用）。
- Markdown 渲染（`MarkdownView`/`DiagramView` 内的 HTML/CSS）需要同步注入字号，单独验证。

### 5.3 应用级 prefs
- 新建 `AppPrefs`（或复用 `PawApplication.prefs`），key 前缀 `app.`：`app.theme`、`app.fontScale`、`app.accent`、`app.autoFollow` 等。
- 与账号级设置（`Accounts.settingPrefix`）严格分离，切换账号不影响外观设置。

### 5.4 账户区 footer
- `sidePanel()` 改：ScrollView 只包导航项；其下方 `panel.addView(accountFooter())`。
- 头像用 `Ui` 里加一个 `avatar(String initial, int color)` helper（圆形背景 + 居中文字），无需新增图片资源。
- 版本徽标复用现有 `updater.version()`。

---

## 6. 验证计划

1. 单测：主题模式枚举解析、fontScale 边界（0.8–1.4）、prefs 读写。
2. 编译：`testDebugUnitTest + lintDebug + assembleDebug` 全过。
3. 实机：
   - 侧边栏底部账户区样式截图，点击主体能切账户、点齿轮进设置页；
   - 主题三种模式切换后全局生效（首页/会话/设置/对话框），冷启动保持；
   - 字号四档切换后首页/会话文字变化，冷启动保持；
   - 清除缓存后预览目录为空；
   - 跟随系统模式下改系统深色，App 跟随。

---

## 7. 风险与取舍

- **暗色模式**：最大风险是散落硬编码色值漏改，出现「白底黑字突然冒出来」。缓解：先改 `Ui` 令牌 + 主题样式，再用真机逐页走查（首页/会话/设置/对话框/底部面板/账户页）。
- **字体大小**：Markdown/表格/图表是 WebView 渲染，字号scale 注入要单独验证，否则正文和代码块大小不一致。
- **概念混淆**：「运行配置」已推送到远端且被老板认知，本方案**不改它的名字和内容**，新增「应用设置」是独立入口；如果希望把「运行配置」字样改回「设置」或合并，需要老板再确认。
- **设置即时生效 vs 重启**：主题/字号用 `recreate()` 即时生效，个别 WebView 页面可能需要重建 Activity 栈。

---

## 8. 已确认的决策（2026-12-09 问卷）

1. **设置项范围：12 项全做** —— A1-A4、B5-B8、C9-C11、D12 全部纳入第一版。
2. **强调色：第一版就做** —— 蓝/青/紫/橙四色。
3. **「运行配置」入口保持不变** —— 不改名字、不改内容，应用设置是独立新入口。
4. **暗色模式完整收口** —— 全局语义令牌改完，浅/深两套主题逐页走查，不接受个别页面残留亮色。

## 9. 实施结果（2026-12-09）

- **阶段一**：`AppPrefs`（应用级 prefs，8 个 key）；`Ui` 颜色令牌方法化（可变静态字段，`Ui.applyTheme()` 一键换肤）+ `ramp()` 接入字号 scale；`AppTheme.Dark` + `values-night/styles.xml` + `PawDialog.Dark`；`PawApplication` 启动时按偏好设置 night mode。
- **阶段二**：侧边栏固定账户区 footer（首字母头像 + 账户名 + 体验版/版本徽标 + 圆形齿轮，参考图样式）；新增 `AppSettingsActivity`（外观 4 项 / 交互 4 项 / 数据 3 项 / 关于 3 项）。
- **阶段三**：自动跟随、发送前确认、回车发送/换行、回底按钮开关全部接入行为。
- **阶段四**：26 处 `Color.WHITE` + 主要 0xff 字面量收口到 `Ui.SURFACE/Ui.WARNING/Ui.MUTED`；`CardBackground`/`StepRail` 自绘 View 暗色适配；DiagramView 注入主题 CSS。
- **验证**：260 单测（新增 AppPrefsTest 4 条）+ lint + assemble 全过；实机逐页走查浅/深两套，冷启动保持，字号切换即时生效，无白色残留。
- **注意**：主题/字号切换通过 `restart()` 重建 Activity 生效；「运行配置」入口按约定未动。

### 实施顺序建议
1. 阶段一：应用级 prefs + `Ui` 令牌方法化（颜色/字号）+ 深色主题样式 + 主题/字号切换（A1/A2）。
2. 阶段二：侧边栏账户区 footer + 新 `AppSettingsActivity` 骨架 + 外观组（A1-A4）。
3. 阶段三：交互组（B5-B8）+ 数据组（C9-C11）+ 关于（D12）。
4. 阶段四：全局色值收口（26 处 `Color.WHITE` + 44 处 0xff 字面量 → 语义令牌），逐页真机走查浅/深两套。
