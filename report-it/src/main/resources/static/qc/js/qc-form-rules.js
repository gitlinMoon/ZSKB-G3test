/* Shared field visibility and required markers for QC forms. */
(function (root) {
    'use strict';
    var ylKeys = ['scene','date','attend','plan','report','photos','signin','notice','plan_revised','plan_revision'];
    function conditionalField(key, has, yes) {
        if (has('reviewed')) {
            if (key === 'flfj_rec' || key === 'updated') return yes('reviewed');
            if (key === 'directory_version') return yes('reviewed') && yes('updated');
        }
        if (has('publicized')) {
            if (key === 'lxr_list') return yes('updated');
            if (key === 'lxr_shot') return yes('publicized');
        }
        if (key === 'nbdb_report' || key === 'coverage_count') return yes('conducted');
        if (key === 'yjya_plan' || key === 'evaluated') return yes('has_plan');
        if (key === 'yjya_eval') return yes('has_plan') && yes('evaluated');
        return null;
    }
    function conditionalVisible(code, key, has, yes) {
        if (code === 'YL' && ylKeys.includes(key)) return yes('performed') && (key !== 'plan_revision' || yes('plan_revised'));
        return conditionalField(key, has, yes);
    }
    var ledgerRequiredKeys = {
        dwtg_ledger: function (get) { return Number(get('dwtg_out')) > 0 || Number(get('dwtg_auth')) > 0; },
        qxqd_ledger: function (get) { return Number(get('qxqd_cnt')) > 0; },
        pldc_ledger: function (get) { return Number(get('pldc_cnt')) > 0; },
        lzd_hr: function (get) { return get('hr_linkage') !== false; }
    };
    root.QcFormRules = {YL_CONDITIONAL_KEYS: ylKeys, conditionalField: conditionalField, conditionalVisible: conditionalVisible, ledgerRequiredKeys: ledgerRequiredKeys};
})(window);
