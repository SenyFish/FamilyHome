# 隔离拨号、来电与跳转测试

仅用于隔离模拟器，包名 `cn.home.preview.chat`，名称「离线界面测试」。该 APK 只申请通知、全屏通知和运行前台服务的权限，不联网，不接入真实通讯服务。拨出和接听操作只记录本机选择次数。独立跳转页可打开模拟器的系统设置。请勿将其与正式桌面一起交付。

拨号夹具验证无障碍控件模式。测试桌面和 Root 前台检查均限定为离线测试包。Root 模式的画面由 `RootVisionTest` 使用 Android 原生图形引擎在内存中模拟，`VisualFlowTest` 则核对决策及演练行为。这里的夹具没有按 Reno5 的微信画面排版，请使用无障碍控件模式运行下列实验。

## 操作

1. 在测试环境中把面向此测试包的 QA 版本桌面设置为默认桌面，开启相应的无障碍服务。生产包只识别其原本的应用，不响应此测试包。
2. 打开 `.MainActivity`，选「同窗选择框」，保持错误标题关闭。点「请求添加家人甲到默认桌面」，按系统确认流程添加。微信标题使用「家人甲」，桌面备注填「女儿」，快捷方式 ID 为 `offline-ui-family-a`。
3. 可通过「手动打开练习页」先核对练习界面，返回后清零计数。练习页上方的「视频通话」只是一条历史文本，无法点击。下方加号打开包含相册、拍摄、视频通话三项的面板。
4. 在家属管理开启「演练模式」，回 QA 首页点橙色摄像机。预期停在选择框。点取消后，本地最终选项累计次数应保持不变。
5. 关闭演练后，点一次蓝色摄像机。预期只有视频计数增加 1，语音保持 0。点照片只播放“女儿”，两个计数均不变。邀请页只是离线控件样例，即使出现文字也没有向外发送邀请。「挂断」仅关闭练习页。
6. 返回测试应用的设置页改选「独立对话框」，无需重新添加快捷方式，再执行上述检查。启用「切换错误标题」后页面改为「家人乙」，应在发起选择之前停止，所有计数保持不变。

## 家人排序

在练习页底部点「排序测试：添加家人乙」，完成第二次固定快捷方式和备注填写。家人乙只用于排序，拨号场景仍使用家人甲。长按首页的第一张头像再拖到第二行，确认次序互换，且本地通话选择次数没变。进入家属管理拖动排序手柄换回原顺序，重启测试桌面后复核。两位家人的快捷方式和头像仍应各自对应。

## 防误触验证

演练时在练习页点空白处、多任务、顶部下拉，确认没有误触菜单或进入最近任务。重新演练并分别点底部返回和 Home，应立即结束操作，计数保持原值。正常演练到选择框时确认可直接点取消。关闭演练后只在隔离环境选择视频，确认在邀请页可直接挂断，视频计数增一，语音计数不变。用错误标题再做一轮，确认拒绝后能正常操作。

## 亮屏来电

仅在 Android 13 隔离模拟器上使用同一轮构建的两个 APK。将 `SERIAL` 设为模拟器序列号，确认已安装两包。先打开一次练习应用，授予它通知权限，再让设备保持亮屏解锁。只在调用方具备系统 `DUMP` 权限时才能从外部驱动测试广播和跳转测试页。

```sh
adb -s "$SERIAL" shell am start -W -n cn.home.preview.chat/.MainActivity
adb -s "$SERIAL" shell pm grant cn.home.preview.chat android.permission.POST_NOTIFICATIONS
adb -s "$SERIAL" shell input keyevent KEYCODE_HOME
trial() {
    adb -s "$SERIAL" shell am broadcast -n cn.home.preview.chat/.CallReceiver --es op "$1"
}
trial reset
trial voice
trial stats
```

广播结果中 `result=0` 只表示夹具命令已执行，`result=1` 会附带错误。系统异步投递通知，待界面稳定后再次运行 `trial stats`。其中 `voice` 和 `video` 是实际进入来电页的次数，`accepted` 和 `rejected` 是按下按钮的次数，`jump` 是进入跳转测试页的次数。`active=41f,` 表示通知 41 仍有全屏入口，`t` 表示带有标签。

