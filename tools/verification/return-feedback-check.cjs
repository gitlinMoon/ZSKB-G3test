const fs=require('fs'),vm=require('vm'),assert=require('assert');
const review=fs.readFileSync('report-it/src/main/resources/static/qc/js/review-actions.js','utf8');
const message=fs.readFileSync('report-it/src/main/resources/templates/qc/task/message.html','utf8');
const score=fs.readFileSync('report-it/src/main/resources/templates/qc/score/score.html','utf8');
function block(source,start){let from=source.indexOf(start);assert(from>=0);let brace=source.indexOf('{',from),depth=0;for(let i=brace;i<source.length;i++){if(source[i]==='{')depth++;if(source[i]==='}'&&!--depth)return source.slice(from,i+1);}throw Error(start);}
let passed=0;
function test(name,run){run();passed++;console.log('PASS '+name);}
function fixture(values={}){
    let requests=[],closed=[],warnings=[],success=[],refreshed=0,dialog;
    let fields={returnReason:'内容缺失',correctionRequirement:'补充完整记录',deductAmount:'0.25',deductReason:'不完整',...values};
    let form={find:selector=>({val:()=>fields[selector.match(/name=(\w+)/)[1]]})};
    let $=selector=>({html:()=>'<fixture>'});
    $.ajax=options=>requests.push(options);$.modal={msgWarning:m=>warnings.push(m),msgError:m=>warnings.push(m),msgSuccess:m=>success.push(m)};$.table={refresh:()=>refreshed++};$.operate={successTabCallback:r=>{success.push(r.msg);refreshed++;}};
    let c={$: $,prefix:'/qc/review',layer:{open:options=>dialog=options,close:id=>closed.push(id)},window:null,Number,isFinite};c.window=c;
    vm.createContext(c);vm.runInContext(fs.readFileSync('report-it/src/main/resources/static/qc/js/review-feedback.js','utf8'),c);vm.runInContext(block(review,'function doReturn'),c);
    c.doReturn(17);dialog.yes(2,{find:()=>form});return {c,requests,closed,warnings,success,refreshes:()=>refreshed};
}
test('blank reason and requirement block request',()=>{for(let field of ['returnReason','correctionRequirement']){let f=fixture({[field]:' '});assert.equal(f.requests.length,0);assert.equal(f.closed.length,0);}});
test('invalid and negative amounts block request',()=>{for(let value of ['','-1','NaN','Infinity'])assert.equal(fixture({deductAmount:value}).requests.length,0);});
test('positive deduction requires reason',()=>assert.equal(fixture({deductReason:' '}).requests.length,0));
test('quarter-point payload retains decimal text and both instructions',()=>{let f=fixture(),body=JSON.parse(f.requests[0].data);assert.equal(body.subId,17);assert.equal(body.deductAmount,'0.25');assert.equal(body.returnForCorrection,true);assert.equal(body.conclusion,'扣分');assert.equal(body.correctionRequirement,'补充完整记录');});
test('zero-deduction return remains possible',()=>{let f=fixture({deductAmount:'0',deductReason:''});assert.equal(JSON.parse(f.requests[0].data).conclusion,'通过');});
test('business failure preserves dialog without refreshing',()=>{let f=fixture();f.requests[0].success({code:500,msg:'已截止 <test>'});assert.equal(f.closed.length,0);assert.equal(f.refreshes(),0);assert(f.warnings[0].includes('&lt;test&gt;'));});
test('transport failure preserves dialog without success',()=>{let f=fixture();f.requests[0].error({status:0});assert.equal(f.closed.length,0);assert.equal(f.success.length,0);});
test('successful return closes dialog and refreshes queue',()=>{let f=fixture();f.requests[0].success({code:0});assert.deepEqual(f.closed,[2]);assert.equal(f.refreshes(),1);assert.equal(f.success.length,1);});
test('failed mark-read never opens a material tab',()=>{
    let requests=[],tabs=[],$={ajax:r=>requests.push(r),table:{refresh(){}},modal:{openTab:(...args)=>tabs.push(args),msgError(){},msgWarning(){}}};
    let c={$: $,prefix:'/qc/message',ctx:'/',window:null};c.window=c;vm.createContext(c);
    vm.runInContext(fs.readFileSync('report-it/src/main/resources/static/qc/js/review-feedback.js','utf8'),c);
    vm.runInContext(block(message,'function readMessage'),c);vm.runInContext(block(message,'function openTask'),c);
    c.openTask(1,20,true);requests[0].success({code:500,msg:'无权访问'});assert.equal(tabs.length,0);
    c.openTask(1,20,true);requests[1].success({code:0});assert.equal(tabs[0][1],'/qc/task/fill/20');
});
test('score formatter preserves zero and two decimal amounts',()=>{let c={Number};vm.createContext(c);vm.runInContext(block(score,'function scoreNumber'),c);assert.equal(c.scoreNumber(0),'0.00');assert.equal(c.scoreNumber(0.25),'0.25');assert.equal(c.scoreNumber(null),'-');});
test('score detail escapes stored reasons and item names',()=>{
    let request,opened;let $={ajax:r=>request=r,each:(rows,f)=>rows.forEach((r,i)=>f(i,r))};
    let c={$: $,prefix:'/qc/score',currentYear:()=>2026,layer:{open:r=>opened=r},Number};vm.createContext(c);
    for(let fn of ['scoreNumber','scoreEscape','showDetail'])vm.runInContext(block(score,'function '+fn),c);
    c.showDetail(1,'CA011');request.success({rows:[{item_code:'<script>x</script>',item_name:'<img onerror=x>',full_score:3,final_score:0,deduct_json:JSON.stringify([{period:'2026',reason:'<script>alert(1)</script>',points:0.25}])}]});
    assert(!opened.content.includes('<script>'));assert(!opened.content.includes('<img'));assert(opened.content.includes('&lt;script&gt;'));assert(opened.content.includes('0.00'));assert(opened.content.includes('0.25'));
});

