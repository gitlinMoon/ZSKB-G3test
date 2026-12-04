const fs=require('fs'),path=require('path'),vm=require('vm'),assert=require('assert');
const folder='.local/annual-template-render';
const cases=['collection-writable','collection-operator','collection-frozen','review-stage','review-final','review-inherited','review-frozen','review-batch','score-unconfigured','score-pending','score-frozen'];
const checks=[];let inlineScripts=0;
function verify(name,action){action();checks.push({check:name,passed:true});console.log('PASS '+name);}
// Neutral chain records no DOM/layout behavior; only embedded data execution is checked here.
function noDom(){return {css(){return this;},text(){return this;},appendTo(){return this;},addClass(){return this;},append(){return this;}};}
for(const mode of cases){
    const html=fs.readFileSync(path.join(folder,mode+'.html'),'utf8');
    const scripts=[...html.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script\s*>/gi)].filter(match=>!(/\bsrc\s*=|type\s*=\s*["']text\/html/i.test(match[1]))).map(match=>match[2]);
    verify(mode+' actual inline scripts parse',()=>{assert(scripts.length>=2);for(const source of scripts)new vm.Script(source,{filename:mode+'-inline-'+(++inlineScripts)});});
    const dataScript=scripts.find(source=>/^\s*window\.(annualMaterialData|sampleReviewData|workflowYearData)\s*=/.test(source));
    verify(mode+' safely executes serialized data without injected script',()=>{
        assert(dataScript);const sandbox={window:{},$:noDom};vm.createContext(sandbox);vm.runInContext(dataScript,sandbox,{timeout:1000});
        const key=mode.startsWith('collection')?'annualMaterialData':mode.startsWith('review')?'sampleReviewData':'workflowYearData';
        assert(sandbox.window[key]);assert.deepStrictEqual(Object.keys(sandbox.window),[key]);assert.equal(sandbox.window.__annualInjection,undefined);
        if(mode.startsWith('collection')){
            const record=sandbox.window[key].records[0],values=JSON.parse(record.valuesJson);
            assert.strictEqual(values.answer,false);assert.strictEqual(values.count,0);assert(values.note.includes('</script>'));
            assert.strictEqual(record.locked,true);assert.strictEqual(record.canEdit,false);
        }
    });
}
for(const filename of ['annual-material.js','annual-review.js','sample-review.js']){
    verify(filename+' production script syntax parses',()=>new vm.Script(fs.readFileSync('report-it/src/main/resources/static/qc/js/'+filename,'utf8'),{filename}));
}
fs.writeFileSync(path.join(folder,'javascript-results.json'),JSON.stringify({checks,modes:cases.length,inlineScripts,externalProductionScripts:3,databaseWrites:false,browserLayoutClaimed:false},null,2));
console.log('SUMMARY '+checks.length+' annual JavaScript syntax/data checks passed; '+inlineScripts+' rendered inline scripts and 3 production scripts parsed');
