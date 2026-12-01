package com.ca.report.it.mapper;

import java.util.List;
import org.apache.ibatis.annotations.Param;
import com.ca.report.it.domain.QcZgzl;

/**
 * 整改台账 qc_it_zgzl Mapper
 */
public interface QcZgzlMapper
{
    public List<QcZgzl> selectZgzlList(QcZgzl query);

    public QcZgzl selectZgzlById(Long zgzlId);

    public int insertZgzl(QcZgzl zgzl);

    public int updateZgzl(QcZgzl zgzl);

    /** 未闭环条目数（台账计分） */
    public int countOpen(@Param("orgId") Long orgId);

    /** 超时限条目数：未闭环且已过时限，或闭环晚于时限 */
    public int countOverdue(@Param("orgId") Long orgId);
}
