/* 在 Komga 界面右下角加一个「下载」入口，指向 /download/index.html。
   nextui 的 SPA 源码不在本仓库构建链里，所以用固定定位按钮接入，不侵入 SPA。 */
(function () {
  if (window.location.pathname.startsWith('/download')) return;
  function mount() {
    if (document.getElementById('komga-download-entry')) return;
    var a = document.createElement('a');
    a.id = 'komga-download-entry';
    a.href = '/download/index.html';
    a.title = '下载（内置模块）';
    a.textContent = '下载';
    a.style.cssText = [
      'position:fixed', 'right:18px', 'bottom:18px', 'z-index:2147483000',
      'padding:10px 18px', 'border-radius:20px',
      'font:600 13px/1 system-ui,-apple-system,"Segoe UI",Roboto,"Noto Sans SC",sans-serif',
      'background:#1565c0', 'color:#fff', 'text-decoration:none',
      'box-shadow:0 6px 18px rgba(0,0,0,.35)'
    ].join(';');
    document.body.appendChild(a);
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', mount);
  else mount();
})();
