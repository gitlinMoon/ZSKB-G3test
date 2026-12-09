(function(root) {
    'use strict';
    root.QcConfig = {
        escape: function(value) {
            return String(value == null ? '' : value).replace(/[&<>"']/g,function(c){return {'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c];});
        },
        fetch: function(url,done) {
            root.$.ajax({url:url,type:'post',dataType:'json',success:function(result){
                root.QcReviewFeedback.handle(result,function(){
                    if(!result.data){root.$.modal.msgError('记录不存在，请刷新列表');return;}
                    done(result.data);
                });
            },error:root.QcReviewFeedback.handleError});
        },
        statusPrompt: function(status) {
            return String(status)==='0' ? '确认停用该机构？停用后不再参与新任务生成，已有任务与材料保留。'
                : '确认启用该机构？启用后将按年度排程参与后续任务生成。';
        },
        ruleHtml: function(data) {
            var item=data.item,labels=data.fieldLabels||{},esc=root.QcConfig.escape;
            var html='<div style="padding:16px 20px;line-height:1.8"><h4>'+esc(item.code+' '+item.name)+'</h4>'+
                '<p>事项满分：'+Number(item.score).toFixed(2)+' 分；判分方式：到期冻结初判＋60%抽样人工复核</p>';
            var rule;
            try { rule=item.ruleJson?JSON.parse(item.ruleJson):{}; }
            catch(e) { return html+'<p>当前规则配置无法解析，请联系维护人员核对。</p></div>'; }
            function description(value) {
                var text=String(value||'');
                Object.keys(labels).sort(function(a,b){return b.length-a.length;}).forEach(function(key){
                    text=text.split(key).join(labels[key]||key);
                });
                return esc(text);
            }
            function section(title,rows) {
                if(!rows.length)return;
                html+='<h5>'+esc(title)+'</h5><ul>';
                rows.forEach(function(row){html+='<li>'+row+'</li>';});html+='</ul>';
            }
            if(rule.scorePolicy&&Array.isArray(rule.scorePolicy.components)){
                section('分项封顶规则',rule.scorePolicy.components.map(function(c){
                    return esc((c.label||c.id)+'：上限 '+Number(c.cap).toFixed(2)+' 分');
                }));
            }
            var checks=(rule.checks||[]).map(function(check){
                var desc=check.desc||labels[check.field]||'材料检查';
                if(check.op==='rate'){
                    desc='按'+(labels[check.num]||'分子')+' ÷ '+(labels[check.den]||'分母')+'计算比例扣分；分母为0按0覆盖率计扣。';
                }
                return description(desc)+(check.per!=null?'（每项扣 '+Number(check.per).toFixed(2)+' 分）':'');
            });
            section('材料检查规则',checks);
            section('频次与年度规则',[rule.period&&rule.period.desc,rule.year&&rule.year.desc].filter(Boolean).map(description));
            if(rule.review)section('人工复核说明',[description(rule.review)]);
            if(rule.ledger)section('台账规则',rule.ledger.map(function(r){return description(r.desc);}));
            if(item.code==='BF')section('邮件收报范围',['系统从已授权邮箱按既定主题收取1至12月备份邮件并保留原件与附件，不自动判断正文或附件内容。']);
            if(!item.ruleJson)html+='<p>正式规则由年度目录（V3）按批次注入，冻结后初判并由抽样复核裁定。</p>';
            html+='<p class="text-muted">这里说明当前系统配置，不能代替已确认业务规则的完整验收。规则设计器暂不提供，修改配置不会追溯重算历史裁定。</p></div>';
            return html;
        }
    };
})(window);
