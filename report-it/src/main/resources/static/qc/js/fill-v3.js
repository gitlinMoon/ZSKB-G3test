(function () {
			var fields = _formJson.fields || [];
			var sections = _formJson.sections || [];
			var sectionFields = _formJson.section_fields;
			var atts = window._atts || [];
			var attIdsByField = {};
			var pendingUploads = 0;
			var submitting = false;

			// 已有提交回显
			atts.forEach(function (a) {
				if (!attIdsByField[a.fieldKey]) attIdsByField[a.fieldKey] = [];
				attIdsByField[a.fieldKey].push({ attId: a.attId, link: a.url, name: a.fileName });
			});

			var forceReadOnly = window._qcFillCfg.forceReadOnly;
			var overdueAllow = window._qcFillCfg.overdueAllow;
		var canSubmit = window._qcFillCfg.canSubmit;
		var readOnly = forceReadOnly || !canSubmit || _formJson.inputChannel === 'EMAIL';

		function fieldByKey(key) {
			for (var i = 0; i < fields.length; i++) if (fields[i].key === key) return fields[i];
			return null;
		}

		function esc(s) { return String(s == null ? '' : s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;'); }

		function fieldLabel(f) {
			if (window._itemCode === 'MM') {
				if (f.key === 'systems') return '所更换的系统';
				if (f.key === 'done_date') return '密码更换日期';
				if (f.key === 'rec') return '更换记录附件（证明材料）';
			}
			if (window._itemCode === 'MMSQ' && f.key === 'shots') return '各系统密码策略截图（证明材料）';
			return f.label;
		}

		function control(f) {
			var v = window._values[f.key];
			var req = '<span class="req"' + (f.required ? '' : ' style="display:none"') + ' data-req-star="' + esc(f.key) + '">*</span>';
			var tipText = f.key === 'rqjs_train' && !f.required
				? '有重大权限变化时应上传；缺少记录将按评分规则扣分。' : f.tip;
			if (window._itemCode === 'ZHLC' && f.key === 'zhlc_oa') {
				tipText = (tipText ? tipText + ' ' : '') + '无单据的口头变更会按规则扣分。';
			}
			var inlineHint = '';
			if (window._itemCode === 'PPL' && f.key === 'rows') {
				inlineHint = '<small class="qc-field-inline-hint">缺一季度扣0.5分（共4季度，每季限填1行）</small>';
				tipText = '';
			}
			var tip = tipText ? '<div class="qc-tip">' + esc(tipText) + '</div>' : '';
			var html = '<div class="qc-field" data-key="' + f.key + '" data-type="' + f.type + '"><label>' + esc(fieldLabel(f)) + req + inlineHint + '</label>';
			switch (f.type) {
				case 'text': case 'number': case 'date':
					html += '<input type="' + (f.type === 'number' ? 'number' : f.type === 'date' ? 'date' : 'text')
						+ '" class="form-control" style="max-width:420px" data-role="v"' + (f.type === 'number' ? ' min="0" step="1"' : '') + (f.type === 'date' && businessDate ? ' max="' + esc(businessDate) + '"' : '') + ' value="' + esc(v) + '">';
					break;
				case 'datetime':
					var dtVal = v ? String(v).trim().replace(' ', 'T').slice(0, 16) : '';
					html += '<input type="datetime-local" class="form-control" style="max-width:420px" data-role="v"' + (businessDate ? ' max="' + esc(businessDate) + 'T23:59"' : '') + ' value="' + esc(dtVal) + '">';
					break;
				case 'textarea':
					html += '<textarea class="form-control" rows="3" data-role="v">' + esc(v) + '</textarea>';
					break;
				case 'select':
					html += '<select class="form-control" style="max-width:300px" data-role="v"><option value="">请选择</option>';
					(f.options || []).forEach(function (o) { html += '<option ' + (v === o ? 'selected' : '') + '>' + esc(o) + '</option>'; });
					html += '</select>';
					break;
				case 'boolean':
					html += '<label class="qc-check"><input type="radio" name="qc-bool-' + esc(f.key) + '" data-role="v" value="true" ' + (v === true ? 'checked' : '') + '> 是</label>';
					html += '<label class="qc-check"><input type="radio" name="qc-bool-' + esc(f.key) + '" data-role="v" value="false" ' + (v === false ? 'checked' : '') + '> 否</label>';
					break;
				case 'photo':
					html += '<input type="file" accept=".bmp,.gif,.jpg,.jpeg,.png" multiple data-role="file" ' + (readOnly ? 'disabled' : '') + '>';
					html += '<div class="qc-tip">图片支持 JPG、PNG、GIF、BMP；单个文件不超过 ' + esc(window._uploadMaxSize || '10MB') + '。</div>';
					html += '<div class="qc-filelist" data-role="list"></div>' + tip;
					return html + '</div>';
				case 'file':
					var single = window._itemCode === 'PPL' && f.key === 'register';
					html += '<input type="file" ' + (single ? '' : 'multiple ') + 'data-role="file" ' + (readOnly ? 'disabled' : '') + '>';
					html += '<div class="qc-tip">支持常用图片、Word、Excel、PPT、PDF、TXT、压缩包及 MP4/AVI/RMVB；单个文件不超过 ' + esc(window._uploadMaxSize || '10MB') + '。</div>';
					html += '<div class="qc-filelist" data-role="list"></div>' + tip;
					return html + '</div>';
				case 'table':
					var cols = f.columns || [];
					html += '<div class="qc-table-rows"><table><thead><tr>';
					cols.forEach(function (c) { html += '<th>' + esc(c) + '</th>'; });
					html += '<th style="width:44px"></th></tr></thead><tbody data-role="tbody"></tbody></table>';
					var addLabel = window._itemCode === 'MM' && f.key === 'system_changes' ? '增加系统' : '加一行';
					html += '<div style="margin-top:6px"><a href="javascript:void(0)" onclick="qcTableAddRow(this)"><i class="fa fa-plus"></i> ' + addLabel + '</a></div></div>' + tip;
					return html + '</div>';
			}
			html += tip + '</div>';
			return html;
		}

        var quarters = ['第一季度', '第二季度', '第三季度', '第四季度'];
        var mmsqGroups = [
            ['普通账号密码策略', ['chk_len','chk_case','chk_first','chk_valid','chk_lock','chk_idle','chk_log'], ['长度≥8位','大小写+数字','首登强制改密','有效期90天','3次失败锁定','15分钟空闲登出','失败日志']],
            ['特权账号密码策略', ['chk_p_len','chk_p_valid','chk_p_hist'], ['特权≥12位','特权有效期60天','特权历史6个']]
        ];
        function nestedFiles(el, key, ids, photo) {
            var files = Array.from(ids || [], Number);
            var list = document.createElement('div'); list.className = 'qc-nested-files';
            function refresh() {
                list.replaceChildren();
                files.forEach(function (id) {
                    var meta = (attIdsByField[key] || []).find(function (a) { return Number(a.attId) === id; });
                    var row = document.createElement('span'); row.className = 'qc-nested-chip';
                    var link = document.createElement('a');
                    link.href = ctx + 'qc/task/att/' + id; link.textContent = meta ? meta.name : '附件';
                    link.target = '_blank'; link.rel = 'noopener noreferrer'; row.appendChild(link);
                    if (photo || (meta && /\.(pdf|png|jpe?g|gif|bmp)$/i.test(meta.name))) {
                        var preview = link.cloneNode(); preview.href += '/preview'; preview.textContent = '预览'; row.appendChild(preview);
                    }
                    if (!readOnly) {
                        var remove = document.createElement('a'); remove.href = 'javascript:void(0)'; remove.style.color = '#E5484D'; remove.textContent = '×';
                        remove.onclick = function () { files.splice(files.indexOf(id), 1); refresh(); }; row.appendChild(remove);
                    }
                    list.appendChild(row);
                });
            }
            if (!readOnly) {
                var btn = document.createElement('label'); btn.className = 'qc-nested-upload-btn';
                btn.innerHTML = '<i class="fa fa-upload"></i> ' + (photo ? '上传截图' : '上传报告');
                var upload = document.createElement('input'); upload.type = 'file'; upload.multiple = true; upload.style.display = 'none';
                if (photo) upload.accept = '.bmp,.gif,.jpg,.jpeg,.png';
                upload.setAttribute('aria-label', photo ? '上传该系统密码策略截图' : '上传该季度执行报告');
                upload.onchange = function () {
                    Array.from(upload.files).forEach(function (file) {
                        uploadOne(file, {key:key}, el, function (id, name) {
                            if (!attIdsByField[key]) attIdsByField[key] = [];
                            attIdsByField[key].push({attId:id, name:name}); files.push(id); refresh();
                        });
                    });
                    upload.value = '';
                };
                btn.appendChild(upload); el.appendChild(btn);
            }
            el.appendChild(list);
            refresh(); return files;
        }
        function renderSystemPolicies(el) {
            var list = document.createElement('div'); el.appendChild(list);
            function add(system) {
                var card = document.createElement('div'); card.className = 'qc-sys-card'; list.appendChild(card);
                var head = document.createElement('div'); head.className = 'qc-sys-head'; card.appendChild(head);
                var nameWrap = document.createElement('label');
                nameWrap.innerHTML = '系统名称 <span class="req">*</span><input class="form-control" maxlength="200" placeholder="例如：HIS系统 / EMR系统">';
                var name = nameWrap.querySelector('input'); name.value = system.name || '';
                head.appendChild(nameWrap);
                if (!readOnly) {
                    var remove = document.createElement('button'); remove.type = 'button'; remove.className = 'btn btn-danger btn-outline btn-xs'; remove.textContent = '删除系统';
                    remove.onclick = function () { if (list.children.length > 1) card.remove(); else $.modal.msgWarning('至少保留一个系统'); };
                    head.appendChild(remove);
                }
                var photos = document.createElement('div'); photos.className = 'qc-sys-shots';
                photos.innerHTML = '<div class="qc-sys-shots-title">该系统密码策略截图 <span class="req">*</span></div>';
                card.appendChild(photos);
                var shots = nestedFiles(photos, 'shots', system.shots || [], true), answers = {};
                mmsqGroups.forEach(function (group) {
                    var details = document.createElement('details'); details.className = 'qc-sys-details';
                    var summary = document.createElement('summary');
                    var grid = document.createElement('div'); grid.className = 'qc-sys-grid';
                    details.appendChild(summary); details.appendChild(grid); card.appendChild(details);
                    function refresh() {
                        var met = group[1].filter(function (key) { return answers[key].value === 'true'; }).length;
                        var filled = group[1].filter(function (key) { return answers[key].value !== ''; }).length;
                        summary.textContent = group[0] + '（' + group[1].length + '项 · 已答 ' + filled + '/' + group[1].length + '，满足 ' + met + '/' + group[1].length + '）';
                    }
                    group[1].forEach(function (key, i) {
                        var label = document.createElement('label'); label.className = 'qc-sys-item';
                        var span = document.createElement('span'); span.textContent = group[2][i];
                        var select = document.createElement('select'); select.className = 'form-control input-sm';
                        select.innerHTML = '<option value="">请选择</option><option value="true">是</option><option value="false">否</option>';
                        select.value = typeof system[key] === 'boolean' ? String(system[key]) : '';
                        answers[key] = select; select.onchange = refresh;
                        label.appendChild(span); label.appendChild(select); grid.appendChild(label);
                    }); refresh();
                });
                card.collectSystem = function () {
                    var values = {name:name.value.trim(), shots:shots.slice()};
                    Object.keys(answers).forEach(function (key) { if (answers[key].value) values[key] = answers[key].value === 'true'; });
                    return values;
                };
            }
            var systems = window._values.system_policies;
            if (!Array.isArray(systems) || !systems.length) systems = [window._values.chk_len !== undefined ? window._values : {}];
            systems.forEach(add);
            if (!readOnly) {
                var more = document.createElement('button'); more.type = 'button'; more.className = 'btn btn-primary btn-outline btn-sm'; more.innerHTML = '<i class="fa fa-plus"></i> 增加系统';
                more.onclick = function () { add({}); }; el.appendChild(more);
            }
            el.collectSystems = function () { return Array.from(list.children, function (card) { return card.collectSystem(); }); };
        }

        function isQuarterTable(f) { return window._itemCode === 'PPL' && f.key === 'rows' && f.columns.length === 6; }
		function appendTableRow(tbody, f, cells) {
			var tr = document.createElement('tr');
			(f.columns || []).forEach(function (column, index) {
                if (isQuarterTable(f) && index === 0) {
                    var select = document.createElement('select'); select.setAttribute('aria-label', '季度');
                    ['', ...quarters].forEach(function (quarter) { select.add(new Option(quarter || '请选择季度', quarter)); });
                    select.value = cells[0] || ''; tr.insertCell(-1).appendChild(select); return;
                }
                if (isQuarterTable(f) && index === 5) {
                    tr.quarterFiles = nestedFiles(tr.insertCell(-1), 'sheet', String(cells[5] || '').split(',').filter(Boolean), false); return;
                }
				var type = f.column_types && f.column_types[index] === 'date' ? 'date' : 'text';
				var maxAttr = type === 'date' && businessDate ? ' max="' + esc(businessDate) + '"' : '';
				tr.insertCell(-1).innerHTML = '<input type="' + type + '"' + maxAttr + ' value="' + esc(cells[index]) + '">';
			});
			tr.insertCell(-1).innerHTML = readOnly ? '' : '<a href="javascript:void(0)" style="color:#E5484D" onclick="this.closest(\'tr\').remove()">删</a>';
			tbody.appendChild(tr);
		}

		window.qcTableAddRow = function (a) {
			if (readOnly) return;
			var field = a.closest('.qc-field');
			var f = fieldByKey(field.getAttribute('data-key'));
            var tbody = field.querySelector('tbody');
            if (f && (!isQuarterTable(f) || tbody.rows.length < 4)) appendTableRow(tbody, f, []);
		};

		function tableToRows(el) {
			var rows = [];
			el.querySelectorAll('tr').forEach(function (tr) {
				var cells = [];
				if (tr.quarterFiles) {
                    Array.from(tr.cells).slice(0, 5).forEach(function (cell) { cells.push(cell.firstElementChild.value.trim()); });
                    cells.push(tr.quarterFiles.join(','));
                } else tr.querySelectorAll('input').forEach(function (inp) { cells.push(inp.value.trim()); });
				var allEmpty = cells.every(function (c) { return !c; });
				if (!allEmpty) rows.push(cells);
			});
			return rows;
		}

		function renderFiles(el, f) {
			var list = el.querySelector('[data-role=list]');
			list.innerHTML = '';
			(attIdsByField[f.key] || []).forEach(function (it, idx) {
				var isImg = /\.(png|jpg|jpeg|gif|bmp)$/i.test(it.name || '');
				var canPreview = isImg || /\.pdf$/i.test(it.name || '');
				var downloadUrl = ctx + 'qc/task/att/' + Number(it.attId);
				var previewUrl = downloadUrl + '/preview';
				var inner = isImg ? '<a href="' + previewUrl + '" target="_blank" rel="noopener noreferrer" title="预览图片"><img src="' + previewUrl + '" alt="' + esc(it.name) + '"></a> ' : '<i class="fa fa-paperclip"></i> ';
				inner += '<a href="' + downloadUrl + '" target="_blank" rel="noopener noreferrer">' + esc(it.name) + '</a>';
				if (canPreview) { inner += ' <a href="' + previewUrl + '" target="_blank" rel="noopener noreferrer">预览</a>'; }
				list.innerHTML += '<span class="qf-item" data-att="' + it.attId + '">' + inner
					+ (readOnly ? '' : ' <a href="javascript:void(0)" style="color:#E5484D" onclick="qcDelAtt(this)">×</a>') + '</span>';
			});
		}

		window.qcDelAtt = function (a) {
			var item = a.closest('.qf-item');
			var key = item.closest('.qc-field').getAttribute('data-key');
			var id = Number(item.getAttribute('data-att'));
			attIdsByField[key] = (attIdsByField[key] || []).filter(function (it) { return Number(it.attId) !== id; });
			item.remove();
		};

		function bindUpload(el, f) {
			var input = el.querySelector('[data-role=file]');
			if (!input) return;
			input.addEventListener('change', function () {
				var files = input.files;
				for (var i = 0; i < files.length; i++) {
					uploadOne(files[i], f, el);
				}
				input.value = '';
			});
		}

		function uploadOne(file, f, el, receive) {
			pendingUploads++;
			var fd = new FormData();
			fd.append('file', file);
			fd.append('fieldKey', f.key);
			fd.append('taskId', window._taskId);
			$.ajax({
				url: ctx + 'qc/task/upload', type: 'post', dataType: 'json', data: fd, processData: false, contentType: false,
				success: function (r) {
					QcReviewFeedback.handle(r, function () {
						if (!r.attId || !r.url) { QcReviewFeedback.handleError(null); return; }
                        if (receive) { receive(Number(r.attId), r.fileName || file.name); return; }
						if (!attIdsByField[f.key]) attIdsByField[f.key] = [];
						attIdsByField[f.key].push({ attId: r.attId, url: r.url, link: ctx.replace(/\/$/, '') + r.url, name: r.fileName });
						renderFiles(el, f);
					});
				},
				error: QcReviewFeedback.handleError,
				complete: function () { pendingUploads--; }
			});
		}

		function itemSectionHint() {
			if (window._itemCode === 'CXBG') return '须上传清单及3例完整样本（每例核验申请/测试/双签/备份回退/上线/验证，每缺1环节扣0.5分，最多扣3分）';
			if (window._itemCode === 'PZBG') return '须上传3例配置变更记录（每例核验备份/回退/测试/验证，每缺1项扣0.4分）';
			if (window._itemCode === 'FJBS') return '至少1张，每缺1系统扣0.7分';
			if (window._itemCode === 'ZCMX') return '缺1类扣0.5分；无核对记录扣1分';
			if (window._itemCode === 'AQSB') return '缺更新或留痕各扣0.5分';
			return '';
		}



        function conditionalFor(key) {
            return window.QcFormRules.conditionalVisible(window._itemCode, key, fieldByKey, function (parent) {
                var el = document.querySelector('[data-key="' + parent + '"]');
                return !!el && booleanValue(el) === true;
            });
        }
		function syncConditionalStars() {
			function numVal(key) {
				var inp = document.querySelector('[data-key="' + key + '"] [data-role=v]');
				return inp ? Number(inp.value) : 0;
			}
			function boolVal(key) {
				var el = document.querySelector('[data-key="' + key + '"]');
				return el ? booleanValue(el) : null;
			}
			function setStar(key, show) {
				var star = document.querySelector('[data-req-star="' + key + '"]');
				if (star) star.style.display = show ? '' : 'none';
			}
			if (fieldByKey('dwtg_ledger')) setStar('dwtg_ledger', window.QcFormRules.ledgerRequiredKeys.dwtg_ledger(numVal));
			if (fieldByKey('qxqd_ledger')) setStar('qxqd_ledger', window.QcFormRules.ledgerRequiredKeys.qxqd_ledger(numVal));
			if (fieldByKey('pldc_ledger')) setStar('pldc_ledger', window.QcFormRules.ledgerRequiredKeys.pldc_ledger(numVal));
            fields.forEach(function (field) {
                var condition = conditionalFor(field.key);
                if (condition === null) return;
                var el = document.querySelector('[data-key="' + field.key + '"]');
                if (el) {
                    el.hidden = !condition;
                    el.style.display = condition ? '' : 'none';
                }
                setStar(field.key, condition);
            });
            var ylMain = document.getElementById('ylMainBlock');
            if (ylMain) {
                var showYlMain = boolVal('performed') === true;
                ylMain.hidden = !showYlMain;
                ylMain.style.display = showYlMain ? '' : 'none';
            }
			if (fieldByKey('lzd_hr')) setStar('lzd_hr', window.QcFormRules.ledgerRequiredKeys.lzd_hr(boolVal));
			if (window._itemCode === 'ZGZL' && fieldByKey('rec')) setStar('rec', true);
			if (window._itemCode === 'ZGZL' && fieldByKey('closed_at')) setStar('closed_at', boolVal('completed') !== false);
		}

		function build() {
			var root = document.getElementById('qcForm');
            if (_formJson.notice) {
                var notice = document.createElement('p');notice.className = 'alert alert-warning';notice.textContent = _formJson.notice;root.appendChild(notice);
            }
            if ((_formJson.contextFields || []).length) {
                var contextCard = document.createElement('div');contextCard.className = 'qc-card';
                var ctxTitle = document.createElement('div');ctxTitle.className = 'qc-sec-title';
                ctxTitle.textContent = window._itemCode === 'ZGZL' ? '整改任务来源' : '任务上下文信息';
                contextCard.appendChild(ctxTitle);
                (_formJson.contextFields || []).forEach(function (field) {
                    var value = window._formContext[field.key];
                    if (field.key === 'batch_type' && value == null) value = window._taskBatch;
                    var row = document.createElement('p');row.style.margin = '4px 0';
                    row.innerHTML = '<strong>' + esc(field.label) + '：</strong>' + esc(value == null || value === '' ? '未提供' : String(value));
                    contextCard.appendChild(row);
                });root.appendChild(contextCard);
            }
			var groups;
			if (sectionFields && sections.length === sectionFields.length) {
				groups = sectionFields.map(function (keys, i) { return { sec: sections[i], fields: keys.map(fieldByKey).filter(Boolean) }; });
			} else {
				groups = [{ sec: null, fields: fields }];
			}
			var hint = itemSectionHint();
			function appendFieldControl(container, f) {
				if (f.serverDerived && !(readOnly && window._itemCode === 'MMSQ' && !Array.isArray(window._values.system_policies))) return;
				if (f.key === 'system_policies' && readOnly && !Array.isArray(window._values.system_policies)) return;
				container.insertAdjacentHTML('beforeend', control(f));
				var el = container.querySelector('[data-key="' + f.key + '"]');
				if (f.key === 'system_policies') renderSystemPolicies(el);
				if (f.type === 'table') {
					var rows = (window._values[f.key] || []).slice();
					if (isQuarterTable(f)) rows = rows.filter(function (row) { return row.length === 6; });
					var tbody = el.querySelector('[data-role=tbody]');
					if (!rows.length) rows.push((f.columns || []).map(function () { return ''; }));
					rows.forEach(function (cells) { appendTableRow(tbody, f, cells); });
				}
				if (f.type === 'photo' || f.type === 'file') renderFiles(el, f);
				bindUpload(el, f);
			}
			groups.forEach(function (g, gIdx) {
				var card = document.createElement('div');
				card.className = 'qc-card';
				card.innerHTML = '<div class="qc-sec-title">填报内容' + (gIdx === 0 && hint ? '<small>' + esc(hint) + '</small>' : '') + '</div>';
				if (window._itemCode === 'YL' && gIdx === 0 && fieldByKey('performed')) {
					var ylBasicsKeys = ['scene', 'date', 'attend'];
					var ylUploadKeys = ['plan', 'report', 'photos', 'signin', 'notice'];
					var ylRevisionKeys = ['plan_revised', 'plan_revision'];
					var renderedKeys = new Set();
					appendFieldControl(card, fieldByKey('performed'));
					renderedKeys.add('performed');

					var ylMain = document.createElement('div');
					ylMain.className = 'qc-yl-main';
					ylMain.id = 'ylMainBlock';
					ylMain.innerHTML = '<div class="qc-yl-block-title">演练开展信息与证明材料</div>';

					var basicsWrap = document.createElement('div');
					basicsWrap.className = 'qc-yl-basics';
					ylBasicsKeys.forEach(function (k) {
						var f = fieldByKey(k);
						if (f) { appendFieldControl(basicsWrap, f); renderedKeys.add(k); }
					});
					ylMain.appendChild(basicsWrap);

					var uploadTitle = document.createElement('div');
					uploadTitle.className = 'qc-yl-sub-title';
					uploadTitle.textContent = '演练证明材料上传';
					ylMain.appendChild(uploadTitle);

					var uploadsWrap = document.createElement('div');
					uploadsWrap.className = 'qc-yl-uploads';
					ylUploadKeys.forEach(function (k) {
						var f = fieldByKey(k);
						if (f) { appendFieldControl(uploadsWrap, f); renderedKeys.add(k); }
					});
					ylMain.appendChild(uploadsWrap);

					var revisionBox = document.createElement('div');
					revisionBox.className = 'qc-yl-revision';
					revisionBox.innerHTML = '<div class="qc-yl-block-title">预案修订情况</div>';
					ylRevisionKeys.forEach(function (k) {
						var f = fieldByKey(k);
						if (f) { appendFieldControl(revisionBox, f); renderedKeys.add(k); }
					});
					ylMain.appendChild(revisionBox);

					card.appendChild(ylMain);
					g.fields.forEach(function (f) {
						if (!renderedKeys.has(f.key)) appendFieldControl(card, f);
					});
				} else {
					g.fields.forEach(function (f) { appendFieldControl(card, f); });
				}
				root.appendChild(card);
			});
			root.addEventListener('input', syncConditionalStars);
			root.addEventListener('change', syncConditionalStars);
			syncConditionalStars();
			document.getElementById('lockTag').style.display = readOnly ? '' : 'none';
			document.getElementById('btnSubmit').style.display = readOnly ? 'none' : '';
			if (readOnly) {
				root.querySelectorAll('input, select, textarea').forEach(function (el) { el.disabled = true; });
				root.querySelectorAll('.qc-table-rows > div').forEach(function (el) { el.style.display = 'none'; });
			}
		}

		function booleanValue(el) {
			var answer = el.querySelector('[data-role=v]:checked');
			return answer ? answer.value === 'true' : null;
		}

		function collect() {
			var values = {};
			var missing = [];
			fields.forEach(function (f) {
				var el = document.querySelector('[data-key="' + f.key + '"]');
				if (!el) return;
                var condition = conditionalFor(f.key);
                if (condition === false) return;
                var required = f.required || condition === true;
				switch (f.type) {
                    case 'json':
                        var systems = el.collectSystems();
                        var keys = mmsqGroups[0][1].concat(mmsqGroups[1][1]);
                        if (systems.some(function (system) { return !system.name || !system.shots.length || keys.some(function (key) { return typeof system[key] !== 'boolean'; }); }))
                            missing.push('每个系统须填写名称、上传截图并回答十项策略');
                        values.system_policies = systems;
                        values.shots = systems.flatMap(function (system) { return system.shots; });
                        keys.forEach(function (key) { values[key] = systems.every(function (system) { return system[key] === true; }); });
                        break;
					case 'text': case 'number': case 'date': case 'select':
						var inp = el.querySelector('[data-role=v]');
						var val = inp.value.trim();
						if (val !== '') values[f.key] = val;
						if (required && val === '') { inp.classList.add('qc-err'); missing.push(fieldLabel(f)); }
						break;
					case 'datetime':
						var dtInp = el.querySelector('[data-role=v]');
						var dtVal = dtInp.value.trim().replace('T', ' ').slice(0, 16);
						if (dtVal !== '') values[f.key] = dtVal;
						if (required && dtVal === '') { dtInp.classList.add('qc-err'); missing.push(fieldLabel(f)); }
						break;
					case 'textarea':
						var ta = el.querySelector('[data-role=v]');
						var tv = ta.value.trim();
						if (tv !== '') values[f.key] = tv;
						if (required && tv === '') { ta.classList.add('qc-err'); missing.push(fieldLabel(f)); }
						break;
					case 'boolean':
						var answer = booleanValue(el);
						if (answer !== null) values[f.key] = answer;
						if (required && answer === null) missing.push(fieldLabel(f));
						break;
					case 'photo': case 'file':
						var ids = [];
						el.querySelectorAll('.qf-item').forEach(function (it) { ids.push(parseInt(it.getAttribute('data-att'))); });
						values[f.key] = ids;
                        if (window._itemCode === 'PPL' && f.key === 'register' && ids.length > 1) missing.push('表7登记清单请合并为一份文件');
						if (required && !ids.length) { missing.push(fieldLabel(f)); }
						break;
					case 'table':
						var rows = tableToRows(el.querySelector('[data-role=tbody]'));
                        if (isQuarterTable(f)) {
                            var selected = new Set();
                            values.sheet = [];
                            rows.forEach(function (row) {
                                if (!quarters.includes(row[0]) || selected.has(row[0]) || !row[5]) missing.push('表8：每季度限一行，须选择季度并上传报告');
                                selected.add(row[0]);
                                if (row[5]) values.sheet.push.apply(values.sheet, row[5].split(',').map(Number));
                            });
                        }
						values[f.key] = rows;
						if (required && !rows.length) { missing.push(fieldLabel(f)); }
						if (window._itemCode === 'MM' && f.key === 'system_changes' && rows.some(function (row) { return row.length !== 2 || !row[0] || !row[1]; })) {
							missing.push('系统更换记录：请补全每行的系统名称和密码更换日期');
						}
						break;
				}
			});
            if (window._itemCode === 'YL') {
                ['has_scene','has_people','has_problems','has_improvements','signin_notice_complete'].forEach(function (key) { values[key] = true; });
            }
            if (window._itemCode === 'YSXM') {
                values.has_progress = true;
                values.has_budget_execution = true;
            }
            if (fieldByKey('qxqd_ledger') && Number(values.qxqd_cnt) > 0 && !(values.qxqd_ledger || []).length) {
                missing.push('权利请求笔数大于0时必须上传权利请求/答复台账');
            }
            if (fieldByKey('qxqd_cnt') && values.qxqd_cnt != null) {
                var qxqdSum = (Number(values.qxqd_ok) || 0) + (Number(values.overdues) || 0) + (Number(values.unexplained_refusals) || 0);
                if (qxqdSum > Number(values.qxqd_cnt)) missing.push('按期答复数、已超期请求数与拒绝未说明理由次数之和不能大于权利请求笔数');
            }
            if (Number(values.pldc_cnt) > 0 && !(values.pldc_ledger || []).length) missing.push('有导出业务时必须上传批量导出台账');
            if ((Number(values.dwtg_out) > 0 || Number(values.dwtg_auth) > 0) && !(values.dwtg_ledger || []).length) missing.push('有对外提供或委托业务时必须上传台账');
            if (fieldByKey('lzd_hr') && values.hr_linkage !== false && !(values.lzd_hr || []).length) missing.push('已建立HR联动机制时必须上传证明附件');
            if (window._itemCode === 'ZGZL' && fieldByKey('rec') && !(values.rec || []).length) missing.push('整改证据');
            if (window._itemCode === 'ZGZL' && values.completed === true && !values.closed_at) missing.push('实际完成日期');
			return { values: values, missing: missing };
		}

		window.submitForm = function () {
			if (readOnly || submitting) return;
			if (pendingUploads) { $.modal.msgWarning('附件正在上传，请等待完成后提交'); return; }
			var r = collect();
			if (r.missing.length) { $.modal.msgWarning('必填项未填：' + r.missing.join('、')); return; }
			submitting = true;
			document.getElementById('btnSubmit').disabled = true;
			$.ajax({
				url: ctx + 'qc/task/submit', type: 'post', dataType: 'json', contentType: 'application/json',
				data: JSON.stringify({ taskId: _taskId, rowRevision: _rowRevision, requestKey: _requestKey, valuesJson: JSON.stringify(r.values) }),
				success: function (res) {
					QcReviewFeedback.handle(res, function () {
						$.operate.successTabCallback({ code: 0, msg: '提交成功，材料已保存；最终截止后按规则初判和抽样复核。' });
					});
				},
				error: QcReviewFeedback.handleError,
				complete: function () {
					submitting = false;
					document.getElementById('btnSubmit').disabled = false;
				}
			});
		};

		window.backToList = function () {
			$.modal.closeTab();
		};

		function initHead() {
			// 顶部信息由服务端渲染字段补齐
		}

		build();
}) ();

		function fillHeading(t) {
			return {
				title: (t.orgName || '机构名称未设置') + ' · ' + (t.itemName || '填报事项') + (t.packageName ? ' · ' + t.packageName : ''),
				subtitle: ''
			};
		}
		$(function () {
            if (businessDate) document.querySelectorAll('input[type=date]').forEach(function(input){input.max=businessDate;});
            if (window._itemCode === 'QXSC') {
                var dates = document.querySelectorAll('input[type=date]');
                if (dates.length >= 2) {
                    var age=document.createElement('p'); age.className='text-muted'; dates[1].after(age);
                    var updateAge=function(){
                        age.textContent=dates[0].value&&dates[1].value?'HR清单距实际审查日 '+((Date.parse(dates[0].value)-Date.parse(dates[1].value))/86400000)+' 天':'';
                    }; dates[0].addEventListener('change',updateAge); dates[1].addEventListener('change',updateAge); updateAge();
                }
            }
            var t = window._qcFillCfg.taskInfo;
			var heading = fillHeading(t);
			document.getElementById('taskTitle').textContent = heading.title;
			document.getElementById('taskSubtitle').textContent = heading.subtitle;
			document.getElementById('taskSubtitle').style.display = 'none';
			document.getElementById('taskMeta').textContent = '材料所属期 ' + (t.periodKey || '') + (t.workflowVersion === 2 ? '｜正常截止 ' + (t.dueDate || '') + '｜最终截止 ' + (t.finalDeadline || '') : '｜截止 ' + (t.dueDate || ''))
				+ '｜状态 ' + (t.status || '');
		});
