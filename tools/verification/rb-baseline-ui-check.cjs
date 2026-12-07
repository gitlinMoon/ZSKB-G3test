const fs=require('node:fs'),assert=require('node:assert/strict');
const html=fs.readFileSync('.local/rb-template-render/baseline-retired.html','utf8');
assert(html.includes('系统按季度周数'));assert(html.includes('不再要求负责人填写基数'));assert(!html.includes('id="rb-save"'));assert(!html.includes('$.ajax'));assert(!html.includes('name="expectedReports"'));
fs.writeFileSync('.local/rb-baseline-retirement-results-20261207.json',JSON.stringify({checks:5,readOnly:true,databaseWrites:false},null,2));console.log('SUMMARY 5 actual retired RB baseline checks passed; no write controls');
