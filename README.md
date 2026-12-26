# tv-kidguard · 电视 / 手机通用的家长控制

给设备上的 App 设置**每天能看多久**，到点弹出全屏拦截页，输入 4 位家长密码才能加时或重置。
一个 APK 同时支持 **Android TV / 电视盒子（遥控器）** 和 **手机 / 平板（触屏）**。
只用 Android 框架 API，零第三方依赖，APK 只有几十 KB，不联网、无广告、无统计。

> **TV 和手机是同一个 APK 吗？是。**
> 同一个包 `com.kidguard.tv` 里同时声明了普通桌面入口和 Android TV Leanback 入口，并声明触屏非必需；遥控器（方向键 + 数字键）和触屏操作都支持。
> - **电视和手机都装 `kidguard-x.y.apk`**（sideload 全功能版，即 Releases 里的 `kidguard-x.y.apk`；小米电视刚装的就是它，手机也装这一个即可）。
> - Google Play 版（`kidguard-x.y-play.aab` / `-play.apk`）同样是这一个包支持双端，只是去掉了无障碍 / 通知监听 / 设备管理器，小米电视开机自启不稳，电视请优先 sideload 版。
> - 两种 flavor 共用 applicationId，**同一台设备只能装一种**（装另一种会覆盖）。

## 语言 / Languages

应用内界面已内置 10 种语言（跟随系统语言，无需手动切换）：

简体中文（默认） · 繁體中文（台灣 / 香港）· English · 日本語 · 한국어 · Español · Português (Brasil) · Deutsch · Français · Русский

新增语言只需在 `app/src/main/res/values-<语言>/strings.xml` 补齐 74 个字符串（`values/strings.xml` 为简中基准，`%1$s` 等占位符数量必须一致）。

## 功能

- 按 App 设置每日时长（0 / 1 / 15 / 20 / 30 / 45 / 60 / 90 / 120 分钟可选，或「自定义…」输入 1–1440 任意分钟）。限额是按需开启的：没设限额的 App 不计时也不拦。
- 到点自动回桌面并弹出全屏拦截页；输入家长 PIN 后可「再给 15 分钟 / 重置今天 / 进家长设置」。
- 家长设置页带 PIN 门禁：看每个 App 今天已用多久、改时长、改 PIN、一键重置当天用量；切到后台再回来（按 HOME、最近任务、息屏）会重新上锁，必须重输 PIN。
- 应用列表支持搜索（按应用名称或包名过滤），装了很多 App 的设备不用再翻半天。
- 弹窗全部是自绘的深色圆角卡片，跟设置页风格一致（不再用系统老的黑色 AlertDialog）。
- 启动图标 / 通知小图标按各密度出图并带 Android 8+ 自适应图标（矢量前景），高分屏不再糊边、毛刺。
- 前台服务计时（每秒读一次 UsageStats 事件）；开机自启 + 10 分钟看门狗兜底。
- 电视盒子固件不给普通 App 发 `BOOT_COMPLETED` 时，可选加无障碍 / 通知监听两条系统角色通道，靠系统开机绑定把守护拉活（不读取屏幕和通知内容）。
- 支持 adb 远程配置 PIN 和限额（接收器受 `WRITE_SECURE_SETTINGS` 保护，普通 App 调不动）；可选设备管理器防卸载。
- 电视遥控器：方向键 + OK 走完所有界面；带数字键的遥控器可直接输入 4 位 PIN（门禁页与拦截页都支持）；搜索框按 OK 弹出输入法，按返回收起键盘后用上下键离开；改完限额后焦点留在原来的 App 行。

## 支持范围

- Android 6.0（API 23）及以上；手机、平板、Android TV、电视盒子。
- **实测（v1.11–v1.14）**：
  - Android 6.0.1 小米电视 4A（1280×720，纯遥控器）：安装、`autostart` 注册系统角色、PIN 门禁（方向键与数字键）、搜索框聚焦过滤与收起键盘后退出、限额弹窗滚动/按钮、计时、到点拦截、拦截页 PIN 与家长操作全部通过。
  - Android 7.1.1 坚果手机 OD103（1080×1920 触屏）：安装、PIN 键盘、搜索、限额、到点拦截、家长操作、改 PIN、清零、离开后重上锁、总开关均已实测。
  - v1.14 新增的 **20 分钟预设 / 自定义分钟数（1–1440）** 已在小米电视上用遥控器真机验证；手机端沿用同一份代码，这版未单独复测。
  - 其他机型未逐一验证；Android 10+ 的悬浮窗弹页、Android 14 的 `specialUse` 前台服务类型、Android 13 通知权限已按系统要求适配，但未在对应系统上实机验证，遇到问题欢迎提 issue。
