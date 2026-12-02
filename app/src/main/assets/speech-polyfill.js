// Android WebView has no built-in speech recognition. This shim gives the web app
// the standard SpeechRecognition API and routes it to Android's own recognizer.
(function () {
  if (!window.SentinelNative || window.__sentinelSTT) return;
  var current = null;

  function Shim() {
    this.lang = document.documentElement.lang || navigator.language || 'en-US';
    this.continuous = false;
    this.interimResults = false;
    this.maxAlternatives = 1;
    this.onstart = null; this.onend = null; this.onresult = null; this.onerror = null;
    this.onaudiostart = null; this.onnomatch = null;
    this._listeners = {};
  }
  var P = Shim.prototype;
  P.addEventListener = function (t, fn) { (this._listeners[t] = this._listeners[t] || []).push(fn); };
  P.removeEventListener = function (t, fn) {
    var a = this._listeners[t]; if (!a) return;
    var i = a.indexOf(fn); if (i >= 0) a.splice(i, 1);
  };
  P._emit = function (type, extra) {
    var ev = { type: type, target: this };
    for (var k in extra) ev[k] = extra[k];
    var h = this['on' + type];
    if (typeof h === 'function') { try { h.call(this, ev); } catch (e) { console.error(e); } }
    var a = this._listeners[type], self = this;
    if (a) a.slice().forEach(function (fn) { try { fn.call(self, ev); } catch (e) { console.error(e); } });
  };
  P.start = function () {
    if (current && current !== this) current._emit('end', {});
    current = this;
    window.SentinelNative.startListening(this.lang, !!this.interimResults);
  };
  P.stop = function () { window.SentinelNative.stopListening(); };
  P.abort = function () {
    window.SentinelNative.cancelListening();
    if (current === this) { current = null; this._emit('end', {}); }
  };

  window.__sentinelSTT = {
    dispatch: function (type, p) {
      var s = current; if (!s) return;
      if (type === 'start') {
        s._emit('start', {}); s._emit('audiostart', {});
      } else if (type === 'result') {
        var alt = { transcript: p.transcript, confidence: p.confidence };
        var res = [alt];
        res.isFinal = !!p.isFinal;
        res.item = function (i) { return this[i]; };
        var results = [res];
        results.item = function (i) { return this[i]; };
        s._emit('result', { resultIndex: 0, results: results });
      } else if (type === 'error') {
        s._emit('error', { error: p.error, message: p.error });
      } else if (type === 'end') {
        current = null; s._emit('end', {});
      }
    }
  };
  window.SpeechRecognition = Shim;
  window.webkitSpeechRecognition = Shim;
})();
