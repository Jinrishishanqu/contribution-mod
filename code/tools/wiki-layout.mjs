// Both the portable site and the combined document share the same semantic markup.
export function layout({wiki, version, escape, inline, art, editorial, articleFor, commands}) {
  const sprites = {
    search:['gui:search','搜索'], moon:['gui:moon','夜间'], sun:['gui:sun','日间'],
    check:['gui:check','复制成功'], book:['minecraft:book','入门'],
    console:['minecraft:writable_book','常用命令'], grid:['minecraft:compass','主题导航'],
  };
  const symbols = {arrow:'→', next:'›', menu:'☰', copy:'复制'};
  const icon = key => sprites[key] ? art.image(...sprites[key], 'icon i-'+key)
    : `<span class="icon i-${key}" aria-hidden="true">${symbols[key]}</span>`;
  const order = wiki.nav.flatMap(group => group.items.map(item => item.page));
  const titles = new Map(wiki.pages.map(page => [page.id, page.title]));
  const link = (id, title = titles.get(id)) => `<a href="#${id}">${escape(title)}</a>`;
  const navigation = () => {
    const tabs = wiki.tabs.map(({label,page,groups}) => {
      const members = page === 'home' ? [page] : groups.flatMap(i => wiki.nav[i].items.map(item=>item.page)).filter(id=>id!=='home');
      return `<a href="#${page}" data-members="${members.join(' ')}">${label}</a>`;
    });
    const groups = wiki.nav.map(({title,items}) => `<details class="nav-group" open>
      <summary>${escape(title)}${icon('next')}</summary>
      ${items.map(({page}) => `<a href="#${page}" data-page="${page}">${page==='home'?'首页':escape(titles.get(page))}</a>`).join('\n')}
    </details>`);
    return `<header class="masthead"><div class="bar">
      <button id="mobile-nav" type="button" aria-label="切换导航" aria-expanded="false" aria-controls="site-navigation">${icon('menu')}</button>
      <a class="brand" href="#home">${art.image('minecraft:emerald','绿宝石')}${wiki.brand.shortTitle}</a>
      <nav class="tabs" aria-label="主题">${tabs.join('')}</nav>
      <div class="finder" role="search">${icon('search')}<input id="site-search" type="search" aria-label="搜索全站" aria-controls="site-search-results" placeholder="搜索条目、命令…" autocomplete="off"><kbd>/</kbd>
      <div id="site-search-results" hidden></div></div>
      <button id="theme-toggle" type="button" aria-label="切换深浅主题" aria-pressed="false" title="切换深浅主题">${icon('moon')}${icon('sun')}</button>
    </div></header>
    <div class="shell"><aside id="site-navigation" class="sidebar"><nav aria-label="全部条目">${groups.join('\n')}</nav></aside>`;
  };
  function landing(page) {
    const topics = page.topics.map(item=>`<div class="tile">
      ${art.image(item.image,item.title)}<div><h3>${link(item.page,item.title)}</h3><p>${item.text}</p></div>${icon('next')}
    </div>`).join('');
    const shortcuts = page.shortcuts.map(([cmd,label])=>{
      if (!commands.some(row=>row.syntax===cmd)) throw new Error(`Unknown shortcut ${cmd}`);
      return `<li><div><span>${label}</span><code>${cmd}</code></div><button type="button" class="copy" title="复制命令" aria-label="复制 ${cmd}">${icon('copy')}${icon('check')}</button></li>`;
    }).join('');
    return `<article class="article landing">
      <div class="hero">
        <img class="landscape" width="640" height="174" src="assets/images/valley.png" alt="河谷风车、木桥与针叶林的像素画">
        <div id="home-欢迎来到贡献值模组-wiki" class="hero-copy">
          <span class="edition">Minecraft Java 版 26.3 <b>v${escape(version)}</b></span>
          <h1>${page.title}</h1><p>${page.summary}</p>
          <div class="actions"><a href="#basics">${icon('book')}新玩家入门</a><a href="#features">模组图解</a><a href="#commands">命令速查${icon('arrow')}</a></div>
        </div>
      </div>
      <div class="dashboard">
        <section id="home-快速导航"><h2>${icon('grid')}按主题查阅<a href="#features">功能总览${icon('arrow')}</a></h2>
          <div class="tiles">${topics}</div>
        </section>
        <section id="home-制作-获取和触发详情"><h2>${icon('console')}常用命令<a href="#commands-all">全部命令${icon('arrow')}</a></h2>
          <ul class="shortcuts">${shortcuts}</ul>
        </section>
        <section id="home-从哪里开始" class="questions"><h2>常见问题</h2>
          ${page.questions.map(([q,a])=>`<details><summary>${q}${icon('next')}</summary><p>${inline(a)}</p></details>`).join('')}
        </section>
        <section id="home-版本与运行环境"><h2>服务器管理</h2><div class="server-links">${page.server.map(([id,label])=>link(id,label)).join('')}</div></section>
      </div>
      <footer>${wiki.brand.shortTitle} · ${escape(version)} ${link('documentation','关于本站')}</footer>
    </article>`;
  }
  function reader(page) {
    const {html, toc} = articleFor(page);
    const group = wiki.nav.find(g=>g.items.some(i=>i.page===page.id));
    const index = order.indexOf(page.id);
    const facts = editorial.facts[page.id].map(([k,v])=>`<div><dt>${inline(k)}</dt><dd>${inline(v)}</dd></div>`).join('');
    const filter = page.id.startsWith('recipes-') ? '配方名或材料' : page.id==='weapon-skins' ? '皮肤名或类别' : page.id==='advancement-details' ? '进度名或触发条件' : '';
    const links = toc.map(({id,title})=>`<a href="#${id}">${inline(title)}</a>`).join('');
    return `<div class="reading">
      <article class="article">
        <div class="breadcrumb">${link('home','首页')}${icon('next')}${escape(group.title)}</div>
        <h1>${escape(page.title)}</h1>
        <div class="prose">
          <p class="lead">${inline(page.summary)}</p>
          <dl class="facts">${facts}</dl>
          ${toc.length>1?`<details class="small-toc"><summary>本页目录</summary>${links}</details>`:''}
          ${filter?`<div class="toolbar entry-filter"><input type="search" placeholder="筛选${filter}" aria-label="筛选${filter}"><span role="status"></span></div>`:''}
          ${html}
        </div><!-- end prose -->
        <footer class="pager">${[[-1,'上一篇'],[1,'下一篇']].map(([offset,label])=>{
          const id = order[index+offset];
          return id ? `<a href="#${id}"><small>${label}</small>${id==='home'?'首页':escape(titles.get(id))}</a>` : '';
        }).join('')}</footer>
      </article>
      <nav class="toc" id="toc-${page.id}" aria-label="本页目录"><strong>本页目录</strong>${links}<a class="to-top" href="#${page.id}">↑ 回到顶部</a></nav>
    </div>`;
  }
  const renderedPages = new Map(wiki.pages.map(page=>[page.id, `<div class="wiki-page" id="${page.id}" data-page-title="${escape(page.title)}">
    ${page.id === 'home' ? landing(page) : reader(page)}
  </div>`.replace(/^[ \t]+$/gm, '')]));
  return {navigation, renderedPages};
}
