/* Frozen material uses text nodes; every attachment URL carries its assigned review context. */
(function () {
    'use strict';
    var data = window.sampleReviewData;
    if (!data) return;
    var schema = JSON.parse(data.formJson || '{}');
    var values = JSON.parse(data.valuesJson || '{}');
    var saving = false;
    var componentApi = window.QcComponentVerdict;
    var componentMode = !data.annual && JSON.parse(data.ruleJson || '{}').version === 3;
    var componentEditor = null, componentError = '';
    var coverages = [];
    var nbdb = data.canDecide && data.task.formId === 'F_V3_2026_NBDB2' && values.conducted === true;
    if (nbdb) {
        var prior = JSON.parse(data.effectiveComponentDetailJson || '{}').facts || [];
        for (var i = 1; i <= 9; i++) {
            var id = 'coverage:' + i;
            var selected = prior.find(function(fact) { return fact.factCode === id; });
            var select = $('<select>').addClass('form-control').attr('aria-label','制度5.10.1第' + i + '项')
                .append($('<option>').val('').text('未判定'), $('<option>').val('yes').text('已覆盖'), $('<option>').val('no').text('未覆盖'));
            if (selected) select.val(Number(selected.points) === 0 ? 'yes' : 'no');
            select.on('change', function () {
                if (componentEditor && componentEditor.refresh) componentEditor.refresh();
            });
            $('<p>').append($('<label>').text('制度5.10.1 第' + i + '项'), select).appendTo('#nbdbCoverage');
            coverages.push(select);
        }
    }
    function nbdbCoverageCents() {
        var sum = 0;
        coverages.forEach(function (select) { if (select.val() === 'no') sum += 25; });
        return Math.min(sum, 200);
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
        ['普通账号密码策略', ['chk_len','chk_case','chk_first','chk_valid','chk_lock','chk_idle','chk_log'], ['长度≥8位','大小写+数字','首登强制改密','有效期90天','3次失败锁定','15分钟空闲登出','失败日志'], 'ordinary', 0.5, 3],
        ['特权账号密码策略', ['chk_p_len','chk_p_valid','chk_p_hist'], ['特权≥12位','特权有效期60天','特权历史6个'], 'privileged', 0.25, 0.75]
    ];
    var systemCards = [];
    if (data.task.itemCode === 'MMSQ' && Array.isArray(values.system_policies)) {
        values.system_policies.forEach(function (system) {
            var card = $('<div>').addClass('qc-verdict-panel').appendTo('#sampleMaterial');
            $('<h4>').text(system.name).appendTo(card);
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
            $('<p>').text(summary.join(' · ')).appendTo(card);
            systemCards.push({system:system, card:card, checks:{}});
        });
    }
    var details = JSON.parse(data.initialDetailJson || '{}');
    (!componentMode ? (details.entries || details.facts || []) : []).forEach(function (entry) {
        if (Number(entry.points) > 0) $('<p>').text((entry.reason || '初判规则') + '：扣 ' + entry.points + ' 分').appendTo('#initialFacts');
    });
    function checklist(parent, title, labels, defaults, update) {
        var group = $('<fieldset>').addClass('form-group').appendTo(parent);
        $('<legend>').addClass('h5').text(title).appendTo(group);
        return labels.map(function (label, index) {
            var box = $('<input>').attr('type','checkbox').prop('checked', defaults[index]);
            box.on('change', update);
            $('<label>').addClass('checkbox-inline').append(box, document.createTextNode(label)).appendTo(group);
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
        systemCards.forEach(function (entry) {
            policyGroups.forEach(function (group) {
                var details = $('<details>').appendTo(entry.card), summary = $('<summary>').appendTo(details);
                function refresh() {
                    var count = group[1].filter(function (key) { return entry.checks[key].prop('checked'); }).length;
                    summary.text(group[0] + '核验（属实 ' + count + '/' + group[1].length + '）');
                }
                var boxes = checklist(details, '核验是否属实达标', group[2], group[1].map(function (key) { return entry.system[key] === true; }), function () { refresh(); update(); });
                group[1].forEach(function (key, i) { entry.checks[key] = boxes[i]; });
                refresh();
            });
        });
    }
    function renderQuickDecisions() {
        var rules = {
            YL: [
                ['plan_revision', '是否认定按演练结果修订预案', 0.5, '经复核未认定按演练结果修订预案'],
                ['signin_notification', '是否认定签到与通知完整', 0.5, '经复核未认定签到与通知完整']
            ],
            PZBG: [['ledger', '配置变更台账是否齐全', 1, '配置变更台账缺失或不齐全']],
            PPL: [['table7', '是否认定表7批处理登记清单合格', 1, '表7清单未交或内容不足认定未交']],
            FLFJ: [
                ['review', '是否认定为已开展年度复审', 2, '经复核未认定开展年度分类分级复审'],
                ['adjustment', '是否认定按最新制度调整目录', 1, '经复核未认定按最新制度调整分类分级目录']
            ],
            LXRQD: [
                ['update', '是否认定清单及时更新', 0.5, '经复核未认定应急联系人清单及时更新'],
                ['publicity', '是否认定完成全员公示', 0.5, '经复核未认定完成应急联系人全员公示']
            ],
            YJYA: [
                ['plan', '是否认定具备有效机构应急预案', 2, '经复核未认定具备有效机构应急预案'],
                ['assessment', '是否认定已完成预案年度评估修订', 1, '经复核未认定完成预案年度评估修订']
            ]
        }[data.task.itemCode];
        if (!rules) return;
        var detail = JSON.parse(data.effectiveComponentDetailJson || data.initialComponentDetailJson || data.initialDetailJson || '{}');
        var panel = $('<div>').addClass('qc-verdict-panel').insertBefore('#componentDecision');
        $('<strong>').text('评分标准快捷裁定').appendTo(panel);
        function hasComponent(id) { return (detail.componentTotals || []).some(function (c) { return c.componentId === id; }); }
        if (data.task.itemCode === 'YL' && hasComponent('report_elements')) {
            var names = ['场景','参与人员','问题','改进措施'];
            var performed = $('<select>').addClass('form-control').attr('aria-label', '是否认定实际开展演练')
                .append($('<option>').val('1').text('是'), $('<option>').val('0').text('否')).val(values.performed === true ? '1' : '0');
            $('<label>').text('是否认定实际开展演练').append(performed).appendTo(panel);
            var boxes = checklist(panel, '报告四要素', names.map(function (name) { return '报告包含' + name; }),
                ['has_scene','has_people','has_problems','has_improvements'].map(function (key) { return values[key] !== false; }), updateDrill);
            function updateDrill() {
                var conducted = performed.val() === '1';
                boxes.forEach(function (box) { box.prop('disabled', !conducted); });
                var missing = names.filter(function (_, i) { return !boxes[i].prop('checked'); });
                componentEditor.setComponent('report_elements', conducted ? missing.length * 0.75 : 3,
                    conducted ? (missing.length ? '演练报告缺少：' + missing.join('、') : '') : '经复核未认定实际开展演练');
            }
            performed.on('change', updateDrill);
            boxes.forEach(function (box) { box.prop('disabled', performed.val() !== '1'); });
        }
        if (data.task.itemCode === 'PZBG' && hasComponent('sample_links')) {
            var links = ['备份','回退','测试','验证'];
            var samples = [1,2,3].map(function (n) { return checklist(panel, '样本例 ' + n, links, [true,true,true,true], updateSamples); });
            function updateSamples() {
                var count = 0, reasons = [];
                samples.forEach(function (row,i) {
                    var missing = links.filter(function (_,j) { return !row[j].prop('checked'); });
                    count += missing.length;
                    if (missing.length) reasons.push('例' + (i+1) + '缺' + missing.join('、'));
                });
                componentEditor.setComponent('sample_links', Math.min(count * 40, 200) / 100, reasons.join('；'));
            }
        }
        if (data.task.itemCode === 'PPL' && !hasComponent('content') && hasComponent('table8')) {
            var quarters = ['第一季度','第二季度','第三季度','第四季度'];
            var reports = Array.isArray(values.rows) ? values.rows : [];
            var quarterBoxes = checklist(panel, '表8季度执行报告', quarters.map(function (q) { return q + '达标'; }),
                quarters.map(function (q) { return reports.some(function (row) { return row[0] === q && !!row[5]; }); }), function () {
                    var missing = quarters.filter(function (_,i) { return !quarterBoxes[i].prop('checked'); });
                    componentEditor.setComponent('table8', missing.length * 0.5, missing.length ? '缺失或不达标：' + missing.join('、') : '');
                });
        }
        rules.forEach(function (rule) {
            var current = (detail.componentTotals || []).find(function (item) { return item.componentId === rule[0]; });
            var group = $('<fieldset>').addClass('form-group').appendTo(panel);
            $('<legend>').addClass('h5').text(rule[1]).appendTo(group);
            [true, false].forEach(function (yes) {
                var input = $('<input>').attr({type:'radio', name:'qc-quick-' + rule[0]}).prop('checked', !!current && (Number(current.deductAmount) === 0) === yes);
                input.on('change', function () { componentEditor.setComponent(rule[0], yes ? 0 : rule[2], yes ? '' : rule[3]); });
                $('<label>').addClass('radio-inline').append(input, document.createTextNode(yes ? '是' : '否')).appendTo(group);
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
        $('<p>').append(link(url, (item.periodLabel || item.periodKey || '') + ' · ' + (item.batch || '此前批次')).attr('data-qc-tab', '历史复核材料').removeAttr('target')).appendTo('#sampleHistory');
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
                        coverages.forEach(function(select,index) {
                            if (!select.val()) throw new Error('请判定制度5.10.1第' + (index + 1) + '项');
                            var id = 'coverage:' + (index + 1), points = select.val() === 'no' ? 0.25 : 0;
                            componentFacts.push({componentId:'coverage', ruleId:id, factCode:id, points:points,
                                reason:'制度5.10.1第' + (index + 1) + '项' + (points ? '未覆盖' : '已覆盖')});
                            amount += points;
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
