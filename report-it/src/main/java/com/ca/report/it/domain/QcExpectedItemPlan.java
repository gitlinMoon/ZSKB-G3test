package com.ca.report.it.domain;

/** Explicit schedule contract, supplied after the business calendar is verified.
 * DYNAMIC declares a source-driven item, with both required counts zero; its actual
 * obligations are registered separately and are never inferred as fixed batches. */
public record QcExpectedItemPlan(Long itemId, String scoringMode, int requiredScoredTasks, int requiredStageTasks)
{
}
