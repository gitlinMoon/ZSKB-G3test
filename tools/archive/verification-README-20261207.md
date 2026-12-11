# 当前：2026-12-07 RB季度日历与SJXH主动月任务

本轮以工作区进度报告V7.3、计划V3.6及规则V2-40—43为准：RB已批准逐件周报/月报、系统日历分母、季度扣分年度SUM；SJXH有首次上报才建月任务，无材料不算缺报，5工作日由人工核验。旧“RB暂停/负责人基数/季度连续覆盖”候选不再用于当前验收。

测试库仍仅`ca_report_verify_20261202_closeout_v2`。备份后2份增量SQL新增3表，94→97；安装RB2/SJXH2两个不可变新表单，59→61，保留被替代旧定义。旧221任务/28提交及原库不转换。所有SQL/服务探针应在尚未启用用户正式年度前执行，不能把已有用户业务当夹具回滚。

- `run-rb-event-service-probes.ps1`顺序执行真实服务：RB、月事件、动态年度、开放月交接、完整通道计划及受影响回归；业务夹具回滚或按自身ID清理。完整计划测试成功不等于永久启用。
- `run-rb-event-view-probes.ps1`验证真实模板、生产脚本、RB日历/算术；不代替浏览器布局或iPhone Chrome/Safari验收。
- 新候选启动`tools/start-rb-event-acceptance.ps1`，默认8091，只连接测试库、自动作业关闭。年控时钟持久化且各候选共用，不能倒退；不停止用户IDEA，不切换原库。
- 第一轮完整服务回归后又补跨考核年真实SJXH源、无事件状态及授派权限保护；最终按报告记录选择性重跑受影响链，不把不同时点日志假记为全部最后构建。

# 历史：2026-12-05 通道与得分候选

先查工作区outputs中的开发进度核对报告V7.2；下文12/2—12/4内容为历史，不覆盖当前取消A/B、取消打回和冻结后评分的流程。

- 三个实际通道：BF邮箱EML/MIME、SJXH逐笔事件/检查引用、ZGZL具体来源/动态任务；得分投影及三表导出。RB只有候选算法/基数页，业务策略未决时PAUSED，完整年度通道计划不允许启用。
- 本轮仅测试库`ca_report_verify_20261202_closeout_v2`，备份后按报告证据应用8份通道SQL，75→94表；不转换旧221任务/28提交、不改原库。测试要求新workflow/通道表无用户业务，已启用人工验收年度时不要重跑空表专用探针。
- `run-channel-service-probes.ps1`顺序运行真实服务/数据库探针，不并行，保留每份日志。业务夹具回滚，上传物理文件按自身ID清理。`RbServiceProbe`明确测试候选Policy，不视为用户批准；`ChannelPlanGuardProbe`明确验证未决时拒绝启用。
- `run-channel-view-probes.ps1`运行真实模板、纯规则/MIME和生产脚本；`run-annual-template-render.ps1`验证37表单。它们不替代浏览器布局、登录过滤链或真机。
- 新候选启动`tools/start-channels-acceptance.ps1`，默认8091，localhost回环/仅测试库/作业关闭；与8090共用同一个持久化验收时钟，不能倒退日期。无需停止用户IDEA。
- 真实邮箱只读探针结果单列；50个邮件头无匹配不等于真实业务收报闭环，不自动向任何人发送测试邮件，也不打印授权码或邮件内容。

# 2026-12-02 修复检查

12/3 Office上传补验：先备份并仅在测试库应用qc_attachment_mime_20261203.sql（mime 64→255）。AttachmentPreviewProbe现23项，新增真实POI生成的xlsx/docx/pptx上传、完整标准MIME保存和下载字节一致性；原预览与权限回归保留。结果仍写attachment-preview-results-20261203.json，本批日志office-upload-test-20261203.log。业务夹具回滚，自身上传文件清理。此前19项没有覆盖实际Office MIME，不足证明xlsx上传可用。

12/3全局体验首批：`GlobalPresentationProbe`8项只读真实服务检查，验证集团管理员任务/分配选单均含全部启用机构及CA012、按机构代码稳定排序、负责人绑定范围不变、填写人无扩权、标题机构名/事项/所属包元数据与配置上传上限。`AttachmentPreviewProbe`19项真实上传/服务/Controller检查，覆盖支持图片/PDF、伪后缀/客户端伪MIME/不支持格式、未提交及跨人/跨机构权限、inline响应头和字节、原下载兼容；所有业务夹具事务回滚，自身文件结束删除。请求/响应为夹具，未浏览器验实际PDF阅读器或完整Shiro HTTP链。PDF只校验签名，不代表材料内容有效。运行器支持两探针；结果分别为.local/global-presentation-results-20261203.json及attachment-preview-results-20261203.json。

