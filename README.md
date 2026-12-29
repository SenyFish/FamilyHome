<a id="readme-top"></a>

<div align="center">
  <a href="https://github.com/SenyFish/FamilyHome">
    <img src="dist/Icon.svg" alt="家人桌面图标" width="80" height="80">
  </a>
  <h1>家人桌面</h1>
  <p>
    为不识字的长辈设计的 Android 桌面<br>
    <strong>点照片听称呼，一键打微信视频。</strong>
  </p>
  <p>
    <a href="https://github.com/SenyFish/FamilyHome/releases/latest"><img alt="最新发行版" height="21" src="https://img.shields.io/github/v/release/SenyFish/FamilyHome?sort=date&amp;style=for-the-badge&amp;label=APK&amp;labelColor=102435&amp;color=1757B8"></a>
    <a href="https://github.com/SenyFish/FamilyHome/actions/workflows/release.yml"><img alt="自动构建与发布" height="21" src="https://img.shields.io/github/actions/workflow/status/SenyFish/FamilyHome/release.yml?branch=main&amp;style=for-the-badge&amp;logo=githubactions&amp;logoColor=white&amp;label=Actions&amp;labelColor=102435"></a>
    <a href="#首次设置"><img alt="Android 8.0 及以上" height="21" src="https://img.shields.io/badge/Android-8.0%2B-007965?style=for-the-badge&amp;logo=android&amp;logoColor=white&amp;labelColor=102435"></a>
    <a href="#播报和提醒"><img alt="离线语音" height="21" src="https://img.shields.io/badge/%E8%AF%AD%E9%9F%B3-%E7%A6%BB%E7%BA%BF-92500B?style=for-the-badge&amp;labelColor=102435"></a>
  </p>
  <p>
    <a href="https://github.com/SenyFish/FamilyHome/releases/latest/download/FamilyHome.apk"><strong>下载最新版家人桌面（APK） »</strong></a>
    <br>
    <a href="#首次设置">首次设置</a> ·
    <a href="https://raw.githubusercontent.com/SenyFish/FamilyHome/main/dist/Name-Sample.wav">试听称呼</a> ·
    <a href="https://raw.githubusercontent.com/SenyFish/FamilyHome/main/dist/Voice-Sample.wav">试听报时</a> ·
    <a href="https://github.com/SenyFish/FamilyHome/issues">反馈</a>
  </p>
</div>

<p align="center">
  <a href="dist/Home.png"><img src="dist/Home.png" alt="日历下方是整行的手电筒按钮，应用栏下方是女儿的照片和视频按钮" width="30%"></a>
  <a href="dist/Settings.png"><img src="dist/Settings.png" alt="家属管理中的演练模式、播报音量和低电量提醒" width="30%"></a>
  <a href="dist/Editor.png"><img src="dist/Editor.png" alt="桌面读出女儿，拨号时核对微信里的家人甲" width="30%"></a>
</p>

<details>
  <summary>目录</summary>
  <ol>
    <li><a href="#给长辈示范">给长辈示范</a></li>
    <li><a href="#首次设置">首次设置</a>
      <ul>
        <li><a href="#把家人加到桌面">把家人加到桌面</a></li>
        <li><a href="#先演练再拨出">先演练再拨出</a></li>
      </ul>
    </li>
    <li><a href="#家属管理">家属管理</a></li>
    <li><a href="#更新与卸载">更新与卸载</a></li>
    <li><a href="#权限与隐私">权限与隐私</a></li>
    <li><a href="#从源码构建">从源码构建</a></li>
    <li><a href="#自动发布">自动发布</a></li>
    <li><a href="#反馈与致谢">反馈与致谢</a></li>
  </ol>
</details>

## 给长辈示范

