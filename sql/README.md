# Clean V3 database initialization

These scripts create a new production database. They do not upgrade or migrate an older installation.

Run the scripts in order after creating an empty MySQL 5.7 database with `utf8mb4`:

```powershell
$mysql = 'D:\software\database\MySQL\mysql-5.7.26-winx64\bin\mysql.exe'
$cnf = 'D:\software\LocalProjects\ZKSB\ca_qc_report\.local\mysql-client.cnf'
$db = 'ca_report'
foreach ($file in @('01_ruoyi_base.sql', '02_qc_v3_schema.sql', '03_qc_v3_seed.sql', '04_qc_org_seed.sql')) {
    & $mysql "--defaults-extra-file=$cnf" --default-character-set=utf8mb4 $db -e "source D:/software/LocalProjects/ZKSB/ca_qc_report/sql/$file"
    if ($LASTEXITCODE -ne 0) { throw "Failed to execute $file" }
}
```

`01_ruoyi_base.sql` creates the 19 active RuoYi system tables. `02_qc_v3_schema.sql` creates the 55 active V3 quality-control tables. `03_qc_v3_seed.sql` installs the four QC roles, production menus and permissions, standard dictionaries and configuration, the 37-item catalog, and one `qc_ops` account. The initial `qc_ops` password is the standard RuoYi password `123456`; change it immediately after the first login. No walk-through accounts or business records are included. `qc_it_form_def` starts empty. Enabling a schedule installs the 37 forms from the checked-in 2026 form catalog.

`04_qc_org_seed.sql` keeps the organization directory and its system departments together. It inserts the 50 matching production departments (`dept_id` 102–151) before the organizations. Their parent is the root department 100 created by `03_qc_v3_seed.sql`. The 50 organizations are exported from the original `ca_report.qc_it_org` table and include 29 enabled organizations. Every `leader_id` is set to `NULL`. Review this file before production setup if the organization roster has changed.

The scripts are idempotent and can be run again without duplicating seed rows. Do not use them to upgrade an existing installation. Production deployments after initial setup should use reviewed incremental scripts under `sql/migrations/` named `VYYYYMMDD_NN__description.sql`.

The scripts under `optional/` are excluded from normal initialization. `quartz_jdbc_cluster.sql` is only for a deliberately restored JDBC-backed Quartz cluster after restoring `ScheduleConfig.java` and enabling `spring.quartz.job-store-type=jdbc`. `qa_acceptance_clock.sql` is only for local tests with the `qc-acceptance` profile and must not be executed in production.
