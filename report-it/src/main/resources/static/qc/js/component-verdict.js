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
    function count(value) {
        var text = String(value == null ? '' : value).trim();
        if (!/^\d+$/.test(text) || !Number.isSafeInteger(Number(text)) || Number(text) > 2147483647)
            throw new Error('应报数和按期数须为有效非负整数，不能留空、小数或超限');
        return Number(text);
    }
    function rate(component, numerator, denominator) {
        numerator = count(numerator);denominator = count(denominator);
        if (numerator > denominator) throw new Error('按期数不能大于应报数');
        var cap = cents(component.cap);
        if (denominator === 0) {
            if (component.zeroDenominatorPolicy !== 'ZERO_RATE') throw new Error('应报数为0的计分口径待确认，暂不能裁定');
            return cap;
        }
        // Integer arithmetic implements the server's HALF_UP rounding even at exact half cents.
        var bottom = BigInt(denominator), top = BigInt(cap) * BigInt(denominator - numerator);
        return Number((top * 2n + bottom) / (bottom * 2n));
    }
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
            if (component.aggregation !== 'SUM' && component.aggregation !== 'WEIGHTED_RATE')
                throw new Error('本事项计分口径待确认，暂不能手工裁定');
            if (component.zeroDenominatorPolicy != null && (component.aggregation !== 'WEIGHTED_RATE' || component.zeroDenominatorPolicy !== 'ZERO_RATE'))
                throw new Error('零应报量计分配置无效，暂不能裁定');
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
            if (component.aggregation === 'WEIGHTED_RATE') {
                var counts = weightedCounts(detail, component);
                if (cents(rows[0].deductAmount) !== rate(component, counts.numerator, counts.denominator))
                    throw new Error('报送率与分项扣分明细不一致，暂不能裁定');
            }
        });
    }
    function weightedCounts(detail, component) {
        var numerator = 0, denominator = 0;
        (detail.facts || []).filter(function (fact) { return fact.componentId === component.id; }).forEach(function (fact) {
            var num = count(fact.numerator), den = count(fact.denominator);
            if (cents(fact.points) !== rate(component, num, den)) throw new Error('报送率事实与扣分不一致，暂不能裁定');
            if (fact.fullPoints != null && cents(fact.fullPoints) !== cents(component.cap)) throw new Error('报送率分项满分与规则不一致');
            numerator += num;denominator += den;
        });
        count(numerator);count(denominator);
        var row = (detail.componentTotals || []).filter(function (value) { return value.componentId === component.id; })[0];
        if (row && (row.numerator != null && count(row.numerator) !== numerator || row.denominator != null && count(row.denominator) !== denominator))
            throw new Error('报送率分子分母汇总与事实不一致');
        return {numerator: numerator, denominator: denominator};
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
            var box = $('<div>').addClass('component-verdict-item').attr('data-component-id', component.id), amount = componentAmount(effective, component);
            var title = $('<strong>').addClass('component-verdict-title').text(component.label || component.id).appendTo(box);
            $('<small>').addClass('sample-note').text('分项上限 ' + decimal(cents(component.cap)) + ' 分').appendTo(title);
            if (editable && (!options.excludedComponents || !options.excludedComponents.includes(component.id))) {
                var input = $('<input>').attr({type: 'number', min: 0, max: component.cap, step: '0.01'}).addClass('form-control').val(decimal(amount));
                var reason = $('<textarea>').attr({rows: 2, maxlength: 1000}).addClass('form-control').val(reasons(effective, component));
                var entry = {component: component, input: input, reason: reason};
                if (component.aggregation === 'WEIGHTED_RATE') {
                    var counts = weightedCounts(effective, component);
                    entry.denominator = $('<input>').attr({type: 'number', min: 0, max: 2147483647, step: 1, 'data-rate-field': 'denominator'}).addClass('form-control').val(counts.denominator);
                    entry.numerator = $('<input>').attr({type: 'number', min: 0, max: 2147483647, step: 1, 'data-rate-field': 'numerator'}).addClass('form-control').val(counts.numerator);
                    $('<label>').text('本批应报报告数').appendTo(box);box.append(entry.denominator);
                    $('<label>').text('本批按期报送数').appendTo(box);box.append(entry.numerator);
                    $('<p>').addClass('sample-note').text('请按冻结材料核验真实数量；扣分按报送比例自动计算，不能直接改扣分。').appendTo(box);
                    input.prop('readOnly', true);entry.numerator.on('input change', update);entry.denominator.on('input change', update);
                } else $('<p>').addClass('sample-note').text('本分项本轮最终扣分；包括已认可初判及人工核验结果，不再额外叠加初判。').appendTo(box);
                var row = $('<div>').addClass('deduction-fields').appendTo(box);
                $('<div>').append($('<label>').text('扣分'), input).appendTo(row);
                $('<div>').append($('<label>').text('对应理由'), reason).appendTo(row);
                entry.initialState = [input, reason, entry.numerator, entry.denominator].map(function(field) {
                    return field ? field.val() : null;
                });
                entries.push(entry);
                input.on('input change', update);
            } else if (editable && options.excludedComponents && options.excludedComponents.includes(component.id)) {
                $('<div>').addClass('component-custom-slot').appendTo(box);
            } else {
                if (component.aggregation === 'WEIGHTED_RATE') {
                    var currentCounts = weightedCounts(effective, component);
                    $('<p>').text('应报 ' + currentCounts.denominator + '；按期 ' + currentCounts.numerator + '。按比例计算扣分，年度按各批实际数量加权汇总。').appendTo(box);
                }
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
            } else if (editable && options.excludedComponents && options.excludedComponents.includes(component.id)) {
                $('<div>').addClass('component-custom-slot').appendTo(box);
            } else {
                entries.forEach(function (entry) {
                    var value = finalAmount(entry), cap = cents(entry.component.cap);
                    if (validate && value > cap) throw new Error((entry.component.label || entry.component.id) + '扣分不能超过分项上限');
                    sum += Math.min(value, cap);
                });
                if (typeof options.extraCents === 'function') {
                    sum += Math.max(0, Number(options.extraCents()) || 0);
                }
            }
            return Math.min(sum, cents(scorePolicy.itemCap));
        }
        function finalAmount(entry) {
            if (entry.component.aggregation !== 'WEIGHTED_RATE') return cents(entry.input.val());
            var amount = rate(entry.component, entry.numerator.val(), entry.denominator.val());
            entry.input.val(decimal(amount));return amount;
        }
        function update() {
            try { totalNode.text(decimal(total(false)) + ' 分'); }
            catch (e) { totalNode.text('请填写有效分项扣分'); }
        }
        update();
        return {
            refresh: update,
            setComponent: function (componentId, amount, reason) {
                var entry = entries.find(function (candidate) { return candidate.component.id === componentId; });
                if (!editable || !entry || entry.component.aggregation === 'WEIGHTED_RATE') return false;
                var value = cents(amount);
                if (value > cents(entry.component.cap)) return false;
                entry.input.val(decimal(value));
                entry.reason.val(reason || '');
                update();
                return true;
            },
            changed: function () {
                return entries.some(function(entry) {
                    return [entry.input, entry.reason, entry.numerator, entry.denominator].some(function(field, index) {
                        return field && field.val() !== entry.initialState[index];
                    });
                });
            },
            collect: function () {
                if (!editable) throw new Error('继承或历史分项仅供查看');
                var finalTotal = total(true), facts = [];
                entries.forEach(function (entry) {
                    var explanation = entry.reason.val().trim();
                    if (!explanation && finalAmount(entry) === 0) explanation = '本项无扣分';
                    if (!explanation) throw new Error('请填写' + (entry.component.label || entry.component.id) + '的裁定原因');
                    var fact = {componentId: entry.component.id, ruleId: 'manual:' + entry.component.id, factCode: 'manual:' + entry.component.id,
                        points: finalAmount(entry) / 100, reason: explanation};
                    if (entry.component.aggregation === 'WEIGHTED_RATE') {
                        fact.op = 'rate';fact.numerator = count(entry.numerator.val());fact.denominator = count(entry.denominator.val());
                        fact.fullPoints = cents(entry.component.cap) / 100;fact.zeroDenominator = fact.denominator === 0;
                    }
                    facts.push(fact);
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