1. 先在原厂桌面记录基线，再在启用保护的测试桌面重复同一操作。可用 `adb -s "$SERIAL" shell dumpsys window displays` 核对前台组件。不要点击来电横幅。
2. 测试桌面下，`trial voice` 或 `trial video` 应仅打开对应的练习来电页一次，接听和拒绝计数均维持 0。来电页组件为 `cn.home.preview.chat/.plugin.voip.ui.VideoActivity`。手动点「接听」后，仅本地接听计数增加。
3. 来电仍有效时按 Home，执行 `trial repeat` 更新同一个通知，预期不再抢回焦点。执行 `trial cancel` 撤销本轮通知并关闭来电页，之后可再次发起邀请。每个独立场景开始前执行 `trial reset` 清理通知和本组计数。
4. 逐项检查下表中的排除场景。测试桌面不应打开来电页或跳转页，接听和拒绝计数保持 0。必须同时对照实际前台、通知及桌面日志，区分系统自动启动和桌面主动展开。

| 命令 | 实际发送的场景 |
| --- | --- |
| `trial message` | 普通消息 42 |
| `trial ongoing` | 先发布通话中通知 40，再发布 41 |
| `trial wrong` | 41 的全屏入口指向跳转测试页 |
| `trial nofull` | 41 只有内容入口 |
| `trial tagged` | 41 含额外标签 |
| `trial withdraw` | 发布 41 后立即撤销 |

另测微信真实来电存在的前台服务。每组先执行 `trial reset`，然后执行 `adb -s "$SERIAL" shell am start-foreground-service -n cn.home.preview.chat/.CompanionService`。确认只有 40 号服务通知时不会开页，再执行 `trial video` 或 `trial voice`。编号 40 在 `reminder_channel_id` 渠道并带有前台服务和持续通知标志时，可以与 41 号来电邀请共存。预期只打开一次，按键计数保持 0。执行 `trial cancel` 停止服务并删除本组通知。与此不同，`trial ongoing` 只模拟一条持续通知，缺少前台服务标志，桌面应拒绝展开。

夹具用一条静音的高重要性通知渠道 `voip_norify_channel_silent123456`，来电通知属于 `CATEGORY_CALL`。正常邀请的内容入口和全屏入口使用同一个不可变、显式的 Activity 待处理意图。广播接收器只投递或撤销通知，不负责打开来电页面。

## 跨应用跳转

在隔离模拟器运行 `adb -s "$SERIAL" shell am start -W -n cn.home.preview.chat/.JumpActivity`。分别点击「打开系统设置」和「新任务打开系统设置」，核对保护期间系统设置不可操作。临时回原厂桌面后重复，两种方式均应能进入设置。再次打开测试桌面后重测拦截。该页面不改动系统设置。

## 测试头像

项目根目录执行 `java -Djava.awt.headless=true verify/ui/AvatarFixture.java /tmp/portrait.png` 生成一张 1080 × 720 的虚构人像。将它放入模拟器相册。点家属管理的头像，选图、重新验证、拖动和缩放，然后保存。确认左侧方形照片改变，点照片仍只读出桌面备注。测试「恢复微信头像」后应回到练习应用提供的图标。

## 构建

开发机使用 `python3 build.py` 调用 SDK 37.0.0 的 aapt2、D8、zipalign、apksigner 和 Java 17 编译参数。每次构建创建临时测试证书，签名完成后临时密钥随构建目录清理。重建包不沿用旧签名，测试时保持同一套 APK。

构建通过仅代表签名、资源和归档检查成功。只有在隔离模拟器逐项核对结束后，才能报告相应的合成场景通过。任何结果均不能替代真机上的个人微信兼容性验证。

## 一并生成测试桌面

在 Linux 上使用 JDK 21，把 `ANDROID_HOME` 指向含 SDK 37.0、Build Tools 37.0.0 的目录。在项目根目录执行 `python3 verify/ui/lab_build.py`。程序只在临时目录中设置测试包名，核对两个 APK 的包名、测试入口及 DEX 中的目标包标识，再分别生成 `build/ui-lab/desktop-qa.apk` 与 `build/ui-lab/scenario.apk`，不会连接设备或安装软件。两个测试包只用于干净的模拟器。正式发布使用根工程的 `:app:assembleRelease`。
