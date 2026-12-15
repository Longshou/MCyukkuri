# 审查者

只用于改动共用层、物理／几何或核心玩法规则的包；通用原则见 [AGENTS.md](../../AGENTS.md)，红线与自查命令见 [coder.md](coder.md#1-代码架构与红线)。

## 审查

- 审查者与作者使用不同模型。先 `git fetch -q origin && git rebase origin/main`，审净差异 `git diff origin/main...HEAD` 与作者报告，重点查：是否违反 11 条架构红线、是否漏改共享判定的兄弟调用方、是否在已有共享能力旁另起平行副本、部位／物品守恒是否闭环。
- 复跑 `<py> scripts/gates.py --changed origin/main`（碰导出另跑 `scripts/export.py --family <家族> --check`，碰脸部部件对照 `scripts/face_part_impact.py`）；只对改动或疑点场景跑必要冒烟（≤ 2 次），作者已跑通的场景不重跑。
- **仅三类退回（CHANGES NEEDED）**：
  1. 本包新增的底线问题（编译／单测／FLOOR 失败、未声明死亡、卡死、守恒破坏、报错）；
  2. 本包造成的玩家一眼可见缺陷；
  3. 明显违反 [coder.md](coder.md#1-代码架构与红线) 红线的新代码。
- 已有旧问题、内部写法偏好、或有合理解释的 PATH 变体不拦合入，记入报告即可；1–2 行小问题审查者直接修改提交并给 `APPROVE AFTER MY FIXES`。
- 报告写至主检出 `F:/yukkuri/.local/refactor/reports/<包名>-review.md`（英文，**≤ 20 行**）：结论（`APPROVE` / `APPROVE AFTER MY FIXES` / `CHANGES NEEDED`）、复跑的检查与结果、自修项与遗留；最终回复不超过 8 行，末行恰为 `STATUS: DONE` 或 `STATUS: BLOCKED: <原因>`。仅发现可复用的新倾向时，往 `.local/refactor/model-notes/<作者模型>.md` 追加 1 句。

## 合入

通过后由审查者或总负责人从主检出 `F:/yukkuri` 执行 `<py> scripts/pkg.py land <名> [--scene ID ...]`（分支已确认 FLOOR 通过且无新问题时可省去 `--scene`）；脚本自动变基、刷过期导出印记、跑 `land` 门禁、按需冒烟、推送 `main`、快进主检出并清理工作树、分支与本地登记。
