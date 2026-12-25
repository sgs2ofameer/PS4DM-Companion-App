(function () {
  if (typeof window.PS4DM === 'undefined') return;
  if (window.__lgInstalled) { try { window.__lgScan(); } catch (e) {} return; }
  window.__lgInstalled = true;

  var B = window.PS4DM;
  var sent = {};
  var count = 0;

  // Ad blocker: hide ad elements with CSS provided by the app
  var adCss = '';
  try { adCss = B.css(location.href) || ''; } catch (e) {}
  function applyCss() {
    if (!adCss) return;
    try {
      if (document.getElementById('__lg_ab')) return;
      var st = document.createElement('style');
      st.id = '__lg_ab';
      st.textContent = adCss;
      (document.head || document.documentElement).appendChild(st);
    } catch (e) {}
  }
  applyCss();

  // Pull to refresh: tell the app when a touch starts inside a scrolled box or frame
  document.addEventListener('touchstart', function (e) {
    var scrolled = false;
    try {
      for (var n = e.target; n && n.nodeType === 1 && n !== document.body && n !== document.documentElement; n = n.parentNode) {
        if (n.scrollTop > 0) { scrolled = true; break; }
      }
      if (window !== window.top && (document.scrollingElement || {}).scrollTop > 0) scrolled = true;
      B.touch(scrolled);
    } catch (x) {}
  }, { capture: true, passive: true });

  function abs(u) {
    try { return new URL(String(u), location.href).href; } catch (e) { return null; }
  }

  function send(u, src) {
    if (!u || count > 4000) return;
    u = String(u).trim();
    if (!u || u.charAt(0) === '#' || /^javascript:/i.test(u) || u.length > 4000) return;
    u = abs(u);
    if (!u || !/^https?:/i.test(u)) return;
    if (sent[u]) return;
    sent[u] = 1; count++;
    try { B.found(u, src); } catch (e) {}
  }

  var URL_RE = /https?:\/\/[^\s"'<>\\`)\]}]+/g;

  function scanText(t, src) {
    if (!t || typeof t !== 'string') return;
    if (t.length > 3000000) t = t.slice(0, 3000000);
    t = t.replace(/\\\//g, '/').replace(/\\u002[fF]/g, '/').replace(/&amp;/g, '&');
    var m, n = 0;
    URL_RE.lastIndex = 0;
    while ((m = URL_RE.exec(t)) && n < 1500) { n++; send(m[0], src); }
  }

  
  try {
    var origFetch = window.fetch;
    if (origFetch) {
      window.fetch = function (input) {
        try { send(typeof input === 'string' ? input : (input && input.url), 'request'); } catch (e) {}
        var p = origFetch.apply(window, arguments);
        try {
          p.then(function (r) {
            try {
              var ct = (r.headers.get('content-type') || '').toLowerCase();
              var len = parseInt(r.headers.get('content-length') || '0', 10);
              if (/json|text|javascript|xml/.test(ct) && !(len > 3000000)) {
                r.clone().text().then(function (t) { scanText(t, 'api'); }).catch(function () {});
              }
            } catch (e) {}
          }).catch(function () {});
        } catch (e) {}
        return p;
      };
    }
  } catch (e) {}

  
  try {
    var origOpen = XMLHttpRequest.prototype.open;
    XMLHttpRequest.prototype.open = function (method, url) {
      try {
        send(url, 'request');
        var x = this;
        x.addEventListener('load', function () {
          try {
            var rt = x.responseType;
            if (rt === '' || rt === 'text') scanText(x.responseText, 'api');
            else if (rt === 'json') scanText(JSON.stringify(x.response), 'api');
            if (x.responseURL) send(x.responseURL, 'request');
          } catch (e) {}
        });
      } catch (e) {}
      return origOpen.apply(this, arguments);
    };
  } catch (e) {}

  
  try {
    var origWinOpen = window.open;
    window.open = function (u) {
      try { if (u) send(u, 'window'); } catch (e) {}
      return origWinOpen.apply(window, arguments);
    };
  } catch (e) {}

  
  try {
    document.addEventListener('click', function (e) {
      try {
        var a = e.target && e.target.closest ? e.target.closest('a[href]') : null;
        if (a) send(a.href, 'click');
      } catch (x) {}
    }, true);
  } catch (e) {}

  
  var ATTRS = ['href', 'src', 'data-url', 'data-href', 'data-link', 'data-download', 'data-src', 'data-file', 'action', 'value', 'content'];
  function scan() {
    applyCss();
    try {
      var root = document.documentElement;
      if (!root) return;
      var els = root.querySelectorAll('a[href],[data-url],[data-href],[data-link],[data-download],[data-file],[onclick],form[action],source[src],video[src],audio[src],input[value*="http"],meta[content*="http"]');
      for (var i = 0; i < els.length && i < 6000; i++) {
        var el = els[i];
        for (var j = 0; j < ATTRS.length; j++) {
          var v = el.getAttribute(ATTRS[j]);
          if (v) send(v, 'page');
        }
        var oc = el.getAttribute('onclick');
        if (oc) scanText(oc, 'page');
      }
      var ss = document.scripts;
      for (var k = 0; k < ss.length && k < 300; k++) {
        if (!ss[k].src) scanText(ss[k].textContent, 'script');
      }
    } catch (e) {}
  }
  window.__lgScan = scan;

  var timer = null;
  function schedule() {
    if (timer) return;
    timer = setTimeout(function () { timer = null; scan(); }, 700);
  }
  function startObserver() {
    try {
      new MutationObserver(schedule).observe(document.documentElement, {
        subtree: true, childList: true, attributes: true,
        attributeFilter: ['href', 'src', 'data-url', 'data-href', 'data-link', 'data-download', 'onclick']
      });
    } catch (e) {}
  }
  if (document.documentElement) startObserver();
  else document.addEventListener('DOMContentLoaded', startObserver);
  document.addEventListener('DOMContentLoaded', scan);
  window.addEventListener('load', scan);
  scan();
})();
