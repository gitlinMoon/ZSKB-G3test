(function(root){
    'use strict';
    function textCell(row,value){var cell=document.createElement('td');cell.textContent=value==null?'—':String(value);row.appendChild(cell);return cell;}
    root.QcScheduleView={executionResult:function(result){
        var labels=[['reminders','提醒生成'],['frozen','材料冻结'],['sampledCohorts','抽样批次'],['assigned','复核分派'],['sealedYears','年度封分']];
        if(!result||labels.some(function(entry){return !Number.isSafeInteger(result[entry[0]])||result[entry[0]]<0;}))return '处理已完成，请进入任务及复核列表核对结果。';
        return '本次处理：'+labels.map(function(entry){return entry[1]+' '+result[entry[0]];}).join('，')+'。';
    },reminders:function(container,rows,ctx){
        if(!Array.isArray(rows)||!rows.length){container.textContent='暂无到期的填报提醒';return;}
        if(rows.some(function(item){return !item||typeof item!=='object';})){container.textContent='提醒数据未完整加载，请刷新后重试';return;}
        var base=String(ctx||'/').replace(/\/?$/,'/');
        var table=document.createElement('table');table.className='table table-bordered';
        var head=document.createElement('tr');['机构','事项','检查批次','提醒日','正常截止','最终截止','状态','操作'].forEach(function(label){var th=document.createElement('th');th.textContent=label;head.appendChild(th);});
        table.appendChild(head);
        rows.forEach(function(item){var row=document.createElement('tr');
            [item.orgName,item.itemName,item.periodLabel,item.remindDate,item.normalDue,item.finalDue,item.taskStatus].forEach(function(value){textCell(row,value);});
            var cell=textCell(row,'');var id=Number(item.taskId);
            if(Number.isSafeInteger(id)&&id>0){var link=document.createElement('a');link.href=base+'qc/task/fill/'+id;link.setAttribute('data-qc-tab','质控填报');link.textContent='查看任务';cell.appendChild(link);}
            table.appendChild(row);
        });container.replaceChildren(table);
    }};
})(window);
