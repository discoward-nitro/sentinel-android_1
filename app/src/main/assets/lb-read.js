(function () {
  var sel = 'a[href],button,input,textarea,select,[role="button"],[role="link"],[onclick],[contenteditable="true"]';
  var nodes = Array.prototype.slice.call(document.querySelectorAll(sel));
  var out = [], n = 0;
  function visible(el) {
    var r = el.getBoundingClientRect();
    var st = getComputedStyle(el);
    return r.width > 2 && r.height > 2 && st.visibility !== 'hidden' && st.display !== 'none';
  }
  Array.prototype.forEach.call(document.querySelectorAll('[data-sentinel-id]'), function (e) {
    e.removeAttribute('data-sentinel-id');
  });
  for (var i = 0; i < nodes.length && n < 80; i++) {
    var el = nodes[i];
    if (!visible(el)) continue;
    n++;
    el.setAttribute('data-sentinel-id', String(n));
    var type = (el.getAttribute('type') || '').toLowerCase();
    var label = el.innerText || el.getAttribute('aria-label') || el.getAttribute('title') || '';
    if (!label && type !== 'password' && el.tagName !== 'INPUT') label = '';
    out.push({
      id: n,
      tag: el.tagName.toLowerCase(),
      type: type,
      text: String(label).trim().slice(0, 80),
      placeholder: el.getAttribute('placeholder') || '',
      href: el.tagName === 'A' ? String(el.href || '').slice(0, 160) : '',
      isPassword: type === 'password'
    });
  }
  var text = (document.body ? document.body.innerText : '').replace(/\n{3,}/g, '\n\n').slice(0, 6000);
  return JSON.stringify({ url: location.href, title: document.title, text: text, elements: out });
})()
