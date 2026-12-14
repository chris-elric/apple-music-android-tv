// The native interface's only script in music.apple.com: it waits for the page's MusicKit to settle (sign-in
// restored from cookies), then hands the app the session — whether it is signed in, the developer token and the
// music user token, the storefront — and the WebView version's settings (amtv.* in localStorage), once.
// The app then works with Apple's API itself; this page is opened again only to sign in or to renew a token.
(function () {
  'use strict';
  if (window.__amtvSession) return;
  var N = window.AmtvNative;
  if (!N || !N.session) return;
  function mk() { return window.MusicKit && MusicKit.getInstance && MusicKit.getInstance(); }
  function settings() {
    var o = {};
    try {
      for (var i = 0; i < localStorage.length; i++) {
        var k = localStorage.key(i);
        if (k && k.indexOf('amtv.') === 0 && k.indexOf('amtv.api.') !== 0) o[k] = localStorage.getItem(k);
      }
    } catch (e) { /* storage unavailable */ }
    return o;
  }
  function report() {
    var m = mk();
    if (!m) return;
    try {
      N.session(JSON.stringify({
        authorized: !!m.isAuthorized,
        dev: m.developerToken || '',
        user: m.musicUserToken || '',
        storefront: String(m.storefrontId || ''),
        settings: settings(),
      }));
    } catch (e) { /* the app went away */ }
  }
  // MusicKit restores the sign-in from cookies only after it is configured ("auth reflection"): deciding earlier
  // reported "signed out" for a moment.
  function settled(m, done) {
    var fired = false;
    var go = function () { if (fired) return; fired = true; done(); };
    Promise.resolve(m._whenConfigured).catch(function () {}).then(function () {
      if (m.isAuthorized) return go();
      m.addEventListener('authReflectionDidComplete', go);
      m.addEventListener('authorizationStatusDidChange', go);
      setTimeout(go, 5000);
    });
  }
  window.__amtvSession = {
    report: report,
    authorize: function () {
      var m = mk();
      if (!m) return;
      Promise.resolve(m.authorize()).catch(function () {}).then(function () { setTimeout(report, 300); });
    },
    signOut: function () {
      var m = mk();
      if (!m) return;
      Promise.resolve(m.unauthorize()).catch(function () {}).then(report);
    },
  };
  (function wait(n) {
    var m = mk();
    if (!m) { if (n > 0) setTimeout(function () { wait(n - 1); }, 300); return; }
    settled(m, report);
    m.addEventListener('authorizationStatusDidChange', function () { setTimeout(report, 300); });
  })(200);
})();
