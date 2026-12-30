import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';

// The animation encoder can merge identical frames. Match the contact sheets to
// capture timestamps, not to the number of frames in the animated WebP.
function readFrames(root, films) {
  const input = path.join(root, 'documentation/source/site/raid-frames.json');
  const folder = path.join(root, 'docs/assets/images/raid/frames');
  const {width, height, across, clips} = JSON.parse(fs.readFileSync(input, 'utf8'));
  assert.deepEqual([width, height, across], [896, 462, 4]);
  const times = new Map(), expected = new Set();
  for (const {id, samples, sheets} of clips) {
    const film = films.get(id);
    assert(film && !times.has(id), id);
    assert.equal(samples.length, Number(film.frames), id);
    assert.equal(samples[0], 0);
    assert(samples.every((ms,i) => Number.isSafeInteger(ms) && (!i || ms > samples[i-1])), id);
    assert.equal(samples.at(-1), Number(film.duration_ms), id);
    const size = across * across;
    assert.equal(sheets.length, Math.ceil(samples.length / size));
    sheets.forEach((hash, i) => {
      const name = `${id}-steps-${i}.webp`;
      const bytes = fs.readFileSync(path.join(folder, name));
      assert.equal(createHash('sha256').update(bytes).digest('hex'), hash, name);
      const rows = Math.ceil(Math.min(size, samples.length - size*i) / across);
      assert.equal(bytes.toString('ascii', 8, 16), 'WEBPVP8 ', name);
      assert.equal(bytes.readUInt16LE(26), width * across, name);
      assert.equal(bytes.readUInt16LE(28), height * rows, name);
      expected.add(name);
    });
    times.set(id, samples);
  }
  assert.equal(times.size, films.size);
  assert.deepEqual(new Set(fs.readdirSync(folder)), expected);
  return {times, width, height, across};
}

// The catalog supplies the same names, skills and portrait positions as the bestiary.
// Every recording remains a normal, searchable wiki section without JavaScript.
export function raidFilm(root, {maps, combatants, portraits, films, camera}, esc) {
  const {times, width, height, across} = readFrames(root, films);
  const groups = [], picks = [], articles = [];
  for (const map of maps) {
    const bosses = combatants.filter(b => b.boss && b.map === map.name);
    groups.push(`<a href="#raid-film-${bosses[0].id}" data-map="${map.id}">${esc(map.name)}</a>`);
    for (const b of bosses) {
      const f = films.get(b.id), samples = times.get(b.id);
      const {x,y} = portraits.slots.get(b.id);
      const phase = f.phase === '2' ? '半血后' : '开场';
      const source = f.client === 'pack' ? '独立资源包和测试输入驱动' : '模组客户端';
      const trace = f.observed.split(' / ').map(t=>`<span>${esc(t)}</span>`).join('<i aria-hidden="true">→</i>');
      const portrait = `background-image:url('assets/images/atlas/raid-foes.png');background-size:${portraits.width*1.5}px ${portraits.height*1.5}px;background-position:-${x*1.5}px -${y*1.5}px`;
      picks.push(`<a href="#raid-film-${b.id}" data-map="${map.id}">
        <span class="film-face" style="${portrait}" aria-hidden="true"></span>
        <span>${esc(b.title)}<small>${phase} · ${camera[f.view]}</small></span></a>`);
      articles.push(`<section class="wiki-section" id="raid-film-${b.id}">
        <h2>${esc(b.title)}</h2>
        <div class="film-context">${esc(map.name)} · ${esc(b.pace)} · <a href="#raid-foes-${map.id}">同图敌人</a></div>
        <dl class="film-stats" id="raid-film-${b.id}-step">
          <div><dt>单人生命</dt><dd>${b.hp}</dd></div>
          <div><dt>打断伤害</dt><dd>${b.pressure}</dd></div>
          <div><dt>首段蓄力</dt><dd>${b.windup/20} 秒</dd></div>
        </dl>
        <p class="film-tip">${esc(b.mechanic)}</p>
        <h3>招式与躲法</h3>
        <p>${esc(b.first)}</p><p>${esc(b.second)}</p>
        <h3>多人出击</h3>
        <p>每多一人，生命增加 ${b.more} 点，打断多需 2 点伤害。只累计本段蓄力期间的伤害。</p>
        <h3>核心区西台</h3>
        <p>击败后开桶取走<strong>「${esc(b.reward)}」</strong>，全场仅一件。</p>
        <div class="film-take" data-samples="${samples.join(',')}" data-prefix="assets/images/raid/frames/${b.id}-steps-">
          <div class="film-timing"><span>${phase} · ${camera[f.view]} · ${samples.length} 帧 · ${(samples.at(-1)/1000).toFixed(2)} 秒</span>
          <a href="assets/images/raid/${b.id}.webp" target="_blank" rel="noopener">打开原动图 ↗</a></div>
          <div class="film-trace" aria-label="出招顺序">${trace}</div>
          <p>开始拍摄时首领还有 ${Number(f.start_hp)} / ${b.hp} 点生命。使用${source}，隐藏了血条和背包。</p>
        </div>
      </section>`);
    }
  }
  return `<div class="film">
    <nav class="film-maps" aria-label="按地图选择录像">${groups.join('')}</nav>
    <nav class="film-picks" aria-label="选择首领">${picks.join('')}</nav>
    <div class="film-deck">
      <div class="film-watch">
        <div class="film-view" data-across="${across}" style="aspect-ratio:${width}/${height}">
          <span role="status"></span>
        </div>
        <div class="film-controls">
          <button type="button" data-move="-1">← 上一位</button>
          <button type="button" data-toggle>逐帧查看</button>
          <button type="button" data-move="1">下一位 →</button>
          <span class="film-number"></span>
          <button type="button" data-enlarge aria-pressed="false">放大画面</button>
        </div>
        <div class="film-seek" hidden>
          <button type="button" data-step="-1">上一帧</button>
          <input type="range" id="raid-step" aria-label="查看实拍帧" min="0" step="1" value="0">
          <button type="button" data-step="1">下一帧</button>
          <output for="raid-step"></output>
        </div>
        <div class="film-meta"></div>
      </div>
      <div class="film-profiles" aria-live="polite">${articles.join('\n')}</div>
    </div>
    <p class="film-foot">实拍时指定了对手，测试角色有抗性。帧间隔不等，时间以截图请求为准。招式按客户端观察到的顺序排列，收招可能在片段结束后。<a href="#raid-records">查看地图与实测条件</a></p>
  </div>`;
}
