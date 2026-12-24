package com.humanapi.app

import org.json.JSONObject

/**
 * كل شيفرات الجافاسكربت المحقونة في صفحات الويب.
 */
object Scripts {

    private val FIND_FN = """
function __haFind(sel) {
  sel = String(sel || '').trim();
  if (sel.indexOf('text=') === 0) {
    var t = sel.slice(5).trim();
    var nodes = document.querySelectorAll('a,button,span,div,li,p,h1,h2,h3,h4,label,td,th,strong,b,em,small,time');
    var best = null;
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      var txt = String(el.innerText || el.textContent || '').trim();
      if (txt === t) { if (!best || best.contains(el)) best = el; }
    }
    return best;
  }
  if (sel.indexOf('css=') === 0) sel = sel.slice(4);
  try { return document.querySelector(sel); } catch (e) { return null; }
}
"""

    private val RECORDER_BASE = """
(function () {
  if (window.__HA_REC) return;
  window.__HA_REC = true;
  function cssEsc(s) {
    if (window.CSS && CSS.escape) return CSS.escape(s);
    return String(s).replace(/[^a-zA-Z0-9_-]/g, function (c) { return '\\' + c; });
  }
  function isUnique(sel, el) {
    try { var all = document.querySelectorAll(sel); return all.length === 1 && all[0] === el; } catch (e) { return false; }
  }
  function selectorFor(el) {
    if (!el || el.nodeType !== 1) return null;
    if (el.id) { var s = '#' + cssEsc(el.id); if (isUnique(s, el)) return s; }
    var attrs = ['data-testid', 'data-test', 'name', 'aria-label'];
    for (var i = 0; i < attrs.length; i++) {
      var v = el.getAttribute(attrs[i]);
      if (v) {
        var one = el.tagName.toLowerCase() + '[' + attrs[i] + '=\"' + String(v).replace(/"/g, '\\"') + '\"]';
        if (isUnique(one, el)) return one;
      }
    }
    var parts = [];
    var cur = el;
    while (cur && cur.nodeType === 1 && cur !== document.documentElement) {
      var tag = cur.tagName.toLowerCase();
      if (cur !== el && cur.id) { parts.unshift('#' + cssEsc(cur.id)); break; }
      var idx = 1;
      var sib = cur;
      while ((sib = sib.previousElementSibling)) { if (sib.tagName === cur.tagName) idx++; }
      parts.unshift(tag + ':nth-of-type(' + idx + ')');
      cur = cur.parentElement;
    }
    var full = parts.join(' > ');
    for (var n = 2; n < parts.length; n++) {
      var short = parts.slice(parts.length - n).join(' > ');
      if (isUnique(short, el)) return short;
    }
    return full;
  }
  function send(action) {
    try { window.HA_NATIVE.record(JSON.stringify(action)); } catch (e) {}
  }
  function isField(el) {
    var tag = el.tagName ? el.tagName.toLowerCase() : '';
    return tag === 'input' || tag === 'textarea' || tag === 'select';
  }
  function fieldOf(el) {
    if (isField(el)) return String(el.value == null ? '' : el.value);
    return String(el.innerText || el.textContent || '').trim().slice(0, 2000);
  }
  document.addEventListener('change', function (e) {
    if (window.__HA_MODE !== 'click') return;
    var el = e.target;
    if (!el || !el.tagName) return;
    var tag = el.tagName.toLowerCase();
    if (tag !== 'input' && tag !== 'textarea' && tag !== 'select') return;
    var t = String(el.type || '').toLowerCase();
    if (tag === 'input' && (t === 'checkbox' || t === 'radio' || t === 'file' || t === 'hidden')) return;
    var sel = selectorFor(el);
    if (!sel) return;
    send({ type: 'type', selector: sel, value: String(el.value == null ? '' : el.value) });
  }, true);
  document.addEventListener('click', function (e) {
    var el = e.target;
    if (!el || !el.tagName) return;
    if (window.__HA_MODE === 'output') {
      e.preventDefault();
      e.stopPropagation();
      if (e.stopImmediatePropagation) e.stopImmediatePropagation();
      var sel = selectorFor(el);
      if (sel) {
        try { window.HA_NATIVE.pick(JSON.stringify({ selector: sel, value: fieldOf(el), isField: isField(el) })); } catch (err) {}
      }
      return;
    }
    if (window.__HA_MODE === 'click') {
      var s2 = selectorFor(el);
      if (s2) send({ type: 'click', selector: s2 });
    }
  }, true);
})();
"""

    fun recorderJs(mode: String): String {
        return "window.__HA_MODE = " + JSONObject.quote(mode) + ";\n" + RECORDER_BASE
    }

    fun pollJs(selector: String): String {
        return "(function(){" + FIND_FN +
            "return document.readyState === 'complete' && !!__haFind(" + JSONObject.quote(selector) + ");})()"
    }

    fun clickJs(selector: String): String {
        return """
(function () {
$FIND_FN
  var el = __haFind(${JSONObject.quote(selector)});
  if (!el) return 'not_found';
  try { el.scrollIntoView({ block: 'center', inline: 'center' }); } catch (e) {}
  try { el.focus({ preventScroll: true }); } catch (e) {}
  var ok = false;
  try { el.click(); ok = true; } catch (e) {}
  if (!ok) {
    try {
      el.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true, view: window }));
      el.dispatchEvent(new MouseEvent('mouseup', { bubbles: true, cancelable: true, view: window }));
      el.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, view: window }));
      ok = true;
    } catch (e) {}
  }
  return ok ? 'ok' : 'error';
})()
"""
    }

    fun typeJs(selector: String, value: String): String {
        return """
(function () {
$FIND_FN
  var el = __haFind(${JSONObject.quote(selector)});
  if (!el) return 'not_found';
  try { el.scrollIntoView({ block: 'center', inline: 'center' }); } catch (e) {}
  try { el.focus(); } catch (e) {}
  var val = ${JSONObject.quote(value)};
  try {
    var proto = (el.tagName === 'TEXTAREA') ? HTMLTextAreaElement.prototype : ((el.tagName === 'SELECT') ? HTMLSelectElement.prototype : HTMLInputElement.prototype);
    var desc = Object.getOwnPropertyDescriptor(proto, 'value');
    if (desc && desc.set) desc.set.call(el, val); else el.value = val;
  } catch (e) { try { el.value = val; } catch (e2) {} }
  try { el.dispatchEvent(new Event('input', { bubbles: true })); } catch (e) {}
  try { el.dispatchEvent(new Event('change', { bubbles: true })); } catch (e) {}
  return 'ok';
})()
"""
    }

    fun extractJs(selector: String, attr: String): String {
        return """
(function () {
$FIND_FN
  var el = __haFind(${JSONObject.quote(selector)});
  if (!el) return JSON.stringify({ ok: false });
  var attr = ${JSONObject.quote(attr)};
  var v = '';
  try {
    if (attr === 'value') { v = el.value == null ? '' : el.value; }
    else if (attr === 'html') { v = el.innerHTML; }
    else if (attr === 'text') { v = (el.innerText != null ? el.innerText : el.textContent); }
    else { v = el.getAttribute(attr); if (v == null) v = ''; }
  } catch (e) { v = ''; }
  return JSON.stringify({ ok: true, value: String(v == null ? '' : v).trim() });
})()
"""
    }
}
