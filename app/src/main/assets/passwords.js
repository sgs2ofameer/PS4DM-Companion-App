// PS4DM Companion — login form helper.
// Talks to the app only through the LGPass message channel; the app accepts messages from the
// top-level page only, and never sends saved passwords to the page unless the user taps "Fill".
(function () {
  var P = window.LGPass;
  if (!P || window.__lgPassInit) return;
  window.__lgPassInit = true;

  function send(o) {
    try { P.postMessage(JSON.stringify(o)); } catch (e) {}
  }

  function visible(el) {
    if (!el || !el.isConnected) return false;
    try {
      var r = el.getBoundingClientRect();
      var s = window.getComputedStyle(el);
      return r.width > 0 && r.height > 0 && s.visibility !== 'hidden' && s.display !== 'none';
    } catch (e) { return true; }
  }

  function usable(el) {
    return el && !el.disabled && !el.readOnly && visible(el);
  }

  function passwordFields() {
    var all = document.querySelectorAll('input[type="password"]');
    var out = [];
    for (var i = 0; i < all.length; i++) if (usable(all[i])) out.push(all[i]);
    return out;
  }

  var USER_HINT = /user|login|email|e-mail|mail|account|phone|mobile|name|id/i;

  function isTextLike(el) {
    var t = (el.getAttribute('type') || 'text').toLowerCase();
    return t === 'text' || t === 'email' || t === 'tel' || t === '';
  }

  /** The username field that belongs to a password field: the closest text field before it. */
  function userFieldFor(pw) {
    var scope = pw.form || document;
    var inputs = Array.prototype.slice.call(scope.querySelectorAll('input'));
    var idx = inputs.indexOf(pw);
    for (var i = idx - 1; i >= 0; i--) {
      var e = inputs[i];
      if (isTextLike(e) && usable(e)) return e;
    }
    var ac = scope.querySelector('input[autocomplete="username"], input[autocomplete="email"], input[type="email"]');
    return usable(ac) ? ac : null;
  }

  // Tell the app when a login form is on the page (once per page)
  var reported = false;
  function check() {
    if (!reported && passwordFields().length) {
      reported = true;
      send({ type: 'form' });
    }
  }

  // Remember a username typed on a page without a password field (two-step logins)
  document.addEventListener('change', function (e) {
    var el = e.target;
    if (!el || el.tagName !== 'INPUT' || !isTextLike(el) || !el.value) return;
    if (passwordFields().length) return;
    var hint = (el.name || '') + ' ' + (el.id || '') + ' ' + (el.getAttribute('autocomplete') || '') + ' ' + (el.type || '');
    if (USER_HINT.test(hint)) send({ type: 'user', user: el.value.trim() });
  }, true);

  // Report a submitted login so the app can offer to save it
  var lastSent = '';
  function capture() {
    var filled = passwordFields().filter(function (p) { return !!p.value; });
    if (!filled.length) return;
    // Sign-up / change-password forms have several password fields: the last one is the new password
    var pw = filled[filled.length - 1];
    var u = userFieldFor(filled[0]);
    var user = u ? (u.value || '').trim() : '';
    var key = user + '\n' + pw.value;
    if (key === lastSent) return;
    lastSent = key;
    send({ type: 'save', user: user, pass: pw.value });
  }

  document.addEventListener('submit', capture, true);
  document.addEventListener('click', function (e) {
    var t = e.target;
    var b = t && t.closest ? t.closest('button, input[type="submit"], input[type="button"], input[type="image"], [role="button"]') : null;
    if (b) setTimeout(capture, 0);
  }, true);
  document.addEventListener('keydown', function (e) {
    if (e.key === 'Enter' && e.target && e.target.tagName === 'INPUT') capture();
  }, true);
  window.addEventListener('pagehide', capture, true);

  // Called by the app after the user taps "Fill"
  window.__lgFill = function (user, pass, auto) {
    var pws = passwordFields();
    if (!pws.length) return false;
    var pw = pws[0];
    var u = userFieldFor(pw);
    // Automatic fill never overwrites something the user already typed
    if (auto && (pw.value || (u && u.value && u.value !== user))) return false;
    var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
    function set(el, v) {
      if (!auto) el.focus();
      setter.call(el, v);                        // works with React/Vue controlled inputs
      el.dispatchEvent(new Event('input', { bubbles: true }));
      el.dispatchEvent(new Event('change', { bubbles: true }));
    }
    if (u && user) set(u, user);
    set(pw, pass);
    if (!auto) pw.blur();
    lastSent = (user || '') + '\n' + pass;      // don't offer to save what we just filled
    return true;
  };

  var t = null;
  function schedule() {
    if (t || reported) return;
    t = setTimeout(function () { t = null; check(); }, 600);
  }
  function observe() {
    try {
      new MutationObserver(schedule).observe(document.documentElement, { subtree: true, childList: true, attributes: true, attributeFilter: ['type', 'style', 'class'] });
    } catch (e) {}
  }
  if (document.documentElement) observe();
  else document.addEventListener('DOMContentLoaded', observe);
  document.addEventListener('DOMContentLoaded', check);
  window.addEventListener('load', check);
  check();
})();
