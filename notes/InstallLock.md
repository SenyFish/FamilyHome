# 家属维护与禁装恢复

## 开启前

先安装并启用微信标准版（`com.tencent.mm`）、抖音标准版（`com.ss.android.ugc.aweme`）和红果短剧（`com.phoenix.read`）。应用会核对这三个包在当前手机用户下是否已安装、已启用、未暂停，不能凭此判断安装包来源或签名是否可信。请从可信渠道安装。

在家属设置中手动开启禁装，并在手机的 Root 管理器中确认授权。第一次启用后，建议家属在现场确认一次解除和重新开启均有效，再交给老人使用。不同版本的 ColorOS 可能限制系统命令，出现错误时以应用回读的系统状态为准。

## 日常与更新

- 日常禁装针对**当前 Android 用户**，系统会拒绝常规新安装和更新，包括这三款应用、桌面自身和通常的 ADB 安装。已安装应用仍可使用。桌面显示的三个入口与这个系统开关相互独立。
- 更新时由家属在设置中解除禁装，确认显示已解除，再安装可信更新。维护期间，其他应用也可以按系统原来的权限申请安装。完成后需要家属**手动重新开启**。
- 开关只设置 `no_install_apps`，不修改未知来源授权、应用商店、网络或其他限制。它无法限制其他持有 Root 的工具，也不保证拦截已创建的安装会话或厂商私有安装路径。
- **请先解除禁装，再卸载桌面、清除其数据或移除 Root。** 系统限制可能持续存在，应用数据中的归属记录会随清除数据或卸载而丢失。

## 异常处理

应用通过 Android 的 `UserManager` 查询真实限制。每次写入会在同一轮 Root 授权中检查当前前台用户和本机 `pm help`。只有手机明示支持按用户设置限制时才执行。命令成功后还要回读结果。无法确认时会报错。

启用前，应用先在当前用户的本机私有目录记录本次操作，确保命令执行后进程意外退出仍能恢复。下次查看时，系统实际未限制则显示已解除。系统有限制但本机没有记录时，应用拒绝接管。Android 对这个开关只公开生效状态，多个管理工具在操作过程中先后写入同一开关时，应用无法准确区分来源。请勿同时用其他工具管理它。

## 清除数据或卸载后仍有限制

以下只适用于家属能确认限制确由本桌面设置、手机仍可授权 Root 的情况。若限制来自单位管理、家长控制或其他工具，请由原管理方解除。手机与电脑已完成调试授权后，在电脑终端先检查目标设备。

```powershell
adb devices -l
```

把下面的 `设备序列号` 替换为已核实的老人机序列号，切换到此前启用禁装的手机用户。读取其编号并核对命令支持情况。

```powershell
adb -s 设备序列号 shell am get-current-user
adb -s 设备序列号 shell pm help
```

确认帮助中有 `set-user-restriction [--user USER_ID] RESTRICTION VALUE`，且当前用户就是启用时的用户。下面示例中的 `10` 必须替换为实际编号。执行时在手机端确认调试终端的 Root 授权。

```powershell
adb -s 设备序列号 shell 'su -c "/system/bin/pm set-user-restriction --user 10 no_install_apps 0"'
```

若本机 `pm help` 列出了 `get-user-restriction`，可用下列命令回读，结果应为 `false`。较旧系统可在本桌面家属设置中重新查看，或用 `adb -s 设备序列号 shell dumpsys user` 在本机核对目标用户的有效限制。不要将完整系统输出对外发送。

```powershell
adb -s 设备序列号 shell 'su -c "/system/bin/pm get-user-restriction --user 10 no_install_apps"'
```

若仍受限制，不要清除其他系统策略。检查是否有设备管理方另外设置了限制。

[Android 用户限制说明](https://developer.android.com/reference/android/os/UserManager#DISALLOW_INSTALL_APPS) · [AOSP 安装会话检查](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/pm/PackageInstallerService.java#686) · [AOSP 按用户设置限制的命令](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/pm/PackageManagerShellCommand.java#3304)
