-- Apply once after backup, candidate DB only. MySQL 5.7 DDL commits implicitly.
ALTER TABLE qc_it_review
    ADD action_type varchar(16) NOT NULL DEFAULT 'review',
    ADD correction_reason varchar(1000) NULL,
    ADD before_result_json mediumtext NULL,
    ADD request_key varchar(64) NULL,
    ADD request_hash varchar(64) NULL,
    ADD UNIQUE KEY uk_sub_request(sub_id,request_key);

UPDATE sys_menu SET menu_name='上报排程' WHERE url='/qc/config/calendar';
UPDATE sys_menu SET menu_name='补正跟踪' WHERE url='/qc/message';
