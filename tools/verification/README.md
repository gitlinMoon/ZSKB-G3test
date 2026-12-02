# 2026-12-02 修复检查

从仓库根目录运行。测试不包含凭证，不连接数据库，不替代服务/HTTP/浏览器验证。

- `form-feedback-check.cjs`：使用Node内置vm执行实际fill.html、task.html及反馈脚本的函数；验证业务失败不误报成功、上传结果、防重复提交、只读路由以及标准成功刷新回调。DOM与网络均为夹具。运行 `node tools/verification/form-feedback-check.cjs`。
- `FormProbe20261202.java`：用实际导出的22个form_json验证共用校验器和边界。输入`.local/forms-20261202.json`必须由本机实际数据库只读导出，形状为对象数组，每项包括id、name、type、json（表单JSON字符串）；此本地数据文件不提交Git。编译时将report-it/target/classes、ruoyi-common/target/classes和fastjson2等依赖加入classpath，使用JDK17以上编译/运行。检查输出写`.local/form-probe-results-20261202.json`。

隔离Spring/MySQL权限验证另保存在`.local/ScopeProbe20261202.java`，只能对指定verify库运行；测试副本不覆盖，当前44项中42通过，V17/V18为仍未处理的原库100分/精度方向。浏览器测试仅写隔离库。

候选`sql/qc_score_precision_20261202.sql`在独立副本验证过，尚未应用原库，也未完成Java/页面精度统一。执行前须参考工作区outputs中的迁移方案核对旧分范围；不要把“SQL存在”当作升级已完成。
