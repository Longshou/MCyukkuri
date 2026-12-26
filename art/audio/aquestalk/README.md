# 油库里对白的 AquesTalk1 配音

台词来源见[对白说明](../../dialogue/README.md)，发声路线与《油库里日记》素材边界见[原声研究](../DIARY_AUDIO_RESEARCH.md)。制作参数保存在 [recipe.json](recipe.json)；[manifest.json](manifest.json) 保存共享顶层元数据与 `clips_dir`／`species` 索引，逐条记录按种族拆分到 `clips/<species>.json`（每行一条、紧凑分隔符、按键排序），经 `scripts/aquestalk_manifest.py` 统一读写。

## 覆盖与声线

八种会说话的角色（灵梦、魔理沙、爱丽丝、橙、帕秋莉、妖梦、蕾米莉亚、芙兰朵露）的成油（`adult`）、幼语（`young`）、子油（`juvenile`）、赤油（`baby`）四档语音口吻都有本项目候选录音。注意这里的 `young`（幼语）是语音口吻档位，对应仍在说幼语的亚成油或成油，不等于单独的生长阶段（生命阶段四档为赤油／子油／亚成油／成油，见[术语表](../../../wiki/glossary.md#生命生长阶段4-档)）。共享情境句没有固定种族，按说话者的种族与档位各录一版，运行时用 `catalog.json` 的 `voices` 表选对应录音；特殊缺陷惨叫「ゆぴー」同样按说话者分别录制。

| 角色 | 声音 | 成体速度／音程 | 幼语 | 子油 | 赤油 |
| --- | --- | --- | --- | --- | --- |
| 灵梦 | `f1` | 100／100 | 100／125 | 100／112 | 100／150 |
| 魔理沙 | `f2` | 100／100 | 100／125 | 100／112 | 100／150 |
| 爱丽丝 | `f3` | 100／105 | 100／131 | 100／117 | 100／156 |
| 橙 | `f1` | 110／115 | 110／144 | 110／127 | 110／165 |
| 帕秋莉 | `f3` | 96／112 | 96／137 | 96／124 | 96／160 |
| 妖梦 | `f3` | 95／100 | 95／125 | 95／112 | 95／150 |
| 蕾米莉亚 | `f2` | 90／85 | 90／110 | 90／97 | 90／135 |
| 芙兰朵露 | `f3` | 110／120 | 110／145 | 110／132 | 110／165 |

灵梦 `f1`、魔理沙 `f2` 来自程序内置对应关系；幼语音程 125 来自八景 U 原表。其余角色、子油与赤油参数为本项目候选：成体基准上幼语 +25、子油 +12、赤油 +50（最高 165）。这些数字不声称复原八景 U 或《油库里日记》的公开声线，也不替代用户试听。播放时还会按体型缩放音量与音高（见 `VoiceScale`），并给同一个体叠加稳定的 UUID 音高偏移，因此同族同档的两只油库里也不会完全同声。

## 文件与母带

语音 OGG 直接单一源保存在 `src/main/resources/assets/mcyukkuri/sounds/voice/{native,native112,original}/`，不再在 `art/audio/aquestalk/ogg/` 保存重复副本，格式为 32 kHz 单声道 Vorbis。`clips/<species>.json` 省略与 [manifest.json](manifest.json) 顶层值相同的字段（`engine`、`prosody_version`、`player_sha256`、`preset_sha256`、`recipe_sha256`、`engine_sha256`）以及可由条目 ID 与 `origin` 推导的 `ogg`／`master`；`scripts/aquestalk_manifest.py` 加载时自动补回全部字段，导出器 `scripts/export_dialogue.py` 原地校验哈希并生成 `catalog.json`、`sounds.json` 与多语言条目。

录音只提交 OGG，WAV 母带保存在本机 `--masters-directory`（默认 `.local/aquestalk-masters/`，不入库），加载后的记录用 `master`／`master_sha256` 表示本机路径与指纹（分片中仅保留 `master_sha256` 与偏离默认规则的 `master`）。早期旧条目的 `wav`／`wav_sha256` 仅保留历史制作指纹，历史 `masters/` 目录已移出仓库，缓存检查只读取对应的 OGG。

## 制作

`scripts/build_aquestalk_dialogue.py` 默认制作 `runtime-lines.json`、`speech-tiers.json`、81 条 `shared_runtime` 情境句和缺陷惨叫，逐条调用本机 AquesTalkPlayer 并编码 OGG。支持：

- `--ids-json`：只制作指定 ID，接受字符串数组或 `{"ids": [...]}`；未选中的录音和母带保持不动。
- `--player`、`--work-directory`：本机播放器与临时目录。
- `--masters-directory`：本机 WAV 母带目录，默认 `.local/aquestalk-masters/`。
- `--keep-going`：单条失败记入 `--failures-json`（默认 `.local/aquestalk-failures.json`）后继续；全部完成后若仍有失败，进程以非零退出。
- `--checkpoint-every`：每 N 条写一次 manifest 与有变动的种族分片，默认 200；中断后可复用已完成录音继续。
- `--manifest`：读写指定的 manifest 顶层文件（同级 `clips/` 存放种族分片）；并行分片时每个进程用一份私有的基础目录副本，完成后合并。
- `--no-index`：跳过试听页生成，供并行分片使用。

缓存复用比较台词、实际合成输入、声线参数、来源哈希、工具／引擎指纹与 OGG 哈希。带 `wav` 的旧录音视为已审定的历史成品，不因音标写法差异重新录制；新录音按 `input_mode` 比较实际输入。

## 合成输入

全部配音经 `scripts/aquestalk_prosody.py` 按情绪（平静、开心、得意、疑问、生气、委屈、困倦、受惊）拆句并编排 AquesTalk1 原生 `#>` 重音、停顿气口、语速与强弱音量后，直接调用本机 AquesTalk1 引擎合成再重采样为 32 kHz 单声道 Vorbis（保持同一角色锁死音色与零底噪）。显示用日文原文不变，`clips/<species>.json` 记录实际输入与情绪标签。

声音文件、AquesTalkPlayer 与字典不进入模组资源。使用条件以[官方下载与许可说明](https://www.a-quest.com/products/aquestalkplayer.html)为准。
