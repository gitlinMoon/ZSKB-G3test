const fs=require('fs'),vm=require('vm'),assert=require('assert');
const base='.local/sample-review-template-render/';
const scenarios=['queue','queueempty','pending','completed','completedzero','historical','yearfrozen'];
let parsed=0;const evidence=[];
function check(name, action) {action();evidence.push({check:name,passed:true});console.log('PASS '+name);}
function scripts(html) {
  return [...html.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script>/gi)]
    .filter(m=>!(/\bsrc\s*=|type\s*=\s*["']text\/html/i.test(m[1]))).map(m=>m[2]);
}
for(const scenario of scenarios) {
  const html=fs.readFileSync(base+scenario+'.html','utf8');
  for(const source of scripts(html))new vm.Script(source,{filename:scenario+'-inline-'+(++parsed)});
}
check('seven actual rendered pages have syntactically valid inline scripts',()=>assert(parsed>=14));
const renderer=fs.readFileSync('report-it/src/main/resources/static/qc/js/sample-review.js','utf8');
new vm.Script(renderer,{filename:'sample-review.js'});

// Minimal text-node/selector adapter. It records the actual production renderer calls,
// supports its jQuery subset, and rejects dynamic raw-HTML appends. No browser DOM/layout is claimed.
function harness(scenario) {
  const html=fs.readFileSync(base+scenario+'.html','utf8');const roots=new Map(),all=[];
  const state={ajax:[],warnings:[],errors:[],refresh:0,reload:0,table:null,tabs:[]};
  class Element {
    constructor(tag){this.tag=tag;this.children=[];this.attrs={};this.props={};this.content='';this.value='';all.push(this);}
    addClass(value){this.attrs.class=value;return this;}
    text(value){if(arguments.length===0)return this.content;this.content=String(value);return this;}
    attr(value){Object.assign(this.attrs,value);return this;}
    append(child){
      if(typeof child==='string') {
        assert([' ','<br>'].includes(child),'renderer appended dynamic raw HTML: '+child);
        this.children.push(child==='<br>'?new Element('br'):child);
      } else this.children.push(child);
      return this;
    }
    appendTo(target){$(target).append(this);return this;}
    val(value){if(arguments.length){this.value=String(value);return this;}return this.value;}
    prop(name,value){if(arguments.length===1)return this.props[name];this.props[name]=value;return this;}
  }
  function $(selector) {
    if(typeof selector==='function'){selector();return;}
    if(selector instanceof Element)return selector;
    if(typeof selector==='string'&&/^<[a-z]+>$/i.test(selector))return new Element(selector.slice(1,-1));
    if(!roots.has(selector))roots.set(selector,new Element('selector:'+selector));return roots.get(selector);
  }
  $.table={init:options=>state.table=options,refresh:()=>state.refresh++};
  $.modal={msgWarning:text=>state.warnings.push(text),msgError:text=>state.errors.push(text),openTab:(...args)=>state.tabs.push(args)};
  $.ajax=options=>{state.ajax.push(options);};
  const window={top:{},parent:{$},location:{reload:()=>state.reload++}};
  const sandbox={window,$,console,JSON,Number,String,Array,RegExp};vm.createContext(sandbox);
  scripts(html).forEach((source,index)=>vm.runInContext(source,sandbox,{filename:scenario+'-inline-'+index}));
  assert.equal(window.__sampleInjection,undefined,'untrusted serialized string executed as script');
  for(const id of ['totalDeduct','deductReason','correctionReason','reviewComment']) {
    const tag=[...html.matchAll(/<input\b[^>]*>/gi)].find(m=>m[0].includes('id="'+id+'"'));
    if(tag){const value=tag[0].match(/\bvalue="([^"]*)"/);if(value)$('#'+id).val(value[1]);}
  }
  if(!scenario.startsWith('queue'))vm.runInContext(renderer,sandbox,{filename:'sample-review.js'});
  function text(node){return node.content+node.children.map(c=>typeof c==='string'?c:text(c)).join('');}
  return {sandbox,window,$,roots,all,state,text,html};
}
try {
  const queue=harness('queue');
  check('queue escapes hostile row labels',()=>{
    const column=queue.state.table.columns.find(c=>c.field==='orgName');
    const output=column.formatter('<img src=x onerror=alert(1)>',{orgCode:'CA011'});
    assert(output.includes('&lt;img'));assert(!output.includes('<img'));assert(output.includes('&gt;'));
  });
  check('queue preserves zero effective deduction as a completed value',()=>{
    const column=queue.state.table.columns.find(c=>c.field==='effectiveDeduct');
    assert.equal(column.formatter(0),'0');assert.equal(column.formatter(null),'待复核');
  });
  check('queue material action uses assigned-review route',()=>{
    queue.sandbox.openReview(501);assert.equal(queue.state.tabs[0][1],'/qc/review/task/501');
    assert.equal(queue.state.table.url,'/qc/review/list');
  });
  const pending=harness('pending');
  check('renderer distinguishes explicit no, zero and empty values',()=>{
    const output=pending.text(pending.$('#sampleMaterial'));
    assert(output.includes('否'));assert(output.includes('申报数量0'));assert(output.includes('未填写示例未填写'));
  });
  check('hostile material remains literal text instead of generated executable nodes',()=>{
    assert(pending.all.some(n=>n.content.includes('</script><script>window.__sampleInjection=1')));
    assert(!pending.all.some(n=>n.tag==='script'||n.attrs.onerror));
    assert.equal(pending.window.__sampleInjection,undefined);
  });
  check('attachment previews and downloads retain assigned review/freeze context',()=>{
    const links=pending.all.filter(n=>n.tag==='a').map(n=>n.attrs.href);
    assert(links.includes('/qc/review/task/501/freeze/401/att/601'));
    assert(links.includes('/qc/review/task/501/freeze/401/att/601/preview'));
    assert(links.includes('/qc/review/task/501/history/301'));
    assert(!links.some(url=>url.startsWith('/qc/task/att/')));
    assert(pending.all.filter(n=>n.tag==='a').every(n=>n.attrs.rel==='noopener noreferrer'));
  });
  check('material table preserves submitted rows and plain text values',()=>{
    const cells=pending.all.filter(n=>n.tag==='td');assert.equal(cells.length,2);
    assert(cells[0].content.startsWith('系统甲</script>'));assert.equal(cells[1].content,'2026-12-01');
  });
  check('only positive initial deduction facts are shown',()=>{
    const facts=pending.text(pending.$('#initialFacts'));assert(facts.includes('扣 0.4 分'));assert(!facts.includes('未触发规则'));
  });
  check('invalid amount and missing adjustment reason do not send requests',()=>{
    for(const value of ['-1','3.01','1.234','']){
      pending.$('#totalDeduct').val(value);pending.window.sampleDecide('扣分');
    }
    pending.$('#totalDeduct').val('0');pending.window.sampleDecide('扣分');
    assert.equal(pending.state.ajax.length,0);assert.equal(pending.state.warnings.length,5);
  });
  check('lowering initial deduction requires correction reason',()=>{
    pending.$('#deductReason').val('核实无需扣分');pending.window.sampleDecide('扣分');
    assert.equal(pending.state.ajax.length,0);assert(pending.state.warnings.at(-1).includes('更正原因'));
  });
  check('zero final deduction is retained with audit fields and one in-flight request',()=>{
    pending.$('#correctionReason').val('原初判字段经核实有误');pending.$('#reviewComment').val('核验备注');
    pending.window.sampleDecide('扣分');pending.window.sampleDecide('扣分');
    assert.equal(pending.state.ajax.length,1);const request=pending.state.ajax[0];const body=JSON.parse(request.data);
    assert.equal(request.url,'/qc/review/decide');assert.equal(body.deductAmount,'0');assert.equal(body.reviewTaskId,501);
    assert.equal(body.rowRevision,0);assert.equal(body.correctionReason,'原初判字段经核实有误');
    assert.equal(body.requestKey,'sample-template-request-20261204');assert(!('returnForCorrection' in body));
    assert.equal(pending.$('.sample-decision').prop('disabled'),true);
  });
  check('failed save preserves inputs and re-enables decision actions',()=>{
    const request=pending.state.ajax[0];request.success({code:500,msg:'保留当前输入重试'});request.complete();
    assert.equal(pending.state.reload,0);assert.equal(pending.$('#totalDeduct').val(),'0');
    assert.equal(pending.$('#correctionReason').val(),'原初判字段经核实有误');
    assert.equal(pending.$('.sample-decision').prop('disabled'),false);assert.equal(pending.state.errors.at(-1),'保留当前输入重试');
  });
  const pass=harness('pending');pass.window.sampleDecide('通过');
  check('pass keeps server initial result and refreshes queue after success',()=>{
    assert.equal(pass.state.ajax.length,1);const request=pass.state.ajax[0];const body=JSON.parse(request.data);
    assert.equal(body.conclusion,'通过');assert.equal(body.deductAmount,null);request.success({code:0});request.complete();
    assert.equal(pass.state.refresh,1);assert.equal(pass.state.reload,1);
  });
  for(const scenario of ['completed','completedzero']) {
    const page=harness(scenario);
    check(scenario+' correction requires explicit reason before sending',()=>{
      page.window.sampleDecide('通过');assert.equal(page.state.ajax.length,0);assert(page.state.warnings.at(-1).includes('更正原因'));
      page.$('#correctionReason').val('主动纠正既有裁定');page.window.sampleDecide('通过');assert.equal(page.state.ajax.length,1);
    });
    if(scenario==='completedzero')check('completed zero survives rendered input and verdict history',()=>{
      assert.equal(Number(page.$('#totalDeduct').val()),0);assert(page.text(page.$('#sampleVerdicts')).includes('本轮总扣分 0'));
    });
  }
  for(const scenario of ['historical','yearfrozen']) {
    const page=harness(scenario);
    check(scenario+' remains read-only even when decision function is called directly',()=>{
      page.window.sampleDecide('通过');page.window.sampleDecide('扣分');assert.equal(page.state.ajax.length,0);
      assert.equal(page.window.sampleReviewData.canDecide,false);
    });
  }
  fs.writeFileSync(base+'javascript-results.json',JSON.stringify({page_modes:7,inline_scripts_parsed:parsed,
    checks:evidence,database_writes:0,browser_test:false,dom_adapter:'recorded jQuery text-node subset'},null,2));
  console.log('SUMMARY '+evidence.length+' renderer/interaction checks passed; '+parsed+' inline scripts parsed');
} catch(error) {
  fs.writeFileSync(base+'javascript-results.json',JSON.stringify({checks:evidence,error:String(error),database_writes:0,browser_test:false},null,2));
  throw error;
}
