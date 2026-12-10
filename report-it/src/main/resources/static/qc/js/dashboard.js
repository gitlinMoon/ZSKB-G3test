(function () {
    'use strict';

    var cfg = window.QC_DASH_CONFIG || { ctx: '/', defaultYear: new Date().getFullYear(), selectedOrgId: null };
    var state = {
        year: Number(cfg.defaultYear) || new Date().getFullYear(),
        orgId: cfg.selectedOrgId == null || cfg.selectedOrgId === '' ? null : Number(cfg.selectedOrgId),
        data: null,
        orgSubView: 'overview', // 'overview' | 'items'
        filterMode: 'all',      // 'all' | 'alert' | 'opened'
        filterCat: 'ALL',
        searchKey: '',
        reviewerBucketFilter: null,
        masonryCols: 3,
        charts: []
    };

    function esc(v) {
        return String(v == null ? '' : v).replace(/[&<>"']/g, function (c) {
            return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
        });
    }

    function fmtNum(v, digits) {
        var n = Number(v);
        if (!isFinite(n)) return '0';
        return digits == null ? String(n) : n.toFixed(digits);
    }

    function openPage(title, path) {
        if (window.QcNav && typeof window.QcNav.open === 'function') {
            window.QcNav.open(title, path);
            return;
        }
        var url = cfg.ctx + String(path || '').replace(/^\/+/, '');
        if (window.$ && $.modal && typeof $.modal.openTab === 'function' && window.top !== window.self) {
            $.modal.openTab(title, url);
        } else {
            window.location.href = url;
        }
    }

    function disposeCharts() {
        for (var i = 0; i < state.charts.length; i++) {
            try { state.charts[i].dispose(); } catch (e) { /* ignore */ }
        }
        state.charts = [];
    }

    function makeChart(elId) {
        var el = document.getElementById(elId);
        if (!el || !window.echarts) return null;
        var chart = window.echarts.init(el);
        state.charts.push(chart);
        return chart;
    }

    function calcMasonryCols() {
        var w = window.innerWidth || document.documentElement.clientWidth || 1200;
        if (w >= 1120) return 3;
        if (w >= 720) return 2;
        return 1;
    }

    function estimateCardHeight(card) {
        var blocks = card.blocks || [];
        var rows = blocks.length >= 6 ? Math.ceil(blocks.length / 3)
            : blocks.length === 4 ? 2
            : 1;
        return 132 + rows * 78 + (card.extra && card.extra.gapText ? 18 : 0);
    }

    function renderMasonryGrid(filtered, data) {
        var maxCols = calcMasonryCols();
        state.masonryCols = maxCols;
        var colCount = Math.max(1, Math.min(maxCols, filtered.length));
        var cols = [];
        var heights = [];
        for (var i = 0; i < colCount; i++) {
            cols.push([]);
            heights.push(0);
        }
        for (var k = 0; k < filtered.length; k++) {
            var card = filtered[k];
            var bestIdx = 0;
            for (var c = 1; c < colCount; c++) {
                if (heights[c] < heights[bestIdx]) { bestIdx = c; }
            }
            cols[bestIdx].push(renderSingleItemCard(card, data));
            heights[bestIdx] += estimateCardHeight(card);
        }
        var cls = 'qc-masonry' + (colCount === 1 && filtered.length === 1 ? ' qc-masonry-single' : '');
        return '<div class="' + cls + '">' + cols.map(function (colCards) {
            return '<div class="qc-masonry-col">' + colCards.join('') + '</div>';
        }).join('') + '</div>';
    }

    function resizeCharts() {
        for (var i = 0; i < state.charts.length; i++) {
            try { state.charts[i].resize(); } catch (e) { /* ignore */ }
        }
        if (state.data && (state.data.viewMode === 'FILLER' || (state.data.viewMode === 'ORG' && state.orgSubView === 'items'))) {
            var nextCols = calcMasonryCols();
            if (nextCols !== state.masonryCols) {
                if (state.data.viewMode === 'FILLER') { renderFillerView(state.data); }
                else { renderOrgView(state.data); }
            }
        }
    }

    function initYearSelect() {
        var sel = document.getElementById('dash-year');
        var base = state.year;
        var years = [base - 1, base, base + 1];
        sel.innerHTML = years.map(function (y) {
            return '<option value="' + y + '"' + (y === state.year ? ' selected' : '') + '>' + y + ' 年</option>';
        }).join('');
        sel.onchange = function () {
            state.year = Number(sel.value);
            loadDashboard();
        };
    }

    function renderTopControls(data) {
        var roleNames = {
            OPS: data.viewMode === 'GROUP' ? '集团运维总览' : '运维 · 机构详情',
            LEADER: '机构负责人看板',
            FILLER: '填报人我的事项',
            REVIEWER: '专职复核员看板'
        };
        var titleText = '质控实时看板';
        if (data.viewMode === 'ORG' && data.orgName) {
            titleText = data.orgCode + ' · ' + data.orgName;
        } else if (data.viewMode === 'FILLER' && data.orgName) {
            titleText = '我的填报事项 · ' + data.orgName;
        } else if (data.viewMode === 'GROUP') {
            titleText = '集团质控总览看板';
        } else if (data.viewMode === 'REVIEWER') {
            titleText = '专职复核工作看板';
        }
        document.getElementById('dash-title').textContent = titleText;
        document.getElementById('dash-role-pill').textContent = roleNames[data.role] || data.role || '质控看板';
        document.getElementById('dash-date-pill').textContent = '业务日期 ' + (data.businessDate || '--');

        // Org selector for OPS and LEADER only
        var orgSel = document.getElementById('dash-org');
        var backBtn = document.getElementById('dash-back-group');
        var orgs = data.orgs || [];
        if (data.role === 'OPS') {
            orgSel.style.display = '';
            var opts = '<option value="">全集团总览（' + orgs.length + '家机构）</option>';
            for (var i = 0; i < orgs.length; i++) {
                var o = orgs[i];
                var selected = data.selectedOrgId != null && Number(data.selectedOrgId) === Number(o.orgId);
                opts += '<option value="' + o.orgId + '"' + (selected ? ' selected' : '') + '>' +
                    esc(o.orgCode + ' ' + o.orgName) + '</option>';
            }
            orgSel.innerHTML = opts;
            orgSel.onchange = function () {
                state.orgId = orgSel.value ? Number(orgSel.value) : null;
                state.orgSubView = 'overview';
                loadDashboard();
            };
            backBtn.style.display = data.viewMode === 'ORG' ? '' : 'none';
            backBtn.onclick = function () {
                state.orgId = null;
                loadDashboard();
            };
        } else if (data.role === 'LEADER' && orgs.length > 0) {
            orgSel.style.display = '';
            backBtn.style.display = 'none';
            orgSel.innerHTML = orgs.map(function (o) {
                var selected = data.selectedOrgId != null && Number(data.selectedOrgId) === Number(o.orgId);
                return '<option value="' + o.orgId + '"' + (selected ? ' selected' : '') + '>' +
                    esc(o.orgCode + ' ' + o.orgName) + '</option>';
            }).join('');
            orgSel.onchange = function () {
                state.orgId = orgSel.value ? Number(orgSel.value) : null;
                loadDashboard();
            };
        } else {
            orgSel.style.display = 'none';
            backBtn.style.display = 'none';
        }

        // Context-aware quick jump buttons
        var linksEl = document.getElementById('dash-quick-links');
        if (data.role === 'REVIEWER') {
            linksEl.innerHTML =
                '<button type="button" class="qc-btn qc-btn-primary" data-jump="qc/review" data-title="复核抽验">进入复核列表</button>';
        } else {
            var scoreUrl = data.selectedOrgId ? ('qc/score?year=' + data.year + '&orgId=' + data.selectedOrgId) : ('qc/score?year=' + data.year);
            linksEl.innerHTML =
                '<button type="button" class="qc-btn qc-btn-primary" data-jump="qc/task" data-title="填报任务">填报任务</button>' +
                '<button type="button" class="qc-btn" data-jump="' + esc(scoreUrl) + '" data-title="得分与进度">得分与进度</button>';
        }
        var btns = linksEl.querySelectorAll('[data-jump]');
        for (var j = 0; j < btns.length; j++) {
            btns[j].onclick = (function (btn) {
                return function () { openPage(btn.getAttribute('data-title'), btn.getAttribute('data-jump')); };
            })(btns[j]);
        }
    }

    function renderProgressPanel(pb, title) {
        var total = Number(pb.total || 0);
        var done = Number(pb.completed || 0);
        var flight = Number(pb.inFlight || 0);
        var overdue = Number(pb.overduePending || 0);
        var fill = Number(pb.pendingFill || 0);
        var unopen = Number(pb.unopened || 0);
        function pct(v) { return total > 0 ? ((v * 100) / total).toFixed(1) : '0.0'; }
        return '<section class="qc-panel">' +
            '<div class="qc-panel-head">' +
                '<h2 class="qc-panel-title">' + esc(title || '年度批次执行进度') + '</h2>' +
                '<span class="qc-panel-sub">合计 ' + total + ' 个应报计分批次</span>' +
            '</div>' +
            '<div class="qc-prog-bar">' +
                '<div class="qc-prog-seg qc-seg-done" style="width:' + pct(done) + '%" title="已完成裁定 ' + done + '"></div>' +
                '<div class="qc-prog-seg qc-seg-flight" style="width:' + pct(flight) + '%" title="已交待冻结/待复核 ' + flight + '"></div>' +
                '<div class="qc-prog-seg qc-seg-overdue" style="width:' + pct(overdue) + '%" title="已逾期待冻结 ' + overdue + '"></div>' +
                '<div class="qc-prog-seg qc-seg-fill" style="width:' + pct(fill) + '%" title="待填报 ' + fill + '"></div>' +
                '<div class="qc-prog-seg qc-seg-unopen" style="width:' + pct(unopen) + '%" title="未开启 ' + unopen + '"></div>' +
            '</div>' +
            '<div class="qc-prog-legend">' +
                '<span><i class="qc-dot qc-seg-done"></i>已完成裁定 <b>' + done + '</b> (' + pct(done) + '%)</span>' +
                '<span><i class="qc-dot qc-seg-flight"></i>已交待冻结/复核 <b>' + flight + '</b> (' + pct(flight) + '%)</span>' +
                '<span><i class="qc-dot qc-seg-overdue"></i>已逾期待冻结 <b' + (overdue > 0 ? ' style="color:#D9383E;"' : '') + '>' + overdue + '</b> (' + pct(overdue) + '%)</span>' +
                '<span><i class="qc-dot qc-seg-fill"></i>待填报<small style="color:#64748B;margin-left:2px;">(不含阶段任务和实时任务)</small> <b>' + fill + '</b> (' + pct(fill) + '%)</span>' +
                '<span><i class="qc-dot qc-seg-unopen"></i>未开启 <b>' + unopen + '</b> (' + pct(unopen) + '%)</span>' +
            '</div>' +
        '</section>';
    }

    // ==================== 1. OPS Group Overview ====================
    function renderGroupView(data) {
        var k = data.kpi || {};
        var html = '';
        if (data.notice) {
            html += '<div class="qc-notice"><span>' + esc(data.notice) + '</span>' +
                '<span>考核机构：<b>' + esc(k.orgCount) + '</b> 家</span></div>';
        }
        html += '<section class="qc-kpi-grid">' +
            kpiCard('全集团平均暂计分', fmtNum(k.avgTentativeScore, 2) + ' <small style="font-size:14px;font-weight:400;color:#64748B;">/ 100</small>',
                '含已冻结初判扣分与当前有效裁定', 'info') +
            kpiCard('全集团平均已确认得分', fmtNum(k.avgConfirmedScore, 2) + ' <small style="font-size:14px;font-weight:400;color:#64748B;">/ ' + fmtNum(k.avgConfirmedFullScore, 2) + '</small>',
                '仅累计全年要求均已完成的事项', 'ok') +
            kpiCard('机构平均有效扣分', fmtNum(k.avgDeduct, 2) + ' 分',
                '所有启用机构当前有效扣分均值', Number(k.avgDeduct) > 0 ? 'danger' : 'ok') +
            kpiCard('全集团待完成复核', fmtNum(k.totalPendingReviews, 0) + ' 笔',
                '已分派复核员但尚未裁定完成', Number(k.totalPendingReviews) > 0 ? 'warn' : 'ok') +
        '</section>';

        html += renderProgressPanel(data.progressBar || {}, '全集团年度批次执行进度');

        html += '<div class="qc-two-col">' +
            '<section class="qc-panel">' +
                '<div class="qc-panel-head"><h2 class="qc-panel-title">7 大考核维度集团得分率</h2><span class="qc-panel-sub">实得均分 / 维度满分</span></div>' +
                '<div id="chart-group-dim" class="qc-chart-box"></div>' +
            '</section>' +
            '<section class="qc-panel">' +
                '<div class="qc-panel-head"><h2 class="qc-panel-title">高频扣分 / 漏报事项 Top 10</h2><span class="qc-panel-sub">按全集团累计有效扣分排序</span></div>' +
                renderTopDeductionsHtml(data.topDeductions || []) +
            '</section>' +
        '</div>';

        html += '<section class="qc-panel">' +
            '<div class="qc-panel-head">' +
                '<h2 class="qc-panel-title">机构实时得分排行（点击任意机构进入详情视角）</h2>' +
                '<span class="qc-panel-sub">共 ' + (data.orgRankings || []).length + ' 家启用机构</span>' +
            '</div>' +
            '<div id="chart-group-rank" class="qc-chart-tall"></div>' +
            '<div class="qc-table-wrap" style="margin-top:12px;">' + renderOrgRankingTable(data.orgRankings || []) + '</div>' +
        '</section>';

        var root = document.getElementById('dash-root');
        root.className = '';
        root.innerHTML = html;

        bindGroupCharts(data);
        bindOrgDrillLinks();
        if (window.requestAnimationFrame) { window.requestAnimationFrame(resizeCharts); }
    }

    function renderTopDeductionsHtml(list) {
        if (!list.length) {
            return '<div class="qc-empty">当前全集团暂无有效扣分或冻结缺报事项</div>';
        }
        var rows = list.map(function (it, idx) {
            return '<tr>' +
                '<td>' + (idx + 1) + '</td>' +
                '<td><b>' + esc(it.itemCode) + '</b> ' + esc(it.itemName) + '</td>' +
                '<td>' + esc(it.categoryName) + '</td>' +
                '<td style="color:#D9383E;font-weight:700;">-' + fmtNum(it.totalDeduct, 2) + '</td>' +
                '<td>' + esc(it.affectedOrgs) + ' 家</td>' +
                '<td>' + esc(it.missingBatches) + ' 批</td>' +
            '</tr>';
        }).join('');
        return '<div class="qc-table-wrap"><table class="qc-table">' +
            '<thead><tr><th>#</th><th>事项</th><th>维度</th><th>累计扣分</th><th>涉及机构</th><th>缺报批次</th></tr></thead>' +
            '<tbody>' + rows + '</tbody></table></div>';
    }

    function renderOrgRankingTable(list) {
        if (!list.length) return '<div class="qc-empty">暂无机构数据</div>';
        var rows = list.map(function (r, idx) {
            return '<tr>' +
                '<td>' + (idx + 1) + '</td>' +
                '<td><a class="qc-link" data-drill-org="' + r.orgId + '">' + esc(r.orgCode + ' ' + r.orgName) + '</a></td>' +
                '<td><b>' + fmtNum(r.tentativeScore, 2) + '</b></td>' +
                '<td>' + fmtNum(r.confirmedScore, 2) + ' / ' + fmtNum(r.confirmedFullScore, 2) + '</td>' +
                '<td style="color:' + (Number(r.totalDeduct) > 0 ? '#D9383E' : '#0E9E6E') + ';font-weight:600;">' + fmtNum(r.totalDeduct, 2) + '</td>' +
                '<td>' + esc(r.completedBatches) + ' / ' + esc(r.expectedBatches) + '</td>' +
                '<td>' + esc(r.pendingReviews) + '</td>' +
                '<td><button type="button" class="qc-btn" style="height:26px;font-size:12px;" data-drill-org="' + r.orgId + '">查看详情</button></td>' +
            '</tr>';
        }).join('');
        return '<table class="qc-table"><thead><tr><th>排名</th><th>机构</th><th>暂计分</th><th>已确认得分</th><th>有效扣分</th><th>完成批次</th><th>待复核</th><th>操作</th></tr></thead><tbody>' + rows + '</tbody></table>';
    }

    function bindGroupCharts(data) {
        var dims = data.dimensions || [];
        var dimChart = makeChart('chart-group-dim');
        if (dimChart && dims.length) {
            dimChart.setOption({
                tooltip: {
                    trigger: 'axis',
                    axisPointer: { type: 'shadow' },
                    formatter: function (params) {
                        var p = params[0];
                        var d = dims[p.dataIndex];
                        return esc(d.name) + '<br/>集团均分：<b>' + fmtNum(d.avgScore, 2) + '</b> / ' + fmtNum(d.fullScore, 2) +
                            '<br/>得分率：<b>' + fmtNum(d.scoreRate, 1) + '%</b><br/>均扣分：' + fmtNum(d.avgDeduct, 2);
                    }
                },
                grid: { left: 16, right: 20, top: 24, bottom: 38, containLabel: true },
                xAxis: {
                    type: 'category',
                    data: dims.map(function (d) { return d.name; }),
                    axisLabel: { interval: 0, rotate: 16, fontSize: 11, color: '#475569' }
                },
                yAxis: { type: 'value', max: 100, axisLabel: { formatter: '{value}%', color: '#64748B' } },
                series: [{
                    name: '得分率',
                    type: 'bar',
                    barWidth: 26,
                    data: dims.map(function (d) { return Number(d.scoreRate || 0); }),
                    itemStyle: { color: '#1FAFCB', barBorderRadius: [6, 6, 0, 0] },
                    label: { show: true, position: 'top', formatter: '{c}%', fontSize: 11, color: '#0A7C93' }
                }]
            });
        }

        var ranks = (data.orgRankings || []).slice().reverse();
        var rankEl = document.getElementById('chart-group-rank');
        if (rankEl && ranks.length) {
            rankEl.style.height = Math.max(320, ranks.length * 24 + 60) + 'px';
        }
        var rankChart = makeChart('chart-group-rank');
        if (rankChart && ranks.length) {
            rankChart.setOption({
                tooltip: {
                    trigger: 'axis',
                    axisPointer: { type: 'shadow' },
                    formatter: function (params) {
                        var p = params[0];
                        var r = ranks[p.dataIndex];
                        return esc(r.orgCode + ' ' + r.orgName) +
                            '<br/>当前暂计分：<b>' + fmtNum(r.tentativeScore, 2) + '</b>' +
                            '<br/>有效扣分：' + fmtNum(r.totalDeduct, 2) +
                            '<br/>完成批次：' + r.completedBatches + ' / ' + r.expectedBatches;
                    }
                },
                grid: { left: 12, right: 42, top: 12, bottom: 20, containLabel: true },
                xAxis: { type: 'value', max: 100, axisLabel: { color: '#64748B' } },
                yAxis: {
                    type: 'category',
                    data: ranks.map(function (r) { return r.orgCode + ' ' + r.orgName; }),
                    axisLabel: { fontSize: 11, color: '#334155' }
                },
                series: [{
                    name: '当前暂计分',
                    type: 'bar',
                    barWidth: 14,
                    data: ranks.map(function (r) {
                        var s = Number(r.tentativeScore || 0);
                        return {
                            value: s,
                            orgId: r.orgId,
                            itemStyle: { color: s >= 95 ? '#0E9E6E' : s >= 85 ? '#1FAFCB' : '#E59819', barBorderRadius: [0, 5, 5, 0] }
                        };
                    }),
                    label: { show: true, position: 'right', formatter: '{c}', fontSize: 11, color: '#334155' }
                }]
            });
            rankChart.on('click', function (params) {
                var r = ranks[params.dataIndex];
                if (r && r.orgId) {
                    state.orgId = Number(r.orgId);
                    state.orgSubView = 'overview';
                    loadDashboard();
                }
            });
        }
    }

    function bindOrgDrillLinks() {
        var els = document.querySelectorAll('[data-drill-org]');
        for (var i = 0; i < els.length; i++) {
            els[i].onclick = (function (el) {
                return function () {
                    state.orgId = Number(el.getAttribute('data-drill-org'));
                    state.orgSubView = 'overview';
                    loadDashboard();
                };
            })(els[i]);
        }
    }

    // ==================== 2. ORG View (OPS Drilldown & LEADER) ====================
    function renderOrgView(data) {
        var k = data.kpi || {};
        var html = '';
        if (data.notice) {
            html += '<div class="qc-notice"><span>' + esc(data.notice) + '</span>' +
                '<span>机构状态：<b>' + esc(k.status || '--') + '</b></span></div>';
        }
        html += '<section class="qc-kpi-grid">' +
            kpiCard('当前暂计分', fmtNum(k.tentativeScore, 2) + ' <small style="font-size:14px;font-weight:400;color:#64748B;">/ ' + fmtNum(k.fullScore || 100, 2) + '</small>',
                '实时反映已冻结初判与有效裁定', 'info') +
            kpiCard('已确认得分', fmtNum(k.confirmedScore, 2) + ' <small style="font-size:14px;font-weight:400;color:#64748B;">/ ' + fmtNum(k.confirmedFullScore, 2) + '</small>',
                '仅累计全年要求均已完成的事项', 'ok') +
            kpiCard('当前有效扣分', fmtNum(k.totalDeduct, 2) + ' 分',
                '含已冻结缺报与核定扣分', Number(k.totalDeduct) > 0 ? 'danger' : 'ok') +
            kpiCard('批次完成与待复核', esc(k.completedBatches) + ' / ' + esc(k.expectedBatches),
                '当前待完成复核：' + esc(k.pendingReviews) + ' 笔', Number(k.pendingReviews) > 0 ? 'warn' : 'ok') +
        '</section>';

        html += renderProgressPanel(data.progressBar || {}, '本机构年度批次执行进度');

        // Reusable Overview / 37-Item Segmented Component
        html += '<div style="display:flex;align-items:center;justify-content:space-between;flex-wrap:wrap;gap:10px;margin-bottom:14px;">' +
            '<div class="qc-view-tabs">' +
                '<button type="button" class="qc-view-tab' + (state.orgSubView === 'overview' ? ' active' : '') + '" data-subview="overview">7 大维度总览</button>' +
                '<button type="button" class="qc-view-tab' + (state.orgSubView === 'items' ? ' active' : '') + '" data-subview="items">37 项实时指标明细（' + (data.items || []).length + '）</button>' +
            '</div>' +
            '<span class="qc-panel-sub">所有指标均取自当前系统真实填报、通道与复核记录，未开启事项动态按排程开启日倒计时</span>' +
        '</div>';

        if (state.orgSubView === 'overview') {
            html += renderOrgOverviewSection(data);
        } else {
            html += renderItemCardsSection(data);
        }

        var root = document.getElementById('dash-root');
        root.className = '';
        root.innerHTML = html;

        bindOrgSubTabs(data);
        if (state.orgSubView === 'overview') {
            bindOrgDimChart(data);
        } else {
            bindCardFiltersAndLinks(data);
        }
    }

    function renderOrgOverviewSection(data) {
        var dims = data.dimensions || [];
        var chips = dims.map(function (d) {
            var deduct = Number(d.effectiveDeduct || 0);
            return '<div class="qc-dim-chip" data-jump-cat="' + esc(d.id) + '">' +
                '<div style="font-size:13px;font-weight:700;color:#1B2B3A;">' + esc(d.name) + '</div>' +
                '<div style="margin-top:6px;display:flex;justify-content:space-between;align-items:baseline;">' +
                    '<span style="font-size:18px;font-weight:700;color:#0A7C93;">' + fmtNum(d.currentScore, 2) + ' <small style="font-size:12px;color:#64748B;">/ ' + fmtNum(d.fullScore, 2) + '</small></span>' +
                    '<span style="font-size:12px;color:' + (deduct > 0 ? '#D9383E' : '#0E9E6E') + ';font-weight:600;">' + (deduct > 0 ? ('扣 ' + fmtNum(deduct, 2)) : '无扣分') + '</span>' +
                '</div>' +
                '<div style="font-size:11px;color:#64748B;margin-top:4px;">得分率 ' + fmtNum(d.scoreRate, 1) + '% · 点击查看该类事项 →</div>' +
            '</div>';
        }).join('');
        return '<section class="qc-panel">' +
            '<div class="qc-panel-head"><h2 class="qc-panel-title">7 大维度得分概览</h2><span class="qc-panel-sub">点击任意维度卡片或柱体可直达该分类事项明细</span></div>' +
            '<div id="chart-org-dim" class="qc-chart-box"></div>' +
            '<div class="qc-dim-grid">' + chips + '</div>' +
        '</section>';
    }

    function bindOrgSubTabs(data) {
        var tabs = document.querySelectorAll('[data-subview]');
        for (var i = 0; i < tabs.length; i++) {
            tabs[i].onclick = (function (btn) {
                return function () {
                    var target = btn.getAttribute('data-subview');
                    if (state.orgSubView !== target) {
                        state.orgSubView = target;
                        disposeCharts();
                        renderOrgView(data);
                    }
                };
            })(tabs[i]);
        }
        var dimChips = document.querySelectorAll('[data-jump-cat]');
        for (var j = 0; j < dimChips.length; j++) {
            dimChips[j].onclick = (function (el) {
                return function () {
                    state.filterCat = el.getAttribute('data-jump-cat');
                    state.filterMode = 'all';
                    state.orgSubView = 'items';
                    disposeCharts();
                    renderOrgView(data);
                };
            })(dimChips[j]);
        }
    }

    function bindOrgDimChart(data) {
        var dims = data.dimensions || [];
        var chart = makeChart('chart-org-dim');
        if (!chart || !dims.length) return;
        chart.setOption({
            tooltip: {
                trigger: 'axis',
                axisPointer: { type: 'shadow' },
                formatter: function (params) {
                    var d = dims[params[0].dataIndex];
                    return esc(d.name) + '<br/>当前暂计：<b>' + fmtNum(d.currentScore, 2) + '</b> / ' + fmtNum(d.fullScore, 2) +
                        '<br/>有效扣分：' + fmtNum(d.effectiveDeduct, 2) + '<br/>得分率：' + fmtNum(d.scoreRate, 1) + '%';
                }
            },
            grid: { left: 16, right: 20, top: 24, bottom: 38, containLabel: true },
            xAxis: {
                type: 'category',
                data: dims.map(function (d) { return d.name; }),
                axisLabel: { interval: 0, rotate: 12, fontSize: 12, color: '#334155' }
            },
            yAxis: { type: 'value', max: 100, axisLabel: { formatter: '{value}%', color: '#64748B' } },
            series: [{
                name: '得分率',
                type: 'bar',
                barWidth: 32,
                data: dims.map(function (d) {
                    var deduct = Number(d.effectiveDeduct || 0);
                    return {
                        value: Number(d.scoreRate || 0),
                        itemStyle: { color: deduct > 0 ? '#E59819' : '#0E9E6E', barBorderRadius: [6, 6, 0, 0] }
                    };
                }),
                label: { show: true, position: 'top', formatter: '{c}%', fontSize: 12, color: '#1B2B3A' }
            }]
        });
        chart.on('click', function (params) {
            var d = dims[params.dataIndex];
            if (d && d.id) {
                state.filterCat = d.id;
                state.filterMode = 'all';
                state.orgSubView = 'items';
                disposeCharts();
                renderOrgView(data);
            }
        });
    }

    // ==================== 3. FILLER View (Strictly Assigned Items) ====================
    function renderFillerView(data) {
        var k = data.kpi || {};
        var html = '<section class="qc-kpi-grid">' +
            kpiCard('本人负责事项', esc(k.assignedItemCount || 0) + ' 项', '仅展示当前年度分配给本人的事项', 'info') +
            kpiCard('当前已开启事项', esc(k.openedItemCount || 0) + ' 项', '未开启事项已按排程开启日倒计时', 'ok') +
            kpiCard('存在异常预警事项', esc(k.alertItemCount || 0) + ' 项', '含临期/超期/缺报/扣分提醒', Number(k.alertItemCount) > 0 ? 'danger' : 'ok') +
            kpiCard('待填报 / 已完成批次', esc(k.pendingBatches || 0) + ' / ' + esc(k.completedBatches || 0),
                '已交待冻结或复核：' + esc(k.inFlightBatches || 0) + ' 批' + (Number(k.overduePendingBatches || 0) > 0 ? (' · 已逾期待冻结：' + esc(k.overduePendingBatches) + ' 批') : ''),
                Number(k.overduePendingBatches || 0) > 0 ? 'danger' : (Number(k.pendingBatches) > 0 ? 'warn' : 'ok')) +
        '</section>';

        html += renderProgressPanel(data.progressBar || {}, '本人负责事项批次执行进度');
        html += renderItemCardsSection(data);

        var root = document.getElementById('dash-root');
        root.className = '';
        root.innerHTML = html;

        bindCardFiltersAndLinks(data);
    }

    // ==================== Shared Item Cards Renderer ====================
    function renderItemCardsSection(data) {
        var items = data.items || [];
        var cats = data.categories || [];
        var presentCats = {};
        for (var i = 0; i < items.length; i++) { presentCats[items[i].categoryId] = true; }

        var alertCnt = items.filter(function (it) { return !!it.hasAlert; }).length;
        var openedCnt = items.filter(function (it) { return !it.allUnopened; }).length;

        var pendingCnt = items.filter(function (it) { return !!it.hasPendingFill; }).length;

        var modePills =
            pillBtn('all', '全部 (' + items.length + ')', state.filterMode === 'all', 'data-fmode') +
            pillBtn('alert', '仅看异常预警 (' + alertCnt + ')', state.filterMode === 'alert', 'data-fmode') +
            pillBtn('opened', '仅看已开启 (' + openedCnt + ')', state.filterMode === 'opened', 'data-fmode') +
            pillBtn('pending', '仅看待填报 (' + pendingCnt + ')', state.filterMode === 'pending', 'data-fmode');

        var catPills = pillBtn('ALL', '全部分类', state.filterCat === 'ALL', 'data-fcat');
        for (var c = 0; c < cats.length; c++) {
            if (presentCats[cats[c].id]) {
                catPills += pillBtn(cats[c].id, cats[c].name, state.filterCat === cats[c].id, 'data-fcat');
            }
        }

        var filtered = filterItems(items);
        var gridHtml = filtered.length
            ? renderMasonryGrid(filtered, data)
            : '<div class="qc-panel"><div class="qc-empty">' +
                (items.length === 0 ? '当前年度暂未分配任何事项' : '当前筛选条件下无匹配事项') +
              '</div></div>';

        return '<section class="qc-panel" style="padding:14px 16px;">' +
            '<div class="qc-filter-bar">' +
                '<div class="qc-pill-group">' + modePills + '</div>' +
                '<input type="text" id="dash-card-search" class="qc-search-input" placeholder="搜索事项代码或名称..." value="' + esc(state.searchKey) + '" />' +
            '</div>' +
            '<div class="qc-pill-group">' + catPills + '</div>' +
        '</section>' + gridHtml;
    }

    function filterItems(items) {
        var kw = (state.searchKey || '').trim().toLowerCase();
        return items.filter(function (it) {
            if (state.filterMode === 'alert' && !it.hasAlert) return false;
            if (state.filterMode === 'pending' && !it.hasPendingFill) return false;
            if (state.filterMode === 'opened' && it.allUnopened) return false;
            if (state.filterCat !== 'ALL' && it.categoryId !== state.filterCat) return false;
            if (kw) {
                var hay = ((it.itemCode || '') + ' ' + (it.itemName || '') + ' ' + (it.headline || '')).toLowerCase();
                if (hay.indexOf(kw) === -1) return false;
            }
            return true;
        });
    }

    function renderSingleItemCard(card, data) {
        var deduct = Number(card.effectiveDeduct || 0);
        var cardTone = card.tone || 'neutral';
        var blocks = card.blocks || [];
        var bCls = blocks.length >= 6 ? 'qc-blocks-many' : blocks.length === 4 ? 'qc-blocks-4' : blocks.length === 2 ? 'qc-blocks-2' : 'qc-blocks-1';

        var extraHtml = '';
        if (card.extra && card.extra.gapText) {
            extraHtml = '<span class="qc-tag qc-tag-' + esc(card.extra.gapTone || 'info') + '">' + esc(card.extra.gapText) + '</span>';
        }

        var blocksHtml = blocks.map(function (b) {
            if (b.unopened) {
                return '<div class="qc-block qc-block-unopened">' +
                    '<div class="qc-unopened-title">' + esc(b.title) + ' · 未开启</div>' +
                    '<div class="qc-unopened-days">距开启 ' + esc(b.daysUntilOpen) + ' 天</div>' +
                    (b.openDate ? '<div class="qc-unopened-date">' + esc(b.openDate) + '</div>' : '') +
                '</div>';
            }
            var tCls = b.tone ? (' tone-' + esc(b.tone)) : '';
            var badgeHtml = b.badge
                ? '<div style="margin-top:4px;"><span class="qc-tag qc-tag-' + esc(b.badgeTone || 'info') + '">' + esc(b.badge) + '</span></div>'
                : '';
            return '<div class="qc-block' + tCls + '">' +
                '<div class="qc-block-title">' + esc(b.title) + '</div>' +
                '<div class="qc-block-metric">' + esc(b.metric || b.stateLabel || '--') + '</div>' +
                (b.detail ? '<div class="qc-block-detail">' + esc(b.detail) + '</div>' : '') +
                badgeHtml +
            '</div>';
        }).join('');

        var taskUrl = 'qc/task?itemCode=' + encodeURIComponent(card.itemCode) + (data.orgId ? '&orgId=' + data.orgId : '');
        var scoreItemUrl = 'qc/score/progress/item?year=' + data.year + '&orgId=' + data.orgId + '&code=' + encodeURIComponent(card.itemCode);

        return '<article class="qc-item-card card-' + esc(cardTone) + '">' +
            '<div class="qc-item-head">' +
                '<div>' +
                    '<div><span class="qc-item-code">' + esc(card.itemCode) + '</span><span class="qc-item-name">' + esc(card.itemName) + '</span></div>' +
                    '<div class="qc-item-cat">' + esc(card.categoryName) + ' · ' + esc(card.status || '') + '</div>' +
                '</div>' +
                '<div class="qc-score-box">' +
                    '<div class="qc-score-num">' + fmtNum(card.currentScore, 2) + ' <small style="font-weight:400;color:#64748B;">/ ' + fmtNum(card.fullScore, 2) + '</small></div>' +
                    (deduct > 0 ? '<div class="qc-deduct-tag">扣 ' + fmtNum(deduct, 2) + '</div>' : '') +
                '</div>' +
            '</div>' +
            '<div class="qc-headline-row">' +
                '<span class="qc-headline-text">' + esc(card.headline || card.status || '--') + '</span>' +
                extraHtml +
            '</div>' +
            '<div class="qc-blocks ' + bCls + '">' + blocksHtml + '</div>' +
            '<div class="qc-item-foot">' +
                '<a class="qc-link" data-open-url="' + esc(taskUrl) + '" data-open-title="填报任务 · ' + esc(card.itemCode) + '">前往任务页 →</a>' +
                '<a class="qc-link" style="color:#64748B;font-weight:500;" data-open-url="' + esc(scoreItemUrl) + '" data-open-title="得分明细 · ' + esc(card.itemCode) + '">进度与扣分</a>' +
            '</div>' +
        '</article>';
    }

    function bindCardFiltersAndLinks(data) {
        function rerender() {
            disposeCharts();
            if (data.viewMode === 'FILLER') { renderFillerView(data); }
            else { renderOrgView(data); }
        }
        var mBtns = document.querySelectorAll('[data-fmode]');
        for (var i = 0; i < mBtns.length; i++) {
            mBtns[i].onclick = (function (b) {
                return function () { state.filterMode = b.getAttribute('data-fmode'); rerender(); };
            })(mBtns[i]);
        }
        var cBtns = document.querySelectorAll('[data-fcat]');
        for (var j = 0; j < cBtns.length; j++) {
            cBtns[j].onclick = (function (b) {
                return function () { state.filterCat = b.getAttribute('data-fcat'); rerender(); };
            })(cBtns[j]);
        }
        var searchEl = document.getElementById('dash-card-search');
        if (searchEl) {
            searchEl.oninput = function () {
                state.searchKey = searchEl.value;
                var pos = searchEl.selectionStart;
                rerender();
                var nextEl = document.getElementById('dash-card-search');
                if (nextEl) { nextEl.focus(); nextEl.setSelectionRange(pos, pos); }
            };
        }
        bindOpenLinks();
    }

    // ==================== 4. Dedicated Reviewer View (qc_admin) ====================
    function renderReviewerView(data) {
        var k = data.kpi || {};
        var html = '<section class="qc-kpi-grid">' +
            kpiCard('待复核 / 已复核',
                esc(k.pendingCount || 0) + ' <small style="font-size:15px;color:#64748B;">/ ' + esc(k.completedCount || 0) + '</small>',
                '完成率 ' + fmtNum(k.completionRate, 1) + '%（本人分派共 ' + esc(k.totalCount || 0) + ' 笔）',
                Number(k.pendingCount) > 0 ? 'warn' : 'ok') +
            kpiCard('抽验检出率',
                fmtNum(k.detectionRate, 1) + '%',
                '最终有扣分 ' + esc(k.detectedCount || 0) + ' 笔 / 已复核 ' + esc(k.completedCount || 0) + ' 笔',
                Number(k.detectedCount) > 0 ? 'info' : 'ok') +
            kpiCard('人工改判数',
                esc(k.manualAdjustCount || 0) + ' 笔',
                '加扣 ' + esc(k.manualIncreaseCount || 0) + ' · 调减 ' + esc(k.manualDecreaseCount || 0) + ' · 再更正 ' + esc(k.reCorrectedCount || 0),
                'info') +
            kpiCard('累计核定有效扣分',
                fmtNum(k.annualCumulativeDeduct, 2) + ' 分',
                '待办预警 ' + esc(k.urgentPendingCount || 0) + ' 笔 ｜ 不含阶段暂评',
                Number(k.urgentPendingCount) > 0 ? 'danger' : 'ok') +
        '</section>';

        html += '<div class="qc-two-col">' +
            '<section class="qc-panel">' +
                '<div class="qc-panel-head">' +
                    '<h2 class="qc-panel-title">裁定结果分布（4 互斥桶）</h2>' +
                    '<span class="qc-panel-sub">点击扇区筛选下方已裁定记录 · <a class="qc-link" data-open-url="qc/review?q=done" data-open-title="已复核记录">查看全部已复核 →</a></span>' +
                '</div>' +
                '<div id="chart-rev-buckets" class="qc-chart-box"></div>' +
            '</section>' +
            '<section class="qc-panel">' +
                '<div class="qc-panel-head">' +
                    '<h2 class="qc-panel-title">本人涉及事项复核分布</h2>' +
                    '<span class="qc-panel-sub">优先展示待复核事项，点击柱体筛选该事项</span>' +
                '</div>' +
                '<div id="chart-rev-items" class="qc-chart-box"></div>' +
            '</section>' +
        '</div>';

        html += '<section class="qc-panel">' +
            '<div class="qc-panel-head">' +
                '<h2 class="qc-panel-title">我的待复核清单（' + (data.pendingTasks || []).length + '）</h2>' +
                '<a class="qc-link" data-open-url="qc/review?q=pending" data-open-title="待复核清单">打开完整待复核列表 →</a>' +
            '</div>' +
            renderReviewerPendingTable(data.pendingTasks || []) +
        '</section>';

        var recent = data.recentVerdicts || [];
        var filteredRecent = state.reviewerBucketFilter
            ? recent.filter(function (r) { return r.bucket === state.reviewerBucketFilter; })
            : recent;
        var filterTag = state.reviewerBucketFilter
            ? '<span class="qc-tag qc-tag-info" style="margin-left:8px;">当前筛选：' + esc(bucketLabelByKey(state.reviewerBucketFilter)) +
              ' <a href="javascript:void(0)" id="clear-bucket-filter" style="color:#0A7C93;margin-left:4px;">×</a></span>'
            : '';

        html += '<section class="qc-panel">' +
            '<div class="qc-panel-head">' +
                '<h2 class="qc-panel-title">最近已裁定与更正记录（' + filteredRecent.length + '）' + filterTag + '</h2>' +
                '<span class="qc-panel-sub">展示初判 → 最终扣分变化，精准标识再更正与阶段暂评</span>' +
            '</div>' +
            renderReviewerCompletedTable(filteredRecent) +
        '</section>';

        var root = document.getElementById('dash-root');
        root.className = '';
        root.innerHTML = html;

        bindReviewerCharts(data);
        bindOpenLinks();
        var clr = document.getElementById('clear-bucket-filter');
        if (clr) {
            clr.onclick = function () {
                state.reviewerBucketFilter = null;
                disposeCharts();
                renderReviewerView(data);
            };
        }
    }

    function bucketLabelByKey(key) {
        var map = {
            PASS_ZERO: '无扣分通过',
            KEEP_INITIAL: '维持初判扣分',
            MANUAL_INCREASE: '人工加扣',
            MANUAL_DECREASE: '人工调减'
        };
        return map[key] || key;
    }

    function renderReviewerPendingTable(list) {
        if (!list.length) return '<div class="qc-empty">当前暂无分派给您的待复核任务</div>';
        var rows = list.map(function (p) {
            var phaseBadge = p.assessmentPhase === 'STAGE'
                ? ' <span class="qc-tag qc-tag-warn">阶段暂评</span>' : '';
            var urgentBadge = p.urgent
                ? ' <span class="qc-tag qc-tag-danger">' + esc(p.urgentReason || '待办预警') + '</span>' : '';
            return '<tr>' +
                '<td>#' + esc(p.reviewTaskId) + '</td>' +
                '<td>' + esc(p.orgCode + ' ' + p.orgName) + '</td>' +
                '<td><b>' + esc(p.itemCode) + '</b> ' + esc(p.itemName) + phaseBadge + '</td>' +
                '<td>' + esc(p.periodLabel || p.batch || '--') + '</td>' +
                '<td>' + fmtNum(p.initialDeduct, 2) + '</td>' +
                '<td>' + esc(p.assignedAt || '--') + urgentBadge + '</td>' +
                '<td><button type="button" class="qc-btn qc-btn-primary" style="height:26px;font-size:12px;" data-open-url="qc/review/task/' + esc(p.reviewTaskId) + '" data-open-title="复核裁定 #' + esc(p.reviewTaskId) + '">去裁定</button></td>' +
            '</tr>';
        }).join('');
        return '<div class="qc-table-wrap"><table class="qc-table"><thead><tr><th>任务ID</th><th>机构</th><th>事项</th><th>所属期/批次</th><th>冻结初判扣分</th><th>分派时间</th><th>操作</th></tr></thead><tbody>' + rows + '</tbody></table></div>';
    }

    function renderReviewerCompletedTable(list) {
        if (!list.length) return '<div class="qc-empty">暂无符合条件的已裁定记录</div>';
        var bucketTone = {
            PASS_ZERO: 'ok', KEEP_INITIAL: 'info', MANUAL_INCREASE: 'danger', MANUAL_DECREASE: 'warn'
        };
        var rows = list.slice(0, 30).map(function (r) {
            var tags = '<span class="qc-tag qc-tag-' + (bucketTone[r.bucket] || 'muted') + '">' + esc(r.bucketLabel) + '</span>';
            if (r.reCorrected) tags += ' <span class="qc-tag qc-tag-danger">再更正</span>';
            if (r.isStage) tags += ' <span class="qc-tag qc-tag-warn">阶段暂评</span>';
            if (r.inheritsStage) tags += ' <span class="qc-tag qc-tag-info">含继承结论</span>';
            var changed = Number(r.initialDeduct) !== Number(r.finalDeduct);
            var deltaColor = Number(r.finalDeduct) > Number(r.initialDeduct) ? '#D9383E' : Number(r.finalDeduct) < Number(r.initialDeduct) ? '#0E9E6E' : '#334155';
            return '<tr>' +
                '<td>#' + esc(r.reviewTaskId) + '</td>' +
                '<td>' + esc(r.orgCode + ' ' + r.orgName) + '</td>' +
                '<td><b>' + esc(r.itemCode) + '</b> ' + esc(r.itemName) + '</td>' +
                '<td>' + esc(r.periodLabel || r.batch || '--') + '</td>' +
                '<td style="font-weight:' + (changed ? '700' : '500') + ';color:' + deltaColor + ';">' + fmtNum(r.initialDeduct, 2) + ' → ' + fmtNum(r.finalDeduct, 2) + '</td>' +
                '<td>' + tags + '</td>' +
                '<td>' + esc(r.completedAt || '--') + '</td>' +
                '<td><a class="qc-link" data-open-url="qc/review/task/' + esc(r.reviewTaskId) + '" data-open-title="复核裁定 #' + esc(r.reviewTaskId) + '">查看/更正</a></td>' +
            '</tr>';
        }).join('');
        return '<div class="qc-table-wrap"><table class="qc-table"><thead><tr><th>任务ID</th><th>机构</th><th>事项</th><th>所属期/批次</th><th>初判 → 最终</th><th>裁定分类与标记</th><th>完成时间</th><th>操作</th></tr></thead><tbody>' + rows + '</tbody></table></div>';
    }

    function bindReviewerCharts(data) {
        var buckets = data.buckets || [];
        var totalDone = buckets.reduce(function (acc, b) { return acc + Number(b.value || 0); }, 0);
        var donut = makeChart('chart-rev-buckets');
        if (donut) {
            if (totalDone === 0) {
                document.getElementById('chart-rev-buckets').innerHTML = '<div class="qc-empty" style="padding-top:120px;">本年度暂无已完成裁定记录</div>';
            } else {
                var colorMap = {
                    PASS_ZERO: '#0E9E6E',
                    KEEP_INITIAL: '#1FAFCB',
                    MANUAL_INCREASE: '#D9383E',
                    MANUAL_DECREASE: '#F0A128'
                };
                donut.setOption({
                    tooltip: { trigger: 'item', formatter: '{b}：{c} 笔 ({d}%)' },
                    legend: { bottom: 4, textStyle: { fontSize: 12, color: '#475569' } },
                    series: [{
                        name: '裁定结果',
                        type: 'pie',
                        radius: ['48%', '70%'],
                        center: ['50%', '44%'],
                        label: { formatter: '{b}\n{c} 笔', fontSize: 12 },
                        data: buckets.map(function (b) {
                            return {
                                name: b.name,
                                value: Number(b.value || 0),
                                bucketKey: b.key,
                                itemStyle: { color: colorMap[b.key] || '#94A3B8' }
                            };
                        })
                    }]
                });
                donut.on('click', function (params) {
                    if (params.data && params.data.bucketKey) {
                        state.reviewerBucketFilter = state.reviewerBucketFilter === params.data.bucketKey ? null : params.data.bucketKey;
                        disposeCharts();
                        renderReviewerView(data);
                    }
                });
            }
        }

        var distribution = data.itemDistribution || [];
        var pendingItemCount = distribution.filter(function (item) { return Number(item.pending || 0) > 0; }).length;
        var limit = Math.max(12, pendingItemCount);
        var items = distribution.slice(0, limit).reverse();
        var chartEl = document.getElementById('chart-rev-items');
        if (chartEl) {
            chartEl.style.height = items.length > 12 ? Math.max(320, items.length * 28 + 64) + 'px' : '';
        }
        var bar = makeChart('chart-rev-items');
        if (bar) {
            if (!items.length) {
                chartEl.innerHTML = '<div class="qc-empty" style="padding-top:120px;">本年度暂无分派事项数据</div>';
            } else {
                bar.setOption({
                    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
                    legend: { bottom: 4, textStyle: { fontSize: 12, color: '#475569' } },
                    grid: { left: 10, right: 20, top: 12, bottom: 36, containLabel: true },
                    xAxis: { type: 'value', minInterval: 1, axisLabel: { color: '#64748B' } },
                    yAxis: {
                        type: 'category',
                        data: items.map(function (it) { return it.itemCode + ' ' + it.itemName; }),
                        axisLabel: { fontSize: 11, color: '#334155' }
                    },
                    series: [
                        { name: '待复核', type: 'bar', stack: 'total', barWidth: 16, itemStyle: { color: '#F0A128' }, data: items.map(function (it) { return it.pending; }) },
                        { name: '无扣分', type: 'bar', stack: 'total', barWidth: 16, itemStyle: { color: '#0E9E6E' }, data: items.map(function (it) { return it.passZero; }) },
                        { name: '有扣分', type: 'bar', stack: 'total', barWidth: 16, itemStyle: { color: '#D9383E' }, data: items.map(function (it) { return it.withDeduct; }) }
                    ]
                });
                bar.on('click', function (params) {
                    var it = items[params.dataIndex];
                    if (it && it.itemCode) {
                        openPage('复核抽验 · ' + it.itemCode, 'qc/review?itemCode=' + encodeURIComponent(it.itemCode));
                    }
                });
            }
        }
    }

    // ==================== Helpers ====================
    function kpiCard(label, valueHtml, sub, tone) {
        return '<div class="qc-kpi tone-' + esc(tone || 'info') + '">' +
            '<div class="qc-kpi-label">' + esc(label) + '</div>' +
            '<div class="qc-kpi-value">' + valueHtml + '</div>' +
            '<div class="qc-kpi-sub">' + esc(sub || '') + '</div>' +
        '</div>';
    }

    function pillBtn(val, label, active, attr) {
        return '<button type="button" class="qc-pill' + (active ? ' active' : '') + '" ' + attr + '="' + esc(val) + '">' + esc(label) + '</button>';
    }

    function bindOpenLinks() {
        var links = document.querySelectorAll('[data-open-url]');
        for (var i = 0; i < links.length; i++) {
            links[i].onclick = (function (el) {
                return function (e) {
                    if (e && e.preventDefault) e.preventDefault();
                    openPage(el.getAttribute('data-open-title') || '质控详情', el.getAttribute('data-open-url'));
                };
            })(links[i]);
        }
    }

    function renderEmptyView(data) {
        var root = document.getElementById('dash-root');
        root.className = 'qc-panel';
        root.innerHTML = '<div class="qc-empty">' + esc(data.message || '当前暂无可展示的看板数据') + '</div>';
    }

    function render(data) {
        disposeCharts();
        state.data = data;
        renderTopControls(data);
        if (data.viewMode === 'GROUP') { renderGroupView(data); }
        else if (data.viewMode === 'ORG') { renderOrgView(data); }
        else if (data.viewMode === 'FILLER') { renderFillerView(data); }
        else if (data.viewMode === 'REVIEWER') { renderReviewerView(data); }
        else { renderEmptyView(data); }
    }

    function loadDashboard() {
        var root = document.getElementById('dash-root');
        root.className = 'qc-loading';
        root.textContent = '正在加载实时业务数据...';
        var url = cfg.ctx + 'qc/dashboard/data?year=' + encodeURIComponent(state.year);
        if (state.orgId != null) { url += '&orgId=' + encodeURIComponent(state.orgId); }

        fetch(url, { credentials: 'same-origin', headers: { 'X-Requested-With': 'XMLHttpRequest' } })
            .then(function (resp) { return resp.json(); })
            .then(function (res) {
                if (res && Number(res.code) === 0 && res.data) {
                    render(res.data);
                } else {
                    root.className = 'qc-panel';
                    root.innerHTML = '<div class="qc-empty" style="color:#D9383E;">' + esc((res && res.msg) || '加载看板数据失败') + '</div>';
                }
            })
            .catch(function (err) {
                root.className = 'qc-panel';
                root.innerHTML = '<div class="qc-empty" style="color:#D9383E;">看板请求异常：' + esc(err && err.message || err) + '</div>';
            });
    }

    document.addEventListener('DOMContentLoaded', function () {
        initYearSelect();
        document.getElementById('dash-refresh').onclick = function () { loadDashboard(); };
        window.addEventListener('resize', resizeCharts);
        loadDashboard();
    });
})();
