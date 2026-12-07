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
        if (field.serverDerived === true) return;
        var block = $('<div>').addClass('sample-field');
        $('<strong>').text(field.label || field.key).appendTo(block);
        var value = values[field.key];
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
                    if (schema.adapterProfile === 'RB_REPORTS' && field.key === 'reports' && index === 2) {
                        var ids = String(row[index] || '').split(',');
                        ids.forEach(function (id) {
                            var file = (data.attachments || []).find(function (a) {return Number(a.attId) === Number(id) && a.fieldKey === 'report_files';});
                            if(file) td.append(link(file.url,file.fileName || '报告附件')).append(' ');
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
    var details = JSON.parse(data.initialDetailJson || '{}');
    (!componentMode ? (details.entries || details.facts || []) : []).forEach(function (entry) {
        if (Number(entry.points) > 0) $('<p>').text((entry.reason || '初判规则') + '：扣 ' + entry.points + ' 分').appendTo('#initialFacts');
    });
    if (componentMode) {
        if (componentApi) componentApi.renderDetail('#initialFacts', data.initialComponentDetailJson || data.initialDetailJson);
        if (data.canDecide) {
            $('#legacyTotalGroup').hide();$('#legacyReasonGroup').hide();$('#legacyDecisionInstructions').hide();
            $('#totalDeduct').prop('readOnly', true);$('#componentDecisionInstructions').show();
            try { if (!componentApi) throw new Error('分项裁定组件未加载，请刷新后重试');
                componentEditor = componentApi.create('#componentDecision', data.ruleJson,
                data.initialComponentDetailJson || data.initialDetailJson, data.effectiveComponentDetailJson, {editable: true}); }
            catch (e) { componentError = e.message;$('<p>').addClass('text-warning').text(componentError).appendTo('#componentDecision'); }
        }
    }
    var history = data.history || [];
    if (!history.length) $('<p>').addClass('sample-note').text('暂无此前已冻结的同机构同事项材料。').appendTo('#sampleHistory');
    history.forEach(function (item) {
        var url = '/qc/review/task/' + Number(data.reviewTask.reviewTaskId) + '/history/' + Number(item.freezeId);
        $('<p>').append(link(url, (item.periodLabel || item.periodKey || '') + ' · ' + (item.batch || '此前批次'))).appendTo('#sampleHistory');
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
    window.sampleDecide = function (conclusion) {
        if (saving || !data.canDecide) return;
        var reason = $('#deductReason').val().trim();
        var correction = $('#correctionReason').val().trim();
        var amount = conclusion === '通过' ? null : $('#totalDeduct').val();
        var componentFacts;
        if (componentMode) {
            if (componentError || !componentEditor) { $.modal.msgWarning(componentError || '分项规则尚未加载，请刷新后重试'); return; }
            if (conclusion === '扣分') {
                try { var finalComponents = componentEditor.collect();amount = finalComponents.totalDeduct;componentFacts = finalComponents.componentFacts; }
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
                    if (window.parent && window.parent.$ && window.parent.$.table) window.parent.$.table.refresh();
                    window.location.reload();
                } else $.modal.msgError(result && result.msg ? result.msg : '裁定保存失败，请刷新后重试');
            },
            error:function () { $.modal.msgError('请求失败，请确认登录状态并刷新页面'); },
            complete:function () { saving=false; $('.sample-decision').prop('disabled',false); }
        });
    };
}());
