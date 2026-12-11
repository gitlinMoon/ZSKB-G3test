/* Frozen material uses text nodes; every attachment URL carries its assigned review context. */
(function () {
    'use strict';
    // Machine checks are identified by rule ID: several checks can share a component
    // but charge different amounts (e.g. a missing drill vs. one missing report element).
    function reviewPresets(ruleObj) {
        var policy = ruleObj.scorePolicy || {};
        var components = Array.isArray(policy.components) ? policy.components : [];
        var checks = Array.isArray(ruleObj.checks) ? ruleObj.checks : [];
        function amount(value, fallback) {
            return (typeof value === 'number' || typeof value === 'string' && value.trim() !== '') &&
                Number.isFinite(Number(value)) && Number(value) >= 0 ? Number(value) : fallback;
        }
        function componentCap(id, fallback) {
            var component = components.find(function (c) { return c && c.id === id; });
            return amount(component && component.cap, fallback);
        }
        function componentCapCents(id, fallback) { return Math.round(100 * componentCap(id, fallback / 100)); }
        function checkUnitPoints(id, checkId, fallback) {
            var check = checks.find(function (c) { return c && c.componentId === id && c.id === checkId; });
            return amount(check && (check.per != null ? check.per : check.points), fallback);
        }
        function cappedCheck(id, checkId, fallback, capFallback) {
            return Math.min(componentCap(id, capFallback == null ? fallback : capFallback), checkUnitPoints(id, checkId, fallback));
        }
        function manualUnit(label, value) {
            if (!label || !Number.isFinite(value)) throw new Error('无效人工环节单位');
            return value;
        }
        // 2026 items.json → PZBG.manualRules: 抽3例，每缺备份/回退/测试/验证1项0.4，样本分项2封顶。
        // CXBG.manualRules: 3例样本申请/测试/双签/备份回退/上线/验证每缺1环节0.5，样本分项最多3。
        var manualLinks = {PZBG: manualUnit('样本环节', 0.4), CXBG: manualUnit('变更样本环节', 0.5)};
        return {componentCap: componentCap, componentCapCents: componentCapCents, checkUnitPoints: checkUnitPoints,
            cappedCheck: cappedCheck, manualLinks: manualLinks};
    }
    if (typeof module !== 'undefined' && module.exports && typeof window === 'undefined') {
        module.exports = reviewPresets;
        return;
    }
    window.goPendingReviewList = function () {
        var target = ctx + 'qc/review?q=pending';
        var frame = window.frameElement;
        var currentId = frame && frame.getAttribute('data-id');
        if (currentId && frame.classList.contains('RuoYi_iframe') && window.QcNav && $.modal) {
            QcNav.open('复核抽验', target, true);
            $.modal.closeTab(currentId);
            return;
        }
        window.location.assign(target);
    };
    var data = window.sampleReviewData;
    if (!data) return;
    var schema = JSON.parse(data.formJson || '{}');
    var values = JSON.parse(data.valuesJson || '{}');
    var saving = false;
    var componentApi = window.QcComponentVerdict;
    var ruleObj = JSON.parse(data.ruleJson || '{}') || {};
    var presets = reviewPresets(ruleObj), cap = presets.componentCap, unit = presets.checkUnitPoints;
    var componentMode = !data.annual && ruleObj.version === 3;
    var coveragePer = unit('coverage', 'missing_coverage', 0.25), coverageCents = Math.round(coveragePer * 100);
    var coverageCap = presets.componentCapCents('coverage', 200);
    var ylElement = unit('report_elements', 'false_has_scene', 0.75);
    var table8Per = unit('table8', 'missing_quarter_reports', 0.5);
    // These are manual review units, not the machine penalty for a missing sample set.
    var manualLink = presets.manualLinks[data.task.itemCode];
    var componentEditor = null, componentError = '';
    var coverages = [];
    var nbdb = data.canDecide && data.task.formId === 'F_V3_2026_NBDB2' && values.conducted === true;
    function nbdbCoverageValue(item) {
        return item.yes.prop('checked') ? 'yes' : item.no.prop('checked') ? 'no' : '';
    }
    function nbdbCoverageCents() {
        var sum = 0;
        coverages.forEach(function (item) { if (nbdbCoverageValue(item) === 'no') sum += coverageCents; });
        return Math.min(sum, coverageCap);
    }
    function mountNbdbCoverage() {
        if (!nbdb) return;
        var slot = $('#componentDecision .component-verdict-item[data-component-id="coverage"] .component-custom-slot');
        if (!slot.length) slot = $('#nbdbCoverage');
        slot.empty();
        coverages = [];
        $('<p>').addClass('sample-note').css({margin:'4px 0 8px'}).text('逐项核验制度 5.10.1 九项要求是否覆盖（每缺 1 项扣 ' + coveragePer.toFixed(2) + ' 分，分项上限 ' + (coverageCap / 100).toFixed(2) + ' 分）：').appendTo(slot);
        var grid = $('<div>').addClass('qc-nbdb-grid').appendTo(slot);
        var summary = $('<div>').addClass('qc-nbdb-summary').appendTo(slot);
        var prior = JSON.parse(data.effectiveComponentDetailJson || '{}').facts || [];
        function refreshSummary() {
            var missing = [];
            coverages.forEach(function (item, idx) {
                var isNo = nbdbCoverageValue(item) === 'no';
                item.card.toggleClass('is-missing', isNo);
                if (isNo) missing.push(idx + 1);
            });
            var covered = 9 - missing.length;
            var rawCents = missing.length * coverageCents;
            var cappedCents = Math.min(rawCents, coverageCap);
            var detailText;
            if (!missing.length) {
                detailText = '已覆盖 9 项，未覆盖 0 项（0 × ' + coveragePer.toFixed(2) + ' = 0.00 分）';
            } else if (rawCents > coverageCap) {
                detailText = '已覆盖 ' + covered + ' 项，未覆盖 ' + missing.length + ' 项（第 ' + missing.join('、') + ' 项）；'
                    + missing.length + ' × ' + coveragePer.toFixed(2) + ' = ' + (rawCents / 100).toFixed(2) + ' 分，按分项上限封顶 ' + (coverageCap / 100).toFixed(2) + ' 分';
            } else {
                detailText = '已覆盖 ' + covered + ' 项，未覆盖 ' + missing.length + ' 项（第 ' + missing.join('、') + ' 项）；每缺 1 项扣 ' + coveragePer.toFixed(2) + ' 分：'
                    + missing.length + ' × ' + coveragePer.toFixed(2) + ' = ' + (cappedCents / 100).toFixed(2) + ' 分';
            }
            summary.empty()
                .append($('<strong>').text('本分项当前扣分：' + (cappedCents / 100).toFixed(2) + ' 分'))
                .append(document.createTextNode('　｜　计算细节：' + detailText));
            if (componentEditor && componentEditor.refresh) componentEditor.refresh();
        }
        for (var i = 1; i <= 9; i++) {
            var id = 'coverage:' + i;
            var selected = prior.find(function (fact) { return fact.factCode === id; });
            var initVal = selected ? (Number(selected.points) === 0 ? 'yes' : 'no') : 'yes';
            var card = $('<div>').addClass('qc-nbdb-item').appendTo(grid);
            $('<span>').addClass('qc-nbdb-name').text('制度5.10.1 第' + i + '项').appendTo(card);
            var opts = $('<div>').addClass('qc-nbdb-opts').appendTo(card);
            var yesRadio = $('<input>').attr({type:'radio', name:'qc-nbdb-cov-' + i, 'aria-label':'制度5.10.1第' + i + '项是否覆盖：是'}).prop('checked', initVal === 'yes');
            var noRadio = $('<input>').attr({type:'radio', name:'qc-nbdb-cov-' + i, 'aria-label':'制度5.10.1第' + i + '项是否覆盖：否'}).prop('checked', initVal === 'no');
            yesRadio.on('change', refreshSummary);
            noRadio.on('change', refreshSummary);
            $('<label>').addClass('qc-quick-chip').append(yesRadio, document.createTextNode('是')).appendTo(opts);
            $('<label>').addClass('qc-quick-chip').append(noRadio, document.createTextNode('否')).appendTo(opts);
            coverages.push({card: card, yes: yesRadio, no: noRadio});
        }
        refreshSummary();
    }
    function display(value) {
        if (value === true) return '是';
        if (value === false) return '否';
        if (value == null || value === '') return '未填写';
        return typeof value === 'object' ? JSON.stringify(value) : String(value);
    }
    function link(url, label) {
        return $('<a>').attr({href: ctx.replace(/\/$/, '') + url, target: '_blank', rel: 'noopener noreferrer'}).text(label);
    }
    (schema.fields || []).forEach(function (field) {
        if (field.serverDerived === true && !(data.task.itemCode === 'MMSQ' && !Array.isArray(values.system_policies))) return;
        if (field.key === 'system_policies') return;
        var block = $('<div>').addClass('sample-field');
        $('<strong>').text(field.label || field.key).appendTo(block);
        var value = values[field.key];
        var notes = {QDB: {report:'工单明细见汇总报告。抽查5张工单，闭环要素每缺一项扣0.4分，绕过统一入口每实际例扣0.5分。'},
            QXQD:{qxqd_ledger:'对照台账人工核验是否超过15个工作日，以及拒绝时是否说明理由。'},
            ZCMX:{zcmx_rec:'从4例中抽1例核对账实准确性。'}};
        var note = (notes[data.task.itemCode] || {})[field.key];
        if (note) $('<p>').addClass('sample-note').text(note).appendTo(block);
        if (field.type === 'file' || field.type === 'photo') {
            var files = (data.attachments || []).filter(function (a) { return a.fieldKey === field.key; });
            if (!files.length) $('<p>').text('未提交附件').appendTo(block);
            files.forEach(function (a) {
                var box = $('<div>').addClass('sample-proof');
                if (a.previewUrl && /\.(png|jpg|jpeg|gif|bmp)$/i.test(a.fileName || '')) {
                    link(a.previewUrl, '').append($('<img>').attr({src: ctx.replace(/\/$/, '') + a.previewUrl, alt: a.fileName})).appendTo(box);
                    box.append('<br>');
                }
                link(a.url, a.fileName || '附件').appendTo(box);
                if (a.previewUrl) box.append(' ').append(link(a.previewUrl, '预览'));
                box.appendTo(block);
            });
        } else if (field.type === 'table') {
            var table = $('<table>'), head = $('<tr>');
            (field.columns || []).forEach(function (name) { $('<th>').text(name).appendTo(head); });
            $('<thead>').append(head).appendTo(table);
            var body = $('<tbody>');
            (Array.isArray(value) ? value : []).forEach(function (row) {
                var tr = $('<tr>');
                (field.columns || []).forEach(function (name, index) {
                    var td = $('<td>');
                    var pplReport = data.task.itemCode === 'PPL' && field.key === 'rows' && index === 5;
                    if (pplReport || (schema.adapterProfile === 'RB_REPORTS' && field.key === 'reports' && index === 2)) {
                        var ids = String(row[index] || '').split(',');
                        ids.forEach(function (id) {
                            var file = (data.attachments || []).find(function (a) {return Number(a.attId) === Number(id) && a.fieldKey === (pplReport ? 'sheet' : 'report_files');});
                            if (file) {
                                td.append(link(file.url,file.fileName || '报告附件')).append(' ');
                                if (file.previewUrl) td.append(link(file.previewUrl, '预览')).append(' ');
                            }
                        });
                        if(!td.children().length)td.text('未提交证明附件');
                    } else td.text(schema.adapterProfile === 'RB_REPORTS' && index === 0 ? (row[index] === 'WEEKLY' ? '周报' : row[index] === 'MONTHLY' ? '月报' : display(row[index])) : display(row[index]));
                    td.appendTo(tr);
                });
                tr.appendTo(body);
            });
            table.append(body); $('<div>').addClass('sample-table').append(table).appendTo(block);
            if (!Array.isArray(value) || !value.length) $('<p>').text('未填写记录').appendTo(block);
        } else {
            $('<p>').addClass('sample-value').text(display(value)).appendTo(block);
        }
        $('#sampleMaterial').append(block);
    });
    var policyGroups = [
        ['普通账号密码策略', ['chk_len','chk_case','chk_first','chk_valid','chk_lock','chk_idle','chk_log'], ['长度≥8位','大小写+数字','首登强制改密','有效期90天','3次失败锁定','15分钟空闲登出','失败日志'], 'ordinary', unit('ordinary', 'false_chk_len', 0.5), cap('ordinary', 3)],
        ['特权账号密码策略', ['chk_p_len','chk_p_valid','chk_p_hist'], ['特权≥12位','特权有效期60天','特权历史6个'], 'privileged', unit('privileged', 'false_chk_p_len', 0.25), cap('privileged', 0.75)]
    ];
    var systemCards = [];
    if (data.task.itemCode === 'MMSQ' && Array.isArray(values.system_policies)) {
        values.system_policies.forEach(function (system) {
            var card = $('<div>').addClass('qc-sys-review-card').appendTo('#sampleMaterial');
            $('<h4>').css({margin:'0 0 8px',fontSize:'15px',fontWeight:'700',color:'#17354a'}).text(system.name).appendTo(card);
            (system.shots || []).forEach(function (id) {
                var file = (data.attachments || []).find(function (a) { return Number(a.attId) === Number(id) && a.fieldKey === 'shots'; });
                if (!file) return;
                var box = $('<div>').addClass('sample-proof').appendTo(card);
                if (file.previewUrl) link(file.previewUrl, '').append($('<img>').attr({src:ctx.replace(/\/$/, '') + file.previewUrl, alt:file.fileName})).appendTo(box);
                box.append(link(file.url, file.fileName || '策略截图'));
                if (file.previewUrl) box.append(' ').append(link(file.previewUrl, '预览'));
            });
            var summary = policyGroups.map(function (group) {
                return group[0] + '自报达标 ' + group[1].filter(function (key) { return system[key] === true; }).length + '/' + group[1].length;
            });
            $('<p>').addClass('sample-note').css({margin:'6px 0 4px'}).text(summary.join(' · ')).appendTo(card);
            systemCards.push({system:system, card:card, checks:{}});
        });
    }
    var details = JSON.parse(data.initialDetailJson || '{}');
    (!componentMode ? (details.entries || details.facts || []) : []).forEach(function (entry) {
        if (Number(entry.points) > 0) $('<p>').text((entry.reason || '初判规则') + '：扣 ' + entry.points + ' 分').appendTo('#initialFacts');
    });
    var savedEffective = data.effectiveComponentDetailJson ? JSON.parse(data.effectiveComponentDetailJson) : null;
    function savedReasonText(componentId) {
        if (!savedEffective || !Array.isArray(savedEffective.facts)) return '';
        return savedEffective.facts.filter(function (f) { return f.componentId === componentId && f.reason; })
            .map(function (f) { return String(f.reason); }).join('；');
    }
    function savedDeductAmount(componentId) {
        if (!savedEffective || !Array.isArray(savedEffective.componentTotals)) return null;
        var row = savedEffective.componentTotals.find(function (c) { return c.componentId === componentId; });
        return row ? Number(row.deductAmount) : null;
    }
    function checklistRow(parent, title, labels, defaults, update) {
        var row = $('<div>').addClass('qc-quick-row').appendTo(parent);
        $('<span>').addClass('qc-quick-label').text(title).appendTo(row);
        var opts = $('<div>').addClass('qc-quick-opts').appendTo(row);
        return labels.map(function (label, index) {
            var box = $('<input>').attr('type','checkbox').prop('checked', defaults[index]);
            box.on('change', update);
            $('<label>').addClass('qc-quick-chip').append(box, document.createTextNode(label)).appendTo(opts);
            return box;
        });
    }
    function renderSystemReview() {
        function update() {
            policyGroups.forEach(function (group) {
                var missing = new Set(), reasons = [];
                systemCards.forEach(function (entry) {
                    var bad = [];
                    group[1].forEach(function (key, i) {
                        if (!entry.checks[key].prop('checked')) { missing.add(key); bad.push(group[2][i]); }
                    });
                    if (bad.length) reasons.push(entry.system.name + '未达标：' + bad.join('、'));
                });
                componentEditor.setComponent(group[3], Math.min(group[5], missing.size * group[4]), reasons.join('；').slice(0,1000));
            });
        }
        var savedByGroup = {};
        policyGroups.forEach(function (group) {
            var txt = savedReasonText(group[3]);
            var map = {};
            txt.split('；').forEach(function (part) {
                var idx = part.indexOf('未达标：');
                if (idx > 0) map[part.slice(0, idx).trim()] = part.slice(idx + 4).split('、');
            });
            savedByGroup[group[3]] = map;
        });
        systemCards.forEach(function (entry) {
            $('<div>').addClass('qc-sys-review-banner').text('复核员逐系统核验（勾选结果实时同步至下方“本轮裁定”扣分）').appendTo(entry.card);
            policyGroups.forEach(function (group) {
                var det = $('<details>').addClass('qc-sys-review-details').appendTo(entry.card);
                var summary = $('<summary>').appendTo(det);
                var grid = $('<div>').addClass('qc-sys-review-grid').appendTo(det);
                var savedBad = savedEffective ? (savedByGroup[group[3]][entry.system.name] || []) : null;
                function refresh() {
                    var count = group[1].filter(function (key) { return entry.checks[key].prop('checked'); }).length;
                    summary.text(group[0] + '核验（属实 ' + count + '/' + group[1].length + '）');
                }
                group[1].forEach(function (key, i) {
                    var initChecked = savedEffective ? (savedBad.indexOf(group[2][i]) === -1) : (entry.system[key] === true);
                    var box = $('<input>').attr('type','checkbox').prop('checked', initChecked);
                    box.on('change', function () { refresh(); update(); });
                    $('<label>').addClass('qc-quick-chip').append(box, document.createTextNode(group[2][i])).appendTo(grid);
                    entry.checks[key] = box;
                });
                refresh();
            });
        });
        $('<div>').addClass('qc-verdict-panel').css({padding:'8px 12px'}).html('<strong>逐系统 7+3 核验已启用：</strong><span class="sample-note">请在上方各系统卡片中展开核验栏勾选，扣分与理由将自动回写至下方分项。</span>').insertBefore('#componentDecision');
    }
    function renderQuickDecisions() {
        var rules = {
            YL: [
                ['plan_revision', '是否认定按演练结果修订预案', presets.cappedCheck('plan_revision', 'false_plan_revised', 0.5), '经复核未认定按演练结果修订预案'],
                ['signin_notification', '是否认定签到与通知完整', presets.cappedCheck('signin_notification', 'false_signin_notice_complete', 0.5), '经复核未认定签到与通知完整']
            ],
            PZBG: [['ledger', '配置变更台账是否齐全', presets.cappedCheck('ledger', 'missing_ledger', 1), '配置变更台账缺失或不齐全']],
            CXBG: [
                ['annual_list', '年度变更登记清单是否齐全', presets.cappedCheck('annual_list', 'missing_list', 1), '年度变更登记清单缺失或不齐全'],
                ['direct_production', '是否存在未经审批直连生产情况', cap('direct_production', 1), '存在未经审批直连生产情况', '无（0分）', '存在（扣' + cap('direct_production', 1) + '分）']
            ],
            YSXM: [
                ['project_progress', '是否包含项目进展情况', presets.cappedCheck('project_progress', 'false_has_progress', 1, 2), '经复核本轮缺项目进展情况'],
                ['budget_execution', '是否包含预算执行情况', presets.cappedCheck('budget_execution', 'false_has_budget_execution', 1, 2), '经复核本轮缺预算执行情况']
            ],
            PPL: [['table7', '是否认定表7批处理登记清单合格', cap('table7', 1), '表7清单未交或内容不足认定未交']],
            FLFJ: [
                ['review', '是否认定为已开展年度复审', cap('review', 2), '经复核未认定开展年度分类分级复审'],
                ['adjustment', '是否认定按最新制度调整目录', cap('adjustment', 1), '经复核未认定按最新制度调整分类分级目录']
            ],
            LXRQD: [
                ['update', '是否认定清单及时更新', cap('update', 0.5), '经复核未认定应急联系人清单及时更新'],
                ['publicity', '是否认定完成全员公示', cap('publicity', 0.5), '经复核未认定完成应急联系人全员公示']
            ],
            YJYA: [
                ['plan', '是否认定具备有效机构应急预案', cap('plan', 2), '经复核未认定具备有效机构应急预案'],
                ['assessment', '是否认定已完成预案年度评估修订', cap('assessment', 1), '经复核未认定完成预案年度评估修订']
            ]
        }[data.task.itemCode];
        if (!rules) return;
        var detail = JSON.parse(data.effectiveComponentDetailJson || data.initialComponentDetailJson || data.initialDetailJson || '{}');
        var panel = $('<div>').addClass('qc-verdict-panel').insertBefore('#componentDecision');
        var head = $('<div>').addClass('qc-quick-head').appendTo(panel);
        $('<strong>').text('评分标准快捷裁定').appendTo(head);
        $('<small>').addClass('sample-note').text('选择后自动回写下方分项扣分与理由，仍可微调').appendTo(head);
        function hasComponent(id) { return (detail.componentTotals || []).some(function (c) { return c.componentId === id; }); }
        if (data.task.itemCode === 'YL' && hasComponent('report_elements')) {
            var names = ['场景','参与人员','问题','改进措施'];
            var savedYlReason = savedReasonText('report_elements');
            var savedYlDeduct = savedDeductAmount('report_elements');
            var initConducted = savedEffective
                ? !(savedYlReason.indexOf('未认定实际开展') >= 0 || savedYlReason.indexOf('未开展年度应急') >= 0 || (savedYlDeduct >= unit('report_elements', 'false_performed', 3) && savedYlReason.indexOf('演练报告缺少：') < 0))
                : (values.performed === true);
            var initElemChecked = names.map(function (name, i) {
                var key = ['has_scene','has_people','has_problems','has_improvements'][i];
                if (savedEffective) return savedYlReason.indexOf('演练报告缺少：') >= 0 ? (savedYlReason.indexOf(name) < 0) : initConducted;
                return values[key] !== false;
            });
            var perfRow = $('<div>').addClass('qc-quick-row').appendTo(panel);
            $('<span>').addClass('qc-quick-label').text('是否认定实际开展演练').appendTo(perfRow);
            var perfOpts = $('<div>').addClass('qc-quick-opts').appendTo(perfRow);
            var perfRadios = {};
            [true, false].forEach(function (yes) {
                var r = $('<input>').attr({type:'radio', name:'qc-quick-yl-performed'}).prop('checked', initConducted === yes);
                r.on('change', updateDrill);
                perfRadios[yes ? '1' : '0'] = r;
                $('<label>').addClass('qc-quick-chip').append(r, document.createTextNode(yes ? '是' : '否')).appendTo(perfOpts);
            });
            var boxes = checklistRow(panel, '演练报告四要素（每缺1项扣' + ylElement + '分）', names.map(function (name) { return '包含' + name; }), initElemChecked, updateDrill);
            function updateDrill() {
                var conducted = perfRadios['1'].prop('checked');
                boxes.forEach(function (box) { box.prop('disabled', !conducted); });
                var missing = names.filter(function (_, i) { return !boxes[i].prop('checked'); });
                componentEditor.setComponent('report_elements', Math.min(cap('report_elements', 3), conducted ? missing.length * ylElement : unit('report_elements', 'false_performed', 3)),
                    conducted ? (missing.length ? '演练报告缺少：' + missing.join('、') : '') : '经复核未认定实际开展演练');
            }
            boxes.forEach(function (box) { box.prop('disabled', !initConducted); });
        }
        if (data.task.itemCode === 'PZBG' && hasComponent('sample_links')) {
            var links = ['备份','回退','测试','验证'];
            var savedPzbg = savedReasonText('sample_links');
            var samples = [1,2,3].map(function (n) {
                var defaults = links.map(function (linkName) {
                    if (!savedEffective || !savedPzbg) return true;
                    var seg = savedPzbg.split('；').find(function (s) { return s.indexOf('例' + n + '缺') === 0; });
                    return !seg || seg.indexOf(linkName) < 0;
                });
                return checklistRow(panel, '样本例 ' + n + '（每缺1项扣' + manualLink + '分）', links, defaults, updateSamples);
            });
            function updateSamples() {
                var count = 0, reasons = [];
                samples.forEach(function (row,i) {
                    var missing = links.filter(function (_,j) { return !row[j].prop('checked'); });
                    count += missing.length;
                    if (missing.length) reasons.push('例' + (i+1) + '缺' + missing.join('、'));
                });
                componentEditor.setComponent('sample_links', Math.min(count * Math.round(manualLink * 100), presets.componentCapCents('sample_links', 200)) / 100, reasons.join('；'));
            }
        }
        if (data.task.itemCode === 'CXBG' && hasComponent('sample_links')) {
            var cxbgLinks = ['申请','测试','双签','备份回退','上线','验证'];
            var savedCxbg = savedReasonText('sample_links');
            var cxbgSamples = [1,2,3].map(function (n) {
                var defaults = cxbgLinks.map(function (linkName) {
                    if (!savedEffective || !savedCxbg) return true;
                    var seg = savedCxbg.split('；').find(function (s) { return s.indexOf('例' + n + '缺') === 0; });
                    return !seg || seg.indexOf(linkName) < 0;
                });
                return checklistRow(panel, '变更样本例 ' + n + '（每缺1环节扣' + manualLink + '分）', cxbgLinks, defaults, updateCxbgSamples);
            });
            function updateCxbgSamples() {
                var count = 0, reasons = [];
                cxbgSamples.forEach(function (row, i) {
                    var missing = cxbgLinks.filter(function (_, j) { return !row[j].prop('checked'); });
                    count += missing.length;
                    if (missing.length) reasons.push('例' + (i + 1) + '缺' + missing.join('、'));
                });
                componentEditor.setComponent('sample_links', Math.min(count * Math.round(manualLink * 100), presets.componentCapCents('sample_links', 300)) / 100, reasons.join('；'));
            }
        }
        if (data.task.itemCode === 'PPL' && !hasComponent('content') && hasComponent('table8')) {
            var quarters = ['第一季度','第二季度','第三季度','第四季度'];
            var reports = Array.isArray(values.rows) ? values.rows : [];
            var savedPpl = savedReasonText('table8');
            var initQuarters = quarters.map(function (q) {
                if (savedEffective && savedPpl.indexOf('缺失或不达标：') >= 0) return savedPpl.indexOf(q) < 0;
                if (savedEffective && savedDeductAmount('table8') === 0) return true;
                return reports.some(function (row) { return row[0] === q && !!row[5]; });
            });
            var quarterBoxes = checklistRow(panel, '表8季度执行报告（每缺1季扣' + table8Per + '分）', quarters.map(function (q) { return q + '达标'; }), initQuarters, function () {
                var missing = quarters.filter(function (_,i) { return !quarterBoxes[i].prop('checked'); });
                componentEditor.setComponent('table8', Math.min(cap('table8', 2), missing.length * table8Per), missing.length ? '缺失或不达标：' + missing.join('、') : '');
            });
        }
        rules.forEach(function (rule) {
            var current = (detail.componentTotals || []).find(function (item) { return item.componentId === rule[0]; });
            var row = $('<div>').addClass('qc-quick-row').appendTo(panel);
            $('<span>').addClass('qc-quick-label').text(rule[1]).appendTo(row);
            var opts = $('<div>').addClass('qc-quick-opts').appendTo(row);
            var yesText = rule[4] || '是（0分）';
            var noText = rule[5] || ('否（扣' + rule[2] + '分）');
            [true, false].forEach(function (yes) {
                var input = $('<input>').attr({type:'radio', name:'qc-quick-' + rule[0]}).prop('checked', !!current && (Number(current.deductAmount) === 0) === yes);
                input.on('change', function () { componentEditor.setComponent(rule[0], yes ? 0 : rule[2], yes ? '' : rule[3]); });
                $('<label>').addClass('qc-quick-chip').append(input, document.createTextNode(yes ? yesText : noText)).appendTo(opts);
            });
        });
    }
    if (componentMode) {
        if (componentApi) componentApi.renderDetail('#initialFacts', data.initialComponentDetailJson || data.initialDetailJson);
        if (data.canDecide) {
            $('#legacyTotalGroup').hide();$('#legacyReasonGroup').hide();$('#legacyDecisionInstructions').hide();
            $('#totalDeduct').prop('readOnly', true);$('#componentDecisionInstructions').show();
            try { if (!componentApi) throw new Error('分项裁定组件未加载，请刷新后重试');
                componentEditor = componentApi.create('#componentDecision', data.ruleJson,
                data.initialComponentDetailJson || data.initialDetailJson, data.effectiveComponentDetailJson, {
                    editable: true,
                    excludedComponents: nbdb ? ['coverage'] : [],
                    extraCents: nbdb ? nbdbCoverageCents : null
                });
                mountNbdbCoverage();
                renderQuickDecisions();
                if (systemCards.length) renderSystemReview();
            }
            catch (e) { componentError = e.message;$('<p>').addClass('text-warning').text(componentError).appendTo('#componentDecision'); }
        }
    }
    var history = data.history || [];
    if (!history.length) $('<p>').addClass('sample-note').text('暂无此前已冻结的同机构同事项材料。').appendTo('#sampleHistory');
    history.forEach(function (item) {
        var url = '/qc/review/task/' + Number(data.reviewTask.reviewTaskId) + '/history/' + Number(item.freezeId);
        var period = (item.periodLabel || item.periodKey || '').trim();
        var batch = (item.batch || '').trim();
        var histLabel = (!batch || batch === period) ? (period || '此前批次') : (period ? (period + ' · ' + batch) : batch);
        $('<p>').append(link(url, histLabel).attr('data-qc-tab', '历史复核材料').removeAttr('target')).appendTo('#sampleHistory');
    });
    var verdicts = data.verdicts || [];
    if (!verdicts.length) $('<p>').addClass('sample-note').text('尚未裁定。').appendTo('#sampleVerdicts');
    verdicts.forEach(function (v) {
        var block = $('<div>').addClass('sample-field');
        $('<p>').text('第 ' + v.revisionNo + ' 版｜' + (v.reviewerName || '') + '｜' + v.conclusion + '｜本轮总扣分 ' + v.totalDeduct).appendTo(block);
        if (v.deductReason) $('<p>').text('理由：' + v.deductReason).appendTo(block);
        if (v.correctionReason) $('<p>').text('更正原因：' + v.correctionReason).appendTo(block);
        if (v.comment) $('<p>').text('备注：' + v.comment).appendTo(block);
        if (componentApi) componentApi.renderDetail(block, v.componentDetailJson);
        block.appendTo('#sampleVerdicts');
    });
    window.sampleDecide = function () {
        if (saving || !data.canDecide) return;
        var conclusion = (nbdb || data.reviewTask.status === 'COMPLETED'
            || (componentMode ? componentEditor && componentEditor.changed() : Number($('#totalDeduct').val()) !== Number(data.freeze.initialDeduct))) ? '扣分' : '通过';
        var reason = $('#deductReason').val().trim();
        var correction = $('#correctionReason').val().trim();
        var amount = conclusion === '通过' ? null : $('#totalDeduct').val();
        var componentFacts;
        if (componentMode) {
            if (componentError || !componentEditor) { $.modal.msgWarning(componentError || '分项规则尚未加载，请刷新后重试'); return; }
            if (conclusion === '扣分') {
                try {
                    var finalComponents = componentEditor.collect();
                    amount = finalComponents.totalDeduct; componentFacts = finalComponents.componentFacts;
                    if (nbdb) {
                        coverages.forEach(function (item, index) {
                            var val = nbdbCoverageValue(item);
                            if (!val) throw new Error('请判定制度5.10.1第' + (index + 1) + '项');
                            var id = 'coverage:' + (index + 1), points = val === 'no' ? coveragePer : 0;
                            componentFacts.push({componentId:'coverage', ruleId:id, factCode:id, points:points,
                                reason:'制度5.10.1第' + (index + 1) + '项' + (points ? '未覆盖' : '已覆盖')});
                        });
                        amount = Math.min(Math.round(amount * 100) / 100, Number(data.workflow.fullScoreSnapshot));
                    }
                }
                catch (e) { $.modal.msgWarning(e.message);return; }
                reason = '按分项本轮最终扣分裁定，具体依据见各分项原因';
            }
        }
        if (!componentMode && conclusion === '扣分' && (!/^\d+(?:\.\d{1,2})?$/.test(amount) || Number(amount) > Number(data.workflow.fullScoreSnapshot))) {
            $.modal.msgWarning('请输入0至事项满分之间的最终总扣分，最多两位小数'); return;
        }
        if (conclusion === '扣分' && !reason) { $.modal.msgWarning('请填写调整理由'); return; }
        if ((data.reviewTask.status === 'COMPLETED' || (amount !== null && Number(amount) < Number(data.freeze.initialDeduct))) && !correction) {
            $.modal.msgWarning('请填写更正原因'); return;
        }
        saving = true; $('.sample-decision').prop('disabled', true);
        $.ajax({url:ctx+'qc/review/decide',type:'post',contentType:'application/json',dataType:'json',
            data:JSON.stringify({reviewTaskId:data.reviewTask.reviewTaskId,rowRevision:data.reviewTask.rowRevision,
                requestKey:data.requestKey,conclusion:conclusion,deductAmount:amount,deductReason:reason,
                componentFacts:componentFacts,correctionReason:correction,comment:$('#reviewComment').val().trim()}),
            success:function (result) {
                if (result && result.code === 0) {
                    QcReviewFeedback.saved('复核完成，裁定已保存');
                } else $.modal.msgError(result && result.msg ? result.msg : '裁定保存失败，请刷新后重试');
            },
            error:function () { $.modal.msgError('请求失败，请确认登录状态并刷新页面'); },
            complete:function () { saving=false; $('.sample-decision').prop('disabled',false); }
        });
    };
}());
