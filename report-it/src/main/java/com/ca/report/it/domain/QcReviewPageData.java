package com.ca.report.it.domain;

import java.util.List;

/** 复核页面的筛选数据，由业务服务统一授权和组织。 */
public class QcReviewPageData
{
    private final List<QcOrg> orgs;
    private final List<QcItem> items;

    public QcReviewPageData(List<QcOrg> orgs, List<QcItem> items)
    {
        this.orgs = orgs;
        this.items = items;
    }

    public List<QcOrg> getOrgs() { return orgs; }
    public List<QcItem> getItems() { return items; }
}
