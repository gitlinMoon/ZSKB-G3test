# 信息部日常质控上报系统（`ca_qc_report`）

面向集团下属医疗机构的信息化年度质控上报、自动计分、60% 抽样复核、动态整改闭环（`ZGZL`）及四角色实时质控看板系统。基于 RuoYi 4.8.3 / Spring Boot 4.1.2 / MyBatis / Thymeleaf / Shiro 构建。

## 核心业务能力

- **37 项年度质控目录与 V3 分项评分引擎**：配置驱动目录位于 `report-it/src/main/resources/qc/catalog/2026/`（`items.json` / `forms.json` / `schedule.json`），支持全自动初判、分项封顶/累计定档、冻结快照不可变及年度清单哈希防篡改校验。
- **年度排程与四大特殊通道**：统一年度排程启年与 5 组合并包（P1–P5）一次提交；内置 `BF`（IMAP 邮件主题收报 12 期）、`RB`（季度例行报告日历）、`SJXH`（数据销毁常驻入口与即刻冻结）、`ZGZL`（动态整改义务生成、溯源、改判撤销与跨年递延）。
- **抽样复核与再更正闭环**：冻结后自动 60% 向上取整抽样封池并均衡分派专职复核员，支持分项快捷裁定、人工加扣/调减及保留溯源链的再更正（`previous_verdict_id`）。
- **四角色实时质控看板**：替代默认首页，提供运维集团总览/下钻、机构负责人切换、填报人事项隔离及复核员 4 桶裁定统计与待办清单；顶栏消息实时接入角色提醒事项。

## 模块结构

| 模块 | 职责 |
| :--- | :--- |
| `report-it` | 质控上报核心业务模块（Controller / Service / Mapper / 评分与校验引擎 / 2026 目录 / 页面与静态资源） |
| `ruoyi-admin` | Spring Boot 启动入口、全局壳层模板（`index.html` / `include.html`）与系统管理控制器 |
| `ruoyi-system` | 用户、角色、菜单、部门、字典、操作日志等基础权限模块 |
| `ruoyi-framework` | Shiro 鉴权、Druid 数据源、全局异常处理、切面日志与 Web 配置 |
| `ruoyi-common` | 通用工具类、常量、分页与基础领域对象 |
| `ruoyi-quartz` | 运维定时任务管理界面（`/monitor/job`）；注：质控自动调度使用 Spring `@Scheduled`（`QcWorkflowV2Schedule`） |
| `ruoyi-generator` | 原厂代码生成器（计划于结构优化 Wave 3 移除） |

## 环境与构建

- **JDK**：JDK 21（编译目标 Java 17，勿使用系统 PATH 中 Java 8）
- **Maven**：3.9.x（离线构建：`mvn -o -B -ntp -DskipTests package`）
- **数据库**：MySQL 5.7+（UTF-8 / `utf8mb4`）
- **构建产物**：`ruoyi-admin/target/ruoyi-admin.jar`

## 本地运行与文档索引

- 本地启动、配置与验收说明见：[LOCAL-RUN.md](LOCAL-RUN.md)
- 数据库建库与脚本说明见：`sql/`（结构优化 Wave 2 完成后将提供一键干净库初始化脚本与 `sql/README.md`）
- 项目进度与优化执行计划见工作区上级目录：`../outputs/质控上报系统_开发进度核对报告.md`、`../outputs/质控上报系统_整体结构优化执行计划_20261211.md`
- 历史验收脚本归档说明见：[tools/archive/README.md](tools/archive/README.md)