- **电视端注意事项（小米电视实测）**：
  - 新装的普通 App 会被小米清理器 force-stop；必须用 `python tools/kidguard_adb.py autostart --host <电视IP>:5555` 注册无障碍 + 通知监听两条系统角色（脚本只追加、不覆盖 Aerial 已有的条目），系统才会在开机/被杀后把它拉起来。只靠 App 内授权不够。**这两条角色只在 sideload 版里（见下方「Play 版与侧载版」）；Play 版没有，小米电视请装 sideload 版。**
  - 用 `adb install -r` 覆盖升级后，守护服务要打开一次 App（进设置页）才会重新启动。
  - 小米电视的「电视设置」等个别系统界面不会在 UsageStats 里产生前台事件，所以给它设限额不会计时；请只对普通 App（视频、儿歌、网盘等）设限额。
  - 若同一台电视还装着旧版 `com.gathin.kidguard`，两个包会各自计时/拦截，务必先停用或卸载旧包再启用新包。

## 安装

**方式 A：直接装 APK（推荐给普通用户）**
下载 [Releases](../../releases) 里的 `kidguard-x.y.apk`（= sideload 全功能版，含电视自启通道；手机/普通电视直接用这个），传到设备上安装（手机需允许「安装未知来源应用」）。Google Play 版用 AAB（`kidguard-x.y-play.aab`）上传，见下方「Play 版与侧载版」。

**方式 B：adb 脚本（自动授权，省去手点）**

```bash
# 手机用 USB 调试直接连电脑；电视用无线调试加 --host
python tools/kidguard_adb.py install --pin 4826 --limit com.example.video=30
python tools/kidguard_adb.py install --host 192.168.1.20:5555 --pin 4826
```

Windows 可以直接双击 `tools\install.bat` / `tools\status.bat`（需要电脑有 Python 3 和 adb；可选 `config.ini` 配置 PIN 和限额，格式见 `config.ini.example`）。
脚本会安装 APK，并尝试用 appops 授予使用情况访问、悬浮窗、通知权限。

> 电视（尤其小米电视）：跑完 `install` 后一定再跑一次 `autostart`（自动追加两条系统角色，见上方「电视端注意事项」）。手机上不需要这一步。

**方式 C：自己构建**

需要 JDK 17+ 和 Android SDK（compileSdk 36 / Android 16，build-tools 36.0.0）：

```bash
# 侧载全功能版（TV / 手机，含无障碍、通知监听、设备管理器）
./gradlew :app:assembleSideloadRelease
# 产物：app/build/outputs/apk/sideload/release/app-sideload-release.apk

# Google Play 版：用于上传的 AAB + 可直接内部测试的 APK
./gradlew :app:bundlePlayRelease :app:assemblePlayRelease
# 产物：app/build/outputs/bundle/playRelease/app-play-release.aab
#       app/build/outputs/apk/play/release/app-play-release.apk
```

## 首次使用（在设备上操作）

1. 打开「家长控制」，输入默认 PIN `1234`，先在设置页里**改掉 PIN**。
2. 看设置页顶部的状态行，逐项确认已授权：
   - **使用情况访问**（必需）：点未授权那行跳到系统设置；用方式 B 安装时已自动授权。
   - **悬浮窗 / 显示在其他应用上层**（Android 10+ 必需）：点未授权那行去开启；不给的话到点可能弹不出拦截页。
   - **系统自启动 / 省电设置**：点开后允许自启动、电池设为「不限制」（国产 ROM 必需）。
3. 在 App 列表里点你想限制的应用，选每天可用的分钟数。桌面（启动器）不会出现在列表里。

## 权限与原理

