# 实装场景对白总表

本页由 `<py> scripts/build_speech_scenes.py --write` 从已完成章节自动生成（`--check` 仅作按需核对，不进门禁）。仅含本项目自撰的场景说明、事件列表、台词数量与缺口清单，不含外部原文或路径。

- 已完成章节：1 章

| 章节 | 标题 | 事件数 | 新台词 | 旧句保留/改动/替换/删除 | 缺口 |
| --- | --- | ---: | ---: | --- | ---: |
| `family_child_lost` | 孩子走失与重逢 | 28 | 546 | 6 / 168 / 558 / 97 | 6 |

## 孩子走失与重逢（`family_child_lost`）

当幼体离开亲油视野或不在已知同居/窝内超过宽限期时，孩子会哭喊找亲油（胆大者鼓起勇气自己往回找），亲油察觉少了孩子后从轻声呼唤（child_call_ask）一路升级到大喊（child_call_loud）与带哭腔（child_call_tears）。途中遇见熟识同伴会停步打听，久寻不应会按性格自责或嘴硬埋怨；若隔着玻璃看得见孩子却过不去，会安抚等待或尝试撞玻璃。双方重新看见彼此时各自惊呼扑近，随后按分离时长与性格进入短重逢、泪目庆幸、拥抱安抚或嗔怒训斥，并领回家；若搜寻达上限仍无踪影，亲油会绝望放弃。

**事件与台词数**：`addr_child`（18）、`alone_call`（3）、`child_answer_cry`（26）、`child_answer_here`（30）、`child_call_ask`（48）、`child_call_loud`（33）、`child_call_tears`（23）、`child_lost_brave`（19）、`child_search_ask_peer`（21）、`child_search_blame`（12）、`child_search_grumble`（12）、`child_sees_parent`（35）、`child_spotted`（19）、`disowned_alone`（3）、`give_up_search`（14）、`glass_child_answer`（22）、`glass_ram`（12）、`glass_wait`（12）、`kin_returned`（3）、`lost_parent`（54）、`reunion_brief`（21）、`reunion_child`（21）、`reunion_comfort`（14）、`reunion_home`（12）、`reunion_relief`（19）、`reunion_scold`（14）、`search_family`（13）、`wait_family`（13）

**缺口与待补**：
- 亲油刚发现少了孩子的那一拍（worry==20，仅一次）：目前与反复巡搜的呼唤共用 child_call_ask，导致最抓人的一惊（「咦？小贝比呢？」）被埋没在重复呼唤里；建议拆出 child_search_start。
- 隔玻璃告别与彻底放弃断亲的情绪区分：GlassVigil:286 复用 give_up_search，玩家看到亲油明明盯着玻璃对面的孩子却说「找不到、断亲了」。
- 水生魔理沙的独特水上寻子与放弃口吻：AquaticLife.java:286 复用 child_lost_brave，Count.java:203/213 复用 search_family / give_up_search；当前只有陆地口吻，缺水生/螺壳亚种的贴切短句。
- 孩子掉下帽檐/尾巴或落单时的身体部位反应：wiki/setting/family.md 定下搬孩子方式（帽檐/尾巴/嘴含），目前只有魔理沙新写了几句帽檐台词，橙的双尾托娃尚缺专属失落/找回句。
- 其他物种（爱丽丝、帕秋莉、橙、妖梦、蕾米、芙兰）对伴侣走失（wait_family）和归家（kin_returned）的专属台词：这两项偏向伴侣/日常守望而非幼体走失主线，本章只补齐关键短句与 * 兜底，完整差分留待对应伴侣章节补足。
- 实跑中 child_sees_parent 9 次全部丢失、child_lost_brave 重复排队 12 次：前者因 5 个调用点同 tick 撞车；后者对已在游荡中的走失孩子反复触发而非仅初次出发时触发，玩家听感噪杂。
