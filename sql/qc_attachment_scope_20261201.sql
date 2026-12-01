-- 首次执行前确认列不存在；应用升级前增加两列。仅新增可空字段，不重写旧材料。
ALTER TABLE qc_it_attachment
  ADD COLUMN org_id BIGINT NULL COMMENT '上传所属机构；旧记录读取时由业务关系核实',
  ADD COLUMN uploaded_by BIGINT NULL COMMENT '上传人；未提交附件仅上传人可使用';
