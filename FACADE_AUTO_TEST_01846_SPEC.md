# 0.1846：facade 测试自动触发版（待用户确认后开工）

日期：2026-12-01
背景：0.1845 的手动触发（魔盒执行任务面板 → 只勾“测试 facade（一次）”→ 确定）两次都没跑起来——
分身和主号两边的日志里都没有任何新的一轮开始，说明手动执行广播根本没到分身支付宝宿主进程
（控制通道没连上，不是用户点错）。SSH 直接触发控制通道走不通，改走自动触发。

## 目标

下一轮定时任务时，在天天2（userId `2088022752780214`）上自动调一次 facade，
只调一次，不调 finish，结论记 `FacadeTest` 日志。不用用户点任何东西。

## 改动（在 0.1845 的基础上，只加自动触发，不动手动触发）

1. `FacadeTest.java`：`runOnce()` 保持原样（调 facade、正则找 playingBizId、
   `FacadeTest PASS/FAIL` 日志、一次性静态保护——只在收到响应并记结论后置位，
   响应为空/抛异常不置）。新增一个持久化一次性标记（Status 当日 flag 或
   配置目录里的小文件，二选一，选改动最小的）：只有收到响应并记结论后才置位；
   响应为空/异常时不置位，下一轮可重试。`runOnce()` 返回 boolean（true = 已拿到响应并记结论）。
2. `MagicBox.run()` 里，在正常分支之前加自动触发分支，同时满足才跑：
   - 当前账号是天天2：`UserIdMap.getCurrentUid()` 等于 `2088022752780214`；
   - 持久化一次性标记未置位；
   - 本轮是定时整轮（`ExecContext` 的 selectedKeys == null），不是手动执行
     （手动执行时跳过自动触发，避免和手动点的“测试 facade（一次）”互相抢一次性名额）。
   - 不受任何 BooleanModelField 开关控制。
   触发后若 `runOnce()` 返回 true，置位持久化标记。
3. 手动触发（0.1845 的 ExecUnit + `isExplicitlySelected` 分支）原样保留。
4. 更新日志（MiuixChangelogActivity）顶部加 0.1846 条：facade 测试改自动触发，
   下一轮定时任务时在天天2上跑一次（临时测试）。

## 不改

- 不改其它任务逻辑、开关与配置结构；不调 `interaction.finish`；不碰主号（泰君）。
- 两个未提交的设计文档（CHONGYA_AUTOTASK_DESIGN.md、H5_CAPTURE_PROBE_DESIGN.md）不推送。

## 构建/推送/验证（既定流程）

- 本地 clone：~/workspace/sesame-merge/mod；推送走 GitHub Git Data API
  （custom.github 连接器）；推前 GET 确认远程 MIUIX-api102 分支头仍是
  `991bb6a287b0b1cf723154d34fe79dd1bbfb916f`（0.1845），把它作为 parent 断言；
  parent 变了就停下来汇报，不要强推。
- 推完手动 dispatch build-mod.yml（workflow_dispatch，build_type=debug），等成功，
  下 APK，核对 SHA256/大小，dex 验证 versionName 0.1846 / versionCode 1846，
  且 `FacadeTest`、自动触发相关字符串在 dex 里。
- 只做到验证通过并汇报（远程 commit SHA、Actions run id、APK SHA256/大小/本地路径、
  dex 验证结果）。不要发安装链接，不要往手机上装，不要重启支付宝，不要建定时任务。

## 用户侧触发

装好 0.1846 后重启分身支付宝；下一轮魔盒定时任务到时自动跑一次；然后去手机上读
`FacadeTest` 日志（runtime log 里 grep `FacadeTest`）：PASS 带 playingBizId 即走法 2 通了；
FAIL 看原因。

## 更正（2026-12-01 ~12:59，用户确认）

账号门原本写天天3（依据是分身 accountIndex.json 只列了天天3、以及之前“只在小号上试”的计划）。
用户确认分身当前登录的是天天2，门改成天天2（userId 2088022752780214）。其余不变。
