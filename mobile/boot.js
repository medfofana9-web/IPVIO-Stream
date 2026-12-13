// iPhone self-update: the screens (desktop/renderer: app, player and styles) come from the newest commit on
// GitHub, like the Mac app. A downloaded version is kept in localStorage and used from the next start (or when the
// app comes back from the background while nothing plays). If it fails to start, it is dropped and the built-in one runs.
(function () {
  var REPO = 'medfofana9-web/IPVIO-Stream', KEY = 'fofUpd', FILES = ['app.js', 'styles.css', 'mobile.css', 'look.css', 'guest.css', 'web-sources.css', 'web-sources.js'];
  var BUILT = window.FOF_BUILD_TIME || 0;
  var cache = null;
  try { cache = JSON.parse(localStorage.getItem(KEY) || 'null'); } catch (e) {}
  // An app installed later than the download carries newer screens itself
  if (cache && !(cache.date > BUILT && cache.files && FILES.every(function(f){ return !!cache.files[f]; }) && cache.verified === true)) cache = null;

  if (cache) {
    var links = document.querySelectorAll('link[rel=stylesheet]');
    for (var i = 0; i < links.length; i++) {
      var n = links[i].getAttribute('href');
      if (cache.files[n] != null) { var st = document.createElement('style'); st.textContent = cache.files[n]; links[i].replaceWith(st); }
    }
  }
  window.__fofStarted = false;
  var s = document.createElement('script');
  if (cache) {
    s.text = cache.files['web-sources.js'] + '\n;' + cache.files['app.js'] + '\n;window.__fofStarted = true;';
    document.body.appendChild(s);
    if (!window.__fofStarted) {   // the downloaded screens broke: back to the built-in ones
      try { localStorage.setItem(KEY + 'Bad', cache.sha); localStorage.removeItem(KEY); } catch (e) {}
      location.reload();
      return;
    }
  } else {
    var playerScript = document.createElement('script');
    playerScript.src = 'web-sources.js';
    playerScript.onload = playerScript.onerror = function () {
      s.src = 'app.js';
      document.body.appendChild(s);
    };
    document.body.appendChild(playerScript);
  }

  var pending = false, lastCheck = 0;
  // Verify the bytes against the immutable Git tree before caching executable code.
  async function checkedFile(sha, file, expected) {
    if (!window.crypto || !window.crypto.subtle || !expected || !/^[a-f0-9]{40}$/.test(expected)) throw new Error('No update integrity verification');
    var response = await fetch('https://raw.githubusercontent.com/' + REPO + '/' + sha + '/desktop/renderer/' + file, {cache:'no-store'});
    if (!response.ok) throw new Error('Update file unavailable');
    var bytes = new Uint8Array(await response.arrayBuffer());
    if (bytes.length > 4000000) throw new Error('Update file too large');
    var header = new TextEncoder().encode('blob ' + bytes.length + '\0');
    var input = new Uint8Array(header.length + bytes.length); input.set(header); input.set(bytes,header.length);
    var digest = new Uint8Array(await window.crypto.subtle.digest('SHA-1',input));
    var actual = Array.from(digest).map(function(b){return b.toString(16).padStart(2,'0');}).join('');
    if (actual !== expected) throw new Error('Update integrity mismatch');
    return new TextDecoder().decode(bytes);
  }
  function get(url, json) {
    return fetch(url, { cache: 'no-store' }).then(function (r) { if (!r.ok) throw new Error(url + ' ' + r.status); return json ? r.json() : r.text(); });
  }
  function check() {
    if (Date.now() - lastCheck < 20 * 60 * 1000) return;
    lastCheck = Date.now();
    get('https://api.github.com/repos/' + REPO + '/commits?path=desktop/renderer&per_page=1', true).then(function (l) {
      var c = l && l[0]; if (!c) return;
      var date = Date.parse(c.commit.committer.date) || 0;
      if (date <= BUILT) return;                                   // the installed app is this new already
      if (cache && cache.sha === c.sha) return;
      if (localStorage.getItem(KEY + 'Bad') === c.sha) return;     // this one failed before
      if (!/^[a-f0-9]{40}$/.test(c.sha)) return;
      return get('https://api.github.com/repos/' + REPO + '/git/trees/' + c.sha + '?recursive=1', true).then(function(tree){
        if (tree.truncated) throw new Error('Incomplete update manifest');
        return Promise.all(FILES.map(function(f){
          var entry = (tree.tree || []).find(function(x){return x.type==='blob' && x.path==='desktop/renderer/'+f;});
          return checkedFile(c.sha,f,entry && entry.sha);
        }));
      })
        .then(function (txt) {
          // (no parse check here: the page's security policy blocks eval; a version that fails to start is dropped on launch)
          if (txt[0].length < 50000) throw new Error('app.js looks incomplete');
          var files = {}; FILES.forEach(function (f, i) { files[f] = txt[i]; });
          localStorage.setItem(KEY, JSON.stringify({ sha: c.sha, date: date, files: files, verified: true }));
          pending = true;
        });
    }).catch(function (e) { console.warn('update check', e); });
  }
  function idle() { var p = document.getElementById('player'); return !window.__fofNativePlaying && (!p || p.classList.contains('hidden')); }
  setTimeout(check, 5000);
  document.addEventListener('visibilitychange', function () {
    if (document.visibilityState !== 'visible') return;
    if (pending && idle()) { location.reload(); return; }
    check();
  });
})();
