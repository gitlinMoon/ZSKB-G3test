package com.ca.report.it.service;

import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.StringUtils;
import com.ca.report.it.domain.QcOrg;
import com.ca.report.it.domain.QcZgzl;
import com.ca.report.it.mapper.QcOrgMapper;
import com.ca.report.it.mapper.QcScoreDetailMapper;
import com.ca.report.it.mapper.QcZgzlMapper;

/**
 * 得分汇总：机构×年度得分汇总与事项明细；台账（ZGZL ledger 规则）整体重算；一键导出 Excel。
 */
@Service
public class QcScoreBoardService
{
    @Autowired
    private QcScoreDetailMapper scoreMapper;

    @Autowired
    private QcOrgMapper orgMapper;

    @Autowired
    private com.ca.report.it.mapper.QcItemMapper itemMapper;

    @Autowired
    private QcZgzlMapper zgzlMapper;

    @Autowired
    private IQcScoringService scoringService;

    @Autowired
    private QcZgzlService zgzlService;

    @Autowired
    private QcScopeService scopeService;
    @Autowired private QcYearService years;

    /** 机构年度汇总：未产生明细的事项按满分计 */
    public List<Map<String, Object>> summary(Integer year, Long orgId)
    {
        scopeService.checkNonReviewAccess();
        if (!scopeService.isGroupAdmin())
        {
            if(scopeService.hasRole(QcScopeService.ROLE_LEADER))
            {
                List<Map<String,Object>> rows=new ArrayList<>();
                for(QcOrg managed:scopeService.managedOrgs())
                { if(orgId==null || orgId.equals(managed.getOrgId())) { rows.addAll(scoreMapper.selectOrgSummary(year,managed.getOrgId())); } }
                return rows;
            }
            QcOrg org = scopeService.currentOrg();
            return scoreMapper.selectOrgSummary(year, org == null ? -1L : org.getOrgId());
        }
        return scoreMapper.selectOrgSummary(year, orgId);
    }

    /** 机构×事项得分明细（含扣分原因 JSON） */
    public List<Map<String, Object>> detail(Integer year, Long orgId)
    {
        checkOrgScope(orgId);
        return scoreMapper.selectScoreList(year, orgId);
    }

    /** 台账重算：全部启用机构按 ZGZL ledger 规则整体刷新（幂等） */
    @Transactional
    public int refreshLedger(Integer year)
    {
        if(year!=null && years.sourceAutomationEnabled(year))throw new ServiceException("本年度已启用自动整改及新流程得分，历史台账仅供追溯，不能再按旧规则重算");
        if (!scopeService.isGroupAdmin())
        { throw new ServiceException("仅系统管理员可重算全部机构台账得分"); }
        com.ca.report.it.domain.QcItem zgzl = itemMapper.selectItemByCode("ZGZL");
        if (zgzl == null || StringUtils.isEmpty(zgzl.getRuleJson()))
        {
            throw new ServiceException("台账事项 ZGZL 未配置规则");
        }
        JSONArray ledger = JSON.parseObject(zgzl.getRuleJson()).getJSONArray("ledger");
        if (ledger == null || ledger.isEmpty())
        {
            throw new ServiceException("ZGZL 规则缺少 ledger 配置");
        }
        BigDecimal perOpen = BigDecimal.ONE;
        BigDecimal perOverdue = BigDecimal.ONE;
        for (Object o : ledger)
        {
            JSONObject e = (JSONObject) o;
            BigDecimal per = e.getBigDecimal("per");
            if ("ledger_open".equals(e.getString("op")))
            {
                perOpen = per == null ? BigDecimal.ONE : per;
            }
            if ("ledger_overdue".equals(e.getString("op")))
            {
                perOverdue = per == null ? BigDecimal.ONE : per;
            }
        }
        int updated = 0;
        String period = year + "-ZGZL";
        for (QcOrg org : orgMapper.selectEnabledOrgs())
        {
            List<Map<String, Object>> entries = new ArrayList<>();
            int openCnt = zgzlMapper.countOpen(org.getOrgId());
            int overdueCnt = zgzlMapper.countOverdue(org.getOrgId());
            if (openCnt > 0)
            {
                entries.add(Map.of("period", period, "batch", "台账",
                        "reason", "未闭环 " + openCnt + " 项，每项扣 " + perOpen + " 分", "points", perOpen.multiply(BigDecimal.valueOf(openCnt))));
            }
            if (overdueCnt > 0)
            {
                entries.add(Map.of("period", period, "batch", "台账",
                        "reason", "超时限 " + overdueCnt + " 项，每项扣 " + perOverdue + " 分", "points", perOverdue.multiply(BigDecimal.valueOf(overdueCnt))));
            }
            scoringService.upsertLedger(org.getOrgId(), year, entries, "auto");
            updated++;
        }
        return updated;
    }

    private void checkOrgScope(Long orgId)
    {
        if (scopeService.isGroupAdmin())
        {
            return;
        }
        if (!scopeService.canReadOrg(orgId))
        {
            throw new ServiceException("无权查看其他机构得分");
        }
    }

