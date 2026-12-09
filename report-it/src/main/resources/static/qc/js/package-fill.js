/* One package action covers exactly the server-selected member set and current task revisions. */
(function(){
    'use strict';
    var data=window.packageData,busy=false,editors=[];
    function element(id){return document.getElementById(id);}
    function text(tag,value){var el=document.createElement(tag);el.textContent=String(value==null?'':value);return el;}
    function endpoint(path){return String(typeof ctx==='undefined'?'/':ctx).replace(/\/?$/,'/')+path.replace(/^\//,'');}
    function buttons(disabled){['packageSubmit','packageWithdraw'].forEach(function(id){var el=element(id);if(el)el.disabled=disabled;});}
    function date(value){if(value==null)return '';if(typeof value==='string'&&/^\d{4}-\d{2}-\d{2}$/.test(value))return value;var d=new Date(value);if(!Number.isFinite(d.getTime()))return String(value);
        var parts=new Intl.DateTimeFormat('en-CA',{timeZone:'Asia/Shanghai',year:'numeric',month:'2-digit',day:'2-digit'}).formatToParts(d),out={};parts.forEach(function(part){out[part.type]=part.value;});return [out.year,out.month,out.day].join('-');}
    var loadError='';
    try {
        if(!data||!data.batch||!Array.isArray(data.members)||!data.members.length||!window.QcPackageFields)throw new Error('合并填报内容未完整加载，请刷新页面');
        var first=data.members[0],info=first.taskInfo||{},batch=data.batch,ids=new Set();
        element('packageTitle').textContent=(info.orgName||first.task.orgName||'机构')+' · '+(batch.packageName||'合并填报');
        element('packageMeta').textContent=[data.periodLabel||batch.periodLabel||batch.periodKey||'',data.assigneeName?'填写人：'+data.assigneeName:'',batch.normalDueDate?'正常截止：'+date(batch.normalDueDate):'',batch.finalEndAt?'最终提交：'+date(new Date(new Date(batch.finalEndAt).getTime()-1)):''].filter(Boolean).join('　');
        if(data.submitUnavailableReason){element('packageUnavailable').textContent=data.submitUnavailableReason;element('packageUnavailable').style.display='';}
        data.members.forEach(function(member){var task=member.task||{},taskId=Number(task.taskId);if(ids.has(taskId))throw new Error('合并事项重复，请刷新页面');ids.add(taskId);
            var card=text('section','');card.className='package-card package-member';
            var itemCode=(member.taskInfo||{}).itemCode||task.itemCode||'';
            var h3=text('h3',(member.taskInfo||{}).itemName||task.itemName||'填报事项');
            var hint=itemCode==='ZCMX'?'缺1类扣0.5分；无核对记录扣1分':itemCode==='AQSB'?'缺更新或留痕各扣0.5分':'';
            if(hint){var sm=text('small',' '+hint);sm.style.color='#8496A8';sm.style.fontWeight='400';sm.style.fontSize='12px';sm.style.marginLeft='8px';h3.appendChild(sm);}
            card.appendChild(h3);
            var state=member.submission?'当前第'+member.submission.versionNo+'轮，'+member.submission.status:'尚未提交';var status=text('p',state+'；各轮材料分别保留。');status.className='package-meta';card.appendChild(status);
            var body=text('div','');card.appendChild(body);element('packageMembers').appendChild(card);
            var editor=window.QcPackageFields.create(body,member,data.canSubmit!==true);editors.push({member:member,editor:editor});
            var history=text('a','查看本事项提交历史');history.href=endpoint('qc/task/history/'+taskId);history.target='_blank';history.rel='noopener noreferrer';history.className='package-history';card.appendChild(history);
        });
    }catch(e){loadError=e.message||'合并内容加载失败';var failure=element('packageLoadError');failure.textContent=loadError;failure.style.display='';buttons(true);}
    function action(kind){
        if(busy)return;if(loadError){$.modal.msgWarning(loadError);return;}
        if((kind==='submit'&&data.canSubmit!==true)||(kind==='withdraw'&&data.canWithdraw!==true)){$.modal.msgWarning('当前合并材料不允许此操作，请刷新后查看状态');return;}
        var members=[];
        try{editors.forEach(function(entry){if(entry.editor.pending())throw new Error('附件仍在上传，请稍后再操作');var task=entry.member.task,member={taskId:Number(task.taskId),rowRevision:Number(task.rowRevision)};
            if(kind==='submit')member.valuesJson=JSON.stringify(entry.editor.collect());
            else {var submission=entry.member.submission;if(!submission)throw new Error('部分事项尚未提交，不能整包撤回');member.subId=Number(submission.subId);}members.push(member);});
        }catch(e){$.modal.msgWarning(e.message||'请检查各事项填报内容');return;}
        busy=true;buttons(true);
        $.modal.loading(kind === 'submit' ? '正在提交合并材料…' : '正在撤回合并材料…');
        $.ajax({url:endpoint('qc/package/'+kind),type:'post',contentType:'application/json',dataType:'json',
            data:JSON.stringify({anchorTaskId:Number(data.anchorTaskId),requestKey:data.requestKey,members:members}),
            success:function(result){if(result&&result.code===0){QcReviewFeedback.saved(kind === 'submit' ? '合并材料提交成功' : '合并材料撤回成功');}
                else $.modal.msgError(result&&result.msg?result.msg:'操作失败，所有事项均未变更，请检查后重试');},
            error:function(){$.modal.msgError('请求未确认完成，请刷新核对本包各事项状态；不要重复使用新请求提交');},
            complete:function(){$.modal.closeLoading();busy=false;buttons(false);}});
    }
    window.packageSubmit=function(){action('submit');};
    window.packageWithdraw=function(){if(busy)return;$.modal.confirm('撤回本页全部事项的当前材料？各轮历史仍会保留。',function(){action('withdraw');});};
    window.packageBack=function(){if (!busy && !editors.some(function(entry){return entry.editor.pending();})) QcReviewFeedback.backToTasks();};
}());
