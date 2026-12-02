# 2026-12-02 修复检查

从仓库根目录运行。测试不包含凭证，不连接数据库，不替代服务/HTTP/浏览器验证。

- `form-feedback-check.cjs`：使用Node内置vm执行实际fill.html、task.html及反馈脚本的函数；验证业务失败不误报成功、上传结果、防重复提交、只读路由以及标准成功刷新回调。DOM与网络均为夹具。运行 `node tools/verification/form-feedback-check.cjs`。
- `FormProbe20261202.java`：用实际导出的22个form_json验证共用校验器和边界。输入`.local/forms-20261202.json`必须由本机实际数据库只读导出，形状为对象数组，每项包括id、name、type、json（表单JSON字符串）；此本地数据文件不提交Git。编译时将report-it/target/classes、ruoyi-common/target/classes和fastjson2等依赖加入classpath，使用JDK17以上编译/运行。检查输出写`.local/form-probe-results-20261202.json`。

隔离Spring/MySQL权限验证另保存在`.local/ScopeProbe20261202.java`，只能对指定verify库运行；测试副本不覆盖，当前44项中42通过，V17/V18为仍未处理的原库100分/精度方向。浏览器测试仅写隔离库。

候选`sql/qc_score_precision_20261202.sql`在独立副本验证过，尚未应用原库，也未完成Java/页面精度统一。执行前须参考工作区outputs中的迁移方案核对旧分范围；不要把“SQL存在”当作升级已完成。

`SubmissionVersionProbe.java`是本轮提交版本的真实Spring/MySQL回归，限定连接保留库`ca_report_verify_20261202_closeout_v2`，依赖其中既有verify_a_filler/verify_a_other/verify_a_leader/qc_local_admin夹具。先备份并仅在该测试库执行一次`sql/qc_submission_versions_20261202.sql`；原库未迁移。每次运行使用独立期间键，不覆盖旧测试，临时修改的QDB表单和年度截止参数在finally恢复。测试覆盖版本/快照、附件引用、请求防重、陈旧页面、撤回/复核竞争、有效分替换、逾期补交、权限及Controller分页；最新38项全部通过，输出`.local/submission-version-results-20261202.json`。

编译/运行方式与FormProbe一致，额外加入所有应用模块target/classes及解包依赖；排除依赖目录中的report-it、ruoyi-common、ruoyi-system旧jar，避免重复Mapper。设置QC_LOG_PATH为工作区内独立日志目录。服务身份为Shiro测试Subject；分页用ServletRequest夹具和真实Controller/服务/SQL，不替代浏览器登录过滤链。

新结构需要配套新程序；多轮数据写入后不能直接切回旧jar连接同一库。原库切换前必须备份并核对年度截止配置，旧记录无法恢复的表单/规则快照保持NULL。单项版本底座不代表合并包、打回提醒、开放期排程或邮件收报已完成。

迁移同时对齐旧A类“任务已计分、提交仍已提交、无人工裁定”记录为自动计分，避免误当待审；材料和分数不改，快照仍NULL。使用`SubmissionVersionProbe --legacy-only`单独验证旧自动计分记录可在期限内重报且不可作为待审再次裁定，2项通过；不覆盖上述38项结果文件。
