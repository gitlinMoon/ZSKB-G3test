# 本地运行说明

## 2026-12-07 当前候选（覆盖下方12/5说明）

使用 http://localhost:8091/login ，新包`.local/ruoyi-admin-rb-event.jar`；复现命令`powershell -NoProfile -ExecutionPolicy Bypass -File tools/start-rb-event-acceptance.ps1`。仅测试库closeout_v2，97表/61表单，原库和用户IDEA均保留；本轮不永久生成用户正式排程或启用自动作业。

RB已接通系统季度日历的周报/月报逐件提交，入口由正式填报任务跳转`/qc/rb/task/{id}`；旧负责人基数入口退役。SJXH由真实首次提交生成当月检查，月末无补交、末批11/10，5工作日及时性由人工核验。完整年度通道页`/qc/channels`登记普通96＋BF10＋RB4＝每机构110固定任务，SJXH/ZGZL另随真实记录/来源动态追加。

规则及验证以outputs的报告V7.3、计划V3.6和手动测试流程当前章节为准；12/5的RB暂停、季度销毁检查及待答不再是当前业务状态。业务时钟仍初始2026-03-05、持久化只前进，多个候选共用测试库日期。新源码不能连接未迁移原库运行。

## 2026-12-05 当前候选（优先于下方历史记录）

当前测试入口是 http://localhost:8091/login ，使用`.local/ruoyi-admin-channels-score.jar`及`tools/start-channels-acceptance.ps1`。仅连接`ca_report_verify_20261202_closeout_v2`，现94表；普通排程/五包、三个专用通道和得分/导出已候选实现。RB正式评分及SJXH检查覆盖期尚待核对，完整年度计划未启用。当前源代码与下方12/2旧库结构不兼容，不按旧三份迁移说明新建环境。

启动命令：`powershell -NoProfile -ExecutionPolicy Bypass -File tools/start-channels-acceptance.ps1`。默认8091，端口已占用则拒绝；不停止用户IDEA/旧候选8090。8090和8091共用测试库同一持久化验收日期，初始2026-03-05、只能向前；不是改变电脑时间。自动Quartz及V2作业保持关闭。

新页面：`/qc/score`得分与进度、`/qc/bf`运维收信状态、`/qc/sjxh`逐笔销毁、`/qc/corrective`整改来源/任务、`/qc/rb/baseline`候选基数核对、`/qc/channels`完整年度通道计划。角色边界保持运维/负责人/填写人/专职复核分离，旧账号名称不代表仍有旧权限。

本轮仅在测试库应用8份通道增量SQL；原库`ca_report`未迁移，兼容target运行包仍保留。当前源码不能连接原库启动；IDEA应继续使用明确指向测试库的`QC Version Test`。候选不是全事项人工或真机验收结果；具体已完成/待定和迁移证据查工作区outputs的开发进度核对报告V7.2、计划V3.5及手动测试流程。

以下为各日期历史说明，运行地址、角色、规则、结构和数据库数量以本节及当前进度报告为准。

12/3 Office上传修复：测试库已备份并应用sql/qc_attachment_mime_20261203.sql，将qc_it_attachment.mime由64扩至255，保留xlsx/docx/pptx完整MIME。原库未迁移。初始化新的测试环境须包含这第五份增量；仅有格式白名单不代表原64列能存Office类型。材料标题最新口径为“机构全称 · 事项全名 · 所属包”。

12/3全局首批修复：启用机构选单按机构代码排序并支持搜索，集团管理员仍看全部；填报页主标题机构名称、副标题事项及所属包，内容块统一“填报内容”。图片/PDF可在已有权限下从附件旁“预览”新页查看，Office仍下载。本批无数据库迁移。若用IDEA运行，须停止并重新运行QC Version Test后关闭重开旧业务页签；只编译磁盘类或刷新旧页签不能保证后端已替换。当前运行版本与构建证据查进度报告，不以旧进程文件推断已生效。

