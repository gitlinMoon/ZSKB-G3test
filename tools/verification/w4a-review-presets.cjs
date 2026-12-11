'use strict';
// Regression oracle: approved 2026 values, independently of the snapshot being tested.
const assert = require('node:assert/strict');
const resources = '../../report-it/src/main/resources';
const {items} = require(`${resources}/qc/catalog/2026/items.json`);
const presets = require(`${resources}/static/qc/js/sample-review.js`);
const caps = {
    NBDB: {coverage:2}, MMSQ: {ordinary:3, privileged:0.75},
    YL: {report_elements:3, plan_revision:0.5, signin_notification:0.5},
    PZBG: {ledger:1, sample_links:2}, CXBG: {annual_list:1, direct_production:1, sample_links:3},
    YSXM: {project_progress:2, budget_execution:2}, PPL: {table7:1, table8:2},
    FLFJ: {review:2, adjustment:1}, LXRQD: {update:0.5, publicity:0.5}, YJYA: {plan:2, assessment:1}
};
const checks = {
    NBDB: {missing_coverage:['coverage',0.25]},
    MMSQ: {false_chk_len:['ordinary',0.5], false_chk_p_len:['privileged',0.25]},
    YL: {false_performed:['report_elements',3], ...Object.fromEntries(['scene','people','problems','improvements'].map(k => [`false_has_${k}`,['report_elements',0.75]])), false_plan_revised:['plan_revision',0.5], false_signin_notice_complete:['signin_notification',0.5]},
    PZBG: {missing_ledger:['ledger',1]}, CXBG: {missing_list:['annual_list',1], missing_samples:['sample_links',3]},
    YSXM: {false_has_progress:['project_progress',1], false_has_budget_execution:['budget_execution',1]},
    PPL: {missing_register:['table7',1], missing_quarter_reports:['table8',0.5]},
    FLFJ: {false_reviewed:['review',2], false_updated:['adjustment',1]},
    LXRQD: {false_updated:['update',0.5], false_publicized:['publicity',0.5], missing_lxr_shot:['publicity',0.5]},
    YJYA: {false_has_plan:['plan',2], false_evaluated:['assessment',1]}
};
for (const [code, expected] of Object.entries(caps)) {
    const item = items.find(i => i.code === code);
    const rule = item.variants.find(v => v.key === 'DEFAULT').initialRule;
    const api = presets(rule);
    for (const [component, value] of Object.entries(expected)) {
        assert.equal(rule.scorePolicy.components.find(c => c.id === component).cap, value);
        assert.equal(api.componentCap(component, -1), value, `${code}.${component}`);
        assert.equal(api.componentCapCents(component, -1), Math.round(value * 100));
    }
    for (const [id, [component, value]] of Object.entries(checks[code])) {
        const check = rule.checks.find(c => c.componentId === component && c.id === id);
        assert.equal(check.per ?? check.points, value);
        assert.equal(api.checkUnitPoints(component, id, -1), value, `${code}.${id}`);
    }
    if (code === 'YSXM') {
        assert.equal(api.cappedCheck('project_progress','false_has_progress',1,2),1);
        assert.equal(api.cappedCheck('budget_execution','false_has_budget_execution',1,2),1);
    }
    if (['PZBG','CXBG'].includes(code)) {
        const sampleChecks = rule.checks.filter(c => c.componentId === 'sample_links');
        assert.deepEqual(sampleChecks.map(c => c.id), code === 'CXBG' ? ['missing_samples'] : []);
        const text = item.manualRules.join('；');
        const per = Number(text.match(/每缺(?:备份\/回退\/测试\/验证1项|1环节)([\d.]+)/)[1]);
        assert.equal(api.manualLinks[code], per);
        assert.equal(per, code === 'PZBG' ? 0.4 : 0.5);
    }
}
const synthetic = presets({checks:[{componentId:'report_elements',id:'false_has_scene',points:0.4}],scorePolicy:{components:[{id:'report_elements',cap:0.3}]}});
assert.equal(synthetic.cappedCheck('report_elements','false_has_scene',3),0.3);
assert.equal(synthetic.checkUnitPoints('wrong','false_has_scene',0.75),0.75);
assert.equal(presets({}).componentCapCents('coverage',200),200);
console.log('PASS: 10 items; machine checks, component caps, manual units and fallback behavior.');
