-- Back up before applying. Test database only until original-database upgrade is approved.
-- Preserve complete Office MIME values (xlsx=65, pptx=73 characters).
ALTER TABLE qc_it_attachment MODIFY COLUMN mime varchar(255) DEFAULT NULL;
