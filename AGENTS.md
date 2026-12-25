# 仓库协作约定

- 本仓负责 Minecraft Java 版 26.2 江湖小镇里的人：名册（谁住哪、做什么）、一天的日程、玩家走近时落身体、走远了收回。镇怎么选址、怎么盖归城镇仓；掌柜的身份、货和价归商人附属，本仓只带他们的登记数据。
- 九家铺子的掌柜登记在 `data/meridian_townsfolk/merchant/`（聚落 `meridian_town:town`，屋 = 模板类名），收货标签在 `tags/item/buys/`。货单和价是拟的，待用户调。
- 镇民是记录：名册由镇编号和各屋的功能点算出来（`rules/Census`），不逐人存档。存档只记会变的（`world/TownRolls`：谁死了、空到哪天、第几任）。
- 名册、日程、找路、挑谁有身体都写成 `rules/` 里的纯函数，整数运算、没有随机，带单测。`rules/` 不碰原版类。
- 屋和功能点一律按类名、锚点名找（`WildSettlements`），不写死坐标；模板重导以后照样能用。
- 落身体走生人的 `HumanoidVisitors`（不在玩家眼前凭空出现），走位走 `HumanoidTravels`，挨打归 `HumanoidReactions`，搭话归江湖往来；这几样时候 `world/Bodies` 不动他。
- 坐和睡用原版的骑乘坐姿和睡床，是谁都一样的日常动作。各类人的活计（打铁、碾药、擦桌、扫地、巡哨、练功、吃喝）要各自的剪辑，没到货前不借别的剪辑凑数，按 `Station.chore` 留着接口。
- 同时在场的身体、落身体的快慢、找路看多少格都有上限，数在 `rules/FolkRules`；改数先想整镇人到齐时服务端每刻的耗时。
- Meridian 各附属按完整装配运行；不添加缺少必需附属时的替代路径。
- 台词、名字交 Gemini 4 起草；台词里不出现数字和机制词。
- 简体中文沟通、文档与函数内意图注释；公开标识符用英文。文档唯一编辑源为 `docs/wiki/`。
- 未获授权不提交、推送或远端建仓。许可为 PolyForm Noncommercial 1.0.0。
- 构建、测试一律走 `~/Code/Kizuna-remote-session/scripts/kz`，不直接运行 `./gradlew`。本仓还没进 Framework 的 `scripts/assembly.json` 时，用 `KZ_MANIFEST` 指向加了本仓的清单副本。
