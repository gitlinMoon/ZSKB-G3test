package com.ca.report.it.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;
import com.ca.report.it.domain.QcAssignment;

/**
 * 事项分配 qc_it_assignment Mapper
 */
public interface QcAssignmentMapper
{
    public List<QcAssignment> selectByOrg(Long orgId);

    public Long selectAssigneeId(@Param("orgId") Long orgId, @Param("itemId") Long itemId);

    public int deleteByOrg(Long orgId);

    public int insertAssignment(QcAssignment assignment);

    /** 本机构可选填写人：同部门启用用户 */
    public List<Map<String, Object>> selectUsersByDept(Long deptId);
}
