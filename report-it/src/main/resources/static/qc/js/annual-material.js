(function () {
    'use strict';
    var data=window.annualMaterialData;
    if(!data)return;
    var schema=JSON.parse(data.formJson||'{}'),editing=null,files={},saving=false,pending=0;
    function display(v){return v===true?'是':v===false?'否':v==null||v===''?'未填写':typeof v==='object'?JSON.stringify(v):String(v);}
    function url(path){return ctx.replace(/\/$/,'')+path;}
    function proofLink(a){return $('<a>').attr({href:url(a.url),target:'_blank',rel:'noopener noreferrer'}).text(a.fileName||'附件');}
    function showValue(parent,field,values,attachments){
        var box=$('<div>').addClass('annual-field');$('<strong>').text(field.label||field.key).appendTo(box);
        var value=values[field.key];
        if(field.type==='file'||field.type==='photo'){
            var relevant=(attachments||[]).filter(function(a){return a.fieldKey===field.key;});
            if(!relevant.length)$('<p>').text('未提交附件').appendTo(box);
            relevant.forEach(function(a){box.append(' ').append(proofLink(a));});
        }else if(field.type==='table'){
            var table=$('<table>'),head=$('<tr>'),body=$('<tbody>');
            (field.columns||[]).forEach(function(c){$('<th>').text(c).appendTo(head);});
            $('<thead>').append(head).appendTo(table);
            (Array.isArray(value)?value:[]).forEach(function(cells){var row=$('<tr>');(field.columns||[]).forEach(function(c,i){$('<td>').text(display(cells[i])).appendTo(row);});body.append(row);});
            $('<div>').addClass('annual-table').append(table.append(body)).appendTo(box);
        }else $('<p>').addClass('annual-value').text(display(value)).appendTo(box);
        parent.append(box);
    }
    function renderRecords(){
        var records=data.records||[];
        if(!records.length)$('<p>').text('尚未登记业务记录。').appendTo('#annualRecords');
        records.forEach(function(record,index){
            var card=$('<div>').addClass('annual-record').attr('id','annual-record-'+record.recordId);
            var state=record.locked?'已复核定档':record.pendingReview?'待抽验，材料暂时锁定':record.awaitingStageArchive?'阶段归档中，本条暂时锁定':record.withdrawn?'已撤回':'已登记';
            $('<h4>').text('记录 '+(index+1)+' · '+state).appendTo(card);
            var form=JSON.parse(record.formJson||record.formSnapshotJson||'{}'),values=JSON.parse(record.valuesJson||'{}');
            (form.fields||[]).forEach(function(field){showValue(card,field,values,record.attachments);});
            if(record.canEdit&&data.canWrite){
                $('<button>').attr({type:'button'}).addClass('btn btn-info btn-sm').text(record.withdrawn?'重新提交本记录':'编辑本记录').on('click',function(){edit(record);}).appendTo(card);
                if(!record.withdrawn)$('<button>').attr({type:'button'}).addClass('btn btn-warning btn-sm').text('撤回本记录').on('click',function(){withdraw(record);}).appendTo(card);
            }
            card.appendTo('#annualRecords');
        });
    }
    function fileList(target,key){
        target.empty();(files[key]||[]).forEach(function(a){
            var item=$('<p>').append(proofLink(a));
            $('<button>').attr({type:'button'}).addClass('btn btn-link btn-xs').text('移除').on('click',function(){files[key]=files[key].filter(function(v){return v.attId!==a.attId;});fileList(target,key);}).appendTo(item);
            item.appendTo(target);
        });
    }
    function tableRow(body,field,cells){
        var row=$('<tr>');(field.columns||[]).forEach(function(c,i){var inp=$('<input>').attr({type:field.column_types&&field.column_types[i]==='date'?'date':'text'}).addClass('form-control').val(cells[i]||'');if(inp.attr('type')==='date'&&data.businessDate)inp.attr('max',data.businessDate);$('<td>').append(inp).appendTo(row);});
        $('<td>').append($('<button>').attr({type:'button'}).addClass('btn btn-link').text('删除').on('click',function(){row.remove();})).appendTo(row);body.append(row);
    }
    function syncAnnualConditionalStars(){
        var lzdStar=$('#annualFields [data-req-star="lzd_hr"]');
        if(!lzdStar.length)return;
        var linkageVal=$('#annualFields [data-field-key="hr_linkage"] [data-value]').val();
        lzdStar.toggle(window.QcFormRules.ledgerRequiredKeys.lzd_hr(function () { return linkageVal !== 'false'; }));
    }
    function edit(record){
        if(!data.canWrite||saving||pending)return;
        editing=record||null;files={};$('#annualFields').empty();
        var values=record?JSON.parse(record.valuesJson||'{}'):{};
        (record&&record.attachments||[]).forEach(function(a){if(!files[a.fieldKey])files[a.fieldKey]=[];files[a.fieldKey].push(a);});
        $('#annualEditorTitle').text(record?'编辑本条未定档记录':'新增一条真实业务记录');
        (schema.fields||[]).forEach(function(field){
            var group=$('<div>').addClass('annual-field').attr('data-field-key',field.key).data('field',field),value=values[field.key];
            var lbl=$('<label>').text(field.label||field.key);
            var star=$('<span>').addClass('text-danger').attr('data-req-star',field.key).css('margin-left','3px').text('*');
            if(!field.required)star.hide();
            lbl.append(star).appendTo(group);
            var control;
            if(field.type==='boolean'){
                control=$('<select>').append($('<option>').val('').text('请选择')).append($('<option>').val('true').text('是')).append($('<option>').val('false').text('否')).val(value==null?'':String(value));
                if(field.key==='hr_linkage')control.on('change',syncAnnualConditionalStars);
            }else if(field.type==='select'){
                control=$('<select>').append($('<option>').val('').text('请选择'));
                (field.options||[]).forEach(function(o){var v=typeof o==='object'?o.value:o;control.append($('<option>').val(v).text(typeof o==='object'?o.label:o));});control.val(value==null?'':value);
            }else if(field.type==='textarea')control=$('<textarea>').attr({rows:3}).val(value||'');
            else if(field.type==='file'||field.type==='photo'){
                var list=$('<div>').addClass('annual-files');fileList(list,field.key);
                control=$('<input>').attr({type:'file',multiple:true});
                if(field.type==='photo')control.attr('accept','.png,.jpg,.jpeg,.gif,.bmp');
                control.on('change',function(){Array.from(this.files||[]).forEach(function(file){
                    pending++;var body=new FormData();body.append('file',file);body.append('fieldKey',field.key);body.append('taskId',data.task.taskId);
                    $.ajax({url:ctx+'qc/task/upload',type:'post',data:body,processData:false,contentType:false,dataType:'json',
                        success:function(r){if(r&&r.code===0&&r.attId){if(!files[field.key])files[field.key]=[];files[field.key].push({attId:r.attId,fileName:r.fileName,url:r.url,fieldKey:field.key});fileList(list,field.key);}else $.modal.msgError(r&&r.msg?r.msg:'上传失败');},
                        error:function(){$.modal.msgError('上传失败，请确认登录和网络状态');},complete:function(){pending--;}});
                });this.value='';});group.append(control,list);control=null;
            }else if(field.type==='table'){
                var table=$('<table>'),head=$('<tr>'),body=$('<tbody>');(field.columns||[]).forEach(function(c){$('<th>').text(c).appendTo(head);});
                head.append($('<th>').text('操作'));table.append($('<thead>').append(head),body);
                (Array.isArray(value)&&value.length?value:[[]]).forEach(function(cells){tableRow(body,field,cells);});
                group.append($('<div>').addClass('annual-table').append(table));
                group.append($('<button>').attr({type:'button'}).addClass('btn btn-link').text('增加一行').on('click',function(){tableRow(body,field,[]);}));control=null;
            }else if(field.type==='datetime'){
                var dtVal=value==null?'':String(value).trim().replace(' ','T').slice(0,16);
                control=$('<input>').attr({type:'datetime-local'}).val(dtVal);
                if(data.businessDate)control.attr('max',data.businessDate+'T23:59');
            }else{
                control=$('<input>').attr({type:['number','date'].includes(field.type)?field.type:'text'}).val(value==null?'':value);
                if(field.type==='date'&&data.businessDate)control.attr('max',data.businessDate);
            }
            if(control)group.append(control.addClass('form-control').attr('data-value','1'));
            if(field.tip)$('<p>').text(field.tip).appendTo(group);
            $('#annualFields').append(group);
        });
        syncAnnualConditionalStars();
        var editor = $('#annualEditor').show();
        editor[0].scrollIntoView({block:'start'});
        editor.find('select,input:not([type=file]),textarea').first().trigger('focus');
    }
    function collect(){
        var values={},missing=[];
        $('#annualFields>.annual-field').each(function(){var group=$(this),field=group.data('field'),value;
            if(field.type==='file'||field.type==='photo')value=(files[field.key]||[]).map(function(a){return a.attId;});
            else if(field.type==='table'){value=[];group.find('tbody tr').each(function(){var row=[];$(this).find('input').each(function(){row.push(this.value.trim());});if(row.some(function(c){return c!=='';}))value.push(row);});}
            else if(field.type==='datetime'){value=(group.find('[data-value]').val()||'').trim().replace('T',' ').slice(0,16);}
            else{value=group.find('[data-value]').val();if(typeof value==='string')value=value.trim();if(field.type==='boolean')value=value===''?null:value==='true';}
            if(field.required&&(value==null||value===''||(Array.isArray(value)&&value.length===0)))missing.push(field.label||field.key);
            if(value!=null&&value!=='')values[field.key]=value;
        });
        if(data.task&&data.task.itemCode==='LZDG'&&window.QcFormRules.ledgerRequiredKeys.lzd_hr(function (key) { return values[key]; })&&(!Array.isArray(values.lzd_hr)||values.lzd_hr.length===0)){
            missing.push('本例HR通知及处理时间证明');
        }
        return {values:values,missing:missing};
    }
    function save(){
        if(!data.canWrite||saving)return;if(pending){$.modal.msgWarning('附件上传中，请稍候');return;}
        var result=collect();if(result.missing.length){$.modal.msgWarning('请补全：'+result.missing.join('、'));return;}
        saving=true;$('#annualSave').prop('disabled',true).text('正在保存…');
        $.ajax({url:ctx+'qc/annual/record',type:'post',contentType:'application/json',dataType:'json',
            data:JSON.stringify({collectionTaskId:data.task.taskId,recordId:editing?editing.recordId:null,recordRevision:editing?editing.recordRevision:null,
                collectionRevision:data.task.rowRevision,requestKey:data.requestKey,valuesJson:JSON.stringify(result.values)}),
            success:function(r){if(r&&r.code===0){var id = r.data && r.data.recordId; if(id) window.location.hash='annual-record-'+id; QcReviewFeedback.saved('本条记录保存成功');}else $.modal.msgError(r&&r.msg?r.msg:'保存失败，请刷新后重试');},
            error:function(){$.modal.msgError('请求失败，已填写内容保留，请确认网络后重试');},
            complete:function(){saving=false;$('#annualSave').prop('disabled',false).text('保存本条记录');}});
    }
    function withdraw(record){
        if(!record.canEdit||!data.canWrite||saving)return;
        $.modal.confirm('撤回本条记录？原材料和历史仍会保留。',function(){
            saving=true;$.ajax({url:ctx+'qc/annual/record/withdraw',type:'post',contentType:'application/json',dataType:'json',
                data:JSON.stringify({collectionTaskId:data.task.taskId,recordId:record.recordId,recordRevision:record.recordRevision}),
                success:function(r){if(r&&r.code===0)window.location.reload();else $.modal.msgError(r&&r.msg?r.msg:'撤回失败');},
                error:function(){$.modal.msgError('撤回失败，请确认网络后重试');},complete:function(){saving=false;}});
        });
    }
    function renderDeclaration(){
        if(!data.task||data.task.itemCode!=='ZHLC')return;
        var target=$('#annualDeclarationBody'),allowed=['新增','变更','禁用'];
        var declaration=data.declarationSnapshot!=null?data.declarationSnapshot:data.declaration;
        if(!declaration||!Array.isArray(declaration.types)||typeof declaration.note!=='string'
                ||!Number.isSafeInteger(declaration.revision)||declaration.revision<0
                ||declaration.types.some(function(value,index,all){return !allowed.includes(value)||all.indexOf(value)!==index;})){
            $('<p>').addClass('text-warning').text('声明尚未加载或数据不完整，请刷新后核对；当前未默认选择任何类型。').appendTo(target);return;
        }
        var editable=data.canWrite===true&&!data.frozenSnapshot&&data.declarationSnapshot==null;
        if(!editable){
            $('<p>').text(declaration.types.length?'声明全年未发生：'+declaration.types.join('、'):'未声明任何类型全年未发生。').appendTo(target);
            $('<p>').addClass('annual-value').text(declaration.note||'未填写说明。').appendTo(target);
            $('<p>').text('声明版本 '+declaration.revision+'；仅供查看，不改变已登记案例或材料。').appendTo(target);return;
        }
        var entries=[];
        allowed.forEach(function(type){
            var label=$('<label>').addClass('checkbox-inline');
            var input=$('<input>').attr({type:'checkbox',value:type}).prop('checked',declaration.types.includes(type));
            label.append(input).append($('<span>').text(type));target.append(label);entries.push({type:type,input:input});
        });
        var note=$('<textarea>').attr({rows:3,maxlength:1000}).addClass('form-control').val(declaration.note);
        $('<label>').text('声明说明').appendTo(target);target.append(note);
        $('<p>').text('未勾选表示未声明该类型全年未发生；保存空选项不会清空或撤回已提交案例。').appendTo(target);
        var saveButton=$('<button>').attr({type:'button',id:'annualDeclarationSave'}).addClass('btn btn-primary').text('保存年度声明');
        saveButton.on('click',function(){
            if(!editable||saving)return;if(pending){$.modal.msgWarning('附件上传中，请稍后保存声明');return;}
            var types=entries.filter(function(entry){return entry.input.prop('checked')===true;}).map(function(entry){return entry.type;});
            saving=true;saveButton.prop('disabled',true);
            $.ajax({url:ctx+'qc/annual/declaration',type:'post',contentType:'application/json',dataType:'json',
                data:JSON.stringify({collectionTaskId:data.task.taskId,types:types,note:note.val().trim(),rowRevision:data.task.rowRevision}),
                success:function(result){if(result&&result.code===0)window.location.reload();else $.modal.msgError(result&&result.msg?result.msg:'声明保存失败，请刷新后重试');},
                error:function(){$.modal.msgError('声明保存失败，已填写内容保留，请确认网络后重试');},
                complete:function(){saving=false;saveButton.prop('disabled',false);}});
        });target.append(saveButton);
    }
    $('#annualAdd').on('click',function(){edit(null);});$('#annualSave').on('click',save);
    $('#annualCancel').on('click',function(){if(!saving&&!pending)$('#annualEditor').hide();});renderRecords();renderDeclaration();
}());
