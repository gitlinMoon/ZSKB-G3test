package com.ca.report.it.mapper;

import java.util.List;
import org.apache.ibatis.annotations.Param;
import com.ca.report.it.domain.QcOrg;

/**
 * 机构扩展信息 qc_it_org Mapper
 */
public interface QcOrgMapper
{
    public QcOrg selectOrgByDeptId(Long deptId);

    public QcOrg selectOrgById(Long orgId);

    public List<QcOrg> selectEnabledOrgs();

    public List<QcOrg> selectOrgList(QcOrg org);

    public int insertOrg(QcOrg org);

    public int updateOrg(QcOrg org);
    public int updateOrgDetails(QcOrg org);

    public List<java.util.Map<String, Object>> selectLeaderCandidates();
    public List<QcOrg> selectManagedOrgs(Long leaderId);
}
