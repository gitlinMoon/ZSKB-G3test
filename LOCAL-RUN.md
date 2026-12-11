# 本地构建与运行指南（V3 当前基线）

> 更新日期：2026-12-11 ｜ 适用分支：`local-development`（V3 全功能与四角色实时看板版）

## 1. 环境前置要求

- **JDK**：`D:\Program Files (x86)\jdk-21`（POM 目标 Java 17，不要使用默认 PATH 中的 Java 8）
- **Maven**：IntelliJ IDEA 内置 Maven 3.9.9（离线参数：`-o -B -ntp -DskipTests package`）
- **MySQL**：本地 MySQL 5.7+，数据库字符集 `utf8mb4`
- **本机私密配置目录**（已被 `.gitignore` 忽略，**严禁提交或打印凭据**）：
  - `.local/application-local.yml`：覆盖本机数据库连接与密码
  - `.local/mysql-client.cnf`：本机 MySQL CLI 凭据（用于脚本只读核查）
  - `.local/mail-credentials.properties`：`BF` 通道 IMAP 邮箱配置

## 2. 离线构建命令（Windows PowerShell）

```powershell
$env:JAVA_HOME = 'D:\Program Files (x86)\jdk-21'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
& 'D:\software\IDE\IDEA\IntelliJ IDEA 2025.1.7.2\plugins\maven\lib\maven3\bin\mvn.cmd' -o -B -ntp -DskipTests package
```

构建产物位于：`ruoyi-admin/target/ruoyi-admin.jar`。

## 3. 启动方式

### 3.1 常规本地开发启动（不启模拟时钟）

```powershell
& 'D:\Program Files (x86)\jdk-21\bin\java.exe' -jar ruoyi-admin/target/ruoyi-admin.jar `
  --spring.profiles.active=druid,local `
  --spring.config.additional-location=optional:file:./.local/ `
  --server.address=127.0.0.1 `
  --server.port=8092 `
  --spring.quartz.auto-startup=false `
  --qc.workflow.v2.enabled=false
```

### 3.2 本地时间推进验收模式（仅限隔离验收库）

> `qc-acceptance` profile 仅允许在 `127.0.0.1` 回环地址且白名单隔离测试库下启用，生产环境**严禁开启**。

```powershell
& 'D:\Program Files (x86)\jdk-21\bin\java.exe' -jar ruoyi-admin/target/ruoyi-admin.jar `
  --spring.profiles.active=druid,local,qc-acceptance `
  --spring.config.additional-location=optional:file:./.local/ `
  --server.address=127.0.0.1 `
  --server.port=8092 `
  --spring.quartz.auto-startup=false `
  --qc.workflow.v2.enabled=false `
  --qc.acceptance.enabled=true `
  --qc.acceptance.start-date=2026-03-05
```

### 3.3 生产环境关键参数提醒

- 关闭 `qc-acceptance` profile（不启用模拟时钟）；
- 显式开启质控自动调度：`--qc.workflow.v2.enabled=true`；
- 通过环境变量或外部 `application-prod.yml` 注入生产数据库连接、附件存储路径 `ruoyi.profile` 与企业邮箱 IMAP 配置。

## 4. 工程操作红线

1. **禁止通过 Windows PowerShell 管道向 `mysql.exe` 传入含中文的 SQL**：会导致 `EF BF BD` 乱码；含中文写库必须使用 UTF-8 SQL 文件配 `--default-character-set=utf8mb4` 或 Java JDBC（`-Dfile.encoding=UTF-8`）。
2. **禁止年度中途修改已封存的 `qc/catalog/2026/*.json`**：会触发 `QcYearService` 清单防篡改校验拦截封分。
3. **本机隔离备份登记**：优化期间产生的所有备份统一存放于 `.local/backups/` 并在 `.local/backups/BACKUP_MANIFEST.md` 登记来源、SHA256 与用途。
