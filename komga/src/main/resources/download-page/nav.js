/* 在 Komga SPA 里加一个「下载」入口（浮动按钮），指向 /download/ 页面。
   不改动 SPA 源码，靠注入一个固定定位的链接实现。 */
(function () {
  if (window.location.pathname.startsWith('/download')) return;
  function mount() {
    if (document.getElementById('komga-download-entry')) return;
    var a = document.createElement('a');
    a.id = 'komga-download-entry';
    a.href = '/download/index.html';
    a.title = '下载（mangrab）';
    a.textContent = '下载';
    a.style.cssText = [
      'position:fixed', 'left:16px', 'bottom:16px', 'z-index:2147483000',
      'padding:8px 14px', 'border-radius:999px', 'font:600 13px/1 -apple-system,Segoe UI,Roboto,Noto Sans SC,sans-serif',
      'background:#1f6feb', 'color:#fff', 'text-decoration:none',
      'box-shadow:0 4px 14px rgba(0,0,0,.45)', 'opacity:.92'
    ].join(';');
    a.onmouseenter = function () { a.style.opacity = '1'; };
    a.onmouseleave = function () { a.style.opacity = '.92'; };
    document.body.appendChild(a);
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', mount);
  else mount();
})();
