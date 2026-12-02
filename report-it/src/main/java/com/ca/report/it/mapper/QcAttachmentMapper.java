package com.ca.report.it.mapper;

import java.util.List;
import org.apache.ibatis.annotations.Param;
import com.ca.report.it.domain.QcAttachment;

/**
 * 附件 qc_it_attachment Mapper
 */
public interface QcAttachmentMapper
{
    public int referenceAttachment(@Param("subId") Long subId, @Param("attId") Long attId, @Param("fieldKey") String fieldKey);
    public QcAttachment selectAttachmentById(Long attId);
    public QcAttachment selectAttachmentForUpdate(Long attId);

    public List<QcAttachment> selectAttachmentsByBiz(@Param("bizType") String bizType, @Param("bizId") Long bizId);

    public int insertAttachment(QcAttachment attachment);

    /** 上传时 biz_id 落 0，提交后回填业务ID */
    public int linkAttachments(@Param("bizType") String bizType, @Param("bizId") Long bizId, @Param("attIds") List<Long> attIds);
}
