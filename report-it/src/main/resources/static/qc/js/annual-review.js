(function () {
    'use strict';
    var data=window.sampleReviewData;if(!data||!data.annual)return;
    var editing=[],saving=false;
    var componentApi=window.QcComponentVerdict;
    function display(value){return value===true?'是':value===false?'否':value==null||value===''?'未填写':typeof value==='object'?JSON.stringify(value):String(value);}
    function link(path,label){return $('<a>').attr({href:ctx.replace(/\/$/,'')+path,target:'_blank',rel:'noopener noreferrer'}).text(label);}
    (data.annualRecords||[]).forEach(function(record,index){
        var card=$('<div>').addClass('sample-field');
        $('<h4>').text('记录 '+(index+1)+(record.awaitingSourceReview?' · 前次任务待复核':record.inherited?' · 沿用已审结论':' · 本轮核验')).appendTo(card);
        if(record.awaitingSourceReview)$('<p>').text('本条由前次任务完成复核，本轮只读引用；前次裁定完成后自动更新有效结果。').appendTo(card);
        var schema=JSON.parse(record.formSnapshotJson||record.formJson||'{}'),values=JSON.parse(record.valuesJson||'{}');
        (schema.fields||[]).forEach(function(field){
            var box=$('<div>').addClass('sample-field');$('<strong>').text(field.label||field.key).appendTo(box);
            if(field.type==='file'||field.type==='photo'){
                var files=(record.attachments||[]).filter(function(a){return a.fieldKey===field.key;});
                if(!files.length)$('<p>').text('未提交附件').appendTo(box);
                files.forEach(function(a){box.append(' ').append(link(a.url,a.fileName||'附件'));if(a.previewUrl)box.append(' ').append(link(a.previewUrl,'预览'));});
            }else if(field.type==='table'){
                var table=$('<table>'),head=$('<tr>'),body=$('<tbody>');(field.columns||[]).forEach(function(c){$('<th>').text(c).appendTo(head);});
                $('<thead>').append(head).appendTo(table);(values[field.key]||[]).forEach(function(cells){var row=$('<tr>');(field.columns||[]).forEach(function(c,i){$('<td>').text(display(cells[i])).appendTo(row);});body.append(row);});
                $('<div>').addClass('sample-table').append(table.append(body)).appendTo(box);
            }else $('<p>').addClass('sample-value').text(display(values[field.key])).appendTo(box);
            card.append(box);
        });
        $('<p>').text('本条初判扣分 '+record.initialDeduct+'；当前有效扣分 '+record.effectiveDeduct).appendTo(card);
        if(record.priorVerdict)$('<p>').text('已有结论：'+(record.priorVerdict.reviewerName||'复核员')+'；'+(record.priorVerdict.reason||'按材料核验')).appendTo(card);
        var recordRule=record.ruleJson||data.recordRuleJson;
        var componentMode=JSON.parse(recordRule||'{}').version===3;
        if(record.canReview&&data.canDecide){
            if(componentMode){
                var conclusion=$('<select>').addClass('form-control').append($('<option>').val('通过').text('通过，保留本条初判')).append($('<option>').val('扣分').text('按分项本轮最终扣分裁定'));
                conclusion.val(data.reviewTask.status==='COMPLETED'&&record.effectiveComponentDetailJson?'扣分':'通过');card.append(conclusion);
                var keepInitial=$('<p>').addClass('sample-note').text('通过将保留本条原初判 '+record.initialDeduct+' 分，不能视为清零。').appendTo(card);
                var componentBox=$('<div>').appendTo(card);
                try{
                    if(!componentApi)throw new Error('分项裁定组件未加载，请刷新后重试');
                    var editor=componentApi.create(componentBox,recordRule,record.initialComponentDetailJson,record.effectiveComponentDetailJson,{editable:true});
                    var entry={record:record,component:editor,conclusion:conclusion};editing.push(entry);
                    (function(select,box,notice){
                        function change(){if(select.val()==='扣分'){box.show();notice.hide();}else{box.hide();notice.show();}}
                        select.on('change',change);change();
                    })(conclusion,componentBox,keepInitial);
                }catch(e){$('<p>').addClass('text-warning').text(e.message).appendTo(componentBox);editing.push({record:record,error:e.message});}
            }else{
                var amount=$('<input>').attr({type:'number',min:0,max:data.workflow.fullScoreSnapshot,step:'0.01'}).addClass('form-control').val(record.effectiveDeduct);
                var reason=$('<textarea>').attr({maxlength:1000,rows:2}).addClass('form-control');
                $('<label>').text('本条最终扣分').appendTo(card);card.append(amount);$('<label>').text('调整理由（扣分与初判相同时可沿用初判）').appendTo(card);card.append(reason);
                editing.push({record:record,amount:amount,reason:reason});
            }
        }else if(componentMode&&componentApi){
            componentApi.renderDetail(card,record.effectiveComponentDetailJson||record.initialComponentDetailJson);
        }
        $('#annualRecordReview').append(card);
    });
    window.decideAnnualRecords=function(){
        if(saving||!data.canDecide)return;
        var decisions=[],correction=$('#annualCorrectionReason').val().trim(),invalid='';
        editing.forEach(function(entry){
            if(entry.error){invalid=entry.error;return;}
            if(entry.component){
                var conclusion=entry.conclusion.val(),record=entry.record;
                if(conclusion==='通过'){
                    decisions.push({recordId:record.recordId,subId:record.subId,conclusion:'通过',totalDeduct:null,deductReason:null});
                    return;
                }
                try{
                    var finalComponents=entry.component.collect();
                    if(finalComponents.totalDeduct<Number(record.initialDeduct)&&!correction)invalid='降低记录初判扣分必须填写更正原因';
                    decisions.push({recordId:record.recordId,subId:record.subId,conclusion:'扣分',totalDeduct:finalComponents.totalDeduct,
                        deductReason:'按分项本轮最终扣分裁定，具体依据见各分项原因',componentFacts:finalComponents.componentFacts});
                }catch(e){invalid=e.message;}
                return;
            }
            var value=entry.amount.val(),reason=entry.reason.val().trim(),record=entry.record;
            if(!/^\d+(?:\.\d{1,2})?$/.test(value)||Number(value)>Number(data.workflow.fullScoreSnapshot))invalid='记录扣分须在0至事项满分之间，最多两位小数';
            var same=Number(value)===Number(record.initialDeduct);
            if(!same&&!reason)invalid='调整记录扣分必须填写理由';
            if(Number(value)<Number(record.initialDeduct)&&!correction)invalid='降低初判扣分必须填写更正原因';
            decisions.push({recordId:record.recordId,subId:record.subId,conclusion:same?'通过':'扣分',totalDeduct:same?null:value,deductReason:reason||null});
        });
        if(data.reviewTask.status==='COMPLETED'&&!correction)invalid='更正已完成裁定必须填写原因';
        if(invalid){$.modal.msgWarning(invalid);return;}
        saving=true;$('.annual-decision').prop('disabled',true);
        $.ajax({url:ctx+'qc/review/decideAnnual',type:'post',contentType:'application/json',dataType:'json',
            data:JSON.stringify({reviewTaskId:data.reviewTask.reviewTaskId,rowRevision:data.reviewTask.rowRevision,requestKey:data.requestKey,
                records:decisions,comment:$('#annualReviewComment').val().trim(),correctionReason:correction}),
            success:function(result){if(result&&result.code===0){if(window.parent&&window.parent.$&&window.parent.$.table)window.parent.$.table.refresh();window.location.reload();}
                else $.modal.msgError(result&&result.msg?result.msg:'裁定保存失败，请刷新后重试');},
            error:function(){$.modal.msgError('请求失败，已填内容保留，请确认登录和网络');},
            complete:function(){saving=false;$('.annual-decision').prop('disabled',false);}});
    };
}());
