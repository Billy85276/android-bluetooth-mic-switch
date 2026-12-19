// The page and the app read the same update.json, so they can never show different versions.
fetch('/update.json', { cache: 'no-cache' }).then(r => r.ok ? r.json() : Promise.reject()).then(v => {
  document.getElementById('version').textContent = `版本 ${v.versionName}・${Math.ceil(v.size / 1024)} KB・Android 12 以上`;
  document.getElementById('hash').textContent = v.sha256;
}).catch(() => { document.getElementById('hash').textContent = '暫時讀不到，請重新整理'; });
