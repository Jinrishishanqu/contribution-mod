(() => {
  'use strict';
  const $ = (selector, root = document) => root.querySelector(selector);
  const all = (selector, root = document) => [...root.querySelectorAll(selector)];
  const body = document.body;
  const bundle = body.hasAttribute('data-bundle');
  const menu = $('#mobile-nav');
  const sidebar = $('.sidebar');
  const search = $('#site-search');
  const results = $('#site-search-results');
  const theme = $('#theme-toggle');
  body.classList.add('interactive');

  function initGalleries() {
    // The full image or clip is also usable with scripts disabled.
    const viewer = document.createElement('dialog');
    viewer.className = 'frame-view';
    viewer.setAttribute('aria-label', '查看游戏画面');
    viewer.innerHTML = `<header><strong aria-live="polite"></strong>
      <button type="button" data-step="-1">← 上一张</button><button type="button" data-step="1">下一张 →</button>
      <a target="_blank" rel="noopener">打开原图 ↗</a><button type="button" data-close>关闭</button></header>`;
    body.append(viewer);
    viewer.onclose = () => $('img', viewer)?.remove();
    function display(url, label, index, count) {
      const large = $('img',viewer) || viewer.appendChild(new Image());
      large.src = url;
      large.alt = label;
      $('a',viewer).href = url;
      $('strong',viewer).textContent = `${label}　${index + 1} / ${count}`;
      for (const b of all('[data-step]',viewer)) b.disabled = count === 1;
    }
    for (const page of all('.wiki-page')) {
      const clips = all('a.raid-clip',page);
      clips.forEach((link,index) => {
        const title = el => $('.raid-tile img', el.closest('tr'))?.alt || el.textContent;
        const label = title(link) + ' · 首领实录';
        link.setAttribute('aria-label', label);
        link.onclick = event => {
          if (event.ctrlKey || event.shiftKey || event.metaKey || event.altKey || !viewer.showModal) return;
          event.preventDefault();
          let current = index;
          move = step => {
            current = (current + step + clips.length) % clips.length;
            const clip = clips[current];
            display(clip.href, clip.getAttribute('aria-label'), current, clips.length);
          };
          move(0);
          viewer.showModal();
        };
      });
    }
    let move;
    $('[data-close]',viewer).onclick = () => viewer.close();
    for (const button of all('[data-step]',viewer)) button.onclick = () => move(+button.dataset.step);
    viewer.onkeydown = event => {
      event.stopPropagation();
      if (event.key === 'ArrowRight' || event.key === 'ArrowLeft') {
        event.preventDefault();
        move(event.key === 'ArrowRight' ? 1 : -1);
      }
    };
    for (const gallery of all('.captures')) {
      const frames = all('figure',gallery);
      const caption = frame => $('strong',frame).textContent;
      const tabs = document.createElement('div');
      tabs.className = 'capture-tabs';
      let current = 0;
      function select(index) {
        current = (index + frames.length) % frames.length;
        frames.forEach((f,i) => {
          f.hidden = i !== current;
          tabs.children[i].setAttribute('aria-pressed',String(!f.hidden));
        });
      }
      function zoom(step) {
        select(current + step);
        const frame = frames[current];
        const source = $('img',frame);
        display(source.src, caption(frame), current, frames.length);
      }
      frames.forEach((frame,i) => {
        const tab = document.createElement('button');
        tab.type = 'button';
        tab.textContent = caption(frame);
        tab.onclick = () => select(i);
        tabs.append(tab);
        $('a',frame).onclick = event => {
          if (event.ctrlKey || event.shiftKey || event.metaKey || event.altKey || !viewer.showModal) return;
          event.preventDefault();
          move = zoom;
          zoom(0);
          viewer.showModal();
        };
      });
      if (frames.length > 1) gallery.prepend(tabs);
      select(0);
    }
  }
  if ($('.captures, .raid-clip')) initGalleries();

  // Each recording is a normal article anchor. Only mount media for the visible
  // recording, including when the whole wiki is open in one offline document.
  function filmPlayer(root) {
    const maps = all('.film-maps a',root), picks = all('.film-picks a',root);
    const profiles = all('.film-profiles .wiki-section',root);
    const frame = $('.film-view',root), status = $('[role="status"]',frame);
    const seek = $('.film-seek',root), slider = $('input',seek);
    const earlier = $('[data-step="-1"]',seek), later = $('[data-step="1"]',seek);
    const toggle = $('[data-toggle]',root), enlarge = $('[data-enlarge]',root);
    const across = Number(frame.dataset.across);
    const reduced = matchMedia('(prefers-reduced-motion: reduce)');
    let current = -1, playing = !reduced.matches, started = 0;
    let take, samples, picture;

    function clearImage() {
      picture?.remove();
      picture = null;
      started = 0;
    }
    function load(src) {
      if (picture?.getAttribute('src') === src) return;
      clearImage();
      const img = picture = new Image();
      img.alt = $('h2',profiles[current]).textContent + '的出招画面';
      img.hidden = true;
      status.textContent = '正在载入画面…';
      img.onload = () => {
        if (img !== picture) return;
        status.textContent = '';
        img.hidden = false;
        if (playing) started = performance.now();
      };
      img.onerror = () => {
        if (img === picture) status.textContent = '画面加载失败。请检查网络或离线文件，也可打开下方的原动图。';
      };
      frame.append(img);
      img.src = src;
    }
    function step(index) {
      const k = Math.max(0, Math.min(samples.length - 1, index));
      const sheet = Math.floor(k / (across * across));
      load(take.dataset.prefix + sheet + '.webp');
      // The last sheet may have fewer rows. Offset in viewport units, not image units.
      picture.style.width = (100 * across) + '%';
      picture.style.left = (-100 * (k % across)) + '%';
      picture.style.top = (-100 * (Math.floor(k / across) % across)) + '%';
      slider.value = k;
      const time = (samples[k] / 1000).toFixed(2) + ' 秒';
      $('output',seek).value = `${k+1} / ${samples.length}　${time}`;
      slider.setAttribute('aria-valuetext', `第 ${k+1} 帧，${time}`);
      earlier.disabled = !k;
      later.disabled = k === samples.length - 1;
    }
    function render(index = 0) {
      seek.hidden = playing;
      toggle.textContent = playing ? '逐帧查看' : '从头播放';
      if (playing) load($('a',take).getAttribute('href'));
      else step(index);
    }
    function move(delta) {
      const i = (current + delta + picks.length) % picks.length;
      location.hash = picks[i].hash;
    }
    function setPlaying(play) {
      let k = 0;
      if (!play && started) {
        // The last frame is held for 550 ms in the exported looping WebP.
        const elapsed = (performance.now() - started) % (samples.at(-1) + 550);
        k = samples.findLastIndex(ms => ms <= elapsed);
      }
      playing = play;
      render(k);
    }
    function show(active, anchor) {
      if (!active) {
        clearImage();
        current = -1;
        return;
      }
      const profile = anchor?.closest('.film-profiles .wiki-section') || profiles[0];
      const directStep = anchor?.matches('.film-stats');
      if (directStep || (current < 0 && reduced.matches)) playing = false;
      current = profiles.indexOf(profile);
      profiles.forEach(p => p.hidden = p !== profile);
      const map = picks[current].dataset.map;
      maps.forEach(link => {
        if (link.dataset.map === map) link.setAttribute('aria-current','true');
        else link.removeAttribute('aria-current');
      });
      picks.forEach((link,i) => {
        link.hidden = link.dataset.map !== map;
        if (i === current) link.setAttribute('aria-current','true');
        else link.removeAttribute('aria-current');
      });
      take = $('.film-take',profile);
      samples = take.dataset.samples.split(',').map(Number);
      slider.max = samples.length - 1;
      $('.film-number',root).textContent = `${current + 1} / ${profiles.length}`;
      $('.film-meta',root).replaceChildren(take.cloneNode(true));
      render();
    }
    toggle.onclick = () => setPlaying(!playing);
    enlarge.onclick = () => {
      const large = root.classList.toggle('film-wide');
      enlarge.setAttribute('aria-pressed',String(large));
      enlarge.textContent = large ? '还原布局' : '放大画面';
      (large ? $('.film-watch',root) : $('.film-maps',root)).scrollIntoView({block:'start'});
    };
    for (const b of all('[data-move]',root)) b.onclick = () => move(Number(b.dataset.move));
    slider.oninput = () => step(Number(slider.value));
    earlier.onclick = () => step(Number(slider.value) - 1);
    later.onclick = () => step(Number(slider.value) + 1);
    reduced.addEventListener('change', e => {
      if (current >= 0 && playing && e.matches) setPlaying(false);
    });
    document.addEventListener('keydown', e => {
      if (current < 0 || e.defaultPrevented || e.metaKey || e.ctrlKey || e.altKey || e.shiftKey ||
          e.isComposing || e.target.closest('.finder, .sidebar, dialog, textarea, [contenteditable]') ||
          (e.target.matches('input') && e.target !== slider)) return;
      if (e.key !== 'ArrowLeft' && e.key !== 'ArrowRight') return;
      e.preventDefault();
      const delta = e.key === 'ArrowRight' ? 1 : -1;
      if (playing) move(delta);
      else step(Number(slider.value) + delta);
    });
    return show;
  }
  const film = $('#raid-film .film');
  const showFilm = film && filmPlayer(film);

  function setTheme(dark) {
    body.classList.toggle('dark', dark);
    theme.setAttribute('aria-pressed', String(dark));
    theme.title = dark ? '切换到浅色主题' : '切换到深色主题';
  }
  try { setTheme(localStorage.getItem('contribution-wiki-theme') === 'dark'); } catch {}
  theme.onclick = () => {
    setTheme(!body.classList.contains('dark'));
    try { localStorage.setItem('contribution-wiki-theme', body.classList.contains('dark')?'dark':'light'); } catch {}
  };

  function openMenu(open) {
    body.classList.toggle('nav-open', open);
    menu.setAttribute('aria-expanded', String(open));
    if (open) {
      results.hidden = true;
      scrollNav();
    }
  }
  function scrollNav() {
    const current = $('[aria-current="page"]',sidebar);
    if (current && current.offsetHeight) {
      const top = current.getBoundingClientRect().top-sidebar.getBoundingClientRect().top;
      if (top < 0 || top > sidebar.clientHeight-50) sidebar.scrollTop += top-100;
    }
  }
  menu.onclick = () => openMenu(!body.classList.contains('nav-open'));
  document.addEventListener('click', event => {
    if (!event.target.closest('.finder') || event.target.closest('#site-search-results a')) results.hidden = true;
    if (!event.target.closest('#mobile-nav, .sidebar') || event.target.closest('.sidebar a')) openMenu(false);
  });

  const normalize = text => text.toLowerCase().trim().replace(/\s+/g,' ');
  const tokens = value => normalize(value).split(' ').filter(Boolean);
  // The single-file wiki already has the data. Classic scripts work on both
  // GitHub Pages and file://, without a fetch permission or a local server.
  let index, loading = false, submitOnLoad = false;
  let selected = -1;
  function requestIndex() {
    if (index || window.WIKI_INDEX || loading || bundle) return;
    loading = true;
    const script = document.createElement('script');
    script.src = 'assets/search-index.js';
    script.onload = script.onerror = () => {
      loading = false;
      script.remove();
      const submit = submitOnLoad;
      submitOnLoad = false;
      // A late response must not reopen a dismissed search or navigate away.
      if (results.hidden || document.activeElement !== search) return;
      if (!Array.isArray(window.WIKI_INDEX)) {
        results.textContent = '搜索加载失败，请按回车重试。';
        return;
      }
      searchSite();
      if (submit) openResult();
    };
    document.head.append(script);
  }
  function openResult() {
    const link = all('a',results)[Math.max(0,selected)];
    if (!link) return;
    link.click();
    search.blur();
  }
  function searchSite() {
    const query = normalize(search.value), terms = tokens(query);
    submitOnLoad = false;
    selected = -1;
    results.replaceChildren();
    results.hidden = !terms.length;
    if (results.hidden) return;
    if (!Array.isArray(window.WIKI_INDEX)) {
      requestIndex();
      results.textContent = '正在加载搜索…';
      return;
    }
    index ??= window.WIKI_INDEX.map(item => ({...item, haystack:normalize(item.title+' '+item.label+' '+item.text)}));
    const matches = index.filter(item => terms.every(t=>item.haystack.includes(t))).map(item=>{
      const label = normalize(item.label), title = normalize(item.title);
      const score = title===query && !label ? 100 : label===query ? 95 : title.includes(query) && !label ? 80 :
        label.startsWith(query+' ') && query.startsWith('/') ? 85 : label.includes(query) ? 70 : item.haystack.includes(query) ? 40 : 20;
      return {...item, score};
    }).sort((a,b)=>b.score-a.score || a.text.length-b.text.length);
    // Show each relevant topic once before offering more sections from the same page.
    const topics = new Map();
    for (const item of matches) if (!topics.has(item.page)) topics.set(item.page,item);
    const choices = [...topics.values(), ...matches.filter(m=>topics.get(m.page)!==m)].slice(0,12);
    if (!choices.length) results.textContent = '没有找到相关条目，试试物品名或命令。';
    for (const item of choices) {
      const div = document.createElement('div');
      const a = document.createElement('a');
      a.href = (bundle?'':item.url)+'#'+item.anchor;
      a.textContent = item.title;
      const span = document.createElement('span');
      span.textContent = item.label || '条目首页';
      a.setAttribute('aria-label',item.title+' '+span.textContent);
      div.append(a,span);
      results.append(div);
    }
  }
  search.addEventListener('input',searchSite);
  search.onfocus = () => { openMenu(false); requestIndex(); searchSite(); };
  if (document.activeElement === search) search.onfocus();
  search.onkeydown = event => {
    if (event.isComposing || results.hidden) return;
    if (event.key === 'Enter') {
      event.preventDefault();
      if (!index) {
        searchSite();
        if (loading) submitOnLoad = true;
      }
      if (index) openResult();
      return;
    }
    const links = all('a',results);
    if (!links.length) return;
    if (event.key==='ArrowDown' || event.key==='ArrowUp') {
      event.preventDefault();
      const delta = event.key==='ArrowDown' ? 1 : -1;
      selected = selected<0 ? (delta===1 ? 0 : links.length-1) : (selected+delta+links.length)%links.length;
      links.forEach((a,i)=>a.parentElement.classList.toggle('selected',i===selected));
      links[selected].scrollIntoView({block:'nearest'});
    }
  };
  document.addEventListener('keydown', event => {
    if (event.isComposing) return;
    if (event.key==='Escape') {
      if (!results.hidden) { results.hidden = true; search.blur(); }
      if (body.classList.contains('nav-open')) { openMenu(false); menu.focus(); }
    } else if (((event.ctrlKey || event.metaKey) && event.key.toLowerCase()==='k') ||
      (event.key==='/' && !event.target.matches('input,textarea,[contenteditable]'))) {
      event.preventDefault();
      search.focus();
      search.select();
    }
  });

  const toast = document.createElement('div');
  toast.className = 'toast';
  toast.setAttribute('role','status');
  body.append(toast);
  let timer;
  for (const code of all('.example, .code > code')) {
    if (!/^\/[a-z_]+/.test(code.textContent) || /[\n<>]/.test(code.textContent)) continue;
    const button = document.createElement('button');
    button.className = 'copy';
    button.type = 'button';
    button.textContent = '复制';
    button.setAttribute('aria-label','复制示例 '+code.textContent);
    code.after(button);
  }
  document.addEventListener('click', async event => {
    const button = event.target.closest('.copy');
    if (!button) return;
    const code = $('code',button.parentElement);
    const text = code.textContent;
    let ok = false;
    try { await navigator.clipboard.writeText(text); ok = true; }
    catch {
      const range = document.createRange();
      range.selectNodeContents(code);
      const selection = getSelection();
      selection.removeAllRanges();
      selection.addRange(range);
      try { ok = document.execCommand('copy'); } catch {}
      if (ok) selection.removeAllRanges();
    }
    if (ok) {
      button.classList.add('copied');
      setTimeout(()=>button.classList.remove('copied'),1500);
    }
    toast.textContent = ok ? '已复制命令' : '已选中命令，请手动复制';
    clearTimeout(timer);
    timer = setTimeout(()=>toast.textContent='',2000);
  });

  function bindFilter(input, counter, entries, after, role) {
    const rows = entries.map(node => {
      const content = node.cloneNode(true);
      all('details, pre',content).forEach(el=>el.remove());
      const category = node.matches('.gallery-item') ? $('h2',node.closest('.wiki-section')).textContent : '';
      return {node,text:normalize(node.dataset.search ?? category+' '+content.textContent)};
    });
    const apply = () => {
      const terms = tokens(input.value);
      let count = 0;
      for (const {node,text} of rows) {
        node.hidden = (role?.value && node.dataset.role !== role.value) || !terms.every(t=>text.includes(t));
        if (!node.hidden) count++;
      }
      counter.textContent = count ? `${count} / ${rows.length}` : '无匹配结果';
      after();
    };
    input.addEventListener('input', apply);
    role?.addEventListener('change', apply);
    apply();
  }
  if ($('#search')) {
    bindFilter($('#search'),$('#count'),all('#commands .cmd'),()=>{
      for (const group of all('#commands .cmd-group')) {
        const count = all('.cmd:not([hidden])',group.nextElementSibling).length;
        group.hidden = group.nextElementSibling.hidden = !count;
        $('.cmd-group-count',group).textContent = count+' 条';
      }
    },$('#command-role'));
  }
  let headings = [], marked;
  for (const toolbar of all('.entry-filter')) {
    const page = toolbar.closest('.wiki-page');
    const skins = page.id==='weapon-skins';
    const entries = all('.wiki-section',page).slice(1);
    const toc = new Map(entries.map(section=>[section.id,[]]));
    for (const a of all('.toc a, .small-toc a',page)) toc.get(a.getAttribute('href').split('#')[1])?.push(a);
    bindFilter($('input',toolbar),$('[role=status]',toolbar),skins ? all('.gallery-item',page) : entries,()=>{
      for (const entry of entries) {
        if (skins) entry.hidden = !$('.gallery-item:not([hidden])',entry);
        for (const a of toc.get(entry.id)) a.hidden = entry.hidden;
      }
      markSection();
    });
  }

  function markSection() {
    let current;
    for (const {node,a} of headings) {
      if (a.hidden) continue;
      if (current && node.getBoundingClientRect().top>125) break;
      current = a;
    }
    if (current===marked) return;
    marked?.classList.remove('active');
    marked = current;
    if (!marked) return;
    marked.classList.add('active');
    const box = marked.parentElement;
    const y = marked.offsetTop-box.scrollTop;
    if (y<24 || y>box.clientHeight-38) box.scrollTop = marked.offsetTop-80;
  }
  let scrolling = false;
  window.addEventListener('scroll',()=>{
    if (scrolling) return;
    scrolling = true;
    requestAnimationFrame(()=>{ markSection(); scrolling = false; });
  },{passive:true});

  function showPage() {
    let anchor;
    try { anchor = document.getElementById(decodeURIComponent(location.hash.slice(1))); } catch {}
    const active = anchor?.closest('.wiki-page') || document.getElementById(bundle?'home':body.dataset.currentPage);
    body.dataset.currentPage = active.id;
    showFilm?.(active.id === 'raid-film', anchor);
    if (active.id === 'raid-film' && anchor)
      anchor = film.classList.contains('film-wide') ? $('.film-watch',film) : active;
    if (bundle) {
      all('.wiki-page').forEach(page=>page.hidden = page!==active);
      document.title = active.dataset.pageTitle+' · 贡献值维基';
      $('.skip-link').href = '#'+active.id;
    }
    if (!sidebar.dataset.initialized) {
      all('.nav-group',sidebar).forEach(group=>group.open = !!group.querySelector('[data-page="'+active.id+'"]'));
      sidebar.dataset.initialized = 'true';
    }
    for (const a of all('.sidebar a')) {
      if (a.dataset.page===active.id) {
        a.setAttribute('aria-current','page');
        a.parentElement.open = true;
      } else a.removeAttribute('aria-current');
    }
    all('.tabs a').forEach(a=>a.classList.toggle('active',a.dataset.members.split(' ').includes(active.id)));
    scrollNav();
    headings = all('.toc a:not(.to-top)',active).map(a=>({a,node:document.getElementById(a.getAttribute('href').split('#')[1])}));
    if (anchor) {
      const filter = $('.entry-filter input, #search',active);
      if (filter?.value && (anchor.closest('[hidden]') || active.id==='weapon-skins')) {
        filter.value='';
        filter.dispatchEvent(new Event('input'));
      }
      const details = anchor.closest('details');
      if (details) details.open = true;
      anchor.scrollIntoView();
    } else if (bundle) window.scrollTo(0,0);
    markSection();
  }
  window.addEventListener('hashchange',showPage);
  document.addEventListener('click', event=>{
    const link = event.target.closest('a');
    if (link && link.href===location.href && location.hash) showPage();
  });
  showPage();
})();
