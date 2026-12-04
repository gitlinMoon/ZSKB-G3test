const fs=require('fs'),vm=require('vm'),assert=require('assert');
const path='.local/fill-template-render/';let scripts=0;
for(const scenario of ['editable','readonly','review','correction','v2editable','v2frozen']) {
  const html=fs.readFileSync(path+scenario+'.html','utf8');
  for(const match of html.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script>/gi)) {
    if(/\bsrc\s*=|type\s*=\s*["']text\/html/i.test(match[1]))continue;
    new vm.Script(match[2],{filename:scenario+'-inline-'+(++scripts)});
  }
}
const html=fs.readFileSync('report-it/src/main/resources/templates/qc/task/fill.html','utf8');
const initializer=html.split(/\r?\n/).find(line=>line.includes('if (!rows.length)'));
assert(initializer,'table default initializer missing');
for(const [columns,existing,expected] of [[['项目','说明'],[],[['','']]],[undefined,[],[[]]],[['项目'],[['已有值']],[['已有值']]]]) {
  const context={rows:existing,f:{columns}};vm.createContext(context);vm.runInContext(initializer,context);
  assert.equal(JSON.stringify(context.rows),JSON.stringify(expected));
}
const results={rendered_page_modes:6,inline_scripts_parsed:scripts,table_default_cases:3,database_writes:0};
fs.writeFileSync(path+'javascript-results.json',JSON.stringify(results,null,2));
console.log('PASS '+scripts+' rendered inline scripts; 3 table default cases');