`presentation-feedback-check.cjs`7项执行实际标题、上传提示、附件链接函数与选单搜索接线；form-feedback12、usability13、return-feedback17复跑通过。得分明细37项/双滚动/多批次展示按用户要求后排，本批不改计分/汇总SQL；MM全年批次计数未区分未来截止的风险单列后续业务核对，不能归为已解决的展示问题。

12/3后续纠正：上条“负责人限同部门”为错误实现，已按用户最新确认撤销。负责人选单列出所有有效qc_leader用户（含跨部门、未设置部门）；同一人可绑定多个机构。QcScopeService以qc_it_org.leader_id确定管理范围，默认加载绑定数据、各页机构选单仅列绑定机构，不需要全局切换；填写人仍按部门/本人授派限制。解除绑定即时收回管理权，不改用户部门/角色，不迁移或自动填充旧leader_id。机构列表/详情从数据库带回负责人姓名账号，编辑回写，未指定显示“暂不指定”。

`LeaderScopeProbe`覆盖多机构查询/详情/分配/附件/提醒/台账/得分、伪造筛选、解除绑定、无绑定、填写人隔离、分页、机构列表及编辑数据、分配页自动加载和单机构仅一选项；所有写入事务回滚。`LeaderReviewFilterProbe`更新为17项，允许跨部门和无部门负责人，仍拒绝不存在/停用/删除/无有效角色；旧16项结果不代表最新口径。页面usability检查13项、s1检查8项。本批未实际浏览器登录，服务Subject和脚本夹具不等于浏览器验收。

2026-12-03追加：`LeaderReviewFilterProbe`16项真实服务检查通过，负责人选单仅输出用户ID/部门/姓名/登录名，验证同部门有效负责人可保存、跨机构/填写人/不存在/停用/删除/停用角色拒绝、可清空，及按任务状态筛选和A级/B级组合。所有写入外层回滚。运行`run-service-probe.ps1 -Probe LeaderReviewFilterProbe`；结果`.local/leader-review-filter-results-20261203.json`。初次用JdbcTemplate改夹具后MyBatis同事务一级缓存未清，已在夹具切换状态后清缓存再验，不修改生产资格规则。页面脚本检查更新为12＋8项；未新做验证码浏览器登录。范围默认全部，其后已计分/待复核/待重报/已提交；级别只A/B，旧automatic/done/sampled请求暂兼容但页面不再提供。

S1管理员修复：`S1AdminProbe`19项真实服务检查通过（排程对象/日期/启停/清空提醒/重复批次、材料详情权限、截止禁打回、A级异常待复核/全部及级别筛选）；`ReviewCorrectionProbe`19项通过（自动和人工结果主动更正、原因/原事实留存、旧分替换、重试幂等、陈旧页/旧轮拒绝、截止后仅更正分数、取消误打回的跟踪状态）。所有夹具外层事务回滚，不新增验收任务。需先备份，仅在测试库应用`sql/qc_review_corrections_20261202.sql`。运行入口为run-service-probe.ps1的同名-Probe参数。

`return-feedback-check.cjs`已改为执行实际review-actions.js，现17项通过，增加更正输入/防重复/网络重试/标准来源刷新；`s1-feedback-check.cjs`8项覆盖真实日历函数、启用0/停用1、自定义批次、无效旧对象、提醒最小值及材料裁定入口。原10项脚本语法/配置和12项填报函数回归通过；排序9项复跑通过。构建重编译target/classes时不要同时运行探针；本批首次排序复跑曾遇类文件重编译竞争，构建结束后顺序重跑通过，失败日志保留。

本批浏览器仅对既有演示task458/sub13主动更正一次，维持原0.40扣分，保存更正原因和原自动状态/扣分快照并验证刷新和回显；没有替用户裁定其YSXM/sub170待审材料。用户新建的P10/提醒0日历保留，页面明确无效且后端拒绝重新保存；不静默删除或替其选其他事项。日历新增不增加事项，组织适用范围用户决定暂不改；复核管理员仍是qc_admin质控角色，未获得系统超级权限。

