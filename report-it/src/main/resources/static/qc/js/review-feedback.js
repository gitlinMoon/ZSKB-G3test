/* 业务错误可能以HTTP 200返回，必须检查业务码后才执行成功操作。 */
(function(root) {
    'use strict';
    function showError(message) {
        // 弹层以HTML展示，业务提示必须作为纯文本转义。
        var text = typeof message === 'string' && message ? message : '操作未完成，请重试';
        var escaped = text.replace(/[&<>"']/g, function(c) {
            return {'&':'&amp;', '<':'&lt;', '>':'&gt;', '"':'&quot;', "'":'&#39;'}[c];
        });
        root.$.modal.msgError(escaped);
    }
    root.QcReviewFeedback = {
        backToTasks: function() {
            var parentDoc = window.parent !== window ? window.parent.document : null;
            if (parentDoc) {
                parentDoc.querySelectorAll('iframe.RuoYi_iframe').forEach(function(tab) {
                    if (tab === window.frameElement || !tab.contentWindow) return;
                    var address = new URL(tab.src, window.location.href);
                    if (address.origin !== window.location.origin || !/\/qc\/(task|schedule|review)\/?$/.test(address.pathname)) return;
                    var table = tab.contentWindow.$ && tab.contentWindow.$.table;
                    if (table && tab.contentDocument.querySelector('#bootstrap-table')) table.refresh();
                });
            }
            var frame = window.frameElement;
            if (frame && frame.classList.contains('RuoYi_iframe')) {
                root.$.modal.closeTab();
            } else if (document.referrer && new URL(document.referrer).origin === window.location.origin) {
                window.location.assign(document.referrer);
            } else {
                window.location.assign(ctx + 'qc/task');
            }
        },
        saved: function(message) {
            // Keep the confirmation visible when the current tab reloads its revision.
            try { root.sessionStorage.setItem('qc.saved.' + window.location.pathname, message); }
            catch (error) { root.$.modal.msgSuccess(message); }
            window.location.reload();
        },
        handle: function(result, onSuccess) {
            if (result && (result.code === 0 || result.code === '0')) {
                onSuccess();
                return true;
            }
            showError(result && result.msg);
            return false;
        },
        handleError: function(xhr) {
            var message = xhr && xhr.responseJSON && xhr.responseJSON.msg;
            if (!message && xhr && (xhr.status === 401 || xhr.status === 403)) {
                message = '登录已失效或没有操作权限，请重新登录后重试';
            }
            if (!message) { message = '请求未完成，请检查登录状态和网络后重试'; }
            showError(message);
        }
    };
    if (typeof root.$ === 'function') root.$(function() {
        var key = 'qc.saved.' + window.location.pathname;
        var message;
        try { message = root.sessionStorage.getItem(key); }
        catch (error) { return; }
        if (message) {
            root.sessionStorage.removeItem(key);
            root.$.modal.msgSuccess(message);
        }
    });
})(window);
