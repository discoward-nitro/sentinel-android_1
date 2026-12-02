(function (s) {
  var a;
  try { a = JSON.parse(s); } catch (e) { return JSON.stringify({ ok: false, error: 'bad action' }); }
  function find(id) {
    var clean = String(id).replace(/[^0-9]/g, '');
    return document.querySelector('[data-sentinel-id="' + clean + '"]');
  }
  function setValue(el, v) {
    if (el.isContentEditable) {
      el.focus();
      document.execCommand('selectAll', false, null);
      document.execCommand('insertText', false, v);
      return;
    }
    var proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    var d = Object.getOwnPropertyDescriptor(proto, 'value');
    if (d && d.set) d.set.call(el, v); else el.value = v;
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  }
  try {
    if (a.type === 'scroll') {
      var dir = a.direction === 'up' ? -1 : 1;
      window.scrollBy(0, dir * Math.round(window.innerHeight * 0.8));
      return JSON.stringify({ ok: true });
    }
    var el = find(a.id);
    if (!el) return JSON.stringify({ ok: false, error: 'element not found - read the page again' });
    var type = (el.getAttribute('type') || '').toLowerCase();
    if (a.type === 'click') {
      el.scrollIntoView({ block: 'center' });
      el.click();
      return JSON.stringify({ ok: true });
    }
    if (a.type === 'type') {
      if (type === 'password') return JSON.stringify({ ok: false, error: 'blocked: SENTINEL never types into password fields' });
      el.focus();
      setValue(el, String(a.text || ''));
      return JSON.stringify({ ok: true });
    }
    if (a.type === 'press_enter') {
      if (type === 'password') return JSON.stringify({ ok: false, error: 'blocked: password field' });
      el.focus();
      ['keydown', 'keypress', 'keyup'].forEach(function (t) {
        el.dispatchEvent(new KeyboardEvent(t, { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
      });
      if (el.form) { if (el.form.requestSubmit) el.form.requestSubmit(); else el.form.submit(); }
      return JSON.stringify({ ok: true });
    }
    return JSON.stringify({ ok: false, error: 'unknown action type' });
  } catch (e) {
    return JSON.stringify({ ok: false, error: String(e && e.message || e) });
  }
})
