package com.ca.report.it.mapper;

import com.ca.report.it.domain.QcFormDef;

/**
 * 表单定义 qc_it_form_def Mapper
 */
public interface QcFormDefMapper
{
    public QcFormDef selectFormById(String formId);
    public int insertVersionedForm(QcFormDef form);
}
