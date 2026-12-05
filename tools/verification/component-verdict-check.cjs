const fs=require('fs'),vm=require('vm'),assert=require('assert');
const folder='report-it/src/main/resources/static/qc/js/';
const sources=Object.fromEntries(['component-verdict','sample-review','annual-review'].map(name=>[name,fs.readFileSync(folder+name+'.js','utf8')]));
const results=[];
function check(name,action){action();results.push({check:name,passed:true});console.log('PASS '+name);}
// Runs the actual production scripts through a text-node/jQuery adapter; no browser layout is claimed.
function harness(data){
 const roots=new Map(),all=[],state={ajax:[],warnings:[],errors:[]};
 class Element{
  constructor(tag){this.tag=tag;this.children=[];this.attrs={};this.props={};this.events={};this.value='';this.content='';this.hidden=false;all.push(this);}
  addClass(value){this.attrs.class=value;return this;}
  text(value){if(!arguments.length)return this.content;this.content=String(value);return this;}
  attr(value){Object.assign(this.attrs,value);return this;}
  append(...values){for(const value of values){if(typeof value==='string')assert([' ','<br>'].includes(value),'raw dynamic HTML appended');this.children.push(value);}return this;}
  appendTo(target){$(target).append(this);return this;}
  val(value){if(!arguments.length)return this.value;this.value=String(value);return this;}
  prop(key,value){this.props[key]=value;return this;}
  on(event,handler){this.events[event]=handler;return this;}
  hide(){this.hidden=true;return this;}show(){this.hidden=false;return this;}
 }
 function $(value){if(value instanceof Element)return value;if(/^<[a-z]+>$/i.test(value))return new Element(value.slice(1,-1));if(!roots.has(value))roots.set(value,new Element('root:'+value));return roots.get(value);}
 $.modal={msgWarning:text=>state.warnings.push(text),msgError:text=>state.errors.push(text)};
 $.ajax=options=>state.ajax.push(options);$.table={refresh(){}};
 const window={sampleReviewData:data,parent:{$},location:{reload(){}}};
 const sandbox={window,$,ctx:'/',console,JSON,Number,String,Array,RegExp};vm.createContext(sandbox);
 vm.runInContext(sources['component-verdict'],sandbox,{filename:'component-verdict.js'});
 return {window,sandbox,$,all,roots,state,run(name){vm.runInContext(sources[name],sandbox,{filename:name+'.js'});}};
}
const policy={policyId:'fixture.components',revision:1,itemCap:2,components:[{id:'alpha',label:'第一分项',cap:1,aggregation:'SUM'},{id:'beta',label:'第二分项',cap:2,aggregation:'SUM'}]};
const rule={version:3,scorePolicy:policy};
function detail(a=0.5,b=0.75){return {version:3,scorePolicy:policy,facts:[{componentId:'alpha',ruleId:'initial.a',factCode:'initial.a',points:a,reason:'第一分项已确定事实'},{componentId:'beta',ruleId:'initial.b',factCode:'initial.b',points:b,reason:'第二分项已确定事实'}],componentTotals:[{componentId:'alpha',deductAmount:a},{componentId:'beta',deductAmount:b}]};}
function ordinary(overrides={}){return Object.assign({annual:false,canDecide:true,formJson:'{"fields":[]}',valuesJson:'{}',ruleJson:JSON.stringify(rule),initialComponentDetailJson:JSON.stringify(detail()),initialDetailJson:JSON.stringify(detail()),effectiveComponentDetailJson:null,freeze:{initialDeduct:1.25},workflow:{fullScoreSnapshot:2},reviewTask:{reviewTaskId:501,rowRevision:2,status:'PENDING'},requestKey:'component-test-request',attachments:[],history:[],verdicts:[]},overrides);}
function editor(data=detail()){const h=harness();const instance=h.window.QcComponentVerdict.create('#components',rule,data,null,{editable:true});return {h,instance,inputs:h.all.filter(n=>n.tag==='input'),reasons:h.all.filter(n=>n.tag==='textarea')};}
module.exports={harness,policy,rule,detail,ordinary,editor,sources};
if(require.main===module){try{
 for(const [name,source]of Object.entries(sources))check(name+' actual production source parses',()=>new vm.Script(source,{filename:name+'.js'}));
 check('manual facts cover each component including zero and include strict rule identity',()=>{
  const {instance}=editor(detail(0,0)),result=instance.collect();assert.equal(result.totalDeduct,0);assert.equal(result.componentFacts.length,2);
  for(const fact of result.componentFacts){assert.equal(fact.points,0);assert.equal(fact.ruleId,'manual:'+fact.componentId);assert.equal(fact.factCode,fact.ruleId);assert(fact.reason.trim());}
 });
 check('component sums respect individual caps and then the item cap',()=>{
  const {instance,inputs}=editor();inputs[0].val('1.00');inputs[1].val('2.00');const result=instance.collect();assert.equal(result.totalDeduct,2);assert.deepEqual(result.componentFacts.map(x=>x.points),[1,2]);
 });
 check('integer cents avoid decimal addition drift',()=>{
  const {instance,inputs}=editor();inputs[0].val('0.10');inputs[1].val('0.20');assert.equal(instance.collect().totalDeduct,0.30);
 });
 check('invalid component totals reject over-budget negative and third-decimal amounts',()=>{
  const {instance,inputs}=editor();for(const value of ['1.01','-0.10','0.001']){inputs[0].val(value);assert.throws(()=>instance.collect());}
 });
 check('every final component requires its own reason including zero',()=>{
  const {instance,reasons}=editor(detail(0,0));reasons[1].val('  ');assert.throws(()=>instance.collect(),/裁定原因/);
 });
 check('readonly inherited details generate no editable inputs or new facts',()=>{
  const h=harness(),instance=h.window.QcComponentVerdict.create('#history',rule,detail(),detail(0.1,0.2),{editable:false});assert.equal(h.all.filter(n=>n.tag==='input'||n.tag==='textarea').length,0);assert.throws(()=>instance.collect(),/仅供查看/);
 });
 check('unsupported aggregation and mismatched component snapshots fail closed',()=>{
  const h=harness(),weighted=JSON.parse(JSON.stringify(rule));weighted.scorePolicy.components[0].aggregation='UNAPPROVED_AGGREGATION';
  assert.throws(()=>h.window.QcComponentVerdict.create('#bad',weighted,detail(),null,{editable:true}),/待确认/);
  assert.throws(()=>h.window.QcComponentVerdict.create('#missing',rule,null,null,{editable:true}),/不完整/);
 });
 check('same policy identity cannot hide different revision caps or omitted component facts',()=>{
  const h=harness();
  for(const change of [d=>d.scorePolicy.revision++,d=>d.scorePolicy.components[0].cap=0.9,d=>d.facts.splice(0,1),d=>d.componentTotals.push(d.componentTotals[0])]){
   const broken=JSON.parse(JSON.stringify(detail()));change(broken);assert.throws(()=>h.window.QcComponentVerdict.create('#broken',rule,broken,null,{editable:true}));
  }
 });
 check('normalized component order may differ without changing its policy',()=>{
  const h=harness(),reordered=JSON.parse(JSON.stringify(detail()));reordered.scorePolicy.components.reverse();
  const instance=h.window.QcComponentVerdict.create('#reordered',rule,reordered,null,{editable:true});assert.equal(instance.collect().totalDeduct,1.25);
 });
 check('component labels and reasons remain literal text nodes',()=>{
  const h=harness(),hostile=JSON.parse(JSON.stringify(rule)),raw=detail();hostile.scorePolicy.components[0].label='<img src=x onerror=alert(1)>';raw.scorePolicy=hostile.scorePolicy;raw.facts[0].reason='<script>bad()</script>';
  h.window.QcComponentVerdict.create('#safe',hostile,raw,raw,{editable:false});assert(h.all.some(n=>n.content.includes('<img')));assert(h.all.some(n=>n.content.includes('<script>')));assert(!h.all.some(n=>n.tag==='script'||n.tag==='img'||n.attrs.onerror));
 });
 check('ordinary V3 pass preserves initial verdict without manufacturing zero facts',()=>{
  const h=harness(ordinary());h.run('sample-review');h.window.sampleDecide('通过');assert.equal(h.state.ajax.length,1);const body=JSON.parse(h.state.ajax[0].data);assert.equal(body.conclusion,'通过');assert.strictEqual(body.deductAmount,null);assert(!('componentFacts'in body));
 });
 check('ordinary V3 deduction uses component total rather than editable legacy item total',()=>{
  const h=harness(ordinary());h.run('sample-review');h.$('#totalDeduct').val('0');h.window.sampleDecide('扣分');const body=JSON.parse(h.state.ajax[0].data);assert.equal(body.deductAmount,1.25);assert.equal(body.componentFacts.length,2);assert(h.$('#legacyTotalGroup').hidden);assert.equal(h.$('#totalDeduct').props.readOnly,true);
 });
 check('lowering initial component result requires a correction reason before posting',()=>{
  const h=harness(ordinary());h.run('sample-review');for(const input of h.all.filter(n=>n.tag==='input'))input.val('0');h.window.sampleDecide('扣分');assert.equal(h.state.ajax.length,0);assert(h.state.warnings.some(x=>x.includes('更正原因')));h.$('#correctionReason').val('纠正原初判误判');h.window.sampleDecide('扣分');assert.equal(JSON.parse(h.state.ajax[0].data).deductAmount,0);
 });
 check('ordinary V3 incomplete initial facts cannot be silently replaced by an empty final verdict',()=>{
  const h=harness(ordinary({initialComponentDetailJson:'{}'}));h.run('sample-review');h.window.sampleDecide('通过');assert.equal(h.state.ajax.length,0);assert(h.state.warnings.length);
 });
 check('missing component script blocks V3 posting without falling back to old editable total',()=>{
  const h=harness(ordinary());delete h.window.QcComponentVerdict;h.run('sample-review');h.$('#totalDeduct').val('0');h.window.sampleDecide('扣分');
  assert.equal(h.state.ajax.length,0);assert(h.state.warnings.some(x=>x.includes('未加载')));
 });
 check('ordinary completed correction posts to the real route with its exact task and revision',()=>{
  const data=ordinary();data.reviewTask.status='COMPLETED';const h=harness(data);h.run('sample-review');h.$('#correctionReason').val('纠正本轮原判断');
  h.window.sampleDecide('扣分');assert.equal(h.state.ajax[0].url,'/qc/review/decide');const body=JSON.parse(h.state.ajax[0].data);
  assert.equal(body.reviewTaskId,501);assert.equal(body.rowRevision,2);assert.equal(body.requestKey,data.requestKey);assert.equal(body.correctionReason,'纠正本轮原判断');
 });
 check('ordinary network failure keeps component inputs and permits an intentional retry',()=>{
  const h=harness(ordinary());h.run('sample-review');h.window.sampleDecide('扣分');const request=h.state.ajax[0];request.error();request.complete();
  assert(h.state.errors.length);assert.equal(h.all.filter(n=>n.tag==='input')[0].val(),'0.50');h.window.sampleDecide('扣分');assert.equal(h.state.ajax.length,2);
  assert.equal(h.state.ajax[0].data,h.state.ajax[1].data);
 });
 check('V2 original total deduction contract stays usable',()=>{
  const h=harness(ordinary({ruleJson:'{"version":2}',initialDetailJson:'{"entries":[]}',initialComponentDetailJson:null}));h.run('sample-review');h.$('#totalDeduct').val('1.50');h.$('#deductReason').val('按旧版总扣分裁定');h.window.sampleDecide('扣分');const body=JSON.parse(h.state.ajax[0].data);assert.equal(body.deductAmount,'1.50');assert(!('componentFacts'in body));
 });
 function annualData(){return ordinary({annual:true,annualPhase:'FINAL',recordRuleJson:JSON.stringify(rule),annualRecords:[
  {recordId:701,subId:801,canReview:false,inherited:true,awaitingSourceReview:true,formSnapshotJson:'{"fields":[]}',valuesJson:'{}',initialDeduct:0.25,effectiveDeduct:0.25,initialComponentDetailJson:JSON.stringify(detail(0.1,0.15)),effectiveComponentDetailJson:null},
  {recordId:702,subId:802,canReview:true,inherited:false,formSnapshotJson:'{"fields":[]}',valuesJson:'{}',initialDeduct:1.25,effectiveDeduct:1.25,initialComponentDetailJson:JSON.stringify(detail()),effectiveComponentDetailJson:null}
 ]});}
 check('annual inherited pending record never creates editable facts or appears in new decisions',()=>{
  const h=harness(annualData());h.run('annual-review');assert.equal(h.all.filter(n=>n.tag==='input').length,2);h.window.decideAnnualRecords();const body=JSON.parse(h.state.ajax[0].data);assert.equal(body.records.length,1);assert.equal(body.records[0].recordId,702);assert.equal(body.records[0].conclusion,'通过');assert(!('componentFacts'in body.records[0]));
 });
 check('annual new record explicitly adjusts component facts even when total equals initial',()=>{
  const h=harness(annualData());h.run('annual-review');const select=h.all.find(n=>n.tag==='select');select.val('扣分');select.events.change();h.window.decideAnnualRecords();const row=JSON.parse(h.state.ajax[0].data).records[0];assert.equal(row.recordId,702);assert.equal(row.conclusion,'扣分');assert.equal(row.totalDeduct,1.25);assert.equal(row.componentFacts.length,2);assert(!JSON.stringify(row).includes('701'));
 });
 check('annual completed review still requires an explicit correction reason',()=>{
  const data=annualData();data.reviewTask.status='COMPLETED';const h=harness(data);h.run('annual-review');h.window.decideAnnualRecords();assert.equal(h.state.ajax.length,0);assert(h.state.warnings.some(x=>x.includes('更正')));
 });
 check('annual lower component correction requires a reason and posts exact immutable record version',()=>{
  const h=harness(annualData());h.run('annual-review');const select=h.all.find(n=>n.tag==='select');select.val('扣分');select.events.change();
  h.all.filter(n=>n.tag==='input').forEach(n=>n.val('0'));h.window.decideAnnualRecords();assert.equal(h.state.ajax.length,0);
  h.$('#annualCorrectionReason').val('核验后调整原初判');h.window.decideAnnualRecords();assert.equal(h.state.ajax[0].url,'/qc/review/decideAnnual');
  const body=JSON.parse(h.state.ajax[0].data);assert.equal(body.records[0].recordId,702);assert.equal(body.records[0].subId,802);assert.equal(body.records[0].totalDeduct,0);
 });
 check('annual missing component script blocks save and never reuses legacy scalar inputs',()=>{
  const h=harness(annualData());delete h.window.QcComponentVerdict;h.run('annual-review');assert.equal(h.all.filter(n=>n.tag==='input').length,0);
  h.window.decideAnnualRecords();assert.equal(h.state.ajax.length,0);assert(h.state.warnings.some(x=>x.includes('未加载')));
 });
}finally{
 fs.writeFileSync('.local/component-verdict-results-20261204.json',JSON.stringify({checks:results,productionScripts:3,databaseWrites:false,browserLayoutClaimed:false},null,2));
}
console.log('SUMMARY '+results.length+' actual component UI script checks passed; no DB/browser');
}