任务、提醒和复核列表统一排序：机构主键org_id升序→待填报/待重报/待复核/已提交/已计分/已逾期→截止日期升序→当前轮提交时间降序（无提交时间置后）→task_id升序；同任务多条提醒再按message_id降序。共享MyBatis SQL片段，别名是固定include参数，不接受请求输入。排序在分页前执行，未改变状态或截止判断。

运行`./tools/verification/run-service-probe.ps1 -Probe WorkPriorityProbe`：9项真实Spring/MySQL/Controller检查，覆盖两个机构、全部状态、未知状态兜底、截止先于提交时间、空时间、相同时刻稳定顺序、当前轮排序及任务/消息分页无重复。39条任务及关联材料/复核/提醒均外层事务回滚，验收列表不留下自动夹具；结果.local/work-priority-results-20261202.json。

最新验收环境已按用户确认清理自动回归数据，保留task458/459两条页面演示及历史。清理前完整备份、删除清单和精确扣分移除记录在.local/before-usability-cleanup-20261202.sql及usability-cleanup-manifest-20261202.json。不要直接重跑下列旧SubmissionVersionProbe/ReturnMessageProbe主流程：它们会创建持久测试任务，需独立备份、明确授权并在结束后清理，不能再留入用户验收列表；其历史结果不因清理失效，但旧夹具ID/期间不再保证存在，browser-finalize已不可重复运行。

本次使用`./tools/verification/run-service-probe.ps1 -Probe UsabilityProbe`，21项真实服务/事务检查全部通过，所有修改在外层事务回滚，不新增任务/提交/提醒。覆盖重算权限、QC管理员与系统超级管理员区分、配置读写权限、启停/编辑持久化、两位输入和部门唯一绑定、规则文字所需字段、材料期间显示及清理结果。首次因夹具硬编码MMSQ表单F_P1失败，读取实际F_MMSQ后复验通过，业务代码未为用例改动，失败日志保留。

`usability-feedback-check.cjs`10项通过，覆盖当前脚本语法、真实编辑回显/失败保留、状态文案、规则文字和转义、BF旧内容阈值不展示；原12项表单及11项复核/分数模板检查复跑通过。页面仍须实际回归，不用此脚本替代浏览器。

从仓库根目录运行。测试不包含凭证，不连接数据库，不替代服务/HTTP/浏览器验证。

- `form-feedback-check.cjs`：使用Node内置vm执行实际fill.html、task.html及反馈脚本的函数；验证业务失败不误报成功、上传结果、防重复提交、只读路由以及标准成功刷新回调。DOM与网络均为夹具。运行 `node tools/verification/form-feedback-check.cjs`。
- `FormProbe20261202.java`：用实际导出的22个form_json验证共用校验器和边界。输入`.local/forms-20261202.json`必须由本机实际数据库只读导出，形状为对象数组，每项包括id、name、type、json（表单JSON字符串）；此本地数据文件不提交Git。编译时将report-it/target/classes、ruoyi-common/target/classes和fastjson2等依赖加入classpath，使用JDK17以上编译/运行。检查输出写`.local/form-probe-results-20261202.json`。

隔离Spring/MySQL权限验证另保存在`.local/ScopeProbe20261202.java`，只能对指定verify库运行；测试副本不覆盖，当前44项中42通过，V17/V18为仍未处理的原库100分/精度方向。浏览器测试仅写隔离库。

候选`sql/qc_score_precision_20261202.sql`已在migration和closeout_v2两个保留副本应用，Java评分统一两位、复核输入拒绝超过两位，未应用原库。MMSQ当前定义3.00、总分100；不批量重算旧年度结果，旧MMSQ2.50保持不变。Q02展示和新导出仍后排。

`SubmissionVersionProbe.java`是本轮提交版本的真实Spring/MySQL回归，限定连接保留库`ca_report_verify_20261202_closeout_v2`，依赖其中既有verify_a_filler/verify_a_other/verify_a_leader/qc_local_admin夹具。先备份并仅在该测试库执行一次`sql/qc_submission_versions_20261202.sql`；原库未迁移。每次运行使用独立期间键，不覆盖旧测试，临时修改的QDB表单和年度截止参数在finally恢复。测试覆盖版本/快照、附件引用、请求防重、陈旧页面、撤回/复核竞争、有效分替换、逾期补交、权限及Controller分页；最新38项全部通过，输出`.local/submission-version-results-20261202.json`。

