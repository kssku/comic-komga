/* Komga 下载页：搜索源站 → 加入下载 → 看队列。所有请求走 Komga 自己的 /api/v1/download/* */
const API = '/api/v1/download';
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
  const text = await res.text();
  let body = null;
  try { body = text ? JSON.parse(text) : null; } catch { body = text; }
  if (res.status === 401) {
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

let sources = [];
let currentTaskTimer = null;

async function loadSources() {
  sources = await api(`${API}/sources`);
  const sel = $('source');
  sel.innerHTML = sources
    .map((s) => {
      const cur = s.isCurrent ?? s.is_current;
      const label = s.displayName || s.display_name || s.id;
      return `<option value="${esc(s.id)}" ${cur ? 'selected' : ''}>${esc(label)}</option>`;
    })
    .join('');
}

async function loadSession() {
  try {
    const s = await api(`${API}/session`);
    const name = (s && (s.nickname || s.username || s.name)) || null;
    const ok = s && (s.loggedIn ?? s.logged_in ?? !!name);
    $('status').textContent = ok ? `已登录源站${name ? '：' + name : ''}` : '源站未登录（搜索/下载可能需要先登录）';
  } catch {
    $('status').textContent = 'mangrab 不可达';
  }
}

async function doSearch() {
  const keyword = $('keyword').value.trim();
  if (!keyword) return;
  $('results').innerHTML = '<p class="muted">搜索中…</p>';
  $('result-info').textContent = '';
  try {
    const r = await api(`${API}/search`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ keyword, sort: 'TimeNewest', page: 1, categories: [] }),
    });
    const docs = r?.docs || [];
    $('result-info').textContent = r?.total ? `共 ${r.total} 条，第 ${r.page}/${r.pages} 页` : '无结果';
    $('results').innerHTML = docs
      .map(
        (d) => `
      <div class="item">
        <div class="cover">${d.image ? `<img loading="lazy" src="${esc(d.image)}" referrerpolicy="no-referrer">` : '无封面'}</div>
        <div class="meta">
          <div class="title" title="${esc(d.name)}">${esc(d.name)}</div>
          <div class="tags">${esc(d.author || '')}${d.isDownloaded ? ' · 已下载' : ''}</div>
          <button class="primary" ${d.isDownloaded ? 'disabled' : ''} data-id="${esc(d.id)}">${d.isDownloaded ? '库中已有' : '下载'}</button>
        </div>
      </div>`
      )
      .join('');
    $('results').querySelectorAll('button[data-id]').forEach((b) =>
      b.addEventListener('click', async () => {
        const id = b.dataset.id;
        b.disabled = true;
        b.textContent = '已加入';
        try {
          await api(`${API}/queue`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ comicId: id }),
          });
          toast('已加入下载队列');
          loadTasks();
        } catch (e) {
          b.disabled = false;
          b.textContent = '下载';
          toast('加入失败：' + e.message);
        }
      })
    );
  } catch (e) {
    $('results').innerHTML = '';
    $('result-info').textContent = '搜索失败：' + e.message;
  }
}

function taskRow(t) {
  const d = t.data || {};
  const name = d.comic?.name || d.chapterInfo?.title || d.chapterId || '任务';
  const state = d.state || t.event || '';
  const cls = /fail|error|cancel/i.test(state) ? 'err' : /download|run|progress/i.test(state) ? 'run' : /done|complete/i.test(state) ? 'ok' : '';
  const counts = d.totalImgCount ? `${d.downloadedImgCount ?? 0}/${d.totalImgCount}` : '';
  const cid = d.chapterId;
  return `<div class="task">
    <span class="badge ${cls}">${esc(state)}</span>
    <span class="name" title="${esc(name)}">${esc(name)}</span>
    <span class="muted">${esc(counts)}</span>
    ${cid ? `<button class="ghost" data-act="pause" data-cid="${esc(cid)}">暂停</button><button class="ghost" data-act="cancel" data-cid="${esc(cid)}">取消</button>` : ''}
  </div>`;
}

async function loadTasks() {
  try {
    const tasks = await api(`${API}/tasks`);
    const list = Array.isArray(tasks) ? tasks : [];
    $('tasks').innerHTML = list.length ? list.slice(-30).reverse().map(taskRow).join('') : '<p class="muted">队列为空</p>';
    $('tasks').querySelectorAll('button[data-act]').forEach((b) =>
      b.addEventListener('click', async () => {
        try {
          await api(`${API}/tasks/${b.dataset.cid}/${b.dataset.act}`, { method: 'POST' });
          toast('已' + (b.dataset.act === 'pause' ? '暂停' : '取消'));
          loadTasks();
        } catch (e) {
          toast('操作失败：' + e.message);
        }
      })
    );
  } catch (e) {
    $('tasks').innerHTML = `<p class="muted">任务读取失败：${esc(e.message)}</p>`;
  }
}

(async function init() {
  $('btn-search').addEventListener('click', doSearch);
  $('keyword').addEventListener('keydown', (e) => e.key === 'Enter' && doSearch());
  $('btn-refresh').addEventListener('click', loadTasks);
  $('source').addEventListener('change', async (e) => {
    try {
      await api(`${API}/source/${encodeURIComponent(e.target.value)}`, { method: 'POST' });
      toast('已切换源站');
      loadSession();
    } catch (err) {
      toast('切换失败：' + err.message);
    }
  });
  try {
    await loadSources();
    await loadSession();
  } catch (e) {
    if (e.unauthorized) {
      $('status').textContent = '请先登录 Komga';
      $('results').innerHTML = '<p class="muted">这个页面复用 Komga 的登录态：请先打开 <a style="color:#5b9bd5" href="/login">/login</a> 登录，再回到这里。</p>';
    } else {
      $('status').textContent = 'mangrab 不可达：' + e.message;
    }
  }
  loadTasks();
  currentTaskTimer = setInterval(loadTasks, 5000);
})();