| 权限 / 角色 | 用途 | 没给会怎样 |
|---|---|---|
| 使用情况访问 `PACKAGE_USAGE_STATS` | 每秒轮询 UsageStats 事件，判断前台 App 并累加时长 | 不计时、不拦截 |
| 显示在其他应用上层 `SYSTEM_ALERT_WINDOW` | Android 10+ 后台启动拦截页需要它 | 到点弹不出拦截页（仅 logcat 有警告） |
| 通知 `POST_NOTIFICATIONS`（Android 13+） | 常驻状态通知 | 服务照常运行，只是看不到通知 |
| 开机广播 / 自启动 | 重启后拉起守护服务 | 重启后要手动打开一次 App |
| 无障碍 + 通知监听（可选，默认不开） | 仅在部分电视盒子固件不给第三方 `BOOT_COMPLETED` 时，用于开机由系统绑定拉活；**不读取屏幕内容，不读通知** | 手机不需要；电视自启不稳时用 `kidguard_adb.py autostart` 开启 |
| 设备管理器（可选，默认不开） | 增加卸载难度；不申请任何管控策略 | 无影响 |

## 已知限制

- **按 HOME / 最近任务可以离开拦截页**：桌面本身不会被锁，孩子仍然能用没设限额的 App。要管住整个屏幕，请把桌面里能看视频的 App 逐个设限，或配合桌面类应用使用。
- **Android 10+ 需要悬浮窗权限**才能从后台弹出拦截页（系统限制后台启动 Activity）。未授权时 App 只在 logcat 打警告，设置页状态行标红。
- 只在 App 处于前台且屏幕亮着时计时；锁屏、待机不算。计时精度约 1 秒；用量存本机 SharedPreferences，重启不丢，跨零点自动清零；手动把系统日期往前改会让当天计数对不上。
- 国产 ROM 的省电、自启动策略差异较大，务必在应用详情里手动放行；被系统清掉后靠前台服务 + `START_STICKY` + 10 分钟看门狗兜底。
- 多用户 / 工作资料、分屏同时显示两个 App、画中画小窗播放等情况不处理。
- 极端情况下 UsageStats 事件的包名字段为空，会尝试用类名反推包名；个别深度定制 ROM 可能仍识别不到。
- Play 版已把无障碍、通知监听、设备管理器拆掉（只在 sideload 版保留）；使用情况访问、悬浮窗、`FOREGROUND_SERVICE_SPECIAL_USE` 仍属特殊/需声明权限，上 Play 前要按下方清单填声明并准备隐私政策。国内应用商店对使用情况访问同样收紧。

## adb 命令速查

```bash
# 查看状态（安装、权限、前台、守护进程）
python tools/kidguard_adb.py status

# 只改配置（不重装）
python tools/kidguard_adb.py configure --pin 4826 --limit com.example.video=30
python tools/kidguard_adb.py configure --limit com.example.browser=0   # 0 = 取消该 App 限额

# 守护被系统清掉后重新拉起
python tools/kidguard_adb.py revive

# 电视盒子重启后不自启时，注册两条系统角色通道
python tools/kidguard_adb.py autostart

# 暂停管控（保留配置和计数）
python tools/kidguard_adb.py disable
```

不用脚本也可以直接发广播（脚本内部就是这么做的）：

```bash
adb shell am broadcast -a com.kidguard.tv.CONFIGURE -n com.kidguard.tv/.ConfigReceiver \
    --es op SET_LIMIT --es pkg com.example.video --ei minutes 30
adb shell am broadcast -a com.kidguard.tv.CONFIGURE -n com.kidguard.tv/.ConfigReceiver \
    --es op SET_PIN --es pin 4826
adb shell am broadcast -a com.kidguard.tv.CONFIGURE -n com.kidguard.tv/.ConfigReceiver --es op ENABLE
```

支持的 op：`SET_LIMIT`（`--es pkg` + `--ei minutes`）、`SET_PIN`（`--es pin`）、`ENABLE`、`DISABLE`、
`RESET_TODAY`（`--es pkg` 可省，省略则清全部）、`RESET_ALL`、`START`。

## 项目结构

```
app/src/main/
  AndroidManifest.xml
  java/com/kidguard/tv/
    KidGuard.java               限额 / 用量 / PIN 的存取（SharedPreferences）
    KidGuardService.java        前台服务：轮询前台 App、累加时长、弹出拦截页
    KidGuardSettingsActivity.java 家长设置页（PIN 门禁、权限状态、App 列表）
    KidBlockActivity.java       全屏拦截页
    PinPad.java                 4 位密码键盘（遥控器 / 触屏通用）
    ConfigReceiver.java         adb 配置广播接收器
    BootReceiver.java / WatchdogReceiver.java   开机自启与看门狗
    InsetsHelper.java            edge-to-edge 系统栏 / 键盘内边距
  res/                          图标、配色、10 种语言 strings（values-*/）
app/src/sideload/
  AndroidManifest.xml           仅 sideload：无障碍 / 通知监听 / 设备管理器声明
  java/.../KidGuardA11yService.java, KidGuardListenerService.java, AdminReceiver.java
  res/xml/accessibility_service.xml, device_admin.xml
app/src/main/AndroidManifest.xml  两 flavor 共用，不含上述三项
tools/
  kidguard_adb.py               安装 / 配置 / 诊断脚本
  install.bat, status.bat       Windows 双击入口
config.ini.example              脚本配置示例
```

