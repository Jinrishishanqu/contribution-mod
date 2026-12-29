import fs from 'node:fs/promises';
import path from 'node:path';
import {createHash} from 'node:crypto';

export async function loadAtlas(root, wiki, commands) {
  const read = async name => JSON.parse(await fs.readFile(path.join(root, `documentation/source/site/atlas/${name}.json`), 'utf8'));
  const book = await read('captures');
  const referenced = new Set();
  const sources = new Map();
  const included = new Set();
  const pages = new Map(wiki.pages.map(page => [page.id, page]));
  const routes = new Set(commands.map(command => command.syntax));
  function requirePage(id) {
    if (!pages.has(id)) throw new Error(`Unknown atlas destination: ${id}`);
    return pages.get(id);
  }
  // Keep the exact original game frames. Both distribution formats use the same files.
  if (!book.maximized || book.width <= 0 || book.height <= 0) throw new Error('Missing capture metadata');
  for (const [slug, image] of Object.entries(book.images)) {
    if (!/^[a-z0-9-]+$/.test(slug) || !['mod','native'].includes(image.mode) || !image.caption || !image.title)
      throw new Error(`Invalid capture entry: ${slug}`);
    image.src = `assets/images/game/${slug}.png`;
    const raw = await fs.readFile(path.join(root, 'docs', image.src));
    // Keep the original maximized pixels for each capture session. Do not
    // upscale or crop new shots to the size of a different monitor.
    const size = image.session ? book.sessions?.[image.session] : book;
    if (size?.maximized !== true || !Number.isSafeInteger(size.width) || !Number.isSafeInteger(size.height)
        || size.width <= 0 || size.height <= 0 || (image.session && size.version !== image.version))
      throw new Error(`Missing or inconsistent capture session for ${slug}`);
    image.version ??= book.version;
    if (raw.subarray(0,8).toString('hex') !== '89504e470d0a1a0a'
        || raw.readUInt32BE(16) !== size.width || raw.readUInt32BE(20) !== size.height
        || createHash('sha256').update(raw).digest('hex') !== image.sha256)
      throw new Error(`Unexpected capture contents or size: ${slug}`);
    image.width = size.width;
    image.height = size.height;
  }
  for (const [id, images] of Object.entries(book.articles)) {
    const page = requirePage(id);
    page.sections.push({id:'screens', title:'游戏实拍', blocks:[{type:'captures', images}]});
  }
  for (const page of wiki.pages) {
    for (const block of (page.sections || []).flatMap(s => s.blocks)) {
      if (block.type === 'captures') {
        if (!block.images.length) throw new Error(`Empty gallery: ${page.id}`);
        block.frames = block.images.map(slug => {
          if (!Object.hasOwn(book.images, slug)) throw new Error(`Unknown screenshot: ${slug}`);
          if (page.id === 'features') referenced.add(slug);
          return book.images[slug];
        });
      }
      if (block.type === 'routes') {
        for (const row of block.rows) {
          if (row.nodes.length !== 3) throw new Error(`Incomplete route: ${row.label}`);
          row.nodes.forEach(node => requirePage(node.page));
        }
      }
      if (block.type !== 'modules') continue;
      const {source, group} = block;
      if (!/^[a-z]+$/.test(source)) throw new Error(`Invalid module source: ${source}`);
      if (!sources.has(source)) sources.set(source, await read(source));
      block.entries = sources.get(source).filter(entry => entry.group === group);
      if (!block.entries.length) throw new Error(`Empty module group: ${group}`);
      for (const entry of block.entries) {
        requirePage(entry.page);
        if (!entry.title || !entry.summary || !entry.command || !entry.detail || included.has(entry.title))
          throw new Error(`Missing or duplicate module content: ${entry.title}`);
        if (entry.command.startsWith('/') && !routes.has(entry.command))
          throw new Error(`Unregistered atlas command: ${entry.command}`);
        included.add(entry.title);
      }
    }
  }
  if (referenced.size !== Object.keys(book.images).length || included.size !== [...sources.values()].flat().length)
    throw new Error('Feature guide does not cover every module and capture');
  console.log(`WIKI_ATLAS_PASS: ${included.size} entries, ${referenced.size} captures, ${Object.keys(book.articles).length} illustrated articles`);
  return {groups:requirePage('features').sections.filter(s=>s.blocks.some(b=>b.type==='modules')).length,
    entries:included.size, images:referenced.size};
}

export function atlasRenderer({art, inline, escape}) {
  const node = (n, dest) => `<a href="#${escape(dest)}">${art.image(n.key,n.text,'atlas-icon')}<span>${escape(n.text)}</span></a>`;
  const map = block => `<figure class="atlas-map" aria-label="功能总览，选择分支跳到对应小节">
    <div class="map-head">${art.image('minecraft:compass','指南针','atlas-icon')}<code>/contribution</code></div>
    <svg viewBox="0 0 600 27" preserveAspectRatio="none" aria-hidden="true"><path d="M300 0V27M100 27V12H500V27" fill="none" stroke="currentColor" stroke-width="2"></path></svg>
    <div class="map-columns">${['积累与投资','消费、收藏与行动','协作与管理'].map((name, i) =>
      `<div><strong>${name}</strong>${block.nodes.filter((n,k) => (n.branch ?? Math.floor(k/3)) === i).map(n=>node(n, 'features-'+n.target)).join('')}</div>`).join('')}
    </div></figure>`;
  const arrow = `<svg class="route-line" viewBox="0 0 32 12" aria-hidden="true"><path d="M0 6H29 M23 1L29 6 23 11" stroke="currentColor" fill="none" stroke-width="2"></path></svg>`;
  const routes = block => `<figure class="atlas-routes" aria-label="流程示意图，从左向右阅读">${block.rows.map(row=>
    `<div><strong>${escape(row.label)}</strong>${row.nodes.map(n=>node(n,n.page)).join(arrow)}</div>`).join('')}</figure>`;
  const modules = block => `<div class="atlas-list">${block.entries.map(entry =>
    `<div class="atlas-entry"><h3><a href="#${escape(entry.page)}">${escape(entry.title)}<span aria-hidden="true"> ›</span></a></h3>
      <div class="atlas-command">${entry.command.startsWith('/') ? `<code>${escape(entry.command)}</code>` : escape(entry.command)}</div>
      <p>${inline(entry.summary)}</p><p>${inline(entry.detail)}</p></div>`).join('')}</div>`;
  const captures = block => `<div class="captures" role="group" aria-label="最大化窗口游戏实拍">
    ${block.frames.map(f=>`<figure class="game-frame"><a href="${f.src}" target="_blank" rel="noopener" title="查看完整游戏截图">
      <img src="${f.src}" alt="${escape(f.title)}，${escape(f.caption)}" width="${f.width}" height="${f.height}" loading="lazy" decoding="async">
      <span>查看原图 ↗</span></a><figcaption><div><strong>${escape(f.title)}</strong><small>v${escape(f.version)} · ${f.mode==='mod'?'安装模组':'原版控件'} · ${f.width} × ${f.height}</small></div>${inline(f.caption)}</figcaption></figure>`).join('')}
    </div>`;
  return {map, routes, modules, captures};
}
