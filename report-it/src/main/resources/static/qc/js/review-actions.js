        function doConfirm(subId, conclusion) {
            $.modal.confirm("确认通过该提交（不扣分）？", function() {
                $.ajax({
                    url: ctx + 'qc/review/confirm', type: 'post', contentType: 'application/json',
                    data: JSON.stringify({ subId: subId, conclusion: '通过' }),
                    dataType: 'json',
                    success: function(result) {
                        QcReviewFeedback.handle(result, function() {
                            $.operate.successTabCallback({code:0,msg:'已裁定通过'});
                        });
                    },
                    error: QcReviewFeedback.handleError
                });
            });
        }

        function doDeduct(subId) {
            layer.open({
                type: 1,
                area: ['440px', '300px'],
                title: '复核扣分',
                content: $('#deductTpl').html(),
                success: function(layero) {
                    layero.find('#deduct-form').attr('data-sub', subId);
                },
                btn: ['确定', '取消'],
                yes: function(index, layero) {
                    var form = layero.find('#deduct-form');
                    var amount = form.find('[name=deductAmount]').val();
                    var reason = form.find('[name=deductReason]').val();
                    if (!amount || parseFloat(amount) <= 0) { $.modal.msgWarning('请填写大于0的扣分值'); return; }
                    if (!reason) { $.modal.msgWarning('请填写扣分理由'); return; }
                    $.ajax({
                        url: ctx + 'qc/review/confirm', type: 'post', contentType: 'application/json',
                        data: JSON.stringify({ subId: subId, conclusion: '扣分', deductAmount: amount, deductReason: reason }),
                        dataType: 'json',
                        success: function(result) {
                            QcReviewFeedback.handle(result, function() {
                                layer.close(index); $.operate.successTabCallback({code:0,msg:'已裁定扣分'});
                            });
                        },
                        error: QcReviewFeedback.handleError
                    });
                }
            });
        }

        function doReturn(subId) {
            layer.open({type:1,area:['540px','90%'],title:'打回补正并裁定本轮分数',content:$('#returnTpl').html(),
                btn:['裁定并打回','取消'],yes:function(index,layero) {
                    var form=layero.find('#return-form');
                    var reason=form.find('[name=returnReason]').val().trim();
                    var requirement=form.find('[name=correctionRequirement]').val().trim();
                    var amount=form.find('[name=deductAmount]').val();
                    var deductReason=form.find('[name=deductReason]').val().trim();
                    if(!reason || !requirement) { $.modal.msgWarning('请填写打回原因及补正要求'); return; }
                    if(amount === '' || !isFinite(Number(amount)) || Number(amount)<0) { $.modal.msgWarning('请填写大于等于0的扣分值'); return; }
                    if(Number(amount)>0 && !deductReason) { $.modal.msgWarning('扣分时请填写扣分理由'); return; }
                    $.ajax({url:prefix+'/confirm',type:'post',contentType:'application/json',dataType:'json',
                        data:JSON.stringify({subId:subId,conclusion:Number(amount)>0?'扣分':'通过',deductAmount:amount,
                            deductReason:deductReason,returnForCorrection:true,returnReason:reason,correctionRequirement:requirement}),
                        success:function(result){ QcReviewFeedback.handle(result,function(){
                            layer.close(index); $.operate.successTabCallback({code:0,msg:'已裁定并发送补正提醒'});
                        }); },error:QcReviewFeedback.handleError});
                }});
        }

function doCorrect(subId) {
    var busy=false;
    layer.open({type:1,area:['560px','90%'],title:'更正本轮结果',content:$('#correctTpl').html(),
        success:function(layero){if(!correctionCanReturn)layero.find('.correction-return-options').hide();},
        btn:['保存更正','取消'],yes:function(index,layero){
            if(busy)return;
            var form=layero.find('#correct-form');
            var reason=form.find('[name=correctionReason]').val().trim();
            var amount=form.find('[name=deductAmount]').val();
            var deductReason=form.find('[name=deductReason]').val().trim();
            var returning=correctionCanReturn&&form.find('[name=returnForCorrection]').is(':checked');
            var returnReason=form.find('[name=returnReason]').val().trim();
            var requirement=form.find('[name=correctionRequirement]').val().trim();
            if(!reason){$.modal.msgWarning('请填写更正原因');return;}
            if(amount===''||!isFinite(Number(amount))||Number(amount)<0){$.modal.msgWarning('请填写更正后的扣分值，不扣分填0');return;}
            if(Number(amount)>0&&!deductReason){$.modal.msgWarning('请填写更正后的扣分理由');return;}
            if(returning&&(!returnReason||!requirement)){ $.modal.msgWarning('打回时请填写原因和补正要求');return; }
            busy=true;
            $.ajax({url:prefix+'/correct',type:'post',contentType:'application/json',dataType:'json',
                data:JSON.stringify({subId:subId,conclusion:Number(amount)>0?'扣分':'通过',deductAmount:amount,deductReason:deductReason,
                    correctionReason:reason,rowRevision:reviewRevision,requestKey:correctionRequestKey,
                    returnForCorrection:returning,returnReason:returning?returnReason:null,correctionRequirement:returning?requirement:null}),
                success:function(result){QcReviewFeedback.handle(result,function(){layer.close(index);$.operate.successTabCallback({code:0,msg:'本轮结果已更正，原结果已留存'});});},
                error:QcReviewFeedback.handleError,complete:function(){busy=false;}});
        }});
}