## Play 版与侧载版

同一份源码，两个 flavor：

| flavor | 用途 | 无障碍 / 通知监听 / 设备管理器 | 其他 |
|---|---|---|---|
| `sideload`（发布资产 `kidguard-x.y.apk`） | 旧版全功能，小米电视 / 侧载 / adb | **保留**（`src/sideload/`，默认不启用，靠 `autostart` 开） | 和以前一样 |
| `play`（发布资产 `kidguard-x.y-play.aab`） | Google Play 审核版 | **全部移除**（连清单声明、权限、类都没有） | 去掉未使用的 `KILL_BACKGROUND_PROCESSES`；其余功能相同 |

- 两个 flavor 同包名 `com.kidguard.tv`：同一台设备只能装其中一个（后装的会覆盖前一个；两者复用同一套 SharedPreferences）。
- **Play 版启动方式**：`BOOT_COMPLETED` + 前台服务 + 10 分钟看门狗 + 用户手动允许自启动；不依赖无障碍。小米电视那种不发 `BOOT_COMPLETED` 的固件请继续用 sideload 版。
- **语言**：界面 10 种语言（简中、繁中 TW/HK、英、日、韩、西、葡巴西、德、法、俄），全部 LTR；**不含阿拉伯语/希伯来语等 RTL 语言**，`android:supportsRtl="false"`。
- **Android 15+ 边到边**：targetSdk 36 强制 edge-to-edge，设置页/门禁/拦截页根布局用 `InsetsHelper` 加系统栏与输入法 inset；API 30 以下走旧 `getSystemWindowInset*`，老设备行为不变。

### 上 Google Play 的控制台清单

1. 用 `app/build/outputs/bundle/playRelease/app-play-release.aab` 上传；包名 `com.kidguard.tv`，versionCode 14（1.13）。targetSdk 36 已满足 2026-08-31 后的要求。
2. 签名：仓库根目录 `keystore.properties` 指向 `upload-keystore.jks`（均已被 `.gitignore` 忽略）；**务必备份 keystore 和密码**，开启 Play App Signing 后用它当 upload key。
3. 隐私政策 URL（必须）：说明只在本机保存 PIN、限额、用量（SharedPreferences），不联网、不收集、不上传。
4. Data safety：无数据收集/共享；无账号；卸载即清空。
5. 特殊权限声明与审核说明：
   - `PACKAGE_USAGE_STATS`（使用情况访问）是核心功能：判断前台 App 并累计每日时长；没有它不计数也不拦截。App 内设置页第一行与通知里都会提示去授权/用 adb。
   - `SYSTEM_ALERT_WINDOW`（悬浮窗）：Android 10+ 上从后台显示全屏拦截页，设置页有说明和入口。
   - `FOREGROUND_SERVICE_SPECIAL_USE`：Play Console 声明 subtype 用 manifest 里的 `parental_control_screen_time`，并附操作视频：默认 PIN 1234 → 授权使用情况访问 → 给某 App 设 1 分钟 → 打开到点弹拦截页。
6. 受众：仅成人（18+ 家长），不要加入 Designed for Families / 儿童类别；内容分级按工具类填写。
7. 当前版本**无广告、无内购**；以后加广告或订阅再更新 Data safety/广告声明。

## 签名

默认 `assembleRelease`（或 Play/sideload 变体）在缺少 `keystore.properties` 时回退 debug 密钥签名，方便直接安装测试；**上传 Google Play 必须用正式 upload key**：在仓库根目录放 `keystore.properties`（已加入 `.gitignore`，不会提交；当前仓库里已有生成好的一套 `upload-keystore.jks` + `keystore.properties`，请自行备份）：

```properties
storeFile=release.jks
storePassword=你的密码
keyAlias=你的别名
keyPassword=你的密码
```

再执行 `./gradlew :app:bundlePlayRelease`（Play）或 `./gradlew :app:assembleSideloadRelease`（侧载），就会用你的密钥签名。

## License

[MIT](LICENSE)
