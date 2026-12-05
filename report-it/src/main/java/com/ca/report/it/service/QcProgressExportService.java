package com.ca.report.it.service;

import java.util.*;
import java.math.BigDecimal;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.file.FileUtils;

/** The three exported sheets use the same scoped projection as the visible score page. */
@Service
public class QcProgressExportService {
    @Autowired private QcProgressScoreService scores;
    public void export(int year,Long orgId,HttpServletResponse response) {
        var data=scores.summary(year,orgId);
        try(var workbook=new SXSSFWorkbook(100)) {
            try {
                var style=workbook.createCellStyle();var font=workbook.createFont();font.setBold(true);style.setFont(font);
                Sheet summary=sheet(workbook,"得分汇总",style,"机构编号","机构名称","事项满分","当前暂计分","已确认得分","已确认事项满分","当前有效扣分","待复核数","完成裁定批次","应报计分批次","状态");
                Sheet deductions=sheet(workbook,"扣分明细",style,"机构编号","机构名称","事项代码","事项名称","分项","扣分原因","条款扣分","事项封顶后有效扣分","说明");
                Sheet pending=sheet(workbook,"待处理事项",style,"机构编号","机构名称","事项代码","事项名称","材料所属期","状态","正常截止","最终截止");
                int a=1,b=1,c=1;
                for(Object value:(List<?>)data.get("orgs")) {
                    var org=(Map<?,?>)value;
                    row(summary,a++,org.get("orgCode"),org.get("orgName"),org.get("fullScore"),org.get("tentativeScore"),org.get("confirmedScore"),org.get("confirmedFullScore"),org.get("totalDeduct"),org.get("pendingReviews"),org.get("completedBatches"),org.get("expectedBatches"),org.get("status"));
                    for(Object raw:(List<?>)org.get("items")) {
                        var item=(Map<?,?>)raw;
                        for(Object detail:(List<?>)item.get("deductionFacts")) {var fact=(Map<?,?>)detail;
                            row(deductions,b++,org.get("orgCode"),org.get("orgName"),item.get("itemCode"),item.get("itemName"),fact.get("component"),fact.get("reason"),fact.get("points"),item.get("effectiveDeduct"),"条款可能受年度分项及事项上限约束，不直接累加原始条款行");}
                        for(Object batchValue:(List<?>)item.get("batches")) {var batch=(Map<?,?>)batchValue;String status=String.valueOf(batch.get("status"));
                            if(Set.of("待填报","已提交待冻结","待复核","阶段待复核","已冻结缺报").contains(status))
                                row(pending,c++,org.get("orgCode"),org.get("orgName"),item.get("itemCode"),item.get("itemName"),batch.get("periodLabel"),status,batch.get("normalDue"),batch.get("finalDue"));}
                    }
                }
                response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
                FileUtils.setAttachmentResponseHeader(response,year+"年度质控得分与进度.xlsx");
                workbook.write(response.getOutputStream());
            } finally {workbook.dispose();}
        } catch(ServiceException e){throw e;}catch(Exception e){throw new ServiceException("得分导出失败，请重试或联系运维");}
    }
    private static Sheet sheet(Workbook book,String name,CellStyle style,String... columns) {
        var sheet=book.createSheet(name);var row=sheet.createRow(0);
        for(int i=0;i<columns.length;i++){var cell=row.createCell(i);cell.setCellValue(columns[i]);cell.setCellStyle(style);sheet.setColumnWidth(i,Math.min(12000,i<2?6500:5000));}
        sheet.createFreezePane(0,1);return sheet;
    }
    private static void row(Sheet sheet,int index,Object... values) {
        var row=sheet.createRow(index);for(int i=0;i<values.length;i++){var cell=row.createCell(i);Object value=values[i];
            if(value instanceof Number n)cell.setCellValue(n.doubleValue());else cell.setCellValue(value==null?"":String.valueOf(value));}
    }
}
