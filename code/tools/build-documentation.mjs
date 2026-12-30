import fs from 'node:fs/promises';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { Workbook, SpreadsheetFile } from '@oai/artifact-tool';
import { gameContent } from './wiki/wiki-game-content.mjs';
import { appendRaidFields, appendRaidTables } from './raid/raid-catalog.mjs';
import { layout } from './wiki/wiki-layout.mjs';
import { loadAtlas, atlasRenderer } from './wiki/wiki-atlas.mjs';
import { raidFilm } from './wiki/raid-film.mjs';
import { serverKit } from './wiki/raid-server-kit.mjs';
import { writeSite, searchIndex } from './wiki/wiki-site.mjs';
import { loadMedia, mediaRenderer } from './wiki/wiki-media.mjs';
import { loadEditorial, verifyEditorial } from './wiki/wiki-editorial.mjs';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const output = path.join(root, 'documentation');
const exported = JSON.parse(await fs.readFile(path.join(root, 'code/build/documentation/commands.json'), 'utf8'));
const catalog = JSON.parse(await fs.readFile(path.join(output, 'source/catalog.json'), 'utf8'));
const wiki = JSON.parse(await fs.readFile(path.join(root, 'documentation/source/site/site.json'), 'utf8'));
wiki.pages = await Promise.all(wiki.pages.map(id => fs.readFile(path.join(root, `documentation/source/site/pages/${id}.json`), 'utf8').then(JSON.parse)));
const media = await loadMedia(root);
const editorial = await loadEditorial(root);
const art = mediaRenderer(media);
const game = await gameContent(root);
wiki.pages.push(...game.pages);
appendRaidTables(root, wiki.pages.find(page => page.id === 'raid-items'));
const recordings = appendRaidFields(root, wiki.pages.find(page => page.id === 'raid'), wiki.pages.find(page => page.id === 'raid-foes'), wiki.pages.find(page => page.id === 'raid-records'));
const overview = await loadAtlas(root, wiki, exported.commands);
editorial.facts.features = [
  ['使用入口', '`/contribution`'],
  ['功能分类', `${overview.groups} 组 · ${overview.entries} 项`],
  ['游戏实拍', `${overview.images} 张 · 最大化窗口`],
];
verifyEditorial(wiki, editorial);
if (new Set(wiki.pages.map(page => page.id)).size !== wiki.pages.length || wiki.pages.some(page => !/^[a-z0-9-]+$/.test(page.id))) {
  throw new Error('Wiki page IDs must be unique lowercase names without paths');
}

/* ------------------------------------------------------------------ *
 * Text helpers
 * ------------------------------------------------------------------ */

