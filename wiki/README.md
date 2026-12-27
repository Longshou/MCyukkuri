# 油库里 Wiki

动手前先看[设定卡](setting/README.md)。查词用 `<py> scripts/build_lore_wiki.py --find 词 [词…]`；给人看的网页用同一脚本生成，在 `.local/previews/lore/`。

**种族** [灵梦](hakkei-reference/lore/species/reimu/README.md) · [魔理沙](hakkei-reference/lore/species/marisa/README.md) · [爱丽丝](hakkei-reference/lore/species/alice/README.md) · [帕秋莉](hakkei-reference/lore/species/patchouli/README.md) · [橙](hakkei-reference/lore/species/chen/README.md) · [妖梦](hakkei-reference/lore/species/myon/README.md) · [蕾米莉亚](hakkei-reference/lore/species/remilia/README.md) · [芙兰](hakkei-reference/lore/species/flandre/README.md) · [多毛灵梦](hakkei-reference/lore/species/reimu/wasa-reimu.md) · [灵胖](reimu-deibu-development.md) · [水生魔理沙](hakkei-reference/lore/species/marisa/aquatic-marisa.md) · [螺壳魔理沙](hakkei-reference/lore/species/marisa/tsumuri.md) · [被炉魔理沙](hakkei-reference/lore/species/marisa/kotatsu-marisa.md) · [DOS](hakkei-reference/lore/species/marisa/dos-marisa.md) · [家油与不足油](hakkei-reference/lore/species/forms.md) · [全部](hakkei-reference/lore/species/README.md)

**身体与成长** [身体与馅料](hakkei-reference/lore/entities-sources.md) · [照护](hakkei-reference/world/health-care.md) · [共通生态](hakkei-reference/lore/ecology.md) · [幼体照料与发育](hakkei-reference/lore/juvenile-rearing.md) · [个体](hakkei-reference/world/individuals.md) · [树叶襁褓](leaf-swaddle.md)

**行为与社会** [身体动作](hakkei-reference/lore/behavior-actions.md) · [学习与社会判断](hakkei-reference/lore/learning-social.md) · [性格与社会关系](hakkei-reference/world/personality-social.md) · [生活情景](hakkei-reference/world/events.md) · [作品事件](hakkei-reference/events/special-events.md) · [传统母题](hakkei-reference/events/traditional-motifs.md) · [群落](yukkuri-communities.md) · [日常生态](ecology-daily-life.md) · [生活主题总表](life-settings-coverage.md)

**野外与住所** [野外与交互](wild-life.md) · [资源与生活生态](hakkei-reference/world/resources-ecology.md) · [住所与季节](hakkei-reference/lore/habitat-seasonal-life.md) · [家油与巢穴](hakkei-reference/lore/house-nest-sources.md)

**人类世界** [人类世界](hakkei-reference/world/human-world.md) · [宠物生活](pet-life.md) · [徽章](badges.md) · [城市边缘](city-life.md) · [商店与加工所](shops-factory-npcs.md) · [工厂生产](factory-production-review.md)

**说话** [对白总览](hakkei-reference/dialogue/README.md) · [常用短语](hakkei-reference/dialogue/common-phrases.md) · [种族口吻](hakkei-reference/dialogue/species-variants.md) · [成长与语言](hakkei-reference/dialogue/growth-stages.md) · [场景例句](hakkei-reference/dialogue/scene-lines.md) · [作品对白](hakkei-reference/dialogue/evidence.md)

**世界观** [导览](hakkei-reference/lore/README.md) · [世界背景](hakkei-reference/world/README.md) · [基本设定](hakkei-reference/world/rules.md) · [设定差异](hakkei-reference/lore/conflicts.md) · [术语表](glossary.md) · [扩展世界观](hakkei-reference/world/extended-worldbuilding-notes.md) · [社区史](fandom-history.md)

**资料** [设定条目](facts.json) · [小说与设定文](novel-reading/README.md) · [小说原句](novel-reading/evidence.md) · [跨作品核对](novel-reading/cross-checks.md) · [漫画与造型参考](art-references/README.md) · [生态来源](hakkei-reference/sources-lore.md) · [对白与情节来源](hakkei-reference/sources-events.md) · [外站条目](hakkei-reference/sources-fandom.md) · [外站故事](hakkei-reference/events/fandom-stories.md) · [日记实现核读](yukkuri-diary-implementation.md)

## 来源与记录边界

- 用户最新的话 > 设定卡“已定”与[游戏规则](../docs/FEATURES.md) > [L36《饅饅來大講堂》](hakkei-reference/sources-lore.md) > 其他来源。
- 条目前的字母：**A** 具体作品，**W** 社区整理，**I** 整理推断，**P** 项目改编或原创。A 只证明该作品；转载、译版和改编不算独立见证。
- `facts.json` 的 `origin`：`L36`、`hakkei`（八景）、`common`（多部作品）、`single`（单部作品）；项目自己的规则不进这里。
- 讲堂用的台湾圈名词按[术语表](glossary.md)换成项目名词。八景原作由用户提供，在本机、不入库。
- 外站与小说原文只缓存在本机 `.local/fandom/`、`.local/novels/`，不提交。图片保留出处、署名和原字节，不直接成为游戏资源。