12/3负责人权限更新：当前源码以机构表leader_id绑定负责人的管理范围，允许一人多家；账号所属部门不再决定负责人管理哪家机构。进入各页自动加载可访问数据，机构下拉仅列其绑定机构，不需全局切换。机构管理列出所有有效负责人供选择，列表显示已绑定姓名/账号，编辑回写，未绑定显示“暂不指定”。未绑定任何机构的负责人没有机构管理范围；需集团管理员按真实安排配置，程序不自动按旧部门填充绑定。填写人规则保持部门及本人授派任务；原库不切换。

## 2026-12-02 当前运行选择

用户明确选择“继续测试库，原库暂不切换”。当前源码已包含单项版本底座，原库尚无新字段，运行时需要区分：

当前测试库已依次应用提交版本、打回提醒、评分精度三份迁移：`qc_submission_versions_20261202.sql`、`qc_return_messages_20261202.sql`、`qc_score_precision_20261202.sql`。源码依赖三者；不要只迁版本字段就运行当前源码。打回和站内提醒在同一裁定事务保存，截止后只能普通裁定；提醒已读不等于补正完成。旧库/旧包保持原样。

S1修复后测试库另已应用`qc_review_corrections_20261202.sql`，当前源码还依赖review的action_type、更正前结果、原因及请求防重字段。管理员从`复核抽验→查看材料与裁定`处理待审材料，或主动更正当前已判分材料；不新增A级强制复核队列。菜单“上报日历/填报提醒”在测试库更名为“上报排程/补正跟踪”。机构适用范围本轮不改，所有机构仍适用全部事项；原库不应用上述迁移。

| 用途 | 地址/数据库 | 运行方式 |
| --- | --- | --- |
| 保留原系统 | 8088 / ca_report | 原1f88342运行包；target/ruoyi-admin.jar已恢复为该包，start-local.ps1可启动它 |
| 新版本开发与测试 | 8089 / ca_report_verify_20261202_closeout_v2 | IDEA选择QC Version Test，或运行.local中已保存的ruoyi-admin-versions.jar并使用测试库连接参数 |

`.run/QC Version Test.run.xml`已建立，显式指定测试库、8089、测试附件目录及Quartz关闭；不含密码，复用.local/application-local.yml的本机数据库凭证。IDEA启动前先检查8089是否已由测试脚本占用，避免重复启动；IDEA配置尚未在界面点击验证。测试填写人使用既有verify_a_filler，集团管理员使用qc_local_admin。

当前阶段不要用新源码的`QC Local`配置或`start-local.ps1 -Build`连接原库：它们默认指向ca_report，而原库尚未迁移。需要打包时保留旧运行包并将候选用于测试库；原库切换只有在用户明确同意后进行。新结构产生多轮数据后，回退需恢复配套数据库备份，不能只替换旧jar。

当前仅保留migration和closeout_v2两个测试库；下方12/1历史中提到的其他验证库已备份清理。最新状态和验证证据统一查工作区outputs中的开发进度核对报告。

以下为12/1接手时的基础说明，重建/原库运行步骤须服从上面的当前选择。

验证日期：2026-12-01。程序已通过 Maven 构建、数据库连接、浏览器登录和主要页面加载验证；不等于完整业务验收。

后续修复更新：用户批准的附件/分配/复核队列/异常签署人数修复已构建并运行；独立验证库26项服务检查22通过，另6项附件拦截逻辑检查通过。原ca_report已备份并增加附件org_id/uploaded_by两列；旧分值未修改。下文页面检查为修复前基础记录，修复后完整浏览器回归待完成。

## 访问与本地账号

访问地址：http://127.0.0.1:8088/login 。服务只监听本机。

已按用户授权新建本地账号 `qc_local_admin`，分配 `qc_admin` 集团质控管理员角色，保留原 admin、ry 账号。首次密码已在本次对话交付，本文不再保存密码。该账号可访问质控菜单，不是若依系统超级管理员。