编译/运行方式与FormProbe一致，额外加入所有应用模块target/classes及解包依赖；排除依赖目录中的report-it、ruoyi-common、ruoyi-system旧jar，避免重复Mapper。设置QC_LOG_PATH为工作区内独立日志目录。服务身份为Shiro测试Subject；分页用ServletRequest夹具和真实Controller/服务/SQL，不替代浏览器登录过滤链。

新结构需要配套新程序；多轮数据写入后不能直接切回旧jar连接同一库。原库切换前必须备份并核对年度截止配置，旧记录无法恢复的表单/规则快照保持NULL。单项版本及打回提醒不代表合并包、开放期排程或邮件收报已完成。

迁移同时对齐旧A类“任务已计分、提交仍已提交、无人工裁定”记录为自动计分，避免误当待审；材料和分数不改，快照仍NULL。使用`SubmissionVersionProbe --legacy-only`单独验证旧自动计分记录可在期限内重报且不可作为待审再次裁定，2项通过；不覆盖上述38项结果文件。

`ReturnMessageProbe.java`复用既有测试身份、上传和版本夹具，仅连接保留closeout_v2。须先在该测试库备份并执行`qc_return_messages_20261202.sql`及精度迁移。31项检查覆盖打回必填/权限/截止、0.25精度、裁定和消息事务、已读隔离、转派、重报撤回进度、分数替换、并发和消息/复核分页。运行`./tools/verification/run-service-probe.ps1 -Probe ReturnMessageProbe`，结果`.local/return-message-results-20261202.json`。

同脚本可用`-Probe SubmissionVersionProbe`或加`-ProbeArguments @('--legacy-only')`。依赖已解包的`.local/verification-runtime/BOOT-INF/lib`，排除旧应用模块jar；所有应用模块优先使用当前target/classes。`return-feedback-check.cjs`执行真实复核/提醒/分数模板函数的11项检查（含失败保留、两位格式与扣分理由转义），DOM和网络为夹具；弹窗高度还需若依页签内浏览器实测。

`ReturnMessageProbe --browser-finalize`仅用于本次已存在的`2026-verify-browser-submit`夹具：核对第4轮待审和原0.25仍生效，再由真实复核服务裁定通过。输出独立browser-finalize结果，不冒充第二次管理员浏览器操作，也不重复运行此一次性步骤。


## 2026-12-04 V2窗口、冻结及初判第一批

先完整备份保留测试库，再执行`sql/qc_workflow_v2_20261204.sql`。SQL仅允许closeout_v2，新增窗口和冻结两表，将task.form_id放宽为可空供后续邮件通道；不改旧材料/得分，不自动注册旧任务。迁移前后必须核对表结构及旧业务行，原库不迁移。

- `run-initial-scoring-probe.ps1`：56项规则/输入合同检查，Java17目标，无数据库。
- `run-service-probe.ps1 -Probe WorkflowSubmissionProbe`：39项真实服务/SQL/上传/版本/冻结/回显/旧流程隔离，外层事务回滚、自建物理文件清理。
- `run-service-probe.ps1 -Probe WorkflowFreezeConcurrencyProbe`：14项真实跨事务冻结/旧读视图/失败重试；先要求新workflow/freezes均空，否则退出。因要验证提交事务，创建5个已提交自有任务、1表单、1材料后按自有ID清理，不上传文件。不得在已有V2业务任务的库运行全库扫描探针。截止提交/撤回只做顺序边界检查，不冒称这两种操作与冻结竞态已覆盖。
- `run-fill-template-render.ps1`：6模式完整源模板渲染；`fill-template-render-check.cjs`：26段渲染后JS编译及3表格边界。包含V2窗口和独立扣分提示，不替代真实浏览器。

只有显式注册`qc_it_workflow_task`的任务采用V2。普通V1任务继续旧逻辑，旧复核/逾期/年度聚合排除V2。V2注册仅支持当前FORM适配器，特殊入口未伪装完成；须显式version2规则、缺报扣分、checks数组，不推断未配置事项满分。注册校验字段类型/满分/截止，提交仅预检输入可计算性不保存初判，最终冻结才落独立扣分。尚未接入新年度得分汇总、抽样持久化、分派、自动调度、全37项规则和特殊通道，不把本批通过当新系统全量验收。
