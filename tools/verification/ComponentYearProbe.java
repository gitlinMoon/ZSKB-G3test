import java.nio.file.*;
import java.util.*;
import java.math.BigDecimal;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.apache.shiro.util.ThreadContext;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ca.report.it.domain.*;
import com.ca.report.it.service.*;

/** Real annual projection over a complete enabled-org/item fixture inventory.
 * Target items reuse the actual approved V3 component policies, with explicit controlled
 * one-field fixture facts; this checks aggregation, not the real item's form semantics.
 * All fixture SQL is rolled back. No uploads, persisted user tasks, browser or scheduler. */
public class ComponentYearProbe extends AnnualYearControlProbe {
    static QcRuleCatalogService catalog;
    static long mainPzbg,otherPzbg,mainV3Review;
    static final Map<String,Integer> BATCHES=Map.of("CXBG",2,"PZBG",2,"ZCMX",4,"SJXG",10);
    static final Map<String,String> COMPONENT=Map.of("CXBG","sample_links","PZBG","sample_links","ZCMX","asset_types","SJXG","monthly_reviews");
    static final Map<String,BigDecimal> LOSS=Map.of("CXBG",new BigDecimal("2.00"),"PZBG",new BigDecimal("1.60"),"ZCMX",new BigDecimal("0.50"),"SJXG",new BigDecimal("0.25"));

