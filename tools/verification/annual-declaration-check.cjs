const fs=require('fs'),vm=require('vm'),assert=require('assert');
const source=fs.readFileSync('report-it/src/main/resources/static/qc/js/annual-material.js','utf8'),checks=[];
function check(name,action){action();checks.push({check:name,passed:true});console.log('PASS '+name);}
function harness(data){
 const roots=new Map(),all=[],state={ajax:[],warnings:[],errors:[],reloads:0};
 class Element{
  constructor(tag){this.tag=tag;this.attrs={};this.props={};this.events={};this.children=[];this.value='';this.content='';all.push(this);}
  addClass(value){this.attrs.class=value;return this;}
  text(value){if(!arguments.length)return this.content;this.content=String(value);return this;}
  attr(key,value){if(typeof key==='string'){if(arguments.length===1)return this.attrs[key];this.attrs[key]=value;}else Object.assign(this.attrs,key);return this;}
  prop(key,value){if(arguments.length===1)return this.props[key];this.props[key]=value;return this;}
  append(...values){for(const value of values){assert(typeof value!=='string'||value===' ','dynamic HTML not allowed');this.children.push(value);}return this;}
  appendTo(target){$(target).append(this);return this;}
  val(value){if(!arguments.length)return this.value;this.value=String(value);return this;}
  on(name,handler){this.events[name]=handler;return this;}
  empty(){this.children=[];return this;}
  hide(){return this;}show(){return this;}
 }
 function $(value){if(value instanceof Element)return value;if(/^<[a-z]+>$/i.test(value))return new Element(value.slice(1,-1));if(!roots.has(value))roots.set(value,new Element('root:'+value));return roots.get(value);}
 $.modal={msgWarning:t=>state.warnings.push(t),msgError:t=>state.errors.push(t)};$.ajax=options=>state.ajax.push(options);
 const window={annualMaterialData:data,location:{reload(){state.reloads++;}}},sandbox={window,$,ctx:'/',JSON,Number,String,Array,console};vm.createContext(sandbox);
 vm.runInContext(source,sandbox,{filename:'annual-material.js'});
 const button=all.find(n=>n.attrs.id==='annualDeclarationSave'),note=all.find(n=>n.tag==='textarea');
 return {all,state,window,roots,button,note,click(){assert(button);button.events.click();},checkbox(type){return all.find(n=>n.tag==='input'&&n.attrs.value===type);}};
}
function fixture(overrides={}){return Object.assign({task:{taskId:92,rowRevision:7,itemCode:'ZHLC'},canWrite:true,formJson:'{"fields":[]}',requestKey:'not-used-for-declaration',records:[],
 declaration:{types:['新增'],note:'本年没有新增账号',revision:2}},overrides);}
try{
 check('actual annual material source parses',()=>new vm.Script(source));
 check('loaded declaration restores selected type without silently selecting all types',()=>{
  const h=harness(fixture());assert(h.button);assert.strictEqual(h.checkbox('新增').prop('checked'),true);assert.strictEqual(h.checkbox('变更').prop('checked'),false);assert.strictEqual(h.checkbox('禁用').prop('checked'),false);assert.equal(h.note.val(),'本年没有新增账号');
 });
 check('declaration posts to its own endpoint with collection revision and no case payload',()=>{
  const data=fixture(),before=JSON.stringify(data.records),h=harness(data);h.checkbox('新增').prop('checked',false);h.checkbox('禁用').prop('checked',true);h.note.val('  本年无禁用  ');h.click();
  assert.equal(h.state.ajax.length,1);const request=h.state.ajax[0],body=JSON.parse(request.data);assert.equal(request.url,'/qc/annual/declaration');assert.deepEqual(body,{collectionTaskId:92,types:['禁用'],note:'本年无禁用',rowRevision:7});assert.equal(JSON.stringify(data.records),before);assert(!('valuesJson'in body));
 });
 check('explicit empty declaration can clear earlier exception without withdrawing material',()=>{
  const h=harness(fixture({declaration:{types:[],note:'',revision:0}}));assert(h.button);h.click();const body=JSON.parse(h.state.ajax[0].data);assert.deepEqual(body.types,[]);assert.equal(body.note,'');assert.equal(body.rowRevision,7);
 });
 check('missing declaration never defaults to an editable empty or all-absent assertion',()=>{
  const h=harness(fixture({declaration:null}));assert(!h.button);assert(!h.all.some(n=>n.tag==='input'));assert(h.all.some(n=>n.content.includes('尚未加载')));assert.equal(h.state.ajax.length,0);
 });
 check('malformed declaration rejects duplicate or unknown types and missing revision',()=>{
  for(const declaration of [{types:['新增','新增'],note:'',revision:1},{types:['其它'],note:'',revision:1},{types:[],note:''}])assert(!harness(fixture({declaration})).button);
 });
 check('closed collection keeps declaration readonly without creating submit controls',()=>{
  const h=harness(fixture({canWrite:false}));assert(!h.button);assert(!h.all.some(n=>n.tag==='input'||n.tag==='textarea'));assert(h.all.some(n=>n.content.includes('新增')));assert.equal(h.state.ajax.length,0);
 });
 check('frozen snapshot displays exact cutoff declaration instead of newer current declaration',()=>{
  const h=harness(fixture({canWrite:false,frozenSnapshot:true,declarationSnapshot:{types:['变更'],note:'截止快照',revision:1}}));assert(!h.button);assert(h.all.some(n=>n.content==='截止快照'));assert(!h.all.some(n=>n.content==='本年没有新增账号'));assert(h.all.some(n=>n.content.includes('变更')));
 });
 check('non-ZHLC collection never renders or saves the declaration even with supplied metadata',()=>{
  const h=harness(fixture({task:{taskId:92,rowRevision:7,itemCode:'PX'}}));assert(!h.button);assert(!h.all.some(n=>n.tag==='input'||n.tag==='textarea'));assert.equal(h.state.ajax.length,0);
 });
 check('declaration text is literal and cannot create executable markup',()=>{
  const attack='<script>throw 1</script><img src=x onerror=1>',h=harness(fixture({canWrite:false,declaration:{types:[],note:attack,revision:3}}));assert(h.all.some(n=>n.content===attack));assert(!h.all.some(n=>n.tag==='script'||n.tag==='img'||n.attrs.onerror));
 });
 check('duplicate save is suppressed while the first declaration request is pending',()=>{
  const h=harness(fixture());h.click();h.click();assert.equal(h.state.ajax.length,1);assert.equal(h.button.prop('disabled'),true);
 });
 check('network failure retains declaration choices and text for a deliberate same-revision retry',()=>{
  const h=harness(fixture());h.note.val('故障后保留此说明');h.click();const request=h.state.ajax[0];request.error();request.complete();assert(h.state.errors.length);assert.equal(h.note.val(),'故障后保留此说明');assert.strictEqual(h.checkbox('新增').prop('checked'),true);assert.equal(h.button.prop('disabled'),false);h.click();assert.equal(h.state.ajax.length,2);assert.equal(h.state.ajax[0].data,h.state.ajax[1].data);
 });
 check('successful declaration reloads authoritative revision and record list exactly once',()=>{
  const h=harness(fixture());h.click();h.state.ajax[0].success({code:0});h.state.ajax[0].complete();assert.equal(h.state.reloads,1);assert.equal(h.state.ajax.length,1);
 });
}finally{fs.writeFileSync('.local/annual-declaration-ui-results-20261205.json',JSON.stringify({checks,databaseWrites:false,browserLayoutClaimed:false},null,2));}
console.log('SUMMARY '+checks.length+' actual declaration UI checks passed; no DB/browser');
