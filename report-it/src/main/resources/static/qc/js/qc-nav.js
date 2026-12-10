/* 质控模块统一跨页导航与非遮蔽返回工具：防止跨页链接占据原标签页，并在桌面/手机模式下提供一致的返回路径。 */
(function (root) {
    'use strict';

    function normalizeUrl(url) {
        if (!url) return '';
        var s = String(url);
        if (/^https?:\/\//i.test(s) || s.charAt(0) === '/') return s;
        var base = (typeof root.ctx === 'string' && root.ctx) ? root.ctx : '/';
        return base + s.replace(/^\/+/, '');
    }

    function inRuoyiFrame() {
        try {
            return root.top !== root.self && !!root.frameElement && root.frameElement.classList.contains('RuoYi_iframe');
        } catch (e) {
            return false;
        }
    }

    function refreshOpenTables() {
        try {
            var parentDoc = root.parent !== root ? root.parent.document : null;
            if (!parentDoc) return;
            parentDoc.querySelectorAll('iframe.RuoYi_iframe').forEach(function (tab) {
                if (tab === root.frameElement || !tab.contentWindow) return;
                var address = new URL(tab.src, root.location.href);
                if (address.origin !== root.location.origin || !/\/qc\/(task|schedule|review)\/?$/.test(address.pathname)) return;
                var table = tab.contentWindow.$ && tab.contentWindow.$.table;
                if (table && tab.contentDocument && tab.contentDocument.querySelector('#bootstrap-table')) {
                    table.refresh();
                }
            });
        } catch (e) { /* ignore cross-origin or unloaded frames */ }
    }

    function open(title, url, isRefresh) {
        var target = normalizeUrl(url);
        if (!target) return false;
        if (inRuoyiFrame() && root.$ && root.$.modal && typeof root.$.modal.openTab === 'function') {
            root.$.modal.openTab(title || '质控页面', target, !!isRefresh);
            return false;
        }
        root.location.assign(target);
        return false;
    }

    function back(fallbackUrl, fallbackTitle) {
        refreshOpenTables();
        if (inRuoyiFrame()) {
            try {
                var topDoc = root.parent.document;
                var currentId = root.frameElement.getAttribute('data-id') || '';
                var panelId = root.frameElement.getAttribute('data-panel') || '';
                var firstTab = topDoc.querySelector('.menuTabs .menuTab');
                var homeId = firstTab ? firstTab.getAttribute('data-id') : '/system/main';
                if (currentId && currentId !== homeId) {
                    var hasPanel = panelId && !!topDoc.querySelector('.menuTab[data-id="' + panelId + '"]');
                    if (root.$ && root.$.modal && typeof root.$.modal.closeTab === 'function') {
                        if (!hasPanel && fallbackUrl && typeof root.$.modal.openTab === 'function') {
                            root.$.modal.openTab(fallbackTitle || '返回', normalizeUrl(fallbackUrl));
                            root.$.modal.closeTab(currentId);
                        } else {
                            root.$.modal.closeTab();
                        }
                        return false;
                    }
                }
            } catch (e) { /* fall through */ }
        }
        if (fallbackUrl) {
            return open(fallbackTitle || '返回', fallbackUrl);
        }
        if (root.history && root.history.length > 1) {
            root.history.back();
            return false;
        }
        return open('质控看板', 'qc/dashboard');
    }

    // 声明式绑定：<a data-qc-tab="标题" th:href="@{/qc/...}"> 自动用 QcNav.open 打开，同时保留右键/独立打开语义
    document.addEventListener('click', function (ev) {
        var el = ev.target && ev.target.closest ? ev.target.closest('[data-qc-tab]') : null;
        if (!el) return;
        if (ev.ctrlKey || ev.metaKey || ev.shiftKey || ev.altKey || ev.button === 1) return;
        var href = el.getAttribute('data-qc-href') || el.getAttribute('href');
        if (!href || href === '#' || href.indexOf('javascript:') === 0) return;
        ev.preventDefault();
        open(el.getAttribute('data-qc-tab') || (el.textContent || '').trim(), href, el.getAttribute('data-qc-refresh') === 'true');
    });

    if (root.top === root.self) {
        var hideFrameBack = function () {
            document.querySelectorAll('[data-qc-back-in-frame]').forEach(function (button) {
                button.hidden = true;
                button.style.display = 'none';
            });
        };
        if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', hideFrameBack);
        else hideFrameBack();
    }

    root.QcNav = {
        open: open,
        back: back
    };
})(window);