const escape = (value) =>
  String(value).replace(/[&<>"']/g, (character) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[character]);

const slug = (value) =>
  String(value)
    .trim()
    .toLowerCase()
    .replace(/[\s、，,。.：:·（）()【】\[\]「」/\\]+/g, '-')
    .replace(/-+/g, '-')
    .replace(/^-|-$/g, '') || 'section';

/**
 * Minimal, offline TeX reader covering the notation this wiki actually uses.
 * Each command's arity is explicit, so "\max\left(" is not read as "\max"
 * swallowing "(", and bare "_"/"^" always consume the next token as a script.
 */
const math = (tex) => {
  const SYMBOLS = {
    alpha: 'α', beta: 'β', gamma: 'γ', delta: 'δ', theta: 'θ', sigma: 'σ', mu: 'μ',
    pi: 'π', rho: 'ρ', lambda: 'λ', Delta: 'Δ', Sigma: 'Σ', Omega: 'Ω',
    times: '×', cdot: '·', pm: '±', le: '≤', ge: '≥', ne: '≠', approx: '≈', sim: '∼',
    to: '→', rightarrow: '→', infty: '∞', sum: '∑', lfloor: '⌊', rfloor: '⌋',
    lceil: '⌈', rceil: '⌉', lvert: '|', rvert: '|', left: '', right: '',
    quad: '\u2003', qquad: '\u2003\u2003', ',': '\u2009', ';': '\u2009', '!': '',
    min: 'min', max: 'max', log: 'log', exp: 'exp',
  };
  const STYLED = { operatorname: 'cs', mathcal: 'cs', mathrm: 'cs', text: 'mtx' };
  /** command -> number of braced/tight arguments it consumes */
  const ARITY = { frac: 2, sqrt: 1, text: 1, operatorname: 1, mathcal: 1, mathrm: 1, '^': 1, _: 1 };

  const groups = (input) => {
    const nodes = [];
    let index = 0;
    const braced = (from) => {
      if (input[from] !== '{') return null;
      let depth = 1;
      let end = from + 1;
      while (end < input.length && depth > 0) {
        if (input[end] === '{') depth++;
        else if (input[end] === '}') depth--;
        end++;
      }
      return { nodes: groups(input.slice(from + 1, end - 1)), end };
    };
    while (index < input.length) {
      const character = input[index];
      if (character === '{') {
        const group = braced(index);
        nodes.push(...(group ? group.nodes : []));
        index = group ? group.end : index + 1;
      } else if (character === '\\' || character === '_' || character === '^') {
        const name = character === '\\' ? /^\\([A-Za-z]+)/.exec(input.slice(index)) : null;
        const command = { command: name ? name[1] : character === '\\' ? input[index + 1] ?? '' : character };
        index += name ? name[0].length : character === '\\' ? 2 : 1;
        const arity = ARITY[command.command] ?? 0;
        const collected = [];
        while (collected.length < arity) {
          const group = braced(index) ?? (index < input.length && input[index] !== ' '
            ? { nodes: groups(input.slice(index, index + 1)), end: index + 1 }
            : null);
          if (!group) break;
          collected.push({ nodes: group.nodes });
          index = group.end;
        }
        if (arity === 1 && collected.length === 1) command.argument = { nodes: collected[0].nodes };
        if (arity === 2 && collected.length === 2) {
          command.argument = { nodes: collected[0].nodes };
          command.denominator = { nodes: collected[1].nodes };
        }
        nodes.push(command);
      } else {
        nodes.push({ char: character });
        index++;
      }
    }
    return nodes;
  };

  const plain = (list) =>
    (list ?? [])
      .map((item) => {
        if (!item) return '';
        if (item.char !== undefined) return item.char;
        if (item.command) {
          if (STYLED[item.command]) return plain(item.argument?.nodes);
          return SYMBOLS[item.command] ?? item.command;
        }
        return plain(item.nodes);
      })
      .join('');

  const emit = (nodes) => {
    if (!nodes) return '';
    let out = '';
    for (const node of nodes) {
      if (!node) continue;
      if (node.command) {
        const head = node.command;
        const argument = node.argument;
        if (head === '^' || head === '_') {
          const tag = head === '^' ? 'sup' : 'sub';
          out += `<${tag}>${argument ? emit(argument.nodes) : ''}</${tag}>`;
        } else if (head === 'frac') {
          out += `<span class="frac"><span class="num">${argument ? emit(argument.nodes) : ''}</span><span class="den">${node.denominator ? emit(node.denominator.nodes) : ''}</span></span>`;
        } else if (head === 'sqrt') {
          out += `<span class="sqrt">√<span class="radicand">${argument ? emit(argument.nodes) : ''}</span></span>`;
        } else if (STYLED[head]) {
          const content = argument ? (head === 'text' ? plain(argument.nodes) : emit(argument.nodes)) : '';
          out += `<span class="${STYLED[head]}">${content}</span>`;
        } else {
          out += SYMBOLS[head] ?? head;
        }
      } else if (node.char !== undefined) {
        out += node.char.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
      } else if (node.nodes) {
        out += emit(node.nodes);
      }
    }
    return out;
  };

  return `<span class="math">${emit(groups(String(tex).replace(/\s+/g, ' ').trim()))}</span>`;
};

const pageIds = new Set(wiki.pages.map((page) => page.id));
const pageTitles = new Map(wiki.pages.map((page) => [page.id, page.title]));
const pageById = new Map(wiki.pages.map((page) => [page.id, page]));

/** Inline markup: code spans, $math$, **bold**, [label](page:id) and [label](file:name). */
const inline = (value) => {
  const escaped = escape(value);
  const codeSpans = [];
  let text = escaped.replace(/`([^`]+)`/g, (_, code) => {
    codeSpans.push(`<code>${code}</code>`);
    return `\u0000${codeSpans.length - 1}\u0000`;
  });
  text = text.replace(/\$([^$]+)\$/g, (_, tex) => math(tex));
  text = text.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>');
  text = text.replace(/\[([^\]]+)\]\((page|file):([^)]+)\)/g, (match, label, kind, target) => {
    if (kind === 'page') {
      if (!pageIds.has(target)) throw new Error(`Wiki link points at unknown page: ${target}`);
      return `<a class="wikilink" href="#${target}">${label}</a>`;
    }
    const clip = /^assets\/images\/raid\/([a-z]+)\.webp$/.exec(target);
    if (clip) {
      const id = clip[1];
      const boss = recordings.combatants.find(c => c.boss && c.id === id);
      if (!boss) throw new Error('Unknown raid clip: ' + id);
      return `<a class="wikilink raid-clip" href="${target}">${label}</a> <a class="film-jump" href="#raid-film-${id}-step" aria-label="逐帧查看${escape(boss.title)}">逐帧</a>`;
    }
    if (!['commands.xlsx','raid-server-kit.zip','raid-items.xlsx'].includes(target) && !/^assets\/images\/dialogs\/[a-z0-9-]+\.png$/.test(target))
      throw new Error('Unexpected Wiki file link: ' + target);
    return `<a class="wikilink" href="${target}">${label}</a>`;
  });
  return text.replace(/\u0000(\d+)\u0000/g, (_, index) => codeSpans[Number(index)]);
};

const ATTENTION = {
  info: { icon: 'ℹ', label: '说明' },
  note: { icon: '✎', label: '注意' },
  tip: { icon: '☀', label: '技巧' },
  warn: { icon: '⚠', label: '警告' },
  danger: { icon: '✖', label: '危险' },
};

const atlas = atlasRenderer({art, inline, escape});
const renderBlock = (block) => {
  switch (block.type) {
    case 'subsection': return `<section class="entry-section"><h3>${inline(block.title)}</h3>${block.blocks.map(renderBlock).join('\n')}</section>`;
    case 'details':
      return `<details class="source-details"${block.anchor ? ` id="${escape(block.anchor)}"` : ''}><summary>${inline(block.title)}</summary>${block.blocks.map(renderBlock).join('\n')}</details>`;
    case 'gallery': return art.gallery(block);
    case 'flow': return art.flow(block);
    case 'atlasMap': return atlas.map(block);
    case 'routes': return atlas.routes(block);
    case 'modules': return atlas.modules(block);
    case 'captures': return atlas.captures(block);
    case 'raidFilm': return raidFilm(root, recordings, escape);
    case 'raidMap': {
      if (!['36-districts.svg','39-arenas.svg'].includes(block.file)) throw new Error('Unexpected raid map');
      const src = 'assets/images/raid/' + block.file;
      return `<figure class="raid-map"><a href="${src}"><img loading="lazy" src="${src}" alt="${escape(block.label)}"></a><figcaption>${escape(block.label)} · 点击查看大图</figcaption></figure>`;
    }
    case 'illustration': return `<figure class="entry-illustration">${art.image(block.key, block.label)}<figcaption>${inline(block.text)}</figcaption></figure>`;
    case 'recipe': return art.recipe(block);
    case 'p':
      return `<p>${inline(block.text)}</p>`;
    case 'code':
      return (block.template ? `<p class="template"><code>${escape(block.template)}</code></p>` : '') + `<pre class="code"${block.language ? ` data-language="${escape(block.language)}"` : ''}><code>${escape(block.text)}</code></pre>`;
    case 'formula':
      return `<div class="formula">${math(block.text)}</div>`;
    case 'figure':
      return `<pre class="figure">${escape(block.text)}</pre>`;
    case 'list':
      return `<${block.ordered ? 'ol' : 'ul'}>${block.items.map((item) => `<li>${inline(item)}</li>`).join('')}</${block.ordered ? 'ol' : 'ul'}>`;
    case 'table': {
      const head = block.columns.map((column) => `<th scope="col">${inline(column)}</th>`).join('');
      const body = block.rows.map((row, i) => {
        const cellHtml = row.map((cell, j) => {
          if (!block.sheet || j !== 0) return `<td>${inline(cell)}</td>`;
          const {kind, unit, width, height} = block.sheet, {x, y} = block.icons[i];
          // Keep titles and names intact when a narrow desktop column needs two lines.
          const label = kind === 'foes'
            ? cell.split(' · ').map((term, n, words) => `<span class="raid-word">${inline(term)}${n + 1 < words.length ? ' ·' : ''}</span>`).join(' ')
            : inline(cell);
          const subtitle = block.subtitles ? `<small>${inline(block.subtitles[i])}</small>` : '';
          return `<td class="raid-name"><div class="raid-label ${kind}">
            <span class="raid-tile" style="width:${unit*2}px;height:${unit*2}px">
              <img loading="lazy" decoding="async" width="${width*2}" height="${height*2}" style="left:-${x*2}px;top:-${y*2}px"
                src="assets/images/atlas/raid-${kind}.png" alt="${escape(cell)}">
            </span><span>${label}${subtitle}</span></div></td>`;
        });
        return `<tr>${cellHtml.join('')}</tr>`;
      }).join('\n');
      return `<div class="table-wrap"><table class="wikitable">\n<thead><tr>${head}</tr></thead>\n<tbody>\n${body}\n</tbody>\n</table></div>`;
    }
    case 'callout': {
      const attention = ATTENTION[block.style] ?? ATTENTION.info;
      const title = block.title ? `<span class="msgbox-title">${inline(block.title)}</span>` : '';
      return `<div class="msgbox msgbox-${block.style}"><span class="msgbox-icon" aria-hidden="true">${attention.icon}</span><div class="msgbox-body">${title}<span class="msgbox-text">${inline(block.text)}</span></div></div>`;
    }
    case 'cards': {
      const items = block.items
        .map((item) => {
          const heading = item.page ? `<a class="wikilink" href="#${item.page}">${inline(item.title)}</a>` : inline(item.title);
          return `<div class="card${item.image ? ' illustrated-card' : ''}">${item.image ? art.image(item.image,item.title) : ''}<div class="card-body"><div class="card-title">${heading}</div><p>${inline(item.text)}</p></div></div>`;
        })
        .join('\n');
      return `<div class="cards" data-columns="${block.columns ?? 3}">\n${items}\n</div>`;
    }
    default:
      throw new Error(`Unknown wiki block type: ${block.type}`);
  }
};

/* ------------------------------------------------------------------ *
 * Command reference data
 * ------------------------------------------------------------------ */

const syntaxSet = new Set(exported.commands.map(route=>route.syntax));
for (const syntax of [...Object.keys(catalog.overrides), ...Object.keys(catalog.examples)]) {
  if (!syntaxSet.has(syntax)) throw new Error(`Stale command documentation: ${syntax}`);
}
// Resolve the longest documented prefix so management commands can share one
// definition with old scripts without changing the actual exported route count.
const matches = (syntax, prefix) => syntax === prefix || syntax.startsWith(prefix + ' ');
const families = Object.keys(catalog.groups).sort((a,b) => b.length - a.length);
const aliases = Object.entries(catalog.compatibility);
for (const prefix of [...families, ...Object.keys(catalog.compatibility), ...catalog.generated, ...catalog.legacy]) {
  if (!exported.commands.some(({syntax}) => matches(syntax, prefix))) throw new Error('Stale command prefix: ' + prefix);
}
const roles = ['玩家常用', '管理操作', '兼容写法', '界面与回执'];
const rows = exported.commands.map(({syntax, argumentTypes}) => {
  const alias = aliases.find(([from]) => matches(syntax, from));
  const canonical = alias ? alias[1] + syntax.slice(alias[0].length) : syntax;
  if (!syntaxSet.has(canonical)) throw new Error('Missing replacement for ' + syntax);
  const family = families.find(prefix => matches(canonical, prefix));
  if (!family) throw new Error('Missing command documentation: ' + syntax);
  const [category, ...defaults] = catalog.groups[family];
  const [purpose, permission, sample, notes] = catalog.overrides[canonical] ?? defaults;
  const example = catalog.examples[canonical] ?? sample;
  const role = alias || catalog.legacy.some(prefix => matches(syntax, prefix)) ? 2
    : catalog.generated.some(prefix => matches(syntax, prefix)) ? 3
    : permission.startsWith('玩家') ? 0 : 1;
  const preferred = alias?.[1].split(' <')[0];
  return {category, syntax, role, purpose: roles[role] + ' · ' + purpose, permission,
    example:alias ? example.replace(preferred, alias[0].split(' <')[0]) : example,
    notes:alias ? '推荐使用 ' + preferred + '。' + notes : notes, arguments:argumentTypes};
});

const familyOrder = [];
for (const row of rows) if (!familyOrder.includes(row.category)) familyOrder.push(row.category);
const familyIndex = new Map(familyOrder.map((name, index) => [name, index]));
rows.sort((a, b) => familyIndex.get(a.category) - familyIndex.get(b.category) || a.role - b.role || a.syntax.localeCompare(b.syntax));

/**
 * One command rendered as a definition block rather than a seven-column row.
 * A wide table forces a horizontal scrollbar on every page; this reads better
 * and stays inside the content column at any width.
 */
const commandEntry = (row, global) => {
  const exampleLabel = row.example.includes('<') ? '模板' : '示例';
  const facts = [
    ['功能', inline(row.purpose)],
    ['权限', inline(row.permission)],
    [exampleLabel, `<code class="example">${escape(row.example)}</code>`],
    ['使用说明', inline(row.notes)],
  ];
  const id = global ? ` id="cmd-${slug(row.syntax.replace(/[<>]/g,''))}"` : '';
  return `<article class="cmd"${id} data-role="${row.role}" data-search="${escape([row.category, row.syntax, row.purpose, row.permission, row.example, row.notes, row.arguments].join(' ').toLowerCase())}">
<h3 class="cmd-head"><code class="cmd-syntax">${escape(row.syntax)}</code></h3>
<dl class="cmd-facts">
${facts.map(([label,value])=>`<dt>${label}</dt><dd>${value}</dd>`).join('\n')}
</dl>
${row.arguments ? `<details class="source-details"><summary>原版参数类型</summary><code>${escape(row.arguments)}</code></details>` : ''}
</article>`;
};

const commandList = (members, global) =>
  `<div class="cmd-list">\n${members.map(row => commandEntry(row, global)).join('\n')}\n</div>`;

const commandTable = () => {
  const options = roles.map((label,index) => `<option value="${index}">${label}</option>`).join('');
  const toolbar = `<div class="toolbar"><label for="search">筛选命令</label><select id="command-role" aria-label="命令用途"><option value="">全部命令</option>${options}</select><input id="search" placeholder="输入命令、用途或权限，如 持仓" type="search" autocomplete="off"><span id="count" aria-live="polite"></span></div>`;
  const categories = familyOrder.map(category => {
    const members = rows.filter(row=>row.category===category);
    return `<h3 class="cmd-group">${escape(category)}<span class="cmd-group-count">${members.length} 条</span></h3>\n${commandList(members, true)}`;
  });
  const shortcuts = Object.keys(editorial.commandCategories).map(id => `<a href="#${id}">${escape(pageTitles.get(id))}</a>`);
  return `<nav class="families" aria-label="分组命令">${shortcuts.join('')}</nav>${toolbar}\n${categories.join('\n')}`;
};

const rowsForModule = pageId => {
  const categories = [editorial.commandCategories[pageId]].flat();
  for (const category of categories) {
    if (!familyOrder.includes(category)) throw new Error(`Missing command category for ${pageId}: ${category}`);
  }
  return rows.filter(row=>categories.includes(row.category));
};

const moduleTable = (pageId) => {
  const members = rowsForModule(pageId);
  if (members.length === 0) return '';
  return `<section class="wiki-section" id="${pageId}-命令路径"><h2>命令一览</h2>\n<p>共 ${members.length} 种写法。模板中的尖括号和参数名要一起替换。</p>\n${commandList(members, false)}\n</section>`;
};

const moduleCards = () =>
  renderBlock({
    type: 'cards',
    columns: 3,
    items: wiki.pages
      .filter((page) => page.id.startsWith('commands-'))
      .map((page) => ({ page: page.id, title: page.title, text: page.summary ?? '' })),
  });

const commandPage = () => {
  const page = pageById.get('commands');
  const authored = page.sections.map(section =>
    `<section class="wiki-section" id="commands-${section.id ?? slug(section.title)}"><h2>${inline(section.title)}</h2>\n${section.blocks.map(renderBlock).join('\n')}</section>`);
  return [
    `<section class="wiki-section" id="commands-all"><h2>全部命令路径</h2>\n${commandTable()}</section>`,
    `<section class="wiki-section" id="commands-modules"><h2>按用途查阅</h2>\n${moduleCards()}</section>`,
    ...authored,
  ];
};

/* ------------------------------------------------------------------ *
 * Page rendering
 * ------------------------------------------------------------------ */

const escapeJson = (value) => JSON.stringify(value).replace(/</g, '\\u003c').replace(/>/g, '\\u003e').replace(/&/g, '\\u0026');

const sections = (page) => {
  const toc = [];
  const html = (page.sections ?? [])
    .map((section) => {
      const id = `${page.id}-${section.id ?? slug(section.title)}`;
      if (section.title) toc.push({ id, title: section.title });
      const blocks = section.blocks.map(renderBlock).join('\n');
      return `<section class="wiki-section"${section.title ? ` id="${id}"` : ''}>\n${section.title ? `<h2>${inline(section.title)}</h2>\n` : ''}${blocks}\n</section>`;
    })
    .join('\n');
  return { html, toc };
};

const articleFor = (page) => {
  if (page.id === 'commands') {
    const parts = commandPage();
    const authoredToc = (page.sections ?? []).map(section => ({ id: `commands-${section.id ?? slug(section.title)}`, title: section.title }));
    const toc = [
      { id: 'commands-all', title: '全部命令路径' },
      { id: 'commands-modules', title: '按用途查阅' },
      ...authoredToc,
    ];
    return { html: parts.join('\n'), toc };
  }
  if (page.id.startsWith('commands-')) {
    const { html, toc } = sections(page);
    const table = moduleTable(page.id);
    if (table) toc.push({ id: `${page.id}-命令路径`, title: '命令一览' });
    return { html: table ? `${html}\n${table}` : html, toc };
  }
  return sections(page);
};

const {navigation: navSidebar, renderedPages} = layout({
  wiki, version:exported.version, escape, inline, art, editorial, articleFor, commands:rows,
});
const stylesheet = await fs.readFile(path.join(root, 'docs/assets/wiki.css'), 'utf8');
const script = await fs.readFile(path.join(root, 'docs/assets/site.js'), 'utf8');
const html = `<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>${escape(wiki.brand.title)}</title><style>${stylesheet}</style></head>
<body data-current-page="home" data-bundle><a class="skip-link" href="#home">跳到正文</a>
${navSidebar()}<main>${[...renderedPages.values()].join('\n')}</main></div>
<script>window.WIKI_INDEX = ${escapeJson(searchIndex(wiki,renderedPages))};
${script}</script>
</body></html>
`;

await fs.mkdir(output, { recursive: true });

/**
 * Guard the generated document before it is written: balanced tags, resolvable
 * anchors, one heading per page and a strict offline guarantee. A failure here
 * must abort generation instead of shipping a broken or half-updated artifact.
 */
const validateHtml = (document) => {
  const problems = [];
  const markup = document.replace(/<script>[\s\S]*?<\/script>/g, '');
  const voidTags = new Set(['meta', 'link', 'br', 'hr', 'img', 'input', 'source', 'area', 'base', 'col', 'embed', 'param', 'track', 'wbr']);
  const rawText = new Set(['script', 'style', 'textarea', 'title']);
  const stack = [];
  let index = 0;
  while (index < document.length) {
    const open = document.indexOf('<', index);
    if (open === -1) break;
    if (document.startsWith('<!--', open)) {
      const end = document.indexOf('-->', open);
      index = end === -1 ? document.length : end + 3;
      continue;
    }
    const match = /^<(\/?)([a-zA-Z][a-zA-Z0-9]*)((?:"[^"]*"|'[^']*'|[^>"'])*?)(\/?)>/.exec(document.slice(open));
    if (!match) {
      index = open + 1;
      continue;
    }
    const [full, closing, rawName, , selfClosing] = match;
    const tag = rawName.toLowerCase();
    index = open + full.length;
    if (voidTags.has(tag) || selfClosing) continue;
    if (closing) {
      const top = stack.pop();
      if (top !== tag) problems.push(`tag mismatch at index ${open}: closed </${tag}> but <${top ?? 'nothing'}> was open`);
    } else {
      stack.push(tag);
      if (rawText.has(tag)) {
        const end = document.indexOf(`</${tag}`, index);
        if (end === -1) {
          problems.push(`unterminated <${tag}> at index ${open}`);
          index = document.length;
        } else {
          stack.pop();
          index = document.indexOf('>', end) + 1;
        }
      }
    }
  }
  if (stack.length !== 0) problems.push(`unclosed tags: ${stack.join(', ')}`);

  const ids = new Set([...markup.matchAll(/\sid="([^"]+)"/g)].map((match) => match[1]));
  const missing = [...new Set([...markup.matchAll(/href="#([^"]+)"/g)].map((match) => match[1]).filter((anchor) => !ids.has(anchor)))];
  if (missing.length > 0) problems.push(`links to missing anchors: ${missing.join(', ')}`);

  const pageIds = [...markup.matchAll(/<div class="wiki-page" id="([^"]+)"/g)].map((match) => match[1]);
  if (pageIds.length !== wiki.pages.length) problems.push(`rendered ${pageIds.length} pages, expected ${wiki.pages.length}`);
  for (const id of pageIds) {
    const start = markup.indexOf(`<div class="wiki-page" id="${id}"`);
    const next = markup.indexOf('<div class="wiki-page"', start + 1);
    const chunk = markup.slice(start, next === -1 ? markup.length : next);
    if (!/<h1[\s>]/.test(chunk)) problems.push(`page ${id} has no <h1>`);
    if (/<h2[^>]*>\s*<\/h2>/.test(chunk)) problems.push(`page ${id} has an empty heading`);
    if (chunk.length < 900) problems.push(`page ${id} looks empty (${chunk.length} characters)`);
  }

  for (const [, name, json] of document.matchAll(/var (PAGES|INDEX|NAV|BRAND) = (.*?);\n/g)) {
    try {
      JSON.parse(json.replace(/\\u003c/g, '<').replace(/\\u003e/g, '>').replace(/\\u0026/g, '&'));
    } catch (error) {
      problems.push(`${name} payload is not valid JSON: ${error.message}`);
    }
  }

  const external = [...markup.matchAll(/(?:src|href)="(?:https?:)?\/\//g)];
  if (external.length > 0) problems.push(`found ${external.length} external resource reference(s)`);
  if (problems.length > 0) throw new Error(`Generated wiki.html failed validation:\n- ${problems.join('\n- ')}`);
};

const compatibilityHtml = html.replaceAll('assets/images/', '../docs/assets/images/')
  .replaceAll('href="raid-server-kit.zip"', 'href="../docs/raid-server-kit.zip"')
  .replaceAll('href="raid-items.xlsx"', 'href="../docs/raid-items.xlsx"');
validateHtml(compatibilityHtml);
await fs.writeFile(path.join(output, 'wiki.html'), compatibilityHtml);

/* ------------------------------------------------------------------ *
 * XLSX
 * ------------------------------------------------------------------ */

const workbook = Workbook.create();
const sheet = workbook.worksheets.add('命令汇总');
sheet.showGridLines = false;
sheet.getRange('A2').values = [[`贡献值模组 ${exported.version} — 全部命令`]];
sheet.getRange('A3').values = [[`共 ${rows.length} 条可执行命令。请把尖括号和其中的参数名一起替换为实际值。`]];
const headers = ['模块', '完整用法', '功能', '权限', '示例', '参数与限制', '原版参数类型'];
const workbookText = value => String(value).replace(/`([^`]+)`/g, '$1');
const sheetRows = rows.map((row) => [row.category, row.syntax, row.purpose, row.permission, row.example, row.notes, row.arguments || '无参数'].map(workbookText));
sheet.getRange(`A5:G${rows.length + 5}`).values = [headers, ...sheetRows];
sheet.getRange(`A1:G${rows.length + 5}`).format.font = { name: 'Arial', size: 10 };
sheet.getRange('A2:G2').format.font = { name: 'Arial', size: 15, bold: true, color: '#153F55' };
sheet.getRange('A2:G2').format.rowHeight = 26;
sheet.getRange('A3:G3').format.rowHeight = 24;
sheet.getRange('A5:G5').format = { fill: '#153F55', font: { name: 'Arial', bold: true, color: '#FFFFFF' }, rowHeight: 25 };
sheet.getRange(`A6:G${rows.length + 5}`).format.wrapText = true;
sheet.getRange(`A6:G${rows.length + 5}`).format.verticalAlignment = 'top';
for (const [index, width] of [110, 420, 260, 220, 360, 430, 330].entries()) {
  const column = String.fromCharCode(65 + index);
  sheet.getRange(`${column}:${column}`).format.columnWidthPx = width;
}
for (let index = 0; index < rows.length; index++) {
  const longest = Math.max(Math.ceil(sheetRows[index][1].length / 55), Math.ceil(sheetRows[index][2].length / 19), Math.ceil(sheetRows[index][4].length / 38), Math.ceil(sheetRows[index][5].length / 31));
  sheet.getRange(`A${index + 6}:G${index + 6}`).format.rowHeight = Math.max(42, 16 * longest + 10);
}
sheet.tables.add(`A5:G${rows.length + 5}`, true, 'CommandReference');
sheet.freezePanes.freezeRows(5);
sheet.freezePanes.freezeColumns(2);
const guide = workbook.worksheets.add('使用指南');
guide.showGridLines = false;
guide.getRange('A2').values = [[`贡献值模组 ${exported.version} — 使用指南`]];
guide.getRange(`A5:B${catalog.guides.length + 5}`).values = [['主题', '说明'], ...catalog.guides.map(row => row.map(workbookText))];
guide.getRange('A:A').format.columnWidthPx = 190;
guide.getRange('B:B').format.columnWidthPx = 870;
guide.getRange(`A1:B${catalog.guides.length + 5}`).format.font = { name: 'Arial', size: 10 };
guide.getRange('A2:B2').format.font = { name: 'Arial', size: 15, bold: true, color: '#153F55' };
guide.getRange('A5:B5').format = { fill: '#153F55', font: { bold: true, color: '#FFFFFF' }, rowHeight: 25 };
guide.getRange(`A6:B${catalog.guides.length + 5}`).format.wrapText = true;
guide.getRange(`A6:B${catalog.guides.length + 5}`).format.verticalAlignment = 'top';
guide.getRange(`A6:B${catalog.guides.length + 5}`).format.rowHeight = 76;
guide.freezePanes.freezeRows(5);
workbook.recalculate();
console.log((await workbook.inspect({ kind: 'table', range: '命令汇总!A5:D8', include: 'values,formulas' })).ndjson);
const errors = await workbook.inspect({ kind: 'match', searchTerm: '#REF!|#DIV/0!|#VALUE!|#NAME\\?|#NUM!', options: { useRegex: true, maxResults: 20 } });
console.log(errors.ndjson);
const previews = path.join(root, 'code/build/documentation/previews');
await fs.mkdir(previews, { recursive: true });
for (const [name, range] of [['命令汇总', 'A1:F10'], ['使用指南', 'A1:B9'], ['使用指南', 'A15:B15'], ['使用指南', 'A19:B19'], ['使用指南', 'A22:B22']]) {
  const png = await workbook.render({ sheetName: name, range, scale: 1, format: 'png' });
  await fs.writeFile(path.join(previews, `${range === 'A22:B22' ? '维基维护' : range === 'A19:B19' ? '武器皮肤' : range === 'A15:B15' ? '装备升级' : name}.png`), new Uint8Array(await png.arrayBuffer()));
}
const artifact = await SpreadsheetFile.exportXlsx(workbook);
await artifact.save(path.join(output, 'commands.xlsx'));
try { await fs.rename(path.join(output, 'commands.xlsx.inspect.ndjson'), path.join(previews, 'xlsx-inspect.ndjson')); }
catch (error) { if (error.code !== 'ENOENT') throw error; }
const hashes = {};
for (const file of ['wiki.html', 'commands.xlsx']) hashes[file] = crypto.createHash('sha256').update(await fs.readFile(path.join(output, file))).digest('hex');
const kit = await serverKit(pageById.get('raid-server'), exported.version, renderBlock, escape);
const websiteFiles = await writeSite(root, wiki, renderedPages, navSidebar(), exported.version, kit);
await fs.writeFile(path.join(output, 'manifest.json'), JSON.stringify({ version: exported.version, sourceDigest: exported.sourceDigest, commandCount: rows.length, files: hashes, websiteFiles }, null, 2) + '\n');
console.log(`DOCUMENTATION_GENERATED: ${rows.length} routes, ${wiki.pages.length} wiki pages, two sheets, HTML/XLSX and checksummed manifest`);
