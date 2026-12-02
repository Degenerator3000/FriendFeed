(() => {
  const $ = s => document.querySelector(s);
  const state = { cursor: null, loading: false, finished: false, filter: 'all', query: '' };

  const feedEl = $('#feed'), groupsEl = $('#groups'), trendsEl = $('#trends');
  const groupsSection = $('#groups-section'), trendsSection = $('#trends-section');
  const loadingEl = $('#loading'), emptyEl = $('#empty'), sentinel = $('#sentinel');

  const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  const statusLabel = s => ({0:'Оффлайн',1:'Онлайн',2:'Занят',3:'Отошёл',4:'Спит',5:'Хочет играть',6:'Хочет обменяться'})[s] ?? 'Неизвестно';

  function applyFilter(card) {
    if (!card) return;
    const online = card.dataset.online === '1';
    const playing = card.dataset.playing === '1';
    const nameMatch = !state.query || card.dataset.name.includes(state.query);
    const gamesMatch = !state.query || card.dataset.games.includes(state.query);
    let visible = true;
    if (state.filter === 'online') visible = online;
    if (state.filter === 'playing') visible = playing;
    if (state.query && !(nameMatch || gamesMatch)) visible = false;
    card.dataset.hidden = visible ? '0' : '1';
  }
  const applyFiltersToAll = () => feedEl.querySelectorAll('.card').forEach(applyFilter);

  function renderCard(item) {
    const p = item.player || {};
    const online = p.personastate !== 0;
    const playing = !!p.gameextrainfo;
    const name = p.personaname || p.steamid;
    const gamesLower = (item.games || []).map(g => g.name || '').join(' ').toLowerCase();

    let body;
    if (item.gamesError) body = `<p class="card-error">Данные об играх временно недоступны</p>`;
    else if (!item.games || !item.games.length) body = `<p class="card-games-label">Нет недавних игр</p>`;
    else body = `<p class="card-games-label">Недавно играл:</p><ul class="card-games">${
      item.games.slice(0, 5).map(g => {
        const time = g.playtime_2weeks ? `${g.playtime_2weeks} мин за 2 недели` : 'нет данных';
        return `<li>${esc(g.name || ('App ' + g.appid))} — ${time}</li>`;
      }).join('')
    }</ul>`;

    const el = document.createElement('div');
    el.className = 'card';
    el.dataset.online = online ? '1' : '0';
    el.dataset.playing = playing ? '1' : '0';
    el.dataset.name = name.toLowerCase();
    el.dataset.games = gamesLower;
    el.innerHTML = `
      ${p.avatarfull ? `<img class="card-avatar" src="${esc(p.avatarfull)}" alt="">` : `<div class="card-avatar"></div>`}
      <div class="card-body">
        <div class="card-header">
          <span class="card-name">${esc(name)}</span>
          <span class="status ${online ? 'on' : 'off'}">${statusLabel(p.personastate)}</span>
        </div>
        ${playing ? `<div class="card-playing">Сейчас играет: ${esc(p.gameextrainfo)}</div>` : ''}
        ${body}
      </div>`;
    return el;
  }

  function renderGroups(groups) {
    if (!groups || !groups.length) { groupsSection.classList.add('hidden'); return; }
    groupsSection.classList.remove('hidden');
    groupsEl.innerHTML = groups.map(g => {
      const n = g.players.length;
      const word = n === 1 ? 'друг' : (n < 5 ? 'друга' : 'друзей');
      return `<div class="group-row">
        <span class="group-game">${esc(g.gameName)}</span>
        <div class="group-avatars">${g.players.slice(0, 8).map(p =>
          p.avatarfull ? `<img src="${esc(p.avatarfull)}" alt="${esc(p.personaname||'')}" title="${esc(p.personaname||'')}">` : ''
        ).join('')}</div>
        <span class="group-count">${n} ${word}</span>
      </div>`;
    }).join('');
  }

  function formatMinutes(m) {
    if (m < 60) return `${m} мин`;
    const h = Math.floor(m / 60), mm = m % 60;
    return mm ? `${h} ч ${mm} мин` : `${h} ч`;
  }

  function renderTrends(trends) {
    if (!trends || !trends.length) { trendsSection.classList.add('hidden'); return; }
    trendsSection.classList.remove('hidden');
    trendsEl.innerHTML = trends.map(t =>
      `<li>${esc(t.gameName)}<span class="trend-meta">${t.friendCount} друзей · ${formatMinutes(t.totalPlaytime)}</span></li>`
    ).join('');
  }

  function appendItems(items) {
    (items || []).forEach(it => feedEl.appendChild(renderCard(it)));
    applyFiltersToAll();
  }

  async function fetchFirstPage() {
    loadingEl.classList.remove('hidden');
    try {
      const res = await fetch('/api/feed?limit=10');
      if (res.status === 401) { window.location.href = '/'; return; }
      if (!res.ok) throw new Error('HTTP ' + res.status);
      const data = await res.json();
      state.cursor = data.nextCursor;
      state.finished = !data.nextCursor;
      $('#steamid').textContent = 'SteamID: ' + data.steamId;
      feedEl.innerHTML = '';
      appendItems(data.items);
      renderGroups(data.groups);
      renderTrends(data.trends);
      emptyEl.classList.toggle('hidden', (data.items || []).length > 0);
    } catch (e) {
      console.error(e); alert('Не удалось загрузить ленту: ' + e.message);
    } finally {
      loadingEl.classList.add('hidden');
    }
  }

  async function loadMore() {
    if (state.loading || state.finished || !state.cursor) return;
    state.loading = true;
    loadingEl.classList.remove('hidden');
    try {
      const res = await fetch(`/api/feed/more?cursor=${encodeURIComponent(state.cursor)}&limit=10`);
      if (!res.ok) throw new Error('HTTP ' + res.status);
      const data = await res.json();
      appendItems(data.items);
      state.cursor = data.nextCursor;
      if (!data.nextCursor) state.finished = true;
    } catch (e) { console.error(e); }
    finally { state.loading = false; loadingEl.classList.add('hidden'); }
  }

  new IntersectionObserver(
    entries => { if (entries.some(e => e.isIntersecting)) loadMore(); },
    { rootMargin: '200px' }
  ).observe(sentinel);

  document.querySelectorAll('.chip').forEach(chip => {
    chip.addEventListener('click', () => {
      document.querySelectorAll('.chip').forEach(c => c.classList.remove('active'));
      chip.classList.add('active');
      state.filter = chip.dataset.filter;
      applyFiltersToAll();
    });
  });

  $('#search').addEventListener('input', e => {
    state.query = e.target.value.trim().toLowerCase();
    applyFiltersToAll();
  });

  $('#refresh').addEventListener('click', async () => {
    const btn = $('#refresh');
    btn.disabled = true; btn.textContent = 'Обновление...';
    try {
      const res = await fetch('/api/feed/refresh', { method: 'POST' });
      if (res.status === 429) {
        const data = await res.json();
        alert(`Слишком часто. Подождите ${data.retryAfter || 30} сек.`);
        return;
      }
      if (!res.ok) throw new Error('HTTP ' + res.status);
      state.finished = false; state.cursor = null;
      await fetchFirstPage();
    } catch (e) { alert('Ошибка: ' + e.message); }
    finally { btn.disabled = false; btn.textContent = 'Обновить'; }
  });

  fetchFirstPage();
})();