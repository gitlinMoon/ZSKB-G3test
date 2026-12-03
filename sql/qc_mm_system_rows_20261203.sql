-- Back up first. Apply to the retained test database only; do not apply to ca_report.
-- Changes only the current F_MM definition from version 1 to version 2.
-- Existing material versions, snapshots, attachments and scores remain unchanged.
-- Abort/investigate if the update affects 0 rows while F_MM is not already version 2.
START TRANSACTION;
UPDATE qc_it_form_def
SET form_json = JSON_SET(
        form_json,
        '$.fields', JSON_ARRAY(
            JSON_EXTRACT(form_json, '$.fields[0]'),
            JSON_OBJECT(
                'key', 'system_changes',
                'label', '密码更换记录',
                'type', 'table',
                'required', JSON_EXTRACT('true', '$'),
                'columns', JSON_ARRAY('所更换的系统', '密码更换日期'),
                'column_types', JSON_ARRAY('text', 'date'),
                'tip', '每行填写一个系统及其密码更换日期，可增加多行；证明材料在下方统一上传。'
            ),
            JSON_EXTRACT(form_json, '$.fields[3]')
        ),
        '$.anomaly_rules', JSON_ARRAY()
    ),
    version = version + 1
WHERE DATABASE() = 'ca_report_verify_20261202_closeout_v2'
  AND form_id = 'F_MM'
  AND version = 1
  AND JSON_LENGTH(form_json, '$.fields') = 4
  AND JSON_UNQUOTE(JSON_EXTRACT(form_json, '$.fields[0].key')) = 'batch_type'
  AND JSON_UNQUOTE(JSON_EXTRACT(form_json, '$.fields[1].key')) = 'systems'
  AND JSON_UNQUOTE(JSON_EXTRACT(form_json, '$.fields[2].key')) = 'done_date'
  AND JSON_UNQUOTE(JSON_EXTRACT(form_json, '$.fields[3].key')) = 'rec';
SELECT ROW_COUNT() AS changed_form_definitions;
COMMIT;

-- anomaly_rules is an empty reserved metadata slot. No evaluator or auto-review
-- behavior is enabled by this migration; MM keeps its current automatic scoring.
