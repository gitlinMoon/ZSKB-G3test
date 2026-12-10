/* Shared field controls for package members. Each upload keeps the member task and field identity. */
(function () {
    'use strict';
    function node(tag, text) { var el=document.createElement(tag);if(text!==undefined)el.textContent=String(text);return el; }
    function parse(value, fallback) { if(value==null||value==='')return fallback;return typeof value==='string'?JSON.parse(value):value; }
    function endpoint(path) { return String(typeof ctx==='undefined'?'/':ctx).replace(/\/?$/,'/')+path.replace(/^\//,''); }
    function error(label, detail) { return new Error(label+'：'+detail); }
    function create(container, member, readOnly, instanceKey) {
        var task=member.task||{},taskId=Number(task.taskId),schema=parse(member.formJson,{}),values=parse(member.valuesJson,{}),controls=[],pending=0;
        if(!Number.isSafeInteger(taskId)||taskId<=0||schema.validationProfile!=='V3'||!Array.isArray(schema.fields)||!schema.fields.length)
            throw new Error('合并事项的表单配置不完整，请刷新后重试');
        var keys=new Set(),fields=schema.fields,attachments=member.attachments||[],instance=instanceKey==null?'':String(instanceKey);
        var businessDate=member.businessDate||(window.packageData&&window.packageData.businessDate)||(window.annualPackageData&&window.annualPackageData.businessDate)||'';
        var stars={},controlMap={};
        if(instance&&!/^[A-Za-z0-9_-]{1,80}$/.test(instance))throw new Error('表单记录标识无效，请刷新页面');
        if(schema.notice){var notice=node('p',schema.notice);notice.className='text-warning';container.appendChild(notice);}
        fields.forEach(function(field,index){
            if(!field||typeof field.key!=='string'||!/^[A-Za-z][A-Za-z0-9_]*$/.test(field.key)||keys.has(field.key))throw new Error('事项字段配置重复或无效');
            keys.add(field.key);var value=values[field.key],label=field.label||field.key,wrap=node('div'),caption=node('label',label);
            wrap.className='package-field';caption.htmlFor='package-'+taskId+(instance?'-'+instance:'')+'-'+index;
            var required=node('span','*');required.className='package-required';if(!field.required)required.style.display='none';caption.appendChild(required);stars[field.key]=required;
            wrap.appendChild(caption);container.appendChild(wrap);var collect;
            function input(type){var el=node('input');el.type=type;el.id=caption.htmlFor;el.className='form-control';el.disabled=readOnly;wrap.appendChild(el);return el;}
            if(['text','number','date'].indexOf(field.type)>=0){
                var scalar=input(field.type);scalar.value=value==null?'':String(value);if(field.type==='number'){scalar.min='0';scalar.step='1';}if(field.type==='date'&&businessDate){scalar.max=businessDate;}
                collect=function(){var v=scalar.value.trim();if(v==='')return undefined;if(field.type!=='number')return v;
                    if(!/^\d+$/.test(v)||!Number.isSafeInteger(Number(v)))throw error(label,'请填写有效的非负整数');return Number(v);};
            }else if(field.type==='datetime'){
                var dtInput=input('datetime-local');dtInput.value=value==null?'':String(value).trim().replace(' ','T').slice(0,16);if(businessDate){dtInput.max=businessDate+'T23:59';}
                collect=function(){var v=dtInput.value.trim();if(v==='')return undefined;return v.replace('T',' ').slice(0,16);};
            }else if(field.type==='textarea'){
                var area=node('textarea');area.id=caption.htmlFor;area.className='form-control';area.rows=3;area.value=value==null?'':String(value);area.disabled=readOnly;wrap.appendChild(area);
                collect=function(){var v=area.value.trim();return v===''?undefined:v;};
            }else if(field.type==='boolean'){
                var answers=[];[true,false].forEach(function(answer){var option=node('label'),radio=node('input');option.className='package-answer';radio.type='radio';radio.name=caption.htmlFor;radio.value=String(answer);radio.checked=value===answer;radio.disabled=readOnly;
                    radio.setAttribute('aria-label',label+'：'+(answer?'是':'否'));option.appendChild(radio);option.appendChild(node('span',answer?'是':'否'));wrap.appendChild(option);answers.push(radio);});
                collect=function(){return answers[0].checked?true:answers[1].checked?false:undefined;};
            }else if(field.type==='select'){
                if(!Array.isArray(field.options)||field.options.some(function(v){return typeof v!=='string';}))throw error(label,'选项配置无效');
                var select=node('select');select.id=caption.htmlFor;select.className='form-control';select.disabled=readOnly;
                var empty=node('option','请选择');empty.value='';select.appendChild(empty);field.options.forEach(function(v){var option=node('option',v);option.value=v;select.appendChild(option);});select.value=value==null?'':String(value);wrap.appendChild(select);
                collect=function(){var v=select.value;if(v==='')return undefined;if(field.options.indexOf(v)<0)throw error(label,'请选择有效选项');return v;};
            }else if(field.type==='table'){
                if(!Array.isArray(field.columns)||!field.columns.length)throw error(label,'表格列配置无效');
                var scroll=node('div'),table=node('table'),head=node('thead'),header=node('tr'),body=node('tbody'),rows=[];scroll.className='package-table-scroll';table.className='package-table';
                field.columns.forEach(function(name){header.appendChild(node('th',name));});if(!readOnly)header.appendChild(node('th','操作'));head.appendChild(header);table.appendChild(head);table.appendChild(body);scroll.appendChild(table);wrap.appendChild(scroll);
                function addRow(cells){var row=node('tr'),inputs=[];field.columns.forEach(function(name,column){var cell=node('td'),el=node('input');el.type=field.column_types&&field.column_types[column]==='date'?'date':'text';if(el.type==='date'&&businessDate)el.max=businessDate;el.disabled=readOnly;el.value=cells[column]==null?'':String(cells[column]);el.setAttribute('aria-label',label+'：'+name);cell.appendChild(el);row.appendChild(cell);inputs.push(el);});
                    var entry={element:row,inputs:inputs};rows.push(entry);if(!readOnly){var action=node('td'),remove=node('button','删除');remove.type='button';remove.className='btn btn-default btn-xs';remove.addEventListener('click',function(){rows.splice(rows.indexOf(entry),1);row.remove();});action.appendChild(remove);row.appendChild(action);}body.appendChild(row);}
                if(value!=null&&!Array.isArray(value))throw error(label,'已保存的表格格式无效');(value||[]).forEach(function(row){if(!Array.isArray(row)||row.length!==field.columns.length)throw error(label,'已保存的表格列数不一致');addRow(row);});
                if(!readOnly){var add=node('button',field.key==='system_changes'?'增加系统':'增加一行');add.type='button';add.className='btn btn-default btn-sm';add.addEventListener('click',function(){addRow([]);});wrap.appendChild(add);}
                collect=function(){var data=[];rows.forEach(function(row){var cells=row.inputs.map(function(el){return el.value.trim();});if(cells.some(function(v){return v!=='';}))data.push(cells);});return data;};
            }else if(field.type==='file'||field.type==='photo'){
                var files=[],list=node('div'),status=node('p');list.className='package-files';status.className='package-upload-status';
                if(value!=null&&!Array.isArray(value))throw error(label,'已保存的附件格式无效');
                (value||[]).forEach(function(id){if(!Number.isSafeInteger(id)||id<=0)throw error(label,'已保存的附件编号无效');var meta=attachments.find(function(a){return Number(a.attId)===id&&a.fieldKey===field.key;});files.push({attId:id,fileName:meta?meta.fileName:'已留存附件'});});
                function render(){list.textContent='';files.forEach(function(file,index){var item=node('span'),link=node('a',file.fileName||'附件');item.className='package-attachment';link.href=endpoint('qc/task/att/'+file.attId);link.target='_blank';link.rel='noopener noreferrer';item.appendChild(link);
                    if(/\.(png|jpe?g|gif|bmp|pdf)$/i.test(file.fileName||'')){var preview=node('a',' 预览');preview.href=endpoint('qc/task/att/'+file.attId+'/preview');preview.target='_blank';preview.rel='noopener noreferrer';item.appendChild(preview);}
                    if(!readOnly){var remove=node('button','移除');remove.type='button';remove.setAttribute('aria-label','从本轮材料移除'+(file.fileName||'附件'));remove.addEventListener('click',function(){files.splice(index,1);render();});item.appendChild(remove);}list.appendChild(item);});}
                if(!readOnly){var upload=input('file');upload.multiple=true;if(field.type==='photo')upload.accept='.bmp,.gif,.jpg,.jpeg,.png';
                    upload.addEventListener('change',function(){Array.from(upload.files||[]).forEach(function(file){
                        var payload=new FormData();payload.append('taskId',String(taskId));payload.append('fieldKey',field.key);payload.append('file',file);pending++;status.textContent='正在上传，请稍候…';
                        $.ajax({url:endpoint('qc/task/upload'),type:'post',data:payload,processData:false,contentType:false,dataType:'json',
                            success:function(result){var id=result&&Number(result.attId);if(!result||result.code!==0||!Number.isSafeInteger(id)||id<=0){$.modal.msgError(result&&result.msg?result.msg:'附件上传失败，请重试');return;}
                                if(!files.some(function(f){return f.attId===id;}))files.push({attId:id,fileName:result.fileName||file.name});render();},
                            error:function(){$.modal.msgError('附件上传失败，请确认登录状态后重试');},
                            complete:function(){pending--;status.textContent=pending?'正在上传，请稍候…':'上传处理完成';}});
                    });upload.value='';});
                }
                wrap.appendChild(list);wrap.appendChild(status);var fileTip=node('p',(field.type==='photo'?'图片支持 JPG、PNG、GIF、BMP。':'支持常用图片、Office文档、PDF、TXT、压缩包及指定视频。')+'单个文件上限：'+(member.uploadMaxSize||'以系统配置为准')+'。');fileTip.className='package-tip';wrap.appendChild(fileTip);render();
                collect=function(){return files.map(function(file){return file.attId;});};
            }else throw error(label,'暂不支持该字段类型，请联系管理员');
            if(field.tip){var tip=node('p',field.tip);tip.className='package-tip';wrap.appendChild(tip);}
            var ctrl={field:field,label:label,collect:collect,wrap:wrap};controls.push(ctrl);controlMap[field.key]=ctrl;
        });
        function safeVal(key){if(!controlMap[key])return undefined;try{return controlMap[key].collect();}catch(e){return undefined;}}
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
        function conditionFor(key) {
            return conditionalField(key, function (parent) { return keys.has(parent); }, function (parent) { return safeVal(parent) === true; });
        }
        function syncStars(){
            if(stars.dwtg_ledger)stars.dwtg_ledger.style.display=(Number(safeVal('dwtg_out'))>0||Number(safeVal('dwtg_auth'))>0)?'':'none';
            if (stars.qxqd_ledger) stars.qxqd_ledger.style.display = Number(safeVal('qxqd_cnt')) > 0 ? '' : 'none';
            if(stars.pldc_ledger)stars.pldc_ledger.style.display=(Number(safeVal('pldc_cnt'))>0)?'':'none';
            controls.forEach(function (control) {
                var key = control.field.key, condition = conditionFor(key);
                if (condition === null) return;
                control.wrap.hidden = !condition;
                stars[key].style.display = condition ? '' : 'none';
            });
            if(stars.lzd_hr)stars.lzd_hr.style.display=(safeVal('hr_linkage')!==false)?'':'none';
        }
        container.addEventListener('input',syncStars);container.addEventListener('change',syncStars);syncStars();
        return {
            taskId:taskId,
            pending:function(){return pending;},
            collect:function(){if(readOnly)throw new Error('当前合并材料仅供查看');if(pending)throw new Error('附件仍在上传，请等待全部上传完成');var result=Object.create(null);
                controls.forEach(function(control){
                    var condition = conditionFor(control.field.key);
                    if (condition === false) return;
                    var value=control.collect();var required=control.field.required===true || condition === true;
                    if(required&&(value===undefined||Array.isArray(value)&&value.length===0))throw error(control.label,'请完成必填内容');
                    if(value!==undefined)result[control.field.key]=value;});
                ['pldc_ledger','dwtg_ledger'].forEach(function(key){if(!keys.has(key))return;var required=key==='pldc_ledger'?Number(result.pldc_cnt)>0:Number(result.dwtg_out)>0||Number(result.dwtg_auth)>0;if(required&&(!Array.isArray(result[key])||!result[key].length))throw new Error('业务数量非0时必须上传对应台账');});
                if(keys.has('lzd_hr')&&result.hr_linkage!==false&&(!Array.isArray(result.lzd_hr)||!result.lzd_hr.length))throw new Error('已建立HR联动机制时必须上传本例HR通知及处理时间证明');
                if (keys.has('qxqd_ledger') && Number(result.qxqd_cnt) > 0 && !(result.qxqd_ledger || []).length) {
                    throw new Error('权利请求笔数大于0时必须上传权利请求/答复台账');
                }
                if (keys.has('qxqd_cnt') && result.qxqd_cnt != null) {
                    var qxqdSum = (Number(result.qxqd_ok) || 0) + (Number(result.overdues) || 0) + (Number(result.unexplained_refusals) || 0);
                    if (qxqdSum > Number(result.qxqd_cnt)) throw new Error('按期答复数、已超期请求数与拒绝未说明理由次数之和不能大于权利请求笔数');
                }
                return result;
            }
        };
    }
    window.QcPackageFields={create:create};
}());
