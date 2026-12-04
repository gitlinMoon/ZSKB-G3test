package com.ca.report.it.domain;

/** Explicit schedule contract, supplied after the business calendar is verified. */
public record QcExpectedItemPlan(Long itemId, String scoringMode, int requiredScoredTasks, int requiredStageTasks)
{
}
