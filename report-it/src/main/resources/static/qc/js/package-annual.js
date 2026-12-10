/* Annual packages combine changes, while preserving each real case and reviewed record. */
(function(){
    'use strict';
    var data=window.annualPackageData,busy=false,groups=[],sequence=0,loadError='';
    function el(id){return document.getElementById(id);}
    function text(tag,value){var node=document.createElement(tag);node.textContent=String(value==null?'':value);return node;}
    function endpoint(path){return String(typeof ctx==='undefined'?'/':ctx).replace(/\/?$/,'/')+path.replace(/^\//,'');}
    function key(){if(window.crypto&&typeof window.crypto.randomUUID==='function')return window.crypto.randomUUID();return 'case-'+Date.now().toString(36)+'-'+Math.random().toString(36).slice(2)+'-'+(++sequence);}
    function pending(){return groups.some(function(group){return group.changes.some(function(change){return change.editor.pending()>0;});});}
    function writable(group){return !loadError&&data.canWrite===true&&group.member.canWrite===true;}
    function button(title,action){var node=text('button',title);node.type='button';node.className='btn btn-default btn-sm';node.addEventListener('click',function(){if(busy)return;try{action();}catch(e){$.modal.msgWarning(e.message||'请检查本次案例');}});return node;}
    function updateCount(){var count=groups.reduce(function(total,group){return total+group.changes.length;},0);el('annualPackageChangeCount').textContent=count?'本次待保存 '+count+' 条案例':'尚无待保存案例';}
    function memberFor(group,record){return {task:group.member.task,formJson:record?(record.formJson||record.formSnapshotJson||group.member.formJson):group.member.formJson,valuesJson:record?record.valuesJson:'{}',attachments:record?(record.attachments||[]):[],uploadMaxSize:group.member.uploadMaxSize,businessDate:group.member.businessDate};}
    function state(record){return record.locked?'已复核定档':record.pendingReview?'待复核，暂不可修改':record.awaitingStageArchive?'阶段归档中，暂不可修改':record.withdrawn?'已撤回':'已登记';}
    function renderExisting(group,record,index){
        var card=text('details',''),summary=text('summary','记录 '+(index+1)+' · '+state(record)),body=text('div',''),actions=text('div','');
        card.className='package-record';actions.className='package-record-actions';card.appendChild(summary);card.appendChild(body);card.appendChild(actions);group.records.appendChild(card);
        var identity='existing-'+record.recordId;
        function readOnly(){body.textContent='';actions.textContent='';card.className='package-record';window.QcPackageFields.create(body,memberFor(group,record),true,identity);
            if(writable(group)&&record.canEdit===true)actions.appendChild(button(record.withdrawn?'重新提交本例':'编辑本例',edit));}
        function edit(){if(!writable(group)||record.canEdit!==true)return;
            body.textContent='';actions.textContent='';card.open=true;card.className='package-record package-draft';
            var change={record:record,operationKey:key(),editor:window.QcPackageFields.create(body,memberFor(group,record),false,identity)};group.changes.push(change);updateCount();
            actions.appendChild(button('取消本次修改',function(){if(change.editor.pending())throw new Error('附件仍在上传，请等待完成后再取消');group.changes.splice(group.changes.indexOf(change),1);readOnly();updateCount();}));}
        readOnly();
    }
    function add(group){
        if(!writable(group)||busy)return;if(group.changes.length>=100)throw new Error('本次新增或修改过多，请先保存后继续');
        var card=text('section',''),body=text('div',''),actions=text('div',''),instance='new-'+(++sequence);card.className='package-record package-draft';
        card.appendChild(text('h4','本次新增案例'));card.appendChild(body);card.appendChild(actions);actions.className='package-record-actions';group.records.appendChild(card);
        var change={record:null,operationKey:key(),editor:window.QcPackageFields.create(body,memberFor(group,null),false,instance)};group.changes.push(change);updateCount();
        actions.appendChild(button('移除本次新增',function(){if(change.editor.pending())throw new Error('附件仍在上传，请等待完成后再移除');group.changes.splice(group.changes.indexOf(change),1);card.remove();updateCount();}));
    }
    try {
        if(!data||!data.batch||!Array.isArray(data.members)||!data.members.length||!window.QcPackageFields)throw new Error('年度合并事项未完整加载，请刷新页面');
        var ids=new Set(),first=data.members[0],batch=data.batch;
        el('annualPackageTitle').textContent=(first.task.orgName||'机构')+' · '+(batch.packageName||'账号权限合并包');
        el('annualPackageMeta').textContent=[batch.assessmentYear?batch.assessmentYear+'年度':'',data.assigneeName?'填写人：'+data.assigneeName:'','全年案例累计，分别留存各事项材料'].filter(Boolean).join('　');
        if(data.writeUnavailableReason){el('annualPackageUnavailable').textContent=data.writeUnavailableReason;el('annualPackageUnavailable').style.display='';}
        data.members.forEach(function(member){var task=member.task||{},id=Number(task.taskId);
            if(!Number.isSafeInteger(id)||id<=0||ids.has(id)||!Array.isArray(member.records))throw new Error('年度事项或案例数据无效，请刷新页面');ids.add(id);
            var card=text('section',''),records=text('div',''),group={member:member,records:records,changes:[]};groups.push(group);card.className='package-card package-member';
            card.appendChild(text('h3',task.itemName||'年度累计事项'));
            var current=member.records.filter(function(record){return !record.withdrawn;}).length,quota=member.collection&&member.collection.requiredCount;
            card.appendChild(text('p','全年要求 '+(quota==null?'按事项规则':quota+' 例')+'；当前有效登记 '+current+' 例。'));
            if(member.assessmentCoverageStart&&member.assessmentCoverageEnd)card.appendChild(text('p','材料考核范围：'+member.assessmentCoverageStart+' 至 '+member.assessmentCoverageEnd));
            if(!member.canWrite&&member.writeUnavailableReason)card.appendChild(text('p',member.writeUnavailableReason));
            if(task.itemCode==='ZHLC'){var declaration=member.declaration,notice=text('p','全年未发生的操作类型需另作年度声明，不计入案例数量。');notice.className='package-declaration';
                if(declaration&&Array.isArray(declaration.types))notice.textContent+=' 当前已声明：'+(declaration.types.length?declaration.types.join('、'):'无')+'。';card.appendChild(notice);}
            var memberActions=text('div','');memberActions.className='package-member-actions';
            if(writable(group)){var addBtn=button('为本事项新增一例',function(){add(group);});addBtn.className='btn btn-primary btn-sm';memberActions.appendChild(addBtn);}
            var link=document.createElement('a'),icon=document.createElement('i');icon.className='fa fa-external-link';
            link.href=endpoint('qc/annual/collection/'+id);link.target='_blank';link.rel='noopener noreferrer';link.className='package-collection-link';
            link.appendChild(icon);link.appendChild(document.createTextNode(task.itemCode==='ZHLC'?'查看记录、单例撤回及年度声明':'查看全部记录及单例撤回'));
            memberActions.appendChild(link);card.appendChild(memberActions);card.appendChild(records);el('annualPackageMembers').appendChild(card);
            var recordIds=new Set();member.records.forEach(function(record,index){var recordId=Number(record.recordId);if(!Number.isSafeInteger(recordId)||recordId<=0||recordIds.has(recordId))throw new Error('年度案例重复或无效，请刷新页面');recordIds.add(recordId);renderExisting(group,record,index);});
            if(!member.records.length)records.appendChild(text('p','尚无登记案例；有真实业务时可按例新增。'));
        });updateCount();
    }catch(e){loadError=e.message||'年度合并内容加载失败';el('annualPackageLoadError').textContent=loadError;el('annualPackageLoadError').style.display='';if(el('annualPackageSave'))el('annualPackageSave').disabled=true;}
    window.annualPackageSave=function(){
        if(busy)return;if(loadError){$.modal.msgWarning(loadError);return;}if(data.canWrite!==true){$.modal.msgWarning('当前年度材料仅供查看');return;}
        var changed=0,members;
        try{if(pending())throw new Error('附件仍在上传，请等待完成后再保存');
            members=groups.map(function(group){var task=group.member.task,records=group.changes.map(function(change){if(!writable(group))throw new Error('部分年度事项已不可修改，请刷新状态');changed++;
                return {recordId:change.record?Number(change.record.recordId):null,recordRevision:change.record?Number(change.record.recordRevision):null,valuesJson:JSON.stringify(change.editor.collect()),operationKey:change.operationKey};});
                return {collectionTaskId:Number(task.taskId),rowRevision:Number(task.rowRevision),records:records};});
            if(!changed)throw new Error('请先新增或编辑至少一条案例');
        }catch(e){$.modal.msgWarning(e.message||'请核对各案例内容');return;}
        busy=true;$.modal.loading('正在保存年度材料…');if(el('annualPackageSave'))el('annualPackageSave').disabled=true;
        $.ajax({url:endpoint('qc/annual-package/save'),type:'post',contentType:'application/json',dataType:'json',data:JSON.stringify({anchorTaskId:Number(data.anchorTaskId),requestKey:data.requestKey,members:members}),
            success:function(result){if(result&&result.code===0){QcReviewFeedback.saved('年度材料保存成功');}
                else $.modal.msgError(result&&result.msg?result.msg:'保存失败，本次案例均未变更，请核对后重试');},
            error:function(){$.modal.msgError('请求未确认完成，请刷新核对已登记案例，避免重复新增');},
            complete:function(){$.modal.closeLoading();busy=false;if(el('annualPackageSave'))el('annualPackageSave').disabled=false;}});
    };
    window.annualPackageBack=function(){if(busy||pending()){$.modal.msgWarning('正在处理材料，请稍候');return;}QcReviewFeedback.backToTasks();};
}());