    public void export(Integer year, Long orgId, HttpServletResponse response)
    {
        scopeService.checkNonReviewAccess();
        if (orgId != null)
        {
            checkOrgScope(orgId);
        }
        else if (!scopeService.isGroupAdmin())
        {
            if(scopeService.hasRole(QcScopeService.ROLE_LEADER))
            { if(scopeService.managedOrgs().isEmpty()) { throw new ServiceException("无导出权限"); } }
            else {
            QcOrg org = scopeService.currentOrg();
            if (org == null)
            {
                throw new ServiceException("无导出权限");
            }
            orgId = org.getOrgId();
            }
        }
        try (SXSSFWorkbook wb = new SXSSFWorkbook())
        {
            CellStyle head = wb.createCellStyle();
            Font bold = wb.createFont();
            bold.setBold(true);
            head.setFont(bold);

            // Sheet1 得分汇总
            Sheet s1 = wb.createSheet("得分汇总");
            Row h1 = s1.createRow(0);
            String[] cols1 = {"机构编号", "机构名称", "满分", "得分", "扣分", "得分率"};
            for (int i = 0; i < cols1.length; i++)
            {
                Cell c = h1.createCell(i);
                c.setCellValue(cols1[i]);
                c.setCellStyle(head);
            }
            List<Map<String, Object>> rows = summary(year, orgId);
            int r = 1;
            for (Map<String, Object> m : rows)
            {
                Row row = s1.createRow(r++);
                row.createCell(0).setCellValue(String.valueOf(m.get("org_code")));
                row.createCell(1).setCellValue(String.valueOf(m.get("org_name")));
                row.createCell(2).setCellValue(m.get("full_score") == null ? "" : m.get("full_score").toString());
                row.createCell(3).setCellValue(m.get("score") == null ? "" : m.get("score").toString());
                BigDecimal deduct = toBd(m.get("full_score")).subtract(toBd(m.get("score")));
                row.createCell(4).setCellValue(deduct.toString());
                BigDecimal rate = toBd(m.get("full_score")).compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ZERO
                        : toBd(m.get("score")).multiply(BigDecimal.valueOf(100)).divide(toBd(m.get("full_score")), 1, RoundingMode.HALF_UP);
                row.createCell(5).setCellValue(rate.toString() + "%");
            }
            for (int i = 0; i < cols1.length; i++)
            {
                s1.setColumnWidth(i, i == 1 ? 9000 : 3600);
            }

            // Sheet2 待整改项
            Sheet s2 = wb.createSheet("待整改项");
            Row h2 = s2.createRow(0);
            String[] cols2 = {"机构编号", "机构名称", "来源", "问题描述", "整改措施", "责任人", "整改时限", "状态"};
            for (int i = 0; i < cols2.length; i++)
            {
                Cell c = h2.createCell(i);
                c.setCellValue(cols2[i]);
                c.setCellStyle(head);
            }
            QcZgzl q = new QcZgzl();
            q.setOrgId(orgId);
            q.setStatus("整改中");
            int r2 = 1;
            for (QcZgzl z : zgzlService.selectZgzlList(q))
            {
                Row row = s2.createRow(r2++);
                row.createCell(0).setCellValue(z.getOrgCode());
                row.createCell(1).setCellValue(z.getOrgName());
                row.createCell(2).setCellValue(z.getSource() == null ? "" : z.getSource());
                row.createCell(3).setCellValue(z.getProblem() == null ? "" : z.getProblem());
                row.createCell(4).setCellValue(z.getMeasure() == null ? "" : z.getMeasure());
                row.createCell(5).setCellValue(z.getOwnerName() == null ? "" : z.getOwnerName());
                row.createCell(6).setCellValue(z.getDueDate() == null ? "" : new java.text.SimpleDateFormat("yyyy-MM-dd").format(z.getDueDate()));
                row.createCell(7).setCellValue(z.getStatus());
            }
            for (int i = 0; i < cols2.length; i++)
            {
                s2.setColumnWidth(i, i == 1 || i == 3 || i == 4 ? 9000 : 3600);
            }

            response.setContentType("application/octet-stream");
            com.ruoyi.common.utils.file.FileUtils.setAttachmentResponseHeader(response,
                    java.net.URLEncoder.encode(year + "年度质控得分.xlsx", "UTF-8"));
            try (OutputStream os = response.getOutputStream())
            {
                wb.write(os);
            }
        }
        catch (ServiceException e)
        {
            throw e;
        }
        catch (Exception e)
        {
            throw new ServiceException("导出失败：" + e.getMessage());
        }
    }

    private BigDecimal toBd(Object v)
    {
        if (v == null)
        {
            return BigDecimal.ZERO;
        }
        if (v instanceof BigDecimal)
        {
            return (BigDecimal) v;
        }
        return new BigDecimal(String.valueOf(v));
    }
}