function correctionFixture(fields={},canReturn=true){
    let requests=[],closed=[],done=[],warnings=[],dialog;
    let values={correctionReason:'判分检查发现偏差',deductAmount:'0.25',deductReason:'质量问题',returnForCorrection:false,returnReason:'',correctionRequirement:'',...fields};
    let form={find:selector=>({val:()=>values[selector.match(/name=(\w+)/)[1]],is:()=>values.returnForCorrection})};
    let $=()=>({html:()=>'<fixture>'});$.ajax=r=>requests.push(r);$.modal={msgWarning:m=>warnings.push(m),msgError:m=>warnings.push(m)};$.operate={successTabCallback:r=>done.push(r)};
    let c={$: $,prefix:'/qc/review',reviewRevision:7,correctionRequestKey:'fixture-correction-0001',correctionCanReturn:canReturn,layer:{open:r=>dialog=r,close:i=>closed.push(i)},window:null,Number,isFinite};c.window=c;vm.createContext(c);
    vm.runInContext(fs.readFileSync('report-it/src/main/resources/static/qc/js/review-feedback.js','utf8'),c);vm.runInContext(block(review,'function doCorrect'),c);
    c.doCorrect(20);let submit=()=>dialog.yes(4,{find:()=>form});return {requests,closed,done,warnings,submit};
}
test('correction requires reason and intentional amount',()=>{for(let fields of [{correctionReason:' '},{deductAmount:''},{deductAmount:'-1'},{deductAmount:'NaN'},{deductReason:' '}]){let f=correctionFixture(fields);f.submit();assert.equal(f.requests.length,0);}});
test('correction carries revision request identity and replacement amount',()=>{let f=correctionFixture();f.submit();let body=JSON.parse(f.requests[0].data);assert.equal(body.rowRevision,7);assert.equal(body.requestKey,'fixture-correction-0001');assert.equal(body.deductAmount,'0.25');assert.equal(body.correctionReason,'判分检查发现偏差');assert.equal(f.requests[0].url,'/qc/review/correct');});
test('correction pending click is blocked and failed retry keeps identity',()=>{let f=correctionFixture();f.submit();f.submit();assert.equal(f.requests.length,1);f.requests[0].error({status:0});f.requests[0].complete();f.submit();assert.equal(f.requests.length,2);assert.equal(f.requests[0].data,f.requests[1].data);assert.equal(f.closed.length,0);});
test('past-deadline correction never sends return even if checkbox forged in DOM',()=>{let f=correctionFixture({returnForCorrection:true},false);f.submit();assert.equal(JSON.parse(f.requests[0].data).returnForCorrection,false);});
test('correction with return requires instructions',()=>{let f=correctionFixture({returnForCorrection:true});f.submit();assert.equal(f.requests.length,0);});
test('correction server failure preserves input and success uses standard source refresh',()=>{let f=correctionFixture();f.submit();f.requests[0].success({code:500,msg:'状态已变化'});assert.equal(f.closed.length,0);assert.equal(f.done.length,0);f.requests[0].success({code:0});assert.deepEqual(f.closed,[4]);assert.equal(f.done.length,1);});
fs.writeFileSync('.local/return-feedback-results-20261202.json',JSON.stringify({passed,scope:'Actual review/message/score template functions, DOM/network mocked'},null,2));
console.log('SUMMARY '+passed+' passed');
