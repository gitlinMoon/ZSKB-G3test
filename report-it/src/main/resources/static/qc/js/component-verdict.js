/* Final component deductions use integer cents; no editable item total can overwrite their provenance. */
(function () {
    'use strict';
    function object(value) {
        if (value == null || value === '') return null;
        return typeof value === 'string' ? JSON.parse(value) : value;
    }
    function cents(value) {
        var text = String(value == null ? '' : value).trim();
        if (!/^\d+(?:\.\d{1,2})?$/.test(text)) throw new Error('扣分须为非负数，最多两位小数');
        var parts = text.split('.'), amount = Number(parts[0]) * 100 + Number(((parts[1] || '') + '00').slice(0, 2));
        if (!Number.isSafeInteger(amount) || amount > 999999) throw new Error('扣分数值无效');
        return amount;
    }
    function decimal(value) { return (value / 100).toFixed(2); }
    function rule(value) { return object(value) || {}; }
    function isV3(value) {
        try { return rule(value).version === 3; } catch (e) { return false; }
    }
    function policy(value) {
        var parsed = rule(value), result = parsed.scorePolicy, seen = {};
        if (parsed.version !== 3 || !result || !Array.isArray(result.components) || !result.components.length)
            throw new Error('分项计分规则不完整，暂不能裁定');
        cents(result.itemCap);
        result.components.forEach(function (component) {
            if (!component.id || seen[component.id]) throw new Error('分项计分规则存在重复或无效ID');
            seen[component.id] = true;cents(component.cap);
            if (component.aggregation !== 'SUM') throw new Error('本事项计分口径待确认，暂不能手工裁定');
        });
        return result;
    }
    function canonical(value) {
        if (Array.isArray(value)) return '[' + value.map(canonical).join(',') + ']';
        if (value && typeof value === 'object') return '{' + Object.keys(value).sort().map(function (key) {
            return JSON.stringify(key) + ':' + canonical(value[key]);
        }).join(',') + '}';
        return JSON.stringify(value);
    }
    function validateDetail(detail, scorePolicy) {
        function identity(value) {
            var copy = JSON.parse(JSON.stringify(value));
            if (Array.isArray(copy.components)) copy.components.sort(function (a, b) { return String(a.id).localeCompare(String(b.id)); });
            return canonical(copy);
        }
        if (detail.version !== 3 || !detail.scorePolicy || identity(detail.scorePolicy) !== identity(scorePolicy)
                || !Array.isArray(detail.facts) || !Array.isArray(detail.componentTotals))
            throw new Error('分项初判或有效裁定明细不完整，暂不能裁定');
        scorePolicy.components.forEach(function (component) {
            var rows = detail.componentTotals.filter(function (row) { return row.componentId === component.id; });
            var facts = detail.facts.filter(function (fact) { return fact.componentId === component.id; });
            if (rows.length !== 1 || !facts.length) throw new Error('分项明细缺失或重复，暂不能裁定');
            cents(rows[0].deductAmount);
            facts.forEach(function (fact) { cents(fact.points); });
        });
    }
    function componentAmount(detail, component) {
        var row = (detail.componentTotals || []).filter(function (value) { return value.componentId === component.id; })[0];
        if (row) return Math.min(cents(row.deductAmount), cents(component.cap));
        var raw = 0;
        (detail.facts || []).forEach(function (fact) { if (fact.componentId === component.id) raw += cents(fact.points); });
        return Math.min(raw, cents(component.cap));
    }
    function reasons(detail, component) {
        return (detail.facts || []).filter(function (fact) { return fact.componentId === component.id && fact.reason; })
            .map(function (fact) { return String(fact.reason); }).filter(function (value, index, all) { return all.indexOf(value) === index; }).join('；');
    }
    function create(container, ruleJson, initialJson, effectiveJson, options) {
        options = options || {};
        var scorePolicy = policy(ruleJson), initial = object(initialJson) || {}, effective = object(effectiveJson) || initial;
        validateDetail(initial, scorePolicy);validateDetail(effective, scorePolicy);
        var editable = options.editable === true, entries = [], target = $(container), totalNode = $('<strong>');
        target.addClass('component-verdict');
        scorePolicy.components.forEach(function (component) {
            var box = $('<div>').addClass('sample-field'), amount = componentAmount(effective, component);
            $('<label>').text((component.label || component.id) + '（分项上限 ' + decimal(cents(component.cap)) + ' 分）').appendTo(box);
            if (editable) {
                var input = $('<input>').attr({type: 'number', min: 0, max: component.cap, step: '0.01'}).addClass('form-control').val(decimal(amount));
                var reason = $('<textarea>').attr({rows: 2, maxlength: 1000}).addClass('form-control').val(reasons(effective, component));
                $('<p>').addClass('sample-note').text('本分项本轮最终扣分；包括已认可初判及人工核验结果，不再额外叠加初判。').appendTo(box);
                box.append(input);$('<label>').text('本分项裁定原因（无扣分也请说明）').appendTo(box);box.append(reason);
                entries.push({component: component, input: input, reason: reason});
                input.on('input change', update);
            } else {
                $('<p>').text('当前有效扣分 ' + decimal(amount) + ' 分').appendTo(box);
                var explanation = reasons(effective, component);
                if (explanation) $('<p>').addClass('sample-value').text(explanation).appendTo(box);
            }
            target.append(box);
        });
        $('<p>').text('本轮最终总扣分：').append(totalNode).appendTo(target);
        function total(validate) {
            var sum = 0;
            if (!editable) {
                scorePolicy.components.forEach(function (component) { sum += componentAmount(effective, component); });
            } else entries.forEach(function (entry) {
                var value = cents(entry.input.val()), cap = cents(entry.component.cap);
                if (validate && value > cap) throw new Error((entry.component.label || entry.component.id) + '扣分不能超过分项上限');
                sum += Math.min(value, cap);
            });
            return Math.min(sum, cents(scorePolicy.itemCap));
        }
        function update() {
            try { totalNode.text(decimal(total(false)) + ' 分'); }
            catch (e) { totalNode.text('请填写有效分项扣分'); }
        }
        update();
        return {
            collect: function () {
                if (!editable) throw new Error('继承或历史分项仅供查看');
                var finalTotal = total(true), facts = [];
                entries.forEach(function (entry) {
                    var explanation = entry.reason.val().trim();
                    if (!explanation) throw new Error('请填写' + (entry.component.label || entry.component.id) + '的裁定原因');
                    facts.push({componentId: entry.component.id, ruleId: 'manual:' + entry.component.id, factCode: 'manual:' + entry.component.id,
                        points: cents(entry.input.val()) / 100, reason: explanation});
                });
                return {componentFacts: facts, totalDeduct: finalTotal / 100};
            }
        };
    }
    function renderDetail(container, raw) {
        if (!raw) return;
        try {
            var detail = object(raw);
            if (detail && detail.version === 3 && detail.scorePolicy)
                create(container, {version: 3, scorePolicy: detail.scorePolicy}, detail, detail, {editable: false});
        } catch (e) { $('<p>').addClass('sample-note').text('分项明细暂不可用，请核对材料记录。').appendTo(container); }
    }
    window.QcComponentVerdict = {isV3: isV3, create: create, renderDetail: renderDetail};
}());
