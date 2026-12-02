package com.ca.report.it.mapper;

import java.util.List;
import org.apache.ibatis.annotations.Param;
import com.ca.report.it.domain.QcItem;

/**
 * 质控检查项 数据层
 */
public interface QcItemMapper
{
    public QcItem selectItemById(@Param("itemId") Long itemId);
    public QcItem selectItemForUpdate(@Param("itemId") Long itemId);

    public QcItem selectItemByCode(@Param("code") String code);

    public List<QcItem> selectItemsByForm(@Param("formId") String formId);

    public List<QcItem> selectEnabledItems();

    public List<QcItem> selectItemList(QcItem item);

    public int updateItem(QcItem item);
}