> [!IMPORTANT]
> **第一次试用，请先[打开演练模式](#先演练再拨出)。** 这个开关默认关闭。橙色「演练」会停在拨出前，蓝色「视频」会发出真实邀请。

逐个演练，核对微信里显示的联系人。确认无误后关闭演练，再示范给长辈看。

> “点一下照片，听听这是谁。想跟女儿说话，就点她照片右边的蓝色摄像机。”

| 点哪里 | 会发生什么 |
| --- | --- |
| 轻点家人照片或照片下的称呼 | 只读出称呼，方便先听听是谁 |
| 微信语音或视频来电 | 亮屏解锁时自动打开微信来电页，仍要自己点接听或拒绝 |
| 蓝色「视频」 | 向这位家人发起微信视频通话 |
| 橙色「演练」 | 打开微信的通话选择框，不发出邀请 |
| 黄色时钟、浅绿色日历 | 分别读出几点几分、几月几号和星期几 |
| 日历下方橙色的「手电筒」 | 点这一行的任意位置开灯。[整行变黄，右侧出现对勾](dist/Flashlight.png)。再点一下关灯 |
| 微信、抖音、红果短剧 | 打开手机上对应的应用 |
| 充电提醒 | 插上充电器，或点「知道了」关掉提醒 |

手机没有闪光灯时不显示手电筒。相机占用闪光灯时，按钮暂时变暗，释放后自动恢复。

报时、日期、称呼和充电提醒都能离线播放。微信视频需要联网，只连 Wi-Fi 也能用。首页隐藏系统状态栏，保留返回和 Home。亮屏来电和桌面保护针对已授权 Root 的 Android 13 设备，详见[来电说明][wechat]。

<sub>截图取自 Android 13 隔离模拟器，人物和姓名均为虚构。图中的烧杯是离线练习应用，正式版显示手机上的微信图标。</sub>

<p align="right"><a href="#readme-top">返回顶部 ↑</a></p>

## 首次设置

手机系统需为 Android 8.0 或更高版本。先登录微信标准版，确认微信可以正常视频通话。相机和麦克风权限由微信管理。

1. [下载最新版 APK][apk]，安装家人桌面并保留原厂桌面。[查看发行记录][releases] · [下载 SHA-256 校验文件][checksums]
2. 首次打开时点「添加家人」，**设置六位数字密码**。以后长按首页右上角的电量即可进入[家属管理][settings]，离开后需重新验证。
3. 在「桌面和按键 → 选择桌面」中，将「家人桌面」**设为默认桌面**。按 Home，确认回到带大时钟的首页。
4. 回到家属管理，点「**开启无障碍**」，启用「家人桌面 · 微信通话和充电提醒」。若此项不可选，参阅 [Android 受限制设置说明][restricted]。
5. 默认的「无障碍控件」模式会自动开启系统自带的「随选朗读」。首次开启需要 Root 授权，已开启时不会重复写设置。在「家属管理 → 设备状态」可查看连接结果。无需开启 TalkBack 或启动朗读。

### 把家人加到桌面

在微信通讯录中打开好友资料，核对头像，点右上角「···」→「添加到桌面」。有些版本把这个入口放在「朋友设置」里。输入家属密码，填好两栏，再点「添加」。

| 字段 | 示例 | 怎么填 |
| --- | --- | --- |
| 微信备注 | 家人甲 | 照着微信单聊顶部的标题填写。每位家人用不同的备注，确保能完整显示 |
| 桌面备注 | 女儿 | 填长辈熟悉的称呼。点照片只会念这几个字 |

改桌面备注不会改微信里的名字。在「微信家人 → 管理 → 试听备注」里听一遍，尤其要留意多音字。

### 先演练再拨出

1. 在家属管理的「微信家人」里打开「演练模式」。这个开关对所有家人生效，退出后仍会保留。
2. 回到首页，点家人旁的橙色「演练」。看到微信列出「视频通话」「语音通话」「取消」时，点「取消」。回到家属管理可查看上次结果。
3. 逐个确认联系人后关闭演练。按钮变成蓝色「视频」，就可以正式呼叫了。

自动拨号时，桌面会暂时挡住误触。提交邀请前可按返回或 Home 取消。提交后在微信里操作和挂断。换微信账号、更新微信、调整字体或显示大小后，请重新演练。

<details>
  <summary>演练停在微信聊天页怎么办？</summary>

先在「家属管理 → 设备状态」看上次操作。1.3.1 起还会保留最近一次正式拨号的异常提示，按 Home 取消、演练或后续成功都不会覆盖这条记录。若提示邀请是否发出尚未确认，请先查看微信，避免重复呼叫。

如果上次的通话选择框还在，先点「取消」，收起键盘，再核对默认桌面和无障碍服务。如果在微信里改过备注，在「管理 → 修改备注」里把「微信备注」更新为新的单聊标题，再演练一次。

在 OPPO Reno5（Android 13、微信标准版 8.0.81，版本号 3240）上，「无障碍控件」模式需要随选朗读已连接。1.3.2 起，切回控件模式、服务重连或回到桌面时都会检查连接。运行中关闭随选朗读，家人桌面也会自动重新开启。若自动开启失败，可在系统无障碍设置中手动开启，再点橙色「演练」。控件模式不截屏，也不会自动切到 Root 识别。

部分 OPPO Reno5 可由家属点「微信家人 → 无障碍控件 → 启用」，手动切换到 Root 识别。此模式仍需无障碍服务，仅适配 Android 13 及以上、1080 × 2400 竖屏、简体中文微信的特定布局。

详见[微信视频适用范围][wechat]。

</details>

**[真机测试][tests]** 在 OPPO Reno5 上验证了微信 8.0.81 的亮屏语音和视频来电，接听仍由本人操作。1.3.1 使用 Root 识别，分别演练了两位家人及重新亮屏后的拨号，均到达通话选择框。另用指定测试账号正式拨出一次，微信打开了视频通话页，防误触随即解除。

在同一设备和微信 8.0.81（3240）上，开启「随选朗读」后，两位家人的控件演练都到达了选择框。1.3.2 另测了关闭随选朗读后立即点演练，桌面先自动恢复服务再打开微信。两轮控件测试均未截屏、未发出邀请。

<p align="right"><a href="#readme-top">返回顶部 ↑</a></p>

## 家属管理

长按首页右上角的电量，输入家属密码。[查看管理界面][settings]

### 家人排序、照片和称呼

- 在首页长按家人照片或称呼，上下拖动，松手保存。家属管理里可以拖动每行的排序手柄。两处顺序同步，拖过「视频」不会拨号。

- 要**换照片**，点头像上的铅笔或「管理 → 自定义头像」。从相册选图，重新验证密码，拖动、缩放后点「保存头像」。只保存裁好的方形副本，取消后仍用原头像。[查看裁剪界面][avatar]
- 点「管理 → **恢复微信头像**」，即可重新使用微信快捷方式提供的图标。
- 要**改称呼**，点「管理 → 修改备注」，改完「桌面备注」后用「试听备注」确认。[了解离线朗读][names]

### 播报和提醒

- **播报音量默认 65%。** 连接无障碍服务后可拖动滑杆，点「试听」。设为 0% 会关闭全部播报，充电弹窗仍保留。播放结束后恢复原来的无障碍音量，播放中手动调整的档位会保留。未连接服务时，如已开启播报，音量跟随系统。[播报说明][voice]
- **低电量提醒默认设为 20%。** 手机没接电源、电量降到该值或更低时会提醒。可选 10%、15%、20%、25% 或 30%，点「试听弹窗」可预览[充电提醒](dist/Charge.png)。

确认后，直到接上电源或电量回升到设定值以上，手机都不会重复提醒。锁屏、黑屏、通话或拨号时会暂缓提醒。在其他应用上显示还取决于无障碍服务和系统后台弹窗权限。

### 桌面和按键

家人桌面设为默认并获得 Root 授权后，屏蔽状态栏下拉与快捷设置，默认开启三键导航的「拦截多任务键」。允许微信、抖音和红果短剧，保留系统接听、紧急呼叫和必要的权限弹窗。名单外应用可能短暂出现，随即回到家人桌面。已有最近任务卡片会保留。

点「返回原厂桌面」，系统操作恢复，按 Home 也回原厂。要恢复家人桌面的设置，在原厂桌面点「家人桌面」图标。长期更换默认桌面请用「选择桌面」。两种切换都不更改独立的全禁装设置。退出家属管理可用顶部「完成」或系统返回键。[按键与恢复说明][navigation]

<p align="right"><a href="#readme-top">返回顶部 ↑</a></p>

## 更新与卸载

「全禁装」生效期间，家人桌面本身也无法更新。

1. 已开启禁装时，点「应用安装 → 解除禁装，开始维护」，等状态变为「未禁装」。
2. 从[发行页][releases]下载同一签名的新版 APK，直接覆盖安装。密码、头像、微信快捷方式和偏好会保留，旧版语音缓存按桌面备注重新生成。
3. 按 Home，点照片试听，打开演练模式，再用橙色按钮试一次。确认后关闭演练，按需手动恢复全禁装并核对状态。

1.3.0 起「设备状态」显示真实版本。1.2.0 和 1.2.1 的该页[仍显示 1.1.1][status]，旧版请看系统「应用信息」。

<details>
  <summary>如何开启全禁装？</summary>

全禁装需要 Root。先确认桌面和通话可用，再检查当前用户已安装并启用微信标准版、抖音标准版和红果短剧。后两款应用只在开启全禁装时需要。

点「家属管理 → 应用安装 → 开启全禁装」，确认授权。它会限制当前用户安装和更新应用，其他用户、Root 工具和厂商专用安装渠道可能不受限制。

</details>

> [!WARNING]
> **卸载、清除数据或撤销 Root 前，先解除禁装并返回原厂桌面。** 否则卸载后系统可能仍禁止安装应用。详见[禁装与恢复][lock]。

<p align="right"><a href="#readme-top">返回顶部 ↑</a></p>

## 权限与隐私

- 家人资料、密码校验值、裁剪后的照片、备注音频和操作结果均**保存在本机**。
- 桌面可查看网络状态、调整音频，**不申请联网、通讯录、电话、相机、录音、全盘读图或悬浮窗权限**。手电筒只控制后置闪光灯，不打开相机。拨号时通过无障碍服务临时防误触，不记录按键内容。
- 桌面保护只处理系统前台切换事件和微信来电通知标记，核对微信原始全屏入口。展开来电不取屏、不模拟点击，不保存聊天内容，不调整铃声或勿扰。
- 「随选朗读」是能读取屏幕内容的系统无障碍服务。家人桌面只将该服务加入当前用户的已启用列表，保留其他服务、快捷键和触摸探索设置。改用 Root 识别后，桌面停止自动开启随选朗读，保留它当前的开关状态。
- 在适配的微信 8.0.81 上，桌面用无障碍手势轻触核对过的「更多功能」面板里的视频入口。演练只检查随后弹出的三项选择框，不点其中任何一项。[查看核对方式][wechat]
- 家属主动启用 [Root 识别][wechat] 后，桌面**仅在发起视频或演练期间取屏**。整屏数据短暂经过内存，只识别标题栏、输入栏和通话菜单等指定区域，不保存或上传画面。

## 从源码构建

项目使用 Java 17、AndroidX 和 sherpa-onnx，包名为 `cn.home.family`。版本名和版本号见 [app/build.gradle](app/build.gradle) 中的 `versionName` 和 `versionCode`。[验证记录][tests]

构建需要 JDK 21、Android SDK 37.0 和 Build Tools 37.0.0。仓库已包含 Gradle Wrapper、离线模型、词典和推理库。首次构建需要下载 Gradle 和 Maven 依赖。

```sh
git clone https://github.com/SenyFish/FamilyHome.git
cd FamilyHome
sh gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
```

Windows 下用 `.\gradlew.bat` 替换 `sh gradlew`。上述命令生成未签名的 APK。用 Python 3 标准库核验包内资源。

```sh
python3 verify/voice/verify.py --apk app/build/outputs/apk/release/app-release-unsigned.apk
python3 verify/names/verify.py --apk app/build/outputs/apk/release/app-release-unsigned.apk
```

[离线练习应用](verify/ui/README.md)仅用于隔离测试。

## 自动发布

每次推送到 `main`，[GitHub Actions][actions] 都会运行单元测试、Lint 和 Release 构建，核对 APK 中的离线语音、模型和原生库。检查通过后，独立的发布任务用原证书签名，验证证书指纹、APK v2/v3 签名和 16 KiB 对齐，再将 [FamilyHome.apk][apk]、对应提交的源码 ZIP 和 [SHA256SUMS.txt][checksums] 上传到 [GitHub Releases][releases]。

[工作流](.github/workflows/release.yml) 从构建产物读取版本名。首次发布使用 `v<版本名>`，例如 `v1.3.0`。同版本后续推送追加构建号，例如 `v1.3.0-build.2`，保留旧版下载。构建号只用于区分发行记录，APK 内的版本仍由 Gradle 配置决定。重跑已发布的任务时，工作流会核对提交和附件校验值，不覆盖已有文件。

签名使用 GitHub 的 `release` 环境，仅允许 `main` 分支部署。环境 Secrets 中的 `ANDROID_KEYSTORE_BASE64` 保存单密钥 PKCS#12 签名库的 Base64 编码，`ANDROID_KEYSTORE_PASSWORD` 保存密码。缺少签名材料或证书与[原版指纹](notes/Tests.md#构建和签名)不符时，发布会失败。

## 反馈与致谢

如果演练失败，欢迎在 [GitHub Issues][issues] 写明手机型号、Android 版本、微信版本、识别方式和停在哪一步。请隐去姓名、照片和聊天内容。提交代码前可按[测试记录][tests]核对受影响的场景。

- [MeloTTS-Chinese][melotts] 与 [sherpa-onnx][sherpa] 提供离线语音能力。模型、词典、推理库与音频的来源和许可见[备注朗读][names]和[预制语音][voice]。
- [清享桌面][qingxiang]和[碰卡找家人][nfc]提供了交互思路。
- README 采用 [Best-README-Template][template] 的结构。

<p align="right"><a href="#readme-top">返回顶部 ↑</a></p>

[apk]: https://github.com/SenyFish/FamilyHome/releases/latest/download/FamilyHome.apk
[actions]: https://github.com/SenyFish/FamilyHome/actions/workflows/release.yml
[releases]: https://github.com/SenyFish/FamilyHome/releases
[checksums]: https://github.com/SenyFish/FamilyHome/releases/latest/download/SHA256SUMS.txt
[issues]: https://github.com/SenyFish/FamilyHome/issues
[status]: https://github.com/SenyFish/FamilyHome/blob/v1.2.0/app/src/main/java/cn/home/family/FamilySettings.java#L238
[settings]: dist/Settings.png
[avatar]: dist/Avatar.png
[restricted]: https://support.google.com/android/answer/12623953?hl=zh-Hans
[wechat]: notes/WeChat.md
[tests]: notes/Tests.md
[names]: notes/NameVoice.md
[voice]: notes/Voice.md
[navigation]: notes/Navigation.md
[lock]: notes/InstallLock.md
[melotts]: https://huggingface.co/myshell-ai/MeloTTS-Chinese
[sherpa]: https://github.com/k2-fsa/sherpa-onnx
[qingxiang]: https://github.com/myucxy/QingxiangLauncher
[nfc]: https://github.com/asdf1234gh2/nfc-family-call
[template]: https://github.com/othneildrew/Best-README-Template
