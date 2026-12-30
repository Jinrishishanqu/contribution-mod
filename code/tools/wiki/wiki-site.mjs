import fs from 'node:fs/promises';
import path from 'node:path';
import crypto from 'node:crypto';

const escape = value => String(value).replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const filename = id => id === 'home' ? 'index.html' : `${id}.html`;
const styles = '<link rel="stylesheet" href="assets/wiki.css">';
const runtime = '<script defer src="assets/site.js"></script>';

// One response for the landing page. Only embed its existing, verified PNGs.
// Keep the rest of the site on shared, browser-cacheable assets.
function landingDocument(html, files) {
  const css = files.get('assets/wiki.css').toString('utf8');
  const js = files.get('assets/site.js').toString('utf8');
  if (/<\/style/i.test(css) || /<\/script/i.test(js)) throw new Error('Unsafe inline wiki asset');
  const early = `<script>document.body.classList.add('interactive');
try { if (localStorage.getItem('contribution-wiki-theme') === 'dark') document.body.classList.add('dark'); } catch {}</script>`;
  return html.replace(/<img\b[^>]*\bsrc="(assets\/images\/[^"]+\.png)"/g, (tag, src) => {
    if (src !== 'assets/images/valley.png' && !src.startsWith('assets/images/source/minecraft/')) {
      throw new Error('Unexpected landing page art: '+src);
    }
    const data = files.get(src).toString('base64');
    return tag.replace(`src="${src}"`, `data-asset="${src}" src="data:image/png;base64,${data}"`);
  })
    .replace(styles, () => `<style>${css}</style>`)
    .replace(runtime, '')
    .replace(/<body\b[^>]*>/, tag => tag + early)
    .replace('</body>', () => `<script>${js}</script></body>`);
}

// Index the rendered player text. Raw definitions stay available in each article.
export function searchIndex(wiki, rendered) {
  const plain = html => html.replace(/<details class="source-details"[\s\S]*?<\/details>/g, '')
    .replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').replaceAll('&lt;', '<').replaceAll('&gt;', '>').trim();
  return wiki.pages.flatMap(page => {
    const html = rendered.get(page.id);
    const body = html.split('<div class="prose">')[1]?.split('<!-- end prose -->')[0] ?? html;
    const item = (anchor, label, text) => ({page:page.id, title:page.title, label, anchor, url:filename(page.id), text:plain(text)});
    const sections = [...body.matchAll(/<section class="wiki-section" id="([^"]+)">\s*<h2>(.*?)<\/h2>/g)];
    const commands = [...body.matchAll(/<article class="cmd" id="([^"]+)" [^>]+>\s*<h3[^>]*><code[^>]*>(.*?)<\/code>/g)];
    return [...commands.map(([_,id,label], i) => item(id,plain(label),body.slice(commands[i].index,body.indexOf('</article>',commands[i].index)))),
      item(page.id, '', sections.length ? body.slice(0,body.indexOf('<dl class="facts">')) : body),
      ...sections.map(([_, id, title], i) => item(id, plain(title), body.slice(sections[i].index,sections[i+1]?.index)))];
  });
}

/** Generate regular HTML links: no router, fetch, server or network required. */
export async function writeSite(root, wiki, rendered, navigation, version, kit) {
  const folder = path.join(root, 'docs');
  const anchors = new Map();
  for (const [id, html] of rendered) {
    for (const match of html.matchAll(/\bid="([^"]+)"/g)) {
      if (anchors.has(match[1])) throw new Error(`Duplicate site anchor: ${match[1]}`);
      anchors.set(match[1], id);
    }
  }
  const rewrite = (html, current) => html.replace(/href="([^"]+)"/g, (_, href) => {
    if (!href.startsWith('#')) return `href="${href}"`;
    const target = href.slice(1);
    const owner = anchors.get(target);
    if (!owner) throw new Error(`Unresolved site anchor: ${target}`);
    return `href="${owner === current ? '' : filename(owner)}#${target}"`;
  });
  const outputs = new Map();
  outputs.set('.nojekyll', '');
  const index = searchIndex(wiki, rendered);
  for (const page of wiki.pages) {
    const content = rendered.get(page.id);
    outputs.set(filename(page.id), `<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="description" content="${escape((page.summary ?? wiki.brand.description).replaceAll('`', ''))}"><title>${escape(page.title)} · ${escape(wiki.brand.shortTitle)} ${escape(version)}</title>
${styles}${runtime}</head>
<body data-current-page="${page.id}"><a class="skip-link" href="#${page.id}">跳到正文</a>
${rewrite(navigation, page.id)}<main>${rewrite(content, page.id)}</main></div></body></html>\n`);
  }
  outputs.set('assets/search-index.js', `window.WIKI_INDEX = ${JSON.stringify(index).replace(/</g, '\\u003c')};\n`);
  async function assets(directory) {
    for (const entry of await fs.readdir(directory, {withFileTypes:true})) {
      const file = path.join(directory,entry.name);
      if (entry.isDirectory()) await assets(file);
      else if (entry.name !== 'search-index.js') outputs.set(path.relative(folder,file).replaceAll('\\','/'),await fs.readFile(file));
    }
  }
  await assets(path.join(folder,'assets'));
  outputs.set('raid-server-kit.zip', kit);
  outputs.set('raid-items.xlsx',await fs.readFile(path.join(root,"outputs/raid-01a29db9-ef8f-7070-911c-72b1c39d1c52/搜打撤物品设计表.xlsx")));
  outputs.set('commands.xlsx',await fs.readFile(path.join(root,'documentation/commands.xlsx')));
  // Older cached scripts expect a preloaded index. Change the URL with the runtime.
  const revision = crypto.createHash('sha256').update(outputs.get('assets/site.js')).digest('hex').slice(0,12);
  const shared = runtime.replace('site.js', 'site.js?v='+revision);
  // Validate every local link, cross-page fragment and asset before publishing.
  for (const [file, html] of outputs) {
    if (!file.endsWith('.html')) continue;
    if ((html.match(/<h1\b/g) ?? []).length !== 1) throw new Error(`${file}: expected one H1`);
    for (const match of html.matchAll(/(?:href|src)="([^"]+)"/g)) {
      const href = match[1];
      if (/^(https?:|mailto:)/.test(href)) continue;
      const [target, fragment] = href.split('#');
      const resolved = target || file;
      if (!outputs.has(resolved)) throw new Error(`${file}: missing local target ${href}`);
      if (fragment && !outputs.get(resolved).includes(`id="${fragment}"`)) throw new Error(`${file}: missing fragment ${href}`);
    }
    // Inline only after validating the original relative links and sources.
    outputs.set(file, file === 'index.html' ? landingDocument(html, outputs) : html.replace(runtime, shared));
  }
  const hashes = {};
  for (const [file, text] of outputs) {
    if (!file.startsWith('assets/') || file === 'assets/search-index.js') await fs.writeFile(path.join(folder, file), text);
    hashes[file] = crypto.createHash('sha256').update(await fs.readFile(path.join(folder, file))).digest('hex');
  }
  console.log(`WIKI_SITE_PASS: ${wiki.pages.length} pages, local links and assets verified`);
  return hashes;
}
