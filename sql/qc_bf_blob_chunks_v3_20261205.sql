-- 20MiB original EML/decoded MIME evidence without changing MySQL global/session packet settings.
-- Existing small BLOB originals remain unchanged. Chunk zero is an explicit whole-object manifest.
SET @qc_bf_chunk_allowed=COALESCE(DATABASE()='ca_report_verify_20261202_closeout_v2',0);
SET @qc_bf_chunk_stop='SELECT * FROM information_schema.qc_bf_blob_chunks_wrong_database__STOP';
SET @qc_bf_chunk_sql=IF(@qc_bf_chunk_allowed,'CREATE TABLE IF NOT EXISTS `ca_report_verify_20261202_closeout_v2`.`qc_it_bf_blob_chunk` (
 mail_id BIGINT NOT NULL,
 content_key VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 chunk_no SMALLINT UNSIGNED NOT NULL,
 byte_count INT UNSIGNED NOT NULL,
 chunk_count SMALLINT UNSIGNED NOT NULL,
 whole_sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 chunk_sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 body_bytes MEDIUMBLOB NOT NULL,
 PRIMARY KEY(mail_id,content_key,chunk_no),
 CONSTRAINT fk_bf_chunk_mail FOREIGN KEY(mail_id) REFERENCES `ca_report_verify_20261202_closeout_v2`.`qc_it_bf_message`(mail_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT=''BF bounded 256KiB chunks; zero is whole-object manifest''',@qc_bf_chunk_stop);
PREPARE qc_bf_chunk_ddl FROM @qc_bf_chunk_sql;
EXECUTE qc_bf_chunk_ddl;
DEALLOCATE PREPARE qc_bf_chunk_ddl;
