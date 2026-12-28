# 表情体系

画新脸、改旧脸、给一段演出挑脸之前读这一页：先定心情在图上的位置，再按表选部件。部件画法与格子见 [face_palette.py](tools/face_palette.py)，登记与流程见[标准表情](STANDARD-EXPRESSIONS.md)，脸在动作里怎么停留、怎么换见[表情与动作适配](FACE-MOTION.md)，什么时候该有什么心情见[演出准则](../../docs/PERFORMANCE_RULES.md#表情)。

带 `*` 的是还在等用户挑选的草稿（[drafts/face-parts](drafts/face-parts/author.py)），通过前不当现成的脸用。

## 1. 用户定的规则（2026-12-26）

- 眼型不轻易改变。生气主要靠嘴（和眉）表现，不画吊梢眼。
- 不画锯齿嘴，它天生让人不想亲近。
- 单眼眨、单眼眯只适合一闪而过，长时间保持的脸两只眼都睁开。
- 被打懵、惊呆用白眼。
- 油库里不轻易噗咕，不拿它表示一般的生气。
- 口水的颜色要和捕食种的牙分得开，只从张开的嘴里流：用泪的蓝，从舌头上漫过嘴唇挂下来，或从嘴角拉一道细线。
- 戒备是皱着眉的焦急、担心、警惕，不是冒冷汗；赔笑是尴尬，不是卖萌。
- 普通种画表情时不露出牙齿（用户 2026-12-28）；咬牙、硬笑靠嘴线、眉和脸色说。
- 捕食种张开的嘴都有牙，每颗两三格，小圆嘴也画。虎牙是 L 形：牙根两格贴着上唇、往嘴中间收，外侧那格下面再接一格牙尖；牙尖下面还要看得见口腔。两根竖直的白条会看成板牙（用户 2026-12-28）。普通种不露牙。
- 咬着牙说话的嘴：下唇不比上唇宽，不然像地包天；嘴的线条围住的地方不留露出肤色的小点（用户 2026-12-28）。
- 眼睛以“亮闪闪”为准，凶的脸也要可爱。
- 眼泪长在眼睛上：贴着下眼皮的一汪水，不比眼睛宽，在外眼角坠一小颗，或一小滴一小滴往下掉；不画等宽的竖条、不画大过眼睛的泪珠、不画散开的几滴（用户 2026-12-28）。最激动的哭靠眼里晃碎的亮光和张到最大的嘴。
- 差分按需求给：常遇到的时刻才多备一张，细枝末节不堆花样（用户 2026-12-28）。

## 2. 眼睛：固定的一家

量自现用部件（15×12 格）。标准眼 `eye.neutral` 有 21 张脸在用，是全家的样板。

| 项目 | 标准 |
| --- | --- |
| 外形 | 竖着的圆，宽 9 高 10，占第 2～11 行；没有上眼皮线 |
| 颜色 | 近黑的瞳填满整只眼，下沿一道暖棕 |
| 亮点 | 左上角一大块白，12 像素，约占眼睛的五分之一；两只眼朝同一边，不镜像 |

| 想表达 | 允许的变法 | 部件 |
| --- | --- | --- |
| 精神、感动、佩服 | 亮点放大，右下加一小点；像憧憬，不用在慌张、挨饿、讨好上 | `eye.bright` |
| 往上看：仰望、求饶、忍泪 | 亮点移到顶上，下沿暖光加宽；不露下眼白；大亮点像憧憬，慌张和讨好不用 | `eye.look_up` |
| 往旁边看：躲、找、斜眼盯 | 白边在一侧，亮点移到另一侧；看向身体自己的左边，盯人时身子要往右转开（`SurfaceApproach.glanceAt`） | `eye.peek`、`eye.side_lidded` |
| 听动静 | 眼珠转到斜上方，两只朝同一边 | `eye.listen` |
| 往下看：低落、害羞、看孩子 | 上面露一道眼白 | `eye.downcast` |
| 凶着脸看孩子 | 平眼皮压住往下看的眼，亮点和眼白都留着 | `eye.downcast_lidded` |
| 垂眼望着一旁 | 略矮，外角留白 | `eye.side_glance_soft` |
| 期待到极点 | 放大到 11×11，金色星星 | `eye.sparkle` |
| 看不起、得意 | 平眼皮盖住上面三行，亮点保留 | `eye.smug_lidded` |
| 懒得回嘴 | 平眼皮、眼珠朝前、没有亮点 | `eye.dead_fish` |
| 灵胖赌气（现由灵胖自己的憋火脸代替，游戏里看不到） | 平眼皮、眼珠转向下边一侧 | `eye.sulk_aside` |
| 挨了打偷看 | 一只挤着、一只睁开，最多一秒 | `eye.one_shut` |
| 累坏了 | 软眼皮往外耷、小亮点；眼下一道肤色的淡印子 `tear.tired_open`、`tear.tired_high` | `eye.lid_heavy`、`eye.down_soft`、`eye.up_soft` |
| 笑、睡、挤 | 闭成一条线 | `eye.happy`、`eye.sleep`、`eye.squeeze` |
| 惊呆、打懵 | 全白，11×11 | `eye.blank` |
| 有泪 | 眼睛不动，下面加薄泪光、泪洼或泪流 | `tear.sheen`、`tear.pool`、`tear.cry_stream` |

喘气的标准嘴是竖长的圆口：`mouth.yawn_open` 与 `mouth.small_slack_open` 两拍一吸一呼（用户 12-27）。只是累了、热了用不带泪的三张 `winded_open`、`winded_heavy`、`winded_squeeze`，由 `Breathe.face` 按剩下的体力选；`teary_pant`（嘴下两截线是喘出的气）只给疼、怕和溺水。

营养不良只有一个样子（干皱皮第二级，`dry_face.py`）：眼睛半睁，脸边不画皱褶。

灵胖不用这一家的眼睛：它的灵魂是自己的眼睛和皱纹（用户 2026-12-28），只画几张关键脸，其余表情按表取最近的一张，画法和表在[灵胖的脸](body-standard/features/deibu-mature/README.md)。新增标准脸时要在那张表里给它选一张，漏了导出会报错。

不做：斜切的上眼皮、方或细长的瞳、缩小的瞳、去掉亮点（失神、濒死、尸体、“无话可说”除外）、瞳四周一圈白（像麻将牌）。

## 3. 三条轴，各由哪个部件说

眼型固定之后，眉定方向，嘴定种类与强弱，脸色和泪定程度，视线定“冲着谁”。

| 部件 | 高兴 ↔ 难受 | 平静 ↔ 激动 | 冲上去 ↔ 退开 |
| --- | --- | --- | --- |
| 眉 | 舒展的短弧 ↔ 皱起 | 浅色 → 深色；常位 → 抬高 | 内端压低 ＝ 顶上去；内端抬起 ＝ 怕、求；一高一低 ＝ 拿不准 |
| 嘴 | 嘴角向上 ↔ 向下 | 闭 → 小张 → 大张 | 抿平、方口 ＝ 顶住；波浪、瘪、垂 ＝ 撑不住 |
| 视线 | — | 亮点变大 ＝ 更激动 | 直视 ＝ 顶；看旁边、看下 ＝ 躲；看上 ＝ 求 |
| 脸色 | 粉红 ＝ 高兴 | 深红 ＝ 使劲、羞、怒 | 没有腮红、发青 ＝ 怕 |
| 泪 | — | 薄泪光 → 泪洼 → 泪流 | 含泪又压眉 ＝ 怕也不退 |

程度分三档。一档只动一个部件，二档动两个，三档连嘴带脸色一起动：

| 心情 | 1 有一点 | 2 看得清 | 3 很强 |
| --- | --- | --- | --- |
| 生气 | 噘嘴 `down_angry`、正经告诫 `admonish`、撇嘴 `annoyed`、扭头闭眼 `hmph` | 张口 `angry`、小张口喊 `indignant_start` | 大张口吼 `guard_roar`、长嘴角红脸 `angry_stare` |
| 害怕 | 小嘴 `confused_small`、低头 `concerned`、提防 `wary_turned` `wary_squint` | 唇发颤 `anxious_wait`、边找边看 `search_here` `search_there`、脸发青 `dread_for` | `afraid`、`horrified`、`surprise` |
| 伤心 | 垂眼 `disappointed` | 望着一旁 `forlorn`、含泪 `teary` | 张嘴哭 `open_cry`、闭眼哭 `cry` |
| 高兴 | `quiet_content`、`closed_smile` | `open_smile`、`smug` | `happy`、`sparkle`、得意忘形 `gloating` |

生气的六种嘴，眼睛都不变：噘（赌气）、抿（忍着、不让）、小张（喊一声）、大张（吼）、瘪（委屈）、垂着张（没底气）。

三条要紧的教训（用户 2026-12-26）：嘴里不留看不懂的色块；一条斜线读成歪嘴，不读成疑惑；大亮点的眼睛读成憧憬、真心的笑，只给真的精神或佩服。

## 4. 两种心情混在一起

两种心情分给不同的部件，一个部件只说一种，不取中间值。

| 混合 | 主要心情放在 | 另一种放在 | 脸 |
| --- | --- | --- | --- |
| 吃惊后火大 | 眉内端压低、张口 | 眉整体抬高 | `indignant_start` |
| 凶着脸心疼孩子 | 眉压低、平眼皮 | 红脸、往下看、嘴软软张开一点像在嘟囔；教训用 `admonish`，做疼孩子的事用这张 | `gruff_care` |
| 护家人但害怕 | 眉压低、嘴抿紧 | 泪光 | `guard_tremble` |
| 又气又羞 | 眉压低 | 红脸、眼看旁边、泪光、瘪嘴 | `humiliated` |
| 嘴硬心虚 | 眉压低、张口 | 眼飘开、嘴角往下 | `bluster` |
| 忍住不哭 | 泪光、瘪嘴 | 眼抬高 | `holding_tears` |
| 赔笑 | 嘴角向上 | 眉内端抬起、红脸，嘴角是硬提的，加一滴汗；躲开的眼更虚 | `fawn_stiff` `fawn_aside` |
| 做错事装没事 | 小嘴撅起像吹口哨 | 一滴汗 | `feigned_innocence` |
| 高兴却嘴硬 | 眉压低、撅着小嘴 | 红脸、眼躲到一边 | `pleased_aside` |
| 说漏嘴，赶紧抿住 | 眉内端抬高、两片嘴唇抿进去 | 红脸，加一滴汗 | `blurted_clamp` |
| 怕得要命还得笑 | 眉内端抬起、泪光、脸发青 | 嘴角硬提，嘴线抖成波浪 | `forced_smile_teary` |
| 吓破了胆还得笑 | 眼睛瞪圆、脸发青 | 嘴硬咧开、下唇平，笑僵住了 | `forced_smile_stiff` |
| 疼着还得笑 | 眼睛挤紧、泪光 | 嘴角硬提，嘴线抖成波浪；只用在挨打的那一下，不当长时间的脸（用户 2026-12-28） | `forced_smile_pain` |
| 被逼着回礼，气得斜瞪 | 眉压低、白边露在一侧的眼 | 红脸、一边嘴角扯起来，话从那边挤出来 | `jaw_drag` |
| 火气憋着不敢发 | 眉压低、平眼皮瞪上来 | 红脸、嘴抿成波浪 | `jaw_wave` |
| 输得服气 | 亮眼、张口笑 | 眉内端抬起、红脸 | `good_loser` |
| 恶心又想吃 | 眉拧紧、脸发青，或身子扭开、先闭眼 | 眼一直看着、口水 | 先 `drawn_recoil` 后 `drawn_peek`、侧身 `drawn_peek`、`drawn_frown` |

## 5. 容易看混的

| 容易混 | 靠什么分开 |
| --- | --- |
| 怕出事／伤心／求饶 | 怕：脸没血色、看前面、嘴闭着发颤。伤心：往下看、有泪、嘴角垂。求饶：往上看、满泪、小张口 |
| 看不起／困 | 看不起：亮点还在、眉平、嘴一条平线。困：眼闭或闭一只、嘴微张、有口水 |
| 困惑／吃惊 | 困惑：不对称，眉一高一低、嘴偏一边，眼睛大小不变。吃惊：对称，白眼、张大嘴 |
| 提防／心虚 | 提防：皱眉、嘴抿紧、斜眼盯住不放，身子转开。心虚：张着口没力气、眼飘开 |
| 赌气／真生气 | 赌气：嘴往外噘、脸色平常。真生气：张口、红脸 |
| 真笑／赔笑 | 真笑：眉舒展。赔笑：眉内端抬起、嘴线发颤、有汗珠 |

## 6. 刘海挡住眉毛时

灵梦的眉只露出内端一小点，小孩几乎全挡住。此时起作用的次序是：**嘴的大小和形状 ＞ 脸色（深红、没有、发青）＞ 泪 ＞ 视线 ＞ 身体动作**。

- 只换了眉的两张脸，在灵梦身上就是同一张脸。
- 四到六像素宽的小闭嘴（平线、短弧、双弯、小撇）离两三米就分不出来，不能靠它区分两种相反的心情；要么张口，要么加脸色、泪或视线。
- 定稿前把新脸放在灵梦和 0.4 倍的小孩身上，按玩家两到四米看到的大小（脸宽约 100～200 像素，小孩减半），和同一格的现用脸并排看；不如现用的就丢掉。

## 7. 符号

同一种心情只留一处来说，头顶、太阳穴和粒子不画两套（用户 2026-12-26）。

| 位置 | 说什么 | 有哪些 | 怎么指定 |
| --- | --- | --- | --- |
| 头顶，一步开头最多两秒 | 事情发生的那一下 | 惊叹 `exclaim`、疑问 `question`、音符 `note`、爱心 `heart`、睡觉 `zzz`、冷得发抖 `shiver` | 演出步的 `emote` |
| 太阳穴，跟着脸一起在 | 一直带着的心情 | 青筋 `vein`＝生气；一大滴汗 `sweat`＝尴尬、心虚、硬撑 | 登记表里那张脸的 `mark` |
| 脸颊下方，跟着脸一起在 | 紧张 | 细汗 `tense` 一滴、`tense_two` 两滴、`tense_three` 三滴 | 同上 |
| 头侧，一步开头最多两秒 | 慌张的那一下 | 甩出的汗 `spray` | 演出步的 `emote` |
| 脸颊 | 害怕、恶心；饿和虚弱不用竖线（用户 2026-12-27） | 发青竖线 `blush.pallor` | 脸的部件 |

脸上的标记画在 `emotes/emotes.py` 同一张图集里，不描边，一个标记可以有几块（`pieces`）：`eye` 说贴哪只眼，`spot` 是离眼睛贴片左上角几格。游戏里每块是贴在眼睛平面上的一小块贴片（`client/MomentEmote.mark`），随身体弯曲、鼓起；`lift` 是往前抬几格，太阳穴的抬 6 格以压在头发外面，细汗贴着皮肤。

紧张的汗是又细又小的一笔：上端开口、底部圆，挂在腮红下面靠近脸边，越紧张滴数越多，不画大；一大滴挂在头侧读成尴尬、无语（用户 2026-12-28）。青筋不画在脸颊上（用户）；在眼睛上方垂竖线表示沉重的画法试过，像划痕，不用。

一张脸最多一种。先把符号盖住，脸自己读得出方向，再加符号加强，不拿符号代替画错的脸。

## 8. 现用的脸在图上

152 张标准脸（不算含泪的第二帧）里，表达心情的按格子排；身体状态、失神、尸体与专属脸不在图上。

| | 冲上去 | 退开 | 垮下来 | 平平的 | 高兴 |
| --- | --- | --- | --- | --- | --- |
| 强 | `angry_stare` `guard_roar` `indignant_start` `puff_open` `puff` `impact` | `surprise` `horrified` `forced_smile_stiff` | `cry` `open_cry` `broken_howl` `broken_swim` `blank_cry` `pin_cry` `tongue_cry` `pressed_cry` `squeezed_cry_tears` `impact_teary` `begging_mercy` `one_eye_peek` `puff_teary` `teary_tongue` | | `sparkle` `happy` `flushed_smile` `flushed_tongue` `gloating` |
| 中 | `angry` `jaw_drag` `jaw_wave` `guard_tremble` `sneer` `cold_look` `envy` | `anxious_wait` `search_here` `search_there` `dread_for` `forced_smile_teary` `bluster` `drawn_recoil` `drawn_peek` `drawn_frown` 与四张难吃脸 | `teary` `teary_frown` `side_teary` `squeezed_frown` `blank_frown` `pressed_teary` `humiliated` `holding_tears` `forlorn` `endure` `landing` `teary_pant` `forced_smile_pain` | `open_drool` `food_squeal` `starved_white` | `open_smile` `good_loser` `proud_beam` `smug` `teary_smile` `birth_await` `birth_await_moved` |
| 弱 | `down_angry` `admonish` `gruff_care` `sulky_loser` `hmph` `annoyed` `speechless` `impatient` `grumpy_wake` | `confused_small` `concerned` `confused` `look_down` `blank_confused` `distaste` `wary_turned` `wary_squint` `fawn_stiff` `fawn_aside` `feigned_innocence` `blurted_clamp` `pleased_aside` | `disappointed` `ashamed` `caught_mouthful` | `neutral` `thinking` `curious` `listening` `look_up_curious` `pursed` `mouth_full` `shy_peek` | `closed_smile` `satisfied` `quiet_content` `fond_look` `relieved` 生完孩子的七张 `birth_glad_*` |

**空的地方**：小惊喜（高兴只有星星眼一张够强）。伤心的强档最挤，十张里七张是张嘴大哭。

**在灵梦身上几乎分不出的**（同一画面逐像素比，数字越小越像；全部配对的中位数是 30，6 以下离三米分不清）：

| 脸 | 差值 | 说明 |
| --- | --- | --- |
| `flick_dull`／`hollow_smile` | 1 | 部件完全一样，留一张即可 |
| `concerned`／`disappointed` | 3 | 眼睛相同，只差眉和小嘴；意思要靠动作分开 |
| `neutral`／`thinking`／`mouth_full`／`confused_small`／`pursed`／`quiet_content` | 3～6 | 都是标准眼加小闭嘴；不安和满足看着一样 |
| `happy`／`flushed_smile` | 4 | 只差腮红 |
| `distaste_bleh`／`landing` | 5 | 都是挤眼小嘴 |
| `look_down`／`curious` | 6 | 只差眉 |
| `open_smile`／`proud_beam` | 7 | 只差眉 |

**和第 1 节不合的**（只列出，未改）：

| 脸 | 不合处 |
| --- | --- |
| `crooked_sneer` `snarl` `braced_glare` | 斜切上眼皮，吊梢眼；匪帮用 |
| `envy` `impatient` `grumpy_wake` | 平眼皮加大块眼白或厚眼皮，亮点很小 |
| `endure` `blank_frown` `mouth_full_worried` | 白眼用在忍耐、求助、担心上，不是被打懵 |
| `sukkiri_smug` | 波折的 W 嘴 |

## 9. 依据

各家说法一致的部分用在上面，只取道理，不取画：

- 眉定方向、眼定强弱、嘴做确认，混合心情用不同部件说不同的话：[Animefacelab](https://animefacelab.com/tutorials/anime-facial-expressions/)、[PrismPlane](https://prismplane.jp/how_to_draw_facial_expressions/)、[How To Draw Comics Academy](https://www.howtodrawcomicsacademy.com/post/how-to-draw-facial-expressions)、[Multic](https://multic.com/guides/facial-expressions-guide/)。
- 怕 ＝ 吃惊的眼加伤心的眉加发颤的嘴：[六种基本表情](https://learning.arif.no/en/courses/drawing-expressions/six-expressions)。生气的分档与嘴型：[Clip Studio 表情资料](https://www.clipstudio.net/oekaki/archives/152475)、[漫画怒り表情](https://manga.jpn.org/ikariwoarawasumkinahyougentekunikku.html)。困惑靠不对称：[漫画困惑表情](https://manga.jpn.org/konwakuwoarawasminohyougentekunikku.html)。困与伤心的区别：[小人表情](https://www.logray.jp/blog/chibi-expression-variants)。
- 小尺寸：差一个像素意思就变，左上一点高光，圆大低 ＝ 可爱，窄斜 ＝ 有敌意：[像素眼睛与表情](https://pixeli.pebbly.space/knowledge/rules/33-eyes-and-expressions)；先按最小尺寸画再放大：[表情贴设计](https://emoteshowcase.com/blog/emote-expressions-guide/)。
- 符号的含义、数量与“先画对脸”：[漫画符号一览](https://mangastudio.app/blogs/manga-symbols-explained)；头顶符号要和脸一致才读得快：[Cohn 等 2016](https://www.researchgate.net/publication/301826259_Meaning_above_the_head_combinatorial_constraints_on_the_visual_vocabulary_of_comics)。
- 日本读者更看眼睛，美国读者更看嘴：[Yuki 等 2007](https://eprints.lib.hokudai.ac.jp/repo/huscap/all/22527/JESP43-2.pdf)。我们的眼型固定，所以嘴、脸色和视线要多担一些。
