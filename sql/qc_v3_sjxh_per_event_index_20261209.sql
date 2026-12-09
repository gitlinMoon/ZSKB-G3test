-- Allow multiple independent SJXH real-time disposal event tasks within the same org + assessment_year + submission_month.
-- Safe to run once on V3 databases created with uk_sjxh_org_month.
ALTER TABLE qc_it_sjxh_month
    DROP INDEX uk_sjxh_org_month,
    ADD INDEX idx_sjxh_org_month (assessment_year, org_id, submission_month);
