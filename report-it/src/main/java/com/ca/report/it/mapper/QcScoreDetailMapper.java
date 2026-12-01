package com.ca.report.it.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;
import com.ca.report.it.domain.QcScoreDetail;

/**
 * 事项年度得分明细 数据层
 */
public interface QcScoreDetailMapper
{
    public QcScoreDetail selectByOrgItemYear(@Param("orgId") Long orgId, @Param("itemId") Long itemId, @Param("year") Integer year);

    public List<Map<String, Object>> selectScoreList(@Param("year") Integer year, @Param("orgId") Long orgId);

    /** 机构年度汇总：明细缺失的事项按满分计 */
    public List<Map<String, Object>> selectOrgSummary(@Param("year") Integer year, @Param("orgId") Long orgId);

    public int insertScoreDetail(QcScoreDetail scoreDetail);

    public int updateScoreDetail(QcScoreDetail scoreDetail);
}
