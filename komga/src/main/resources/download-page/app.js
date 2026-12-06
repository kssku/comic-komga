/* Komga 下载页（原生接口版）：搜索 → 入队 → 看队列。
   所有请求走 Komga 自己的 /api/v1/download/native/*，下载在 Komga 进程内执行。 */
const API = '/api/v1/download/native';
const $ = (id) => document.getElementById(id);

let toastTimer = null;
function toast(text) {
  const el = $('toast');
  el.textContent = text;
  el.classList.add('show');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => el.classList.remove('show'), 2200);
}

async function api(path, opts = {}) {
  const res = await fetch(path, { credentials: 'same-origin', ...opts });
  // 未登录时 Spring Security 会把请求 302 到 /login，fetch 跟随后拿到的是 HTML
  if (res.redirected && res.url.indexOf('/login') >= 0) {
    const e = new Error('需要登录 Komga');
    e.unauthorized = true;
    throw e;
  }
  const text = await res.text();
  let body = null;
  try { body = text ? JSON.parse(text) : null; } catch { body = text; }
  if (res.status === 401) {
    const e = new Error('需要登录 Komga');
    e.unauthorized = true;
    throw e;
  }
  const ct = res.headers.get('content-type') || '';
  if (ct.indexOf('text/html') >= 0) {
    const e = new Error('需要登录 Komga');
    e.unauthorized = true;
    throw e;
  }
  if (!res.ok) throw new Error((body && body.message) || body || `HTTP ${res.status}`);
  return body;
}

function esc(s) {
  return String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}

let currentSource = 'wnacg';
let sources = [];

async function loadSources() {
  sources = await api(`${API}/sources`);
  $('source').innerHTML =
    '<option value="wnacg">绅士漫画（wnacg）</option>' +
    sources.filter((s) => s.id !== 'wnacg').map((s) => `<option value="${esc(s.id)}">${esc(s.displayName)}</option>`).join('');
  $('status').textContent = '下载在 Komga 进程内执行';
}

async function doSearch() {
  const keyword = $('keyword').value.trim();
  if (!keyword) return;
  $('results').innerHTML = '<p class="muted">搜索中…</p>';
  $('result-info').textContent = '';
  try {
    const r = await api(`${API}/search/${encodeURIComponent(currentSource)}?keyword=${encodeURIComponent(keyword)}&page=1`);
    const docs = r?.docs || [];
    $('result-info').textContent = r?.total ? `共 ${r.total} 条` : '无结果';
    $('results').innerHTML = docs
      .map(
        (d) => `
      <div class="item">
        <div class="cover">${d.image ? `<img loading="lazy" src="${esc(d.image)}" referrerpolicy="no-referrer">` : '无封面'}</div>
        <div class="meta">
          <div class="title" title="${esc(d.name)}">${esc(d.name)}</div>
          <div class="tags">${esc(d.category || '')}${d.pages ? ' · ' + d.pages + ' 页' : ''}${d.isSeries ? ' · 系列' : ''}</div>
          <button class="primary" data-id="${esc(d.id)}" data-series="${d.isSeries ? 1 : 0}">${d.isSeries ? '下载系列' : '下载'}</button>
        </div>
      </div>`
      )
      .join('');
    $('results').querySelectorAll('button[data-id]').forEach((b) =>
      b.addEventListener('click', async () => {
        const id = b.dataset.id;
        const isSeries = b.dataset.series === '1';
        b.disabled = true;
        b.textContent = '已入队';
        try {
          const path = isSeries
            ? `${API}/queue-series/${encodeURIComponent(currentSource)}/${encodeURIComponent(id)}`
            : `${API}/queue/${encodeURIComponent(currentSource)}/${encodeURIComponent(id)}`;
          await api(path, { method: 'POST' });
          toast(isSeries ? '系列已入队' : '已入队');
          loadQueue();
        } catch (e) {
          b.disabled = false;
          b.textContent = isSeries ? '下载系列' : '下载';
          toast('入队失败：' + e.message);
        }
      })
    );
  } catch (e) {
    $('results').innerHTML = '';
    $('result-info').textContent = '搜索失败：' + e.message;
  }
}

function jobRow(j) {
  const state = j.state || '';
  const cls = /fail/i.test(state) ? 'err' : /running|queued/i.test(state) ? 'run' : /done/i.test(state) ? 'ok' : '';
  const kind = j.kind === 'series' ? '系列' : '单本';
  const size = j.bytes ? (j.bytes / 1048576).toFixed(1) + ' MB' : '';
  const detail = j.message ? `<span class="muted">${esc(j.message)}</span>` : '';
  return `<div class="task">
    <span class="badge ${cls}">${esc(state)}</span>
    <span class="badge">${kind}</span>
    <span class="name" title="${esc(j.sourceId + ' / ' + j.targetId)}">${esc(j.sourceId)} / ${esc(j.targetId)}</span>
    <span class="muted">${esc(j.pages ? j.pages + ' 页' : '')} ${size}</span>
    ${detail}
    ${j.state === 'Queued' ? `<button class="ghost" data-cancel="${esc(j.id)}">取消</button>` : ''}
  </div>`;
}

async function loadQueue() {
  try {
    const jobs = await api(`${API}/queue`);
    $('tasks').innerHTML = jobs && jobs.length ? jobs.slice(0, 30).map(jobRow).join('') : '<p class="muted">队列为空</p>';
    $('tasks').querySelectorAll('button[data-cancel]').forEach((b) =>
      b.addEventListener('click', async () => {
        await api(`${API}/queue/${b.dataset.cancel}/cancel`, { method: 'POST' });
        toast('已取消');
        loadQueue();
      })
    );
  } catch (e) {
    $('tasks').innerHTML = `<p class="muted">队列读取失败：${esc(e.message)}</p>`;
  }
}

(async function init() {
  $('btn-search').addEventListener('click', doSearch);
  $('keyword').addEventListener('keydown', (e) => e.key === 'Enter' && doSearch());
  $('btn-refresh').addEventListener('click', loadQueue);
  $('source').addEventListener('change', (e) => {
    currentSource = e.target.value;
  });
  try {
    await loadSources();
  } catch (e) {
    if (e.unauthorized) {
      $('status').textContent = '请先登录 Komga';
      $('results').innerHTML = '<p class="muted">这个页面复用 Komga 的登录态：请先打开 <a style="color:#5b9bd5" href="/login">/login</a> 登录，再回到这里。</p>';
    } else {
      $('status').textContent = '下载模块不可用：' + e.message;
    }
  }
  loadQueue();
  setInterval(loadQueue, 4000);
})();
