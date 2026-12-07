const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict');
const source=fs.readFileSync('report-it/src/main/resources/static/qc/js/sample-review.js','utf8');
const checks=[];function check(name,run){run();checks.push({check:name,passed:true});console.log('PASS '+name);}

// This adapter models the actual jQuery subset used by the production material renderer.
// children() intentionally returns an element-only collection, as real jQuery does.
function harness(overrides={}){
 const roots=new Map(),all=[],state={requests:[],warnings:[],errors:[],reloads:0};
 class Element{
  constructor(tag){this.tag=tag;this.nodes=[];this.attrs={};this.props={};this.content='';this.value='';all.push(this);}
  addClass(value){this.attrs.class=value;return this;}
  text(value){if(!arguments.length)return this.content;this.content=String(value);this.nodes=[];return this;}
  attr(values){Object.assign(this.attrs,values);return this;}
  append(child){if(typeof child==='string'){assert([' ','<br>'].includes(child),'dynamic HTML append');this.nodes.push(child==='<br>'?new Element('br'):child);}else this.nodes.push(child);return this;}
  appendTo(target){$(target).append(this);return this;}
  children(){return this.nodes.filter(n=>n instanceof Element);}
  prop(name,value){if(arguments.length===1)return this.props[name];this.props[name]=value;return this;}
  val(value){if(arguments.length){this.value=String(value);return this;}return this.value;}
  hide(){this.hidden=true;return this;}show(){this.hidden=false;return this;}
 }
 function $(selector){if(selector instanceof Element)return selector;if(/^<[a-z]+>$/i.test(String(selector)))return new Element(selector.slice(1,-1));if(!roots.has(selector))roots.set(selector,new Element('selector:'+selector));return roots.get(selector);}
 $.ajax=request=>state.requests.push(request);$.modal={msgWarning:text=>state.warnings.push(text),msgError:text=>state.errors.push(text)};
 const schema={adapterProfile:'RB_REPORTS',fields:[{key:'reports',label:'报告逐件清单',type:'table',columns:['报告类型','所属期末','证明材料']},{key:'report_files',label:'内部扁平附件索引',type:'file',serverDerived:true},{key:'expected_reports',label:'内部系统分母',type:'number',serverDerived:true}]};
 const data={formJson:JSON.stringify(schema),valuesJson:JSON.stringify({reports:[['WEEKLY','2026-03-01','42,43'],['MONTHLY','2026-03-31','44']],report_files:[42,43,44],expected_reports:16}),ruleJson:'{"version":2}',initialDetailJson:'{}',canDecide:false,annual:false,attachments:[{attId:42,fieldKey:'report_files',fileName:'第一周周报.xlsx',url:'/qc/review/task/501/freeze/401/att/42'},{attId:43,fieldKey:'report_files',fileName:'周报证明.pdf',url:'/qc/review/task/501/freeze/401/att/43'},{attId:44,fieldKey:'report_files',fileName:'三月月报.docx',url:'/qc/review/task/501/freeze/401/att/44'}],history:[],verdicts:[],reviewTask:{reviewTaskId:501,status:'PENDING'},...overrides};
 const window={sampleReviewData:data,location:{reload:()=>state.reloads++}},sandbox={window,$,ctx:'/context/',JSON,Number,String,Array,RegExp};vm.runInNewContext(source,sandbox,{filename:'actual-sample-review.js'});
 const text=node=>node.content+node.nodes.map(n=>typeof n==='string'?n:text(n)).join('');
 const rowCells=all.filter(n=>n.tag==='tbody').flatMap(n=>n.children()).map(n=>n.children());
 return {all,roots,state,window,text,rowCells,links:all.filter(n=>n.tag==='a'),data,schema};
}
function reports(rows,attachments=[]){return {valuesJson:JSON.stringify({reports:rows}),attachments};}
try{
 check('the actual production review script parses and rendering performs no writes',()=>{new vm.Script(source);const h=harness();assert.equal(h.state.requests.length,0);});
 check('weekly and monthly report type values render as concise Chinese names',()=>{const h=harness();assert.equal(h.rowCells[0][0].content,'周报');assert.equal(h.rowCells[1][0].content,'月报');});
 check('CSV attachment ids resolve to actual authorized names and exact assigned-review links',()=>{const h=harness();assert.deepEqual(h.links.map(n=>n.content),['第一周周报.xlsx','周报证明.pdf','三月月报.docx']);assert.equal(h.links[0].attrs.href,'/context/qc/review/task/501/freeze/401/att/42');assert(h.links.every(n=>n.attrs.target==='_blank'&&n.attrs.rel==='noopener noreferrer'));});
 check('internal comma-separated ids are absent from the visible report proof cells',()=>{const h=harness();assert(!h.text(h.rowCells[0][2]).includes('42,43'));assert(h.text(h.rowCells[0][2]).includes('第一周周报.xlsx'));});
 check('multiple attachments remain in one report row rather than fabricating more report records',()=>{const h=harness();assert.equal(h.rowCells.length,2);assert.equal(h.rowCells[0][2].children().length,2);assert.equal(h.rowCells[1][2].children().length,1);});
 check('server-derived denominator and flattened attachment fields are hidden without duplicate links',()=>{const h=harness();const text=h.text(h.roots.get('#sampleMaterial'));assert(!text.includes('内部系统分母'));assert(!text.includes('内部扁平附件索引'));assert.equal(h.links.length,3);});
 check('an unknown or unauthorized attachment id receives no fabricated link',()=>{const h=harness(reports([['WEEKLY','2026-03-01','999,888']]));assert.equal(h.links.length,0);assert.equal(h.rowCells[0][2].content,'未提交证明附件');});
 check('an attachment belonging to another field cannot authorize a report proof link',()=>{const h=harness(reports([['WEEKLY','2026-03-01','42']],[{attId:42,fieldKey:'major',fileName:'其他用途证明.pdf',url:'/qc/review/task/501/freeze/401/att/42'}]));assert.equal(h.links.length,0);assert.equal(h.rowCells[0][2].content,'未提交证明附件');});
 check('mixed valid and unknown ids expose only the attachment actually present in the authorized response',()=>{const h=harness(reports([['MONTHLY','2026-03-31','999,42']],[{attId:42,fieldKey:'report_files',fileName:'真实月报.pdf',url:'/qc/review/task/501/freeze/401/att/42'}]));assert.equal(h.links.length,1);assert.equal(h.links[0].content,'真实月报.pdf');assert(!h.text(h.rowCells[0][2]).includes('999'));});
 check('empty report proof displays a clear label without creating an empty anchor',()=>{const h=harness(reports([['MONTHLY','2026-03-31','']]));assert.equal(h.links.length,0);assert.equal(h.rowCells[0][2].content,'未提交证明附件');});
 check('hostile filenames and period strings remain literal text without executable elements',()=>{const hostile='<img src=x onerror=bad()><script>bad()</script>';const h=harness(reports([['WEEKLY',hostile,'42']],[{attId:42,fieldKey:'report_files',fileName:hostile,url:'/qc/review/task/501/freeze/401/att/42'}]));assert.equal(h.links[0].content,hostile);assert.equal(h.rowCells[0][1].content,hostile);assert(!h.all.some(n=>n.tag==='script'||n.tag==='img'||'onerror'in n.attrs));assert.equal(h.window.bad,undefined);});
 check('read-only review material cannot submit a decision when called directly',()=>{const h=harness();h.window.sampleDecide('通过');h.window.sampleDecide('扣分');assert.equal(h.state.requests.length,0);});
 check('ordinary non-RB table rendering keeps its original text behavior',()=>{const schema={fields:[{key:'reports',label:'普通表格',type:'table',columns:['类型','日期','值']}]};const h=harness({...reports([['WEEKLY','2026-03-01','42,43']]),formJson:JSON.stringify(schema)});assert.equal(h.rowCells[0][0].content,'WEEKLY');assert.equal(h.rowCells[0][2].content,'42,43');assert.equal(h.links.length,0);});
}finally{fs.writeFileSync('.local/rb-review-ui-results-20261207.json',JSON.stringify({checks,databaseWrites:false,browserAcceptance:false,productionScript:'sample-review.js'},null,2));}
console.log('SUMMARY '+checks.length+' actual RB review material UI checks passed; no DB/browser');
