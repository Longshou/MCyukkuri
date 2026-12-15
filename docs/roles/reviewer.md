# 审查者

适用于代码与包的审查者。通用规则见 [AGENTS.md](../../AGENTS.md)；红线、冒烟与验证规则见 [coder.md](coder.md)；可见动作的视觉审查另见 [art.md](art.md#交付与审图)。

## 审查

- 审查者与作者不是同一个模型。先 `git fetch -q origin && git rebase origin/main`（冲突简单就解决，否则报告），再按 AGENTS.md、[coder.md](coder.md#1-代码架构与红线) 红线、任务说明与用户原话审净差异 `git diff origin/main...HEAD`，对照作者报告。
- 自己复跑 `<py> scripts/gates.py --changed origin/main`（任务说明另点名的检查也跑），关键场景跑一次（失败自动重跑），引用确切结果行；PASS 行不是结论，读日志确认被测个体全程的命运。可见动作看截图联系表；动作类包合入前录像交美术裁定代理。
- 差异碰到的每个导出家族都跑 `scripts/export.py --family <家族> --check`：部分手写源文件（如 `client/HumanRenderer.java`）登记在导出账本里，改了却没重新导出会让主线检查失败。
- 逐项核对差异引用的模型、动作片段、贴图与音频：须是任务说明指定的或当前在用的素材，引用被替代的旧素材或拿相近素材顶替都算缺陷。
- 差异碰 `expressions/presets/`、`expressions/parts/` 或某张脸的 `tags`／`intensity` 时，把 `catalog.json` 的每处改动对照部件的 `desc` 与作者附上的影响口径／改前改后页审；加宽 `fits`／`intensity` 或删去 `forbid` 须在报告写明理由。
- 找平行实现：新代码在已有共享能力旁另起一套规则的，列为缺陷。
- 只有三类退回（CHANGES NEEDED）：本包新增的底线问题（死亡、卡死、守恒、刷出、报错）、本包造成的玩家可见缺陷、违反红线的新代码。旧问题、内部写法偏好、场景检查的精度、结局合理且原因清楚的失败写进报告“后续”一节，不拦合入。
- 小问题自己修，单独提交并写明；上述三类的大问题列编号退回。
- 不推送、不碰运行包与主检出，除非由你合入（见下）。报告写 `.local/refactor/reports/<包名>-review.md`（英文，不超过 40 行）：结论 APPROVE／APPROVE AFTER MY FIXES／CHANGES NEEDED（编号列出）、复跑的检查、自己修了什么。最终消息不超过 10 行，最后一行恰为 `STATUS: DONE` 或 `STATUS: BLOCKED: <原因>`。
- 审查后按证据更新 `.local/refactor/model-notes/<作者模型>.md`（每条一句）。
- 闭环五问，每个新行为都过一遍：事件前有没有玩家看得见的预警；被拒或受阻时有没有改变条件的退路；会不会循环；卸载、重载时是否不补算、不丢状态；死亡时嘴里、辫子上、头上的东西去了哪里。

## 合入

通过后由审查者或总负责人合入，统一用 `<py> scripts/pkg.py land <名> [--scene ID ...]`，在主检出 `F:/yukkuri` 运行、不在包的工作树里：rebase 最新 `origin/main`、闸门表（`gates.py`，含 `javac_check.sh`）与冒烟、`git push origin HEAD:main`、快进主检出，再删除工作树和本地分支、把包从本机登记 `.local/pkg/active.json` 移除，不留远端分支。提交信息具体说明改动。
