# `tools/archive/` 历史脚本归档说明

本目录留档 2026-12-02 至 2026-12-07 阶段迭代期间使用的验收启动脚本与早期探针说明，**均已过时，不再用于当前 V3 终态系统运行**，仅作历史可追溯参考。

| 归档文件 | 原始路径 | 生成阶段 | 原用途与停用原因 |
| :--- | :--- | :---: | :--- |
| `start-schedule-acceptance.ps1` | `tools/start-schedule-acceptance.ps1` | 2026-12-05 | 排程与五包验收启动脚本：硬编码启动 `.local/ruoyi-admin-schedule-package.jar` 连接旧测试库 `ca_report_verify_20261202_closeout_v2`（端口 `8090`），已被 12/10 终态版替代。 |
| `start-channels-acceptance.ps1` | `tools/start-channels-acceptance.ps1` | 2026-12-05 | 特殊通道与分项评分验收启动脚本：硬编码启动 `.local/ruoyi-admin-channels-score.jar` 连接旧测试库 `ca_report_verify_20261202_closeout_v2`（端口 `8091`），已被替代。 |
| `start-rb-event-acceptance.ps1` | `tools/start-rb-event-acceptance.ps1` | 2026-12-07 | RB 日历与 SJXH 事件验收启动脚本：硬编码启动 `.local/ruoyi-admin-rb-event.jar` 连接旧测试库 `ca_report_verify_20261202_closeout_v2`（端口 `8091`），已被替代。 |
| `verification-README-20261207.md` | `tools/verification/README.md` | 2026-12-02 ~ 12-07 | 早期 V1/V2 自动化探针汇总说明（止步于 12/7，包含大量已退役 V1 流程与旧库探针指令），留档备查；当前验证基线以 `../outputs/质控上报系统_开发进度核对报告.md` 为准。 |

- `FormProbe20261202.java` 原位于 `tools/verification/`，用于 2026-12-02 旧版表单验收，依赖已退役的表单工具和本机 `.local/forms-20261202.json` 快照。
- `ZgzlWorkflowProbe.java` 原位于 `tools/verification/`，用于旧版整改流程验收，依赖已退役的控制器方法和 2026-12-02 走查库。两份探针仅供历史查阅。
