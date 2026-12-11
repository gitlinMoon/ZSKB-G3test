import java.nio.file.*;
import java.util.*;
import com.alibaba.fastjson2.*;
import com.ca.report.it.domain.QcTask;
import com.ca.report.it.util.*;
import com.ruoyi.common.exception.ServiceException;

public class FormProbe20261202 {
    static int passed;
    static JSONArray forms;
    static JSONObject form(String id){for(Object x:forms){var f=(JSONObject)x;if(id.equals(f.getString("id")))return JSON.parseObject(f.getString("json"));}throw new AssertionError(id);}
    static QcTask task(String code,String batch){var t=new QcTask();t.setItemCode(code);t.setBatch(batch);return t;}
    static JSONObject valid(JSONObject schema){var v=new JSONObject();for(Object x:schema.getJSONArray("fields")){var f=(JSONObject)x;String k=f.getString("key");switch(f.getString("type")){
        case "text":case "textarea":v.put(k,"样例内容");break;
        case "number":v.put(k,"0");break;
        case "boolean":v.put(k,false);break;
        case "date":v.put(k,"2026-03-01");break;
        case "select":v.put(k,f.getJSONArray("options").get(0));break;
        case "file":case "photo":v.put(k,JSONArray.of(1));break;
        case "table":var r=new JSONArray();for(Object col:f.getJSONArray("columns"))r.add("样例");v.put(k,JSONArray.of(r));break;
    }}return v;}
    static void ok(String name,Runnable r){r.run();passed++;System.out.println("PASS "+name);}
    static void reject(String name,JSONObject schema,JSONObject v,QcTask t){ok(name,()->{try{QcFormValidator.validate(schema,v,t);}catch(ServiceException e){return;}throw new AssertionError(name);});}
    public static void main(String[] args)throws Exception{
        forms=JSON.parseArray(Files.readString(Path.of(".local/forms-20261202.json")));
        List<String> coverage=new ArrayList<>();
        for(Object x:forms){var f=(JSONObject)x;var schema=JSON.parseObject(f.getString("json"));ok("22-form schema: "+f.getString("id"),()->QcFormValidator.validate(schema,valid(schema),task("fixture","季度")));coverage.add(f.getString("id"));}
        var s=form("F_MMSQ");var v=valid(s);v.put("chk_len","false");reject("boolean string cannot bypass scoring",s,v,task("MMSQ","年度"));
        s=form("F_SMCN");v=valid(s);v.put("should","not-a-number");reject("non-number rejected",s,v,task("SMCN","年度"));
        v=valid(s);v.put("should",-1);reject("negative count rejected",s,v,task("SMCN","年度"));
        v=valid(s);v.put("should",1.5);reject("fractional count rejected",s,v,task("SMCN","年度"));
        v=valid(s);v.put("should","2147483648");reject("count overflow rejected",s,v,task("SMCN","年度"));
        v=valid(s);v.put("list",JSONArray.of(1,1));reject("duplicate attachment IDs rejected",s,v,task("SMCN","年度"));
        v=valid(s);v.put("list",JSONArray.of("1"));reject("text attachment ID rejected",s,v,task("SMCN","年度"));
        v=valid(s);v.put("other_section",true);reject("other item fields rejected",s,v,task("SMCN","年度"));
        reject("null body rejected",s,null,task("SMCN","年度"));
        s=form("F_PX");v=valid(s);v.put("topic","  ");reject("whitespace required text rejected",s,v,task("PX","培训"));
        v=valid(s);v.put("date","2026-02-30");reject("impossible date rejected",s,v,task("PX","培训"));
        s=form("F_MM");v=valid(s);v.put("batch_type","invented");reject("unknown select option rejected",s,v,task("MM","普通批"));
        s=form("F_YSXM");v=valid(s);v.put("rows",JSONArray.of(JSONArray.of("one")));reject("table width mismatch rejected",s,v,task("YSXM","年初预算"));
        v=valid(s);v.put("rows",JSONArray.of(JSONArray.of(" ","","")));reject("blank table row rejected",s,v,task("YSXM","年初预算"));
        s=JSON.parseObject(QcFormUtils.filterForItem(form("F_P1").toJSONString(),5));v=valid(s);v.put("rqjs_major",true);v.remove("rqjs_train");
        final var roleSchema=s;final var roleValues=v;
        ok("missing major-change training reaches scoring instead of blocking submit",()->QcFormValidator.validate(roleSchema,roleValues,task("RQJS","季度")));
        v=valid(s);v.put("rqjs_major",true);v.put("rqjs_train",new JSONArray());final var emptyTraining=v;
        ok("empty major-change training reaches scoring",()->QcFormValidator.validate(roleSchema,emptyTraining,task("RQJS","季度")));
        v=valid(s);v.put("rqjs_major",true);v.put("rqjs_train",JSONArray.of("1"));reject("provided training evidence still validates attachment IDs",s,v,task("RQJS","季度"));
        s=JSON.parseObject(QcFormUtils.filterForItem(form("F_P4").toJSONString(),20));v=valid(s);v.put("pldc_cnt",1);v.remove("pldc_ledger");reject("nonzero export requires ledger",s,v,task("PLDC","季度"));
        v=valid(s);v.remove("pldc_ledger");final var zeroSchema=s;final var zeroValues=v;ok("zero declaration allows missing optional ledger",()->QcFormValidator.validate(zeroSchema,zeroValues,task("PLDC","季度")));
        s=JSON.parseObject(QcFormUtils.filterForItem(form("F_P4").toJSONString(),21));v=valid(s);v.remove("dwtg_audit");reject("annual audit task requires audit attachment",s,v,task("DWTG","年度审计"));
        s=form("F_SJXG");v=valid(s);v.remove("samples");reject("annual sample task requires samples",s,v,task("SJXG","年终样本"));
        s=form("F_QDB");v=valid(s);v.put("closed",1);reject("closed count cannot exceed total",s,v,task("QDB","半年"));
        final var pkg=form("F_P1");ok("unmatched package item fails closed",()->{try{QcFormUtils.filterForItem(pkg.toJSONString(),999);}catch(ServiceException e){return;}throw new AssertionError();});
        Files.writeString(Path.of(".local/form-probe-results-20261202.json"),JSON.toJSONString(Map.of("passed",passed,"schemas",coverage,"scope","validator and schemas only; no browser or score acceptance")));
        System.out.println("SUMMARY "+passed+" passed");
    }
}
