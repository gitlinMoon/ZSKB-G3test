const fs=require('fs'),path=require('path'),assert=require('assert'),vm=require('vm');
const directory='.local/package-template-render',checks=[];
function check(name,run){run();checks.push({check:name,passed:true});console.log('PASS '+name);}
for(const file of fs.readdirSync(directory).filter(name=>name.endsWith('.html'))){
 const html=fs.readFileSync(path.join(directory,file),'utf8'),scripts=[...html.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script\s*>/gi)].filter(m=>!(/\bsrc\s*=/.test(m[1])));
 check(file+' all actual rendered inline scripts parse',()=>{for(const [,attributes,script]of scripts)new vm.Script(script,{filename:file});});
 check(file+' serialized model cannot execute hostile values',()=>{const source=scripts.find(m=>/window\.(?:annualPackageData|packageData)\s*=/.test(m[2]));assert(source);const sandbox={window:{}};vm.runInNewContext(source[2],sandbox,{timeout:1000});assert.equal(sandbox.window.packageInjected,undefined);const model=sandbox.window.annualPackageData||sandbox.window.packageData;assert(model.members.length);assert(model.assigneeName.includes('<script>window.packageInjected=1</script>'));assert(model.members.every(member=>JSON.parse(member.formJson).validationProfile==='V3'));});
}
fs.writeFileSync('.local/package-rendered-results-20261205.json',JSON.stringify({checks,databaseWrites:false,browserExecutionClaimed:false},null,2));
console.log('SUMMARY '+checks.length+' rendered-script parse and serialization checks passed; no DB/browser');