本地连接配置在 `.local/application-local.yml`，日志在 `.local/logs`，控制台日志在 `.local/console.log` 和 `.local/console-error.log`，新增上传文件在 `.local/uploads`。`.local/` 已加入忽略列表，包含数据库凭证，请勿提交该目录。

已存在的 ca_report 数据库直接复用，没有重新导入交接 SQL。除创建本地账号及其角色关系、新增附件归属两列、应用自动产生的会话和日志外，没有手动修改原库检查分值、填报、得分、任务或整改业务数据。副本测试写入位于ca_report_verify_20261201及其v2库。

本地配置暂停 Quartz 自动启动，避免在检查页面时自动生成任务或扫描逾期；数据库中的任务启用状态保持原样。需要验证跑批时再明确启用。本地数据库连接关闭 SSL 仅适用于本机调试，不作为生产配置。

## 使用脚本启动

在项目根目录的 PowerShell 中执行：

```powershell
.\start-local.ps1
```

修改 Java 或模板源码后，先停止，再构建并启动：

```powershell
.\stop-local.ps1
.\start-local.ps1 -Build
```

脚本使用已验证的本机 JDK 21 和 IDEA 自带 Maven。根 POM 的 source/target 仍为 17，未修改项目 Java 版本。构建参数跳过测试执行；本次启动验证不代表业务测试已经完成。

首次启动前需要自行建立 `.local/application-local.yml`，可参考 `.local/application-local.yml.example`。本机已完成此配置，数据库密码无需写入脚本或 IDEA 参数。

如果端口被占用，脚本会停止操作。确认是否已经运行，不要重复启动。启动信息中出现 PID 仅说明进程已创建，需等待日志中的 `Started RuoYiApplication`。遇到故障查看上述日志。

## 在 IDEA 中运行和调试

1. 打开本项目根目录的 pom.xml，以 Maven 项目导入，并等待依赖加载。
2. Project SDK 选择本机 JDK 21：`D:\Program Files (x86)\jdk-21`。Language level 保持 17 或跟随 Maven 项目配置。
3. Maven 的 Importer JDK 和 Runner JRE 均选择 JDK 21，Maven 可使用 Bundled Maven。当前命令行默认 Java 8，不可用来构建此项目。
4. 根目录提供 `.run/QC Local.run.xml`，导入后选择 `QC Local`。启动类是 `com.ruoyi.RuoYiApplication`，classpath 模块为 `ruoyi-admin`，运行 JRE 选择 JDK 21。
5. Working directory 必须为本项目根目录；Program arguments 如下：

```text
--spring.profiles.active=druid,local --spring.config.additional-location=optional:file:./.local/
```

6. Environment variables 设置 `QC_LOG_PATH=D:/software/LocalProjects/ZKSB/ca_qc_report/.local/logs`；配置文件已提供数据库连接，不需要再输入数据库密码。
7. IDEA 启动前，先用 `stop-local.ps1` 停止脚本启动的服务。IDEA 启动的服务使用 IDEA 的停止按钮管理，脚本只停止自身记录的进程。

运行配置文件已经建立，但尚未在用户的 IDEA 界面中实际导入和点击验证。如果 IDEA 未识别模块，应先重新加载根 Maven 项目，再选择 ruoyi-admin 的 classpath。

## 已验证的页面

- 浏览器验证码登录成功，进入首页并展开质控菜单。
- 填报任务：149 条；已计分的密码策略记录可以查看、显示只读表单。
- 得分汇总：29 家机构；当前来源数据仍为满分 98，待后续业务修复。
- 事项分配可加载事项；复核抽验和整改台账页面正常，当前查询无匹配记录。
- 上报日历：26 条；机构管理：50 条；事项管理：37 条。
- 验证期间浏览器未捕获控制台 error，应用错误日志未出现本次验证错误。

以上验证未提交表单、执行人工复核、生成任务、触发邮件或导出，也未验证旧附件文件是否已经迁移。交接数据库中的附件记录不会自动包含同事机器上的实际文件，后续需单独补齐。
