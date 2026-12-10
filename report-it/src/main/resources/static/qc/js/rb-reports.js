(function(root){
    'use strict';
    var data=root.rbReportData;if(!data)return;
    var editable=data.editable===true,calendar=data.calendar,values=data.values||{},rows=[],majorFiles=[],pending=0,busy=false,lastPayload=null,requestKey=data.requestKey;
    var doc=root.document,nodes={};['reports','calendar-summary','progress','add','major-expected','major-closed','major-req','major-files','major-upload','note','message','upload-status','submit'].forEach(function(id){nodes[id]=doc.getElementById('rb-'+id);});
    function syncMajorRequirement(){var exp=Number(nodes['major-expected'].value);if(nodes['major-req'])nodes['major-req'].style.display=(exp>0)?'':'none';if(nodes['major-closed']&&Number.isFinite(exp)&&exp>=0)nodes['major-closed'].max=String(Math.floor(exp));}
    var attachmentMap={};(data.attachments||[]).forEach(function(att){var id=Number(att.attId);if(validId(id))attachmentMap[id]={id:id,name:String(att.fileName||'证明材料')};});
    function validId(id){return Number.isSafeInteger(id)&&id>0;}
    function text(tag,value){var element=doc.createElement(tag);element.textContent=String(value==null?'':value);return element;}
    function clear(node){node.textContent='';}
    function error(message){nodes.message.textContent=String(message||'操作未完成');}
    function filesFor(csv){return String(csv||'').split(',').filter(Boolean).map(function(id){id=Number(id);if(!validId(id))throw new Error('历史报告附件记录不完整，请联系运维核对');return attachmentMap[id]||{id:id,name:'证明材料暂不可用'};});}
    function uniqueKey(){return root.crypto&&root.crypto.randomUUID?root.crypto.randomUUID():'rb_'+Date.now()+'_'+Math.random().toString(36).slice(2);}
    function available(type){return (calendar.periods||[]).filter(function(period){return period.type===type&&period.periodEnd<=data.businessDate;});}
    function option(select,value,label){var item=text('option',label);item.value=value;select.appendChild(item);}
    function fileList(node,files,onRemove){clear(node);files.forEach(function(file,index){var line=text('span','');var link=text('a',file.name);link.href=(root.ctx||'/')+'qc/task/att/'+file.id;link.target='_blank';link.rel='noopener noreferrer';line.appendChild(link);
        if(/\.(png|jpe?g|gif|bmp|pdf)$/i.test(file.name)){var preview=text('a',' 预览');preview.href=link.href+'/preview';preview.target='_blank';preview.rel='noopener noreferrer';line.appendChild(preview);}
        if(editable&&onRemove){var remove=text('button','移除附件');remove.type='button';remove.className='btn btn-link btn-xs';remove.disabled=pending>0||busy;remove.addEventListener('click',function(){if(pending||busy)return;onRemove(index);});line.appendChild(remove);}node.appendChild(line);});}
    function refreshProgress(){nodes.progress.textContent='本轮已登记 '+rows.length+' 件／本季应报 '+calendar.expectedReports+' 件（提交后由系统重新核对）';nodes['upload-status'].textContent=pending?'正在上传 '+pending+' 个附件，请等待完成。':'';if(nodes.submit)nodes.submit.disabled=busy||pending>0;if(nodes.add)nodes.add.disabled=busy||pending>0||rows.length>=calendar.expectedReports;}
    function upload(input,field,files,done){if(!editable||busy)return;var selected=Array.from(input.files||[]);input.value='';selected.forEach(function(file){if(!file||!file.size){error('不能上传空文件');return;}pending++;refreshProgress();var form=new root.FormData();form.append('taskId',data.taskId);form.append('fieldKey',field);form.append('file',file);
        root.$.ajax({url:(root.ctx||'/')+'qc/task/upload',type:'post',dataType:'json',data:form,processData:false,contentType:false,success:function(response){root.QcReviewFeedback.handle(response,function(){var id=Number(response.attId);if(!validId(id)){error('上传响应不完整，请重试');return;}if(!files.some(function(existing){return existing.id===id;}))files.push({id:id,name:String(response.fileName||file.name||'证明材料')});done();});},error:root.QcReviewFeedback.handleError,complete:function(){pending--;render();}});
    });}
    function render(){clear(nodes.reports);rows.forEach(function(row,index){var card=text('article','');card.className='rb-report';var heading=text('div','');heading.className='rb-report-heading';heading.appendChild(text('strong','第 '+(index+1)+' 件'));
        var type=doc.createElement('select');type.className='form-control';type.setAttribute('aria-label','报告类型');option(type,'','请选择报告类型');option(type,'WEEKLY','周报');option(type,'MONTHLY','月报');type.value=row.type;
        var periods = available(row.type);
        var emptyPeriods = !!row.type && periods.length === 0;
        var reportType = row.type === 'WEEKLY' ? '周报' : '月报';
        var end=doc.createElement('select');end.className='form-control';end.setAttribute('aria-label','报告所属期');
        option(end, '', emptyPeriods ? '当前业务日尚无已结束的' + reportType + '期' : '请选择报告所属期');
        periods.forEach(function(period){option(end,period.periodEnd,period.label);});end.value=row.periodEnd;
        type.disabled=!editable||busy||pending>0||row.files.length>0;end.disabled=!editable||busy||pending>0||!row.type||emptyPeriods||row.files.length>0;
        type.addEventListener('change',function(){if(type.disabled)return;row.type=type.value;row.periodEnd='';render();});end.addEventListener('change',function(){if(end.disabled)return;row.periodEnd=end.value;});heading.appendChild(type);heading.appendChild(end);
        if(editable){var remove=text('button','删除此件');remove.type='button';remove.className='btn btn-link';remove.disabled=busy||pending>0;remove.addEventListener('click',function(){if(busy||pending)return;rows.splice(index,1);render();});heading.appendChild(remove);}card.appendChild(heading);
        if (emptyPeriods) {
            var firstPeriod = (calendar.periods || []).find(function(period) { return period.type === row.type; });
            var hint = text('p', '当前业务日（' + data.businessDate + '）尚无已结束的' + reportType + '期。' +
                (firstPeriod ? '最早可选期将于 ' + firstPeriod.periodEnd + ' 结束后开放（未结束报告期不可提前填报）。' : '本季没有安排此类报告期。'));
            hint.className = 'help-block rb-meta';
            card.appendChild(hint);
        }
        var list=text('div','');list.className='rb-files';fileList(list,row.files,function(i){row.files.splice(i,1);render();});card.appendChild(list);
        if(editable){var input=doc.createElement('input');input.type='file';input.multiple=true;input.disabled=busy||pending>0;input.setAttribute('aria-label','上传本期报告证明材料');input.addEventListener('change',function(){if(!row.type||!row.periodEnd){error('请先选择本件报告类型和所属期，再上传证明材料');input.value='';return;}upload(input,'report_files',row.files,render);});card.appendChild(input);}nodes.reports.appendChild(card);
    });fileList(nodes['major-files'],majorFiles,function(index){majorFiles.splice(index,1);render();});refreshProgress();}
    function integer(input,label){var value=String(input.value).trim();if(!/^\d+$/.test(value)||!Number.isSafeInteger(Number(value))||Number(value)>2147483647)throw new Error(label+'须为有效非负整数');return Number(value);}
    function collect(){if(!editable)throw new Error('当前材料只读');if(pending)throw new Error('附件正在上传，请等待完成');var keys={},ids={},reports=[],proof=[];
        rows.forEach(function(row){if(!available(row.type).some(function(period){return period.periodEnd===row.periodEnd;}))throw new Error('请选择本季已结束的报告类型和所属期');var key=row.type+':'+row.periodEnd;if(keys[key])throw new Error('同一周报或月报期间只能登记一件');keys[key]=true;if(!row.files.length)throw new Error('每件报告至少上传一份证明材料');var own=[];row.files.forEach(function(file){if(!validId(file.id)||ids[file.id])throw new Error('同一附件不能重复用于不同报告期');ids[file.id]=true;own.push(file.id);proof.push(file.id);});reports.push([row.type,row.periodEnd,own.sort(function(a,b){return a-b;}).join(',')]);});
        var expected=integer(nodes['major-expected'],'实际应闭环数'),closed=integer(nodes['major-closed'],'已闭环数');if(closed>expected)throw new Error('已闭环数不能大于实际应闭环数');if(expected>0&&!majorFiles.length)throw new Error('实际应闭环数大于0时，必须上传重大问题闭环证明材料');var major=[];majorFiles.forEach(function(file){if(!validId(file.id)||ids[file.id])throw new Error('报告和重大问题证明不能重复引用同一附件');ids[file.id]=true;major.push(file.id);});
        return {reports:reports,report_files:proof.sort(function(a,b){return a-b;}),major_expected:expected,major_closed:closed,major:major.sort(function(a,b){return a-b;}),material_note:String(nodes.note.value||'')};
    }
    function submit(){if(!editable||busy)return;var payload;try{payload=JSON.stringify(collect());}catch(failure){error(failure.message);return;}if(lastPayload!==null&&lastPayload!==payload)requestKey=uniqueKey();lastPayload=payload;busy=true;error('');render();
        root.$.ajax({url:(root.ctx||'/')+'qc/task/submit',type:'post',dataType:'json',contentType:'application/json',data:JSON.stringify({taskId:data.taskId,rowRevision:data.rowRevision,requestKey:requestKey,valuesJson:payload}),success:function(response){root.QcReviewFeedback.handle(response,function(){root.$.operate.successTabCallback({code:0,msg:'提交成功，材料已保存；最终截止后按本季规则初判和抽样。'});});},error:root.QcReviewFeedback.handleError,complete:function(){busy=false;render();}});
    }
    try{(values.reports||[]).forEach(function(row){rows.push({type:String(row[0]||''),periodEnd:String(row[1]||''),files:filesFor(row[2])});});majorFiles=(values.major||[]).map(function(id){id=Number(id);return attachmentMap[id]||{id:id,name:'证明材料暂不可用'};});}catch(failure){editable=false;error(failure.message);}
    nodes['major-expected'].value=values.major_expected==null?'0':String(values.major_expected);nodes['major-closed'].value=values.major_closed==null?'0':String(values.major_closed);nodes.note.value=values.material_note||'';
    nodes['calendar-summary'].textContent=calendar.year+'年第'+calendar.quarter+'季：'+calendar.from+'—'+calendar.through+'；周报 '+calendar.weeklyReports+' 件，月报 '+calendar.monthlyReports+' 件，共 '+calendar.expectedReports+' 件。周报以周日归属，月报以完整自然月月末归属。';
    if(editable){if(nodes.add)nodes.add.addEventListener('click',function(){if(busy||pending||rows.length>=calendar.expectedReports)return;rows.push({type:'',periodEnd:'',files:[]});render();});if(nodes['major-upload'])nodes['major-upload'].addEventListener('change',function(){upload(this,'major',majorFiles,render);});if(nodes.submit)nodes.submit.addEventListener('click',submit);if(nodes['major-expected'])nodes['major-expected'].addEventListener('input',syncMajorRequirement);if(nodes['major-expected'])nodes['major-expected'].addEventListener('change',syncMajorRequirement);}
    syncMajorRequirement();
    root.QcRbReports={collect:collect};render();
})(window);
