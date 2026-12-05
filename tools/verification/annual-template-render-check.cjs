const fs=require('fs'),path=require('path'),vm=require('vm'),assert=require('assert');
const folder='.local/annual-template-render';
const cases=JSON.parse(fs.readFileSync(path.join(folder,'results.json'),'utf8')).modes;
const checks=[];let inlineScripts=0;
function verify(name,action){action();checks.push({check:name,passed:true});console.log('PASS '+name);}
// Neutral chain records no DOM/layout behavior; only embedded data execution is checked here.
function noDom(){return {css(){return this;},text(){return this;},appendTo(){return this;},addClass(){return this;},append(){return this;}};}
for(const mode of cases){
    const html=fs.readFileSync(path.join(folder,mode+'.html'),'utf8');
    const scripts=[...html.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script\s*>/gi)].filter(match=>!(/\bsrc\s*=|type\s*=\s*["']text\/html/i.test(match[1]))).map(match=>match[2]);
    verify(mode+' actual inline scripts parse',()=>{assert(scripts.length>=2);for(const source of scripts)new vm.Script(source,{filename:mode+'-inline-'+(++inlineScripts)});});
    const fill=mode.startsWith('fill-v3-');
    const dataScript=scripts.find(source=>fill?source.includes('window._taskId ='): /^\s*window\.(annualMaterialData|sampleReviewData|workflowYearData)\s*=/.test(source));
    verify(mode+' safely executes serialized data without injected script',()=>{
        assert(dataScript);const sandbox={window:{},$:noDom};vm.createContext(sandbox);vm.runInContext(dataScript,sandbox,{timeout:1000});
        if(fill){
            assert.equal(sandbox.window._formJson.validationProfile,'V3');assert.equal(sandbox.window._taskId,92);assert.equal(sandbox.window._rowRevision,2);
            assert.equal(sandbox.window.__annualInjection,undefined);assert(sandbox.window._taskBatch.includes('</script>'));
            const schema=sandbox.window._formJson,values=sandbox.window._values;
            for(const field of schema.fields){if(field.type==='boolean')assert.strictEqual(values[field.key],false);if(field.type==='number')assert.strictEqual(values[field.key],0);}
            return;
        }
        const key=mode.startsWith('collection')?'annualMaterialData':mode.startsWith('review')?'sampleReviewData':'workflowYearData';
        assert(sandbox.window[key]);assert.deepStrictEqual(Object.keys(sandbox.window),[key]);assert.equal(sandbox.window.__annualInjection,undefined);
        if(mode.startsWith('collection')){
            const record=sandbox.window[key].records[0],values=JSON.parse(record.valuesJson);
            assert.strictEqual(values.answer,false);assert.strictEqual(values.count,0);assert(values.note.includes('</script>'));
            assert.strictEqual(record.locked,mode!=='collection-snapshot-pending');assert.strictEqual(record.canEdit,false);
        }
    });
}
for(const filename of ['annual-material.js','annual-review.js','sample-review.js','component-verdict.js']){
    verify(filename+' production script syntax parses',()=>new vm.Script(fs.readFileSync('report-it/src/main/resources/static/qc/js/'+filename,'utf8'),{filename}));
}
fs.writeFileSync(path.join(folder,'javascript-results.json'),JSON.stringify({checks,modes:cases.length,inlineScripts,externalProductionScripts:4,databaseWrites:false,browserLayoutClaimed:false},null,2));
console.log('SUMMARY '+checks.length+' annual/V3 JavaScript syntax/data checks passed; '+inlineScripts+' rendered inline scripts and 4 production scripts parsed');