    static String fixtureRule(String code) {
        String variant=code.equals("SJXG")?"MONTHLY":"DEFAULT";
        JSONObject source=JSON.parseObject(catalog.rule(code,variant));
        JSONObject missing=JSONObject.of("componentId",COMPONENT.get(code),"ruleId","fixture_missing", "factCode","fixture_missing",
            "points",LOSS.get(code),"reason","本测试批明确缺漏事实，使用真实年度分项预算");
        JSONObject check=JSONObject.of("id","fixture_answer","componentId",COMPONENT.get(code),"op","bool_false",
            "field","answer","per",LOSS.get(code),"desc","测试提交明确回答否");
        return JSONObject.of("version",3,"scorePolicy",source.getJSONObject("scorePolicy"),
            "missing_submission",JSONObject.of("facts",JSONArray.of(missing)),"checks",JSONArray.of(check)).toJSONString();
    }
    static JSONArray finalFacts(String code,String sampleLoss) {
        JSONArray facts=new JSONArray();
        for(Object value:JSON.parseObject(fixtureRule(code)).getJSONObject("scorePolicy").getJSONArray("components")) {
            JSONObject component=(JSONObject)value;String id=component.getString("id");
            facts.add(JSONObject.of("componentId",id,"ruleId","manual:"+id,"factCode","manual:"+id,
                "points",id.equals(COMPONENT.get(code))?new BigDecimal(sampleLoss):BigDecimal.ZERO,
                "reason",id.equals(COMPONENT.get(code))?"复核本批样本事实":"本批该分项无问题"));
        }
        return facts;
    }
    static void buildInventory()throws Exception {
        at("2098-01-10T04:00:00Z");
        formId="F_CY_"+UUID.randomUUID().toString().replace("-","").substring(0,9);
        db.update("insert into qc_it_form_def(form_id,name,type,always_on,form_json,version,status) values(?,?,'standalone','0',?,3,'0')",
            formId,"年度分项回归专用结构表单","{\"fields\":[{\"key\":\"answer\",\"type\":\"boolean\",\"label\":\"明确事实\",\"required\":true}]}");
        orgs=db.queryForList("select org_id as orgId,org_code as orgCode from qc_it_org where status='0' order by org_id");
        items=db.queryForList("select item_id as itemId,code,score from qc_it_item where status='0' order by item_id");
        if(orgs.isEmpty() || items.size()!=37)throw new IllegalStateException("All 37 enabled fixture items required");
        for(var item:items)plans.add(new QcExpectedItemPlan(n(item,"itemId"),"BATCH",BATCHES.getOrDefault(String.valueOf(item.get("code")),1),0));
        for(var institution:orgs)for(var item:items) {
            String code=String.valueOf(item.get("code"));long oid=n(institution,"orgId"),iid=n(item,"itemId");
            for(int i=0;i<BATCHES.getOrDefault(code,1);i++) {
                long task=rawTask(oid,iid,DUE,code+"-"+i);
                workflow.register(cfg(task,amount(item.get("score")),DUE,"BATCH","BATCH",null,
                    BATCHES.containsKey(code)?fixtureRule(code):SMALL_RULE));scoredTasks.add(task);
                if(oid==primaryOrg && code.equals("PZBG")) {if(i==0)mainPzbg=task;else otherPzbg=task;}
            }
        }
        user(filler);submissions.submit(mainPzbg,"{\"answer\":false}",key(),revision(mainPzbg));
    }
    static BigDecimal deduction(Map<String,Object> result,String code,String field){return amount(itemResult(result,primaryOrg,code).get(field));}
    static void flow(String original)throws Exception {
        buildInventory();user(1L);years.sealManifest(YEAR,plans,ownTasks);
        var future=years.snapshotInternal(YEAR);
        check("CY01 complete 37-item inventory includes distinct batch counts and future V3 produces no invented score loss",()->
            items.size()==37&&rows(orgResult(future,primaryOrg),"items").size()==37
            &&deduction(future,"ZCMX","effectiveDeduct").signum()==0
            &&!Boolean.TRUE.equals(itemResult(future,primaryOrg,"ZCMX").get("confirmed")));
        at("2098-11-05T04:00:00Z");for(long task:scoredTasks)workflow.freeze(task);
        sampling.sampleCohort("V2",workflow.window(mainPzbg).getFinalEndAt());
        var initial=years.snapshotInternal(YEAR);
        check("CY02 CXBG separate sample facts total four but annual sample budget deducts three leaving two",()->deduction(initial,"CXBG","initialDeduct").compareTo(new BigDecimal("3.00"))==0&&deduction(initial,"CXBG","currentScore").compareTo(new BigDecimal("2.00"))==0);
        check("CY03 PZBG separate sample facts total3.20 cap at sample2 leaving ledger point",()->deduction(initial,"PZBG","effectiveDeduct").compareTo(new BigDecimal("2.00"))==0&&deduction(initial,"PZBG","currentScore").compareTo(new BigDecimal("1.00"))==0);
        check("CY04 ZCMX four quarterly category facts cap at annual1.50 rather than losing2",()->deduction(initial,"ZCMX","effectiveDeduct").compareTo(new BigDecimal("1.50"))==0);
        check("CY05 SJXG ten distinct monthly omissions cap at annual1 rather than losing2.50",()->deduction(initial,"SJXG","effectiveDeduct").compareTo(new BigDecimal("1.00"))==0);
        check("CY06 pending real selected review prevents annual sealing despite computed component projection",()->!Boolean.TRUE.equals(initial.get("readyToFreeze"))&&!years.tryFreeze(YEAR));
        var pending=db.queryForMap("select r.review_task_id,r.reviewer_id from qc_it_sample_review_task r join qc_it_task_freeze f on f.freeze_id=r.freeze_id where f.task_id=?",mainPzbg);
        mainV3Review=n(pending,"review_task_id");reviewer=n(pending,"reviewer_id");user(reviewer);
        reviewsV2.decideComponents(mainV3Review,"扣分",new BigDecimal("2.00"),"样本事实总额经分项封顶",null,null,
            number("select row_revision from qc_it_sample_review_task where review_task_id=?",mainV3Review),key(),finalFacts("PZBG","4.00"));
        var reviewed=years.snapshotInternal(YEAR);
        check("CY07 actual V3 reviewer detail survives mapper and year result keeps one shared component budget",()->deduction(reviewed,"PZBG","effectiveDeduct").compareTo(new BigDecimal("2.00"))==0&&itemResult(reviewed,primaryOrg,"PZBG").get("effectiveComponentDetailJson")!=null);
        reviewsV2.decideComponents(mainV3Review,"扣分",new BigDecimal("0.20"),"更正本批样本问题",null,"已核实原样本事实误判",
            number("select row_revision from qc_it_sample_review_task where review_task_id=?",mainV3Review),key(),finalFacts("PZBG","0.20"));
        var corrected=years.snapshotInternal(YEAR);
        check("CY08 correction replaces only its task contribution and preserves other1.60 yielding annual1.80",()->deduction(corrected,"PZBG","effectiveDeduct").compareTo(new BigDecimal("1.80"))==0
            &&deduction(corrected,"PZBG","initialDeduct").compareTo(new BigDecimal("2.00"))==0
            &&number("select count(*) from qc_it_sample_verdict where review_task_id=?",mainV3Review)==2);
        long verdict=number("select effective_verdict_id from qc_it_sample_review_task where review_task_id=?",mainV3Review);
        String saved=text("select component_detail_json from qc_it_sample_verdict where verdict_id=?",verdict);
        db.update("update qc_it_sample_verdict set component_detail_json=null where verdict_id=?",verdict);clear();
        check("CY09 completed V3 scalar cannot silently substitute for missing final facts",()->denied(()->{years.snapshotInternal(YEAR);return true;}));
        db.update("update qc_it_sample_verdict set component_detail_json=? where verdict_id=?",saved,verdict);clear();
        db.update("update qc_it_sample_review_task set effective_deduct=0.30 where review_task_id=?",mainV3Review);clear();
        check("CY10 mismatched stored effective scalar and immutable component facts fail closed",()->denied(()->{years.snapshotInternal(YEAR);return true;}));
        db.update("update qc_it_sample_review_task set effective_deduct=0.20 where review_task_id=?",mainV3Review);clear();
        String rule=text("select initial_rule_json from qc_it_workflow_task where task_id=?",otherPzbg);
        db.update("update qc_it_workflow_task set initial_rule_json=? where task_id=?",SMALL_RULE,otherPzbg);clear();
        check("CY11 one item cannot mix a future or frozen V2 scalar task with V3 component budgets",()->denied(()->{years.snapshotInternal(YEAR);return true;}));
        db.update("update qc_it_workflow_task set initial_rule_json=? where task_id=?",rule,otherPzbg);clear();
        var changed=JSON.parseObject(rule);changed.getJSONObject("scorePolicy").put("revision",2);
        db.update("update qc_it_workflow_task set initial_rule_json=? where task_id=?",changed.toJSONString(),otherPzbg);clear();
        check("CY12 differing component policy versions cannot share one annual budget",()->denied(()->{years.snapshotInternal(YEAR);return true;}));
        db.update("update qc_it_workflow_task set initial_rule_json=? where task_id=?",rule,otherPzbg);clear();
        user(1L);check("CY13 corrected complete annual projection seals once and persists exact component result",()->years.tryFreeze(YEAR)
            &&deduction(years.snapshotInternal(YEAR),"PZBG","effectiveDeduct").compareTo(new BigDecimal("1.80"))==0);
        check("CY14 component projection and sealing never change legacy annual scores",()->original.equals(oldScores()));
    }
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        var baseline=new LinkedHashMap<String,Long>();
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong database");
            if(number("select count(*) from qc_it_workflow_task where assessment_year=?",YEAR)!=0||number("select count(*) from qc_it_workflow_year where assessment_year=?",YEAR)!=0)throw new IllegalStateException("Existing target year; refuse fixtures");
            primaryOrg=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");
            workflow=context.getBean(QcWorkflowService.class);sampling=context.getBean(QcSamplingService.class);years=context.getBean(QcYearService.class);reviewsV2=context.getBean(QcSampleReviewService.class);submissions=context.getBean(IQcSubmissionService.class);catalog=context.getBean(QcRuleCatalogService.class);
            bindClock(workflow);bindClock(sampling);bindClock(years);bindClock(reviewsV2);bindClock(context.getBean(QcAnnualMaterialService.class));
            for(String table:List.of("qc_it_task","qc_it_submission","qc_it_task_freeze","qc_it_workflow_task","qc_it_sample_batch","qc_it_sample_member","qc_it_sample_review_task","qc_it_sample_verdict","qc_it_year_expected_task","qc_it_year_expected_item","qc_it_year_result","qc_it_form_def","sys_user","sys_user_role"))baseline.put(table,number("select count(*) from "+table));
            String original=oldScores();var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            tx.executeWithoutResult(status->{try{flow(original);}catch(Exception e){throw new RuntimeException(e);}finally{status.setRollbackOnly();}});rolledBack=true;
            check("CY15 all own inventory verdict and result SQL rolls back preserving original counts and user tables",()->{
                for(var row:baseline.entrySet())if(number("select count(*) from "+row.getKey())!=row.getValue())return false;
                return original.equals(oldScores())&&number("select count(*) from qc_it_workflow_year where assessment_year=?",YEAR)==0;});
            System.out.println("SUMMARY "+results.size()+" component-year service checks passed; all SQL rolled back");
        } finally {
            for(var c:clocks)c.field().set(c.bean(),c.previous());
            Files.writeString(root.resolve(".local/component-year-results-20261205.json"),JSONObject.of("results",results,"rolledBack",rolledBack,"fixtureYear",YEAR,"ownTasks",ownTasks,"actualCatalogPolicies",true,"formSemanticsUnderTest",false,"browserOrConcurrency",false).toJSONString(JSONWriter.Feature.PrettyFormat));
            ThreadContext.unbindSubject();if(context!=null)context.close();
        }
    }
}
