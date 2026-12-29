# 离线播报桌面备注

点家人头像或选择「管理 → 试听备注」时，直接播报家属填写的桌面备注。例如填“小女儿”就只读“小女儿”。称呼和报时使用同一款女声。模型、词典及推理库都随 APK 提供，不依赖系统朗读服务、联网、下载或录音权限。

## 读音和限制

- 输入来自「桌面备注（点头像朗读）」。微信备注仅用于核对视频通话对象。支持词典内 20,888 个单字、常见称呼、英文字母和数字，包括全角英数。数字逐位读，例如“０８”读“零八”。英文按上游词典读，生词可能逐字母拼读。
- 普通标点、空格及常见装饰表情不念。英文词间保留分隔。含生僻字、无法识别的文字或控制码时整条报错，避免漏字。纯表情、空白、超过 64 个可读字符或超过 256 个 UTF-16 单元的备注也会报错。
- 多音字依照词典的词组及单字读音，程序不猜姓氏。同一个字在不同人名中的读音可能不同，以实际试听为准。
- NameSynth 只打开固定名称的 APK 资源。它在工作线程以单线程 CPU 模式合成，禁用调试输出，合成错误不传出可能带原文的引擎消息。合成和释放共用一把锁。释放可以重复调用，释放后再次合成会报错。
- NameAudio 的 FHM4 缓存绑定快捷方式和桌面备注。升级后，桌面自动为 FHM1 至 FHM3 的旧音频重新合成，避免沿用缺尾音的录音。点击时，播放线程直接读取有效缓存，无须等待其他家人的合成任务。仅在缺少匹配音频时交给合成线程。旧页面退出只取消它发起的姓名播报。
- 单字备注保留原有的前置停顿，按 0.70 倍语速输入。双字按 0.72 倍，其余按 0.78 倍。多字备注前后的停顿和称呼在同一次推理中生成，给声母和韵尾留出空间。停顿只用于合成，不写入备注或拨号信息。
- 模型输出为 44.1 kHz 单声道浮点采样。Java 层先低通再按 441 比 160 重采样，按 10 毫秒帧裁去长静音，在检测到的语音前后分别保留最多 60 和 100 毫秒，按报时语音相同的响度目标归一化。最终输出 16 kHz 单声道有符号 PCM16，首尾有 5 毫秒渐变。同一音轨开头留 120 毫秒静音供扬声器启动，结尾留 160 毫秒静音供播放完毕后恢复音量。空白、非有限值、异常短或超过 59 秒的引擎结果直接报错。

## 发布来源和许可

[MyShell.ai MeloTTS Chinese](https://huggingface.co/myshell-ai/MeloTTS-Chinese) 使用 MIT 许可。使用 [sherpa-onnx 官方导出包](https://github.com/k2-fsa/sherpa-onnx/releases/tag/tts-models) vits-melo-tts-zh_en.tar.bz2。原模型为中英双语、单说话人，声线编号 0。保留原始词典、音素表和 LICENSE-MeloTTS.txt。对 259 个权重张量做按轴对称有符号 8 位量化，并插入 DequantizeLinear 节点。推理仍使用浮点运算。模型文件为 44,894,971 字节，首次合成需要加载模型，运行内存会高于磁盘大小。

[官方 Android 绑定 2.0.4](https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.4) 原件为 sherpa-onnx-static-link-onnxruntime-2.0.4.aar，项目内命名为 app/libs/sherpa-onnx-2.0.4.aar，文件内容未修改。sherpa-onnx 采用 Apache 2.0，Android ARM64 和 x86_64 静态链接 [ONNX Runtime 1.28.2](https://github.com/microsoft/onnxruntime/tree/v1.28.2)，后者采用 MIT。AAR 的最低 Android API 为 21，绑定按 Kotlin 1.7.20 构建，工程使用兼容的 Kotlin 标准库。开启 R8 混淆时必须保留 com.k2fsa.sherpa.onnx 包内 JNI 类名及字段、方法名。

APK 的 assets/names/THIRD-PARTY-NOTICES.txt 收录运行库和词典所涉上游项目的许可、版权、来源版本及 ONNX Runtime 第三方声明，包含 CMUdict、pypinyin、pinyin-data 和 phrase-pinyin-data。分发时同时保留该声明和 LICENSE-MeloTTS.txt。词典由[官方导出代码](https://github.com/k2-fsa/sherpa-onnx/blob/v2.0.4/scripts/melo-tts/export-onnx.py)生成。

## 校验与复现

日常构建直接使用仓库内的模型、AAR 和声明，无须运行 Python。核验脚本只使用 Python 标准库，可检查文件 SHA-256、词典覆盖、JNI 函数以及 ARM64 和 x86_64 的 ELF 加载段是否满足 16 KiB 页要求。检查 APK 时还核对成品中的模型、许可、JNI 方法及未压缩原生库的 ZIP 对齐。该检查不会在手机上执行代码。

~~~
python3 verify/names/verify.py
python3 verify/names/verify.py --apk app/build/outputs/apk/debug/app-debug.apk
~~~

| 文件 | SHA-256 |
| --- | --- |
| 官方模型压缩包 | 826530766943389dad1512371db97997f51676922039268178105d79b5db8217 |
| 原始 model.onnx | bf30582eb1b012250a35b1a4a80e7dfbcf8485e7bb9de0d95efbbeef0e4ad86d |
| melo-q8.onnx | 4bb64f490f82c4af744e913810d8c7c7f7a3209cc11bd649874ccbd23b6bebd0 |
| lexicon.txt | 7236884b02435ac5d10cf69b4be40a61b45aa676b5300f0e412f185748fee528 |
| tokens.txt | d18664a7e12bd7ea1022ddaf951e534e136815016c5a809d6b64156bffb4369d |
| 官方静态 AAR | 0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087 |

复现量化使用 Python 3.10 的独立虚拟环境。将已经核对 SHA-256 的官方模型包放在项目外。以下命令从项目根目录执行，产物只写到临时目录。

~~~
work=$(mktemp -d)
python3 -m venv "$work/venv"
"$work/venv/bin/python" -m pip install -r verify/names/requirements.txt
tar -xjf /path/to/vits-melo-tts-zh_en.tar.bz2 -C "$work"
"$work/venv/bin/python" verify/names/quantize.py "$work/vits-melo-tts-zh_en/model.onnx" "$work/melo-q8.onnx"
cmp "$work/melo-q8.onnx" app/src/main/assets/names/melo-q8.onnx
"$work/venv/bin/python" verify/names/smoke.py "$work/samples"
~~~

smoke.py 使用相同版本的 Linux CPU 引擎和应用内模型，合成 42 条虚构桌面备注，包含以“焕”“欢”“安”等字结尾的双字称呼，保存原始 44.1 kHz 波形供试听。语音合成含随机性，两次波形不一定逐字节相同。NameSynthTest 独立核验文本处理、拒绝异常输入、抗混叠、响度、轻声母和韵尾的保留、首尾静音。以上测试只覆盖主机端推理、Java 处理与二进制静态检查。
