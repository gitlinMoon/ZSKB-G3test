package com.ca.report.it.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.ca.report.it.domain.QcSubmission;
import com.ca.report.it.domain.QcTask;

/** Shared server-side guards for submissions and withdrawals. */
@Service
public class QcSubmissionPolicy
{
    @Autowired private QcWorkflowService workflow;

    public void checkSubmit(QcTask task, QcSubmission latest)
    {
        workflow.checkSubmit(task, latest);
    }

    public void checkWithdraw(QcTask task, QcSubmission latest)
    {
        workflow.checkWithdraw(task, latest);
    }
}
