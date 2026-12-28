# 离线普通话播报

语音已经随安装包提供。手机无须安装语音引擎、下载语音包、插卡或联网。点击时钟播放本地时刻，点击日期播放公历月、日和星期。整点和半点各用一条预先合成的完整语音，其余时刻按小时和分钟组合。例如 15:05 播报“现在是下午三点零五分”，周日的日期播报“今天是十二月二十七号，星期天”。

低电量播报“手机快没电了，请插上充电器”。其他语音分别提示应用缺失、应用打不开、无线网未连接、微信辅助未开启、微信未拨出、需检查通话、演练已结束或无法确认拨出结果。以上预制语音内容固定。点击照片另由[内置离线模型](NameVoice.md)朗读家属填写的桌面备注，不加开场白。

每次点击会替换上一次播报。播放时申请短时音频焦点。无障碍服务连接后由 [FLAG_ENABLE_ACCESSIBILITY_VOLUME](https://developer.android.com/reference/android/accessibilityservice/AccessibilityServiceInfo#FLAG_ENABLE_ACCESSIBILITY_VOLUME) 申请独立音量通道。家属滑杆控制全部播报，默认 65%，0% 表示关闭。每次播放会换算为系统档位并核对，结束或中断时只在同一服务仍有效且没有手动改动时恢复原档位。程序不会写入音乐、通话或铃声音量。未连接服务时，家属页显示「音量随系统」。启用了服务但系统没有接受调整时会显示具体错误。通话、系统静音及蓝牙音频路由会影响听感。系统拒绝播放时会提示并在日志中标明原因。Android 15 及以上对在后台请求音频焦点有额外限制，详见 [Android 音频焦点文档](https://developer.android.com/media/optimize/audio-focus)。

## 生成来源与授权

- [MeloTTS-Chinese](https://huggingface.co/myshell-ai/MeloTTS-Chinese) 为 MyShell.ai 的 MIT 授权模型。使用模型自带普通话女声，无个人录音或声音模仿。版权及授权原文打包在 `app/src/main/assets/voice/LICENSE.txt`。
- 构建期使用 [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 的 [官方 VITS 转换包](https://k2-fsa.github.io/sherpa/onnx/tts/pretrained_models/vits.html#vits-melo-tts-zh-en-chinese-english-1-speaker)。预制短语只需 PCM 文件。姓名合成另打包量化模型、词典和 Android 本地推理库。应用不含 Python。
- 导出的语音为单声道 16 kHz、16 位小端 PCM。每次在工作线程上读取所需片段，组合为单个 Android AudioTrack 进行播放。详见 [AudioTrack 官方文档](https://developer.android.com/reference/android/media/AudioTrack)。

## 核验

在项目根目录使用 Python 3 标准库即可核验资源。第二条命令额外比对 APK 中的文件，请按实际构建类型选择 APK 路径。

```sh
python3 verify/voice/verify.py --demo /tmp/family-voice.wav
python3 verify/voice/verify.py --apk app/build/outputs/apk/debug/app-debug.apk
```

检查覆盖 1,440 种时刻、闰年 366 个日期和 9 条提示，验证 189 个片段存在、样本数合理、音量范围、首尾过渡、片段重复和版权文本。样音含下午三点零五分、十二月二十七号星期天以及电量提醒。音频数据检查不能代替在目标手机上试听。

## 重新生成

日常构建直接使用现有音频。只有修改语音文案时才需要下载模型。使用 Python 3.10 的独立虚拟环境，将模型和候选语音均放在项目外。按 [官方发布](https://github.com/k2-fsa/sherpa-onnx/releases/tag/tts-models) 下载 `vits-melo-tts-zh_en.tar.bz2`，本次使用文件的 SHA-256 为 `826530766943389dad1512371db97997f51676922039268178105d79b5db8217`。

```sh
work=$(mktemp -d)
python3 -m venv "$work/venv"
"$work/venv/bin/python" -m pip install -r verify/voice/requirements.txt
# 将已核对的模型包放到 "$work" 下。
tar -xf "$work/vits-melo-tts-zh_en.tar.bz2" -C "$work"
"$work/venv/bin/python" verify/voice/generate.py "$work/vits-melo-tts-zh_en" "$work/clips"
python3 verify/voice/verify.py --assets "$work/clips" --demo "$work/sample.wav"
```

为避免单独合成短词时声母不清，单位数日期、零几分和星期都会带前文生成。脚本按试听确认的切点去掉前文，补入短暂静音后再导出。五月单独采用“今天是，五月”的停顿，避免模型在短句中吞音。

可以在生成命令末尾加 `--only battery` 单独重制一条提示。合成结果可能有轻微随机差异，替换正式资源前要试听读音、停顿、响度，并用核验脚本检查最终资源。
