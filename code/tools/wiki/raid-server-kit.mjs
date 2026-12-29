import assert from 'node:assert/strict';
import JSZip from 'jszip';

// Only package the public examples. Never walk an operator's config or world.
export async function serverKit(page, version, render, escape) {
  const files = new Map(), contents = [], articles = [];
  for (const section of page.sections) {
    assert(/^[a-z-]+$/.test(section.id));
    contents.push(`<a href="#${section.id}">${escape(section.title)}</a>`);
    const blocks = [];
    for (const block of section.blocks) {
      if (block.type === 'code') {
        const name = block.template;
        assert(/^(common|solo|cluster)\/(?:[a-z]+\/)*[A-Za-z.-]+\.example$/.test(name), name);
        assert(!name.includes('..') && !files.has(name));
        files.set(name, block.text.trimEnd() + '\n');
      }
      if (block.text?.includes('(file:raid-server-kit.zip)')) {
        blocks.push('<p>配置模板就在本文旁边。common 是世界标记，solo 用于独立试玩，cluster 用于群组服。模板需要自行填写，不包含服务端程序、模组、数据库或密钥。</p>');
      } else {
        blocks.push(render(block).replace(/href="#([a-z-]+)"/g,
          'href="https://jinrishishanqu.github.io/contribution-mod/$1.html"'));
      }
    }
    articles.push(`<section id="${section.id}"><h2>${escape(section.title)}</h2>${blocks.join('\n')}</section>`);
  }
  validate(files);
  const heading = escape(page.title);
  files.set('部署指南.html', `<!doctype html>
<html lang="zh-CN"><meta charset="utf-8"><title>${heading} · ${escape(version)}</title>
<style>
body{max-width:960px;margin:32px auto;padding:0 24px;font:16px/1.8 system-ui,"Microsoft YaHei",sans-serif;color:#183732;background:#fff}
h1,h2{line-height:1.4}h2{margin-top:36px;padding:12px 0;border-top:2px solid #c9ded6}nav{display:grid;grid-template-columns:repeat(2,1fr);gap:8px;padding:18px;background:#e8f5ee}
a{color:#08614f}code{background:#edf2f0;padding:2px 4px;overflow-wrap:anywhere}pre{white-space:pre-wrap;margin:0 0 18px;padding:14px;background:#edf2f0;border-left:4px solid #317d6b}
pre code{padding:0}table{border-collapse:collapse;width:100%}th,td{border:1px solid #c7dcd4;padding:8px;text-align:left;vertical-align:top}th{background:#e8f5ee}td:first-child{min-width:120px}
li+li{margin-top:8px}.template{font-weight:bold;color:#205948;margin-bottom:6px}section{scroll-margin-top:16px}
@media print{pre,tr,li{break-inside:avoid}h2,.template{break-after:avoid}}
</style>
<main><p>失落工程 · ${escape(version)}　/　Minecraft Java 26.3</p><h1>${heading}</h1><p>${escape(page.summary)}</p>
<nav>${contents.join('\n')}</nav>${articles.join('\n')}
<h2>安装与转发参考</h2><p><a href="https://fabricmc.net/use/server/">Fabric 服务端</a> · <a href="https://docs.papermc.io/velocity/player-information-forwarding/">Velocity 身份转发</a> · <a href="https://docs.papermc.io/velocity/security/">后端安全</a> · <a href="https://github.com/OKTW-Network/FabricProxy-Lite">FabricProxy-Lite</a></p>
</main></html>
`);
  const zip = new JSZip();
  for (const [name, text] of files) {
    zip.file(name, text, {createFolders:false, date:new Date('2000-01-01T00:00:00Z')});
  }
  return zip.generateAsync({type:'nodebuffer', compression:'DEFLATE'});
}

function validate(files) {
  assert.equal(files.size, 8);
  const settings = name => JSON.parse(files.get(name));
  assert.deepEqual(settings('common/world/contribution/gameplay.json.example'), {mode:'raid'});
  const nodes = ['survival','raid'].map(id => settings(`cluster/${id}/config/contribution/server.json.example`));
  for (const [i, node] of nodes.entries()) {
    assert.equal(node.serverId, ['survival','raid'][i]);
    assert.equal(node.mainServer, !i);
    assert.deepEqual(node.statisticsServers, ['survival']);
    assert.deepEqual(node.database, nodes[0].database);
    assert.equal(node.database.mode, 'mysql');
    assert(!('password' in node.database));
  }
  for (const [dir, port] of [['solo',25565], ['cluster/survival',25566], ['cluster/raid',25567]]) {
    const props = Object.fromEntries(files.get(dir+'/server.properties.example').trim().split('\n').map(l => l.split(/=(.*)/s)));
    assert.equal(props['server-ip'], '127.0.0.1');
    assert.equal(props['server-port'], String(port));
    assert.equal(props['online-mode'], String(dir === 'solo'));
    if (dir.endsWith('survival')) {
      assert(!Object.keys(props).some(key => /level|generat/.test(key)));
    } else {
      assert.equal(props['level-name'], 'world');
      assert.equal(props['level-type'], 'minecraft:flat');
      assert.equal(props['generate-structures'], 'false');
      assert.deepEqual(JSON.parse(props['generator-settings']), {
        biome:'minecraft:the_void', layers:[{block:'minecraft:air',height:1}], structure_overrides:[]
      });
    }
  }
  assert(files.get('cluster/both/config/FabricProxy-Lite.toml.example').includes('secret = "REPLACE_WITH_YOUR_FORWARDING_SECRET"'));
  const proxy = files.get('cluster/proxy/velocity.toml.example');
  for (const item of ['online-mode = true', 'player-info-forwarding-mode = "modern"',
    'survival = "127.0.0.1:25566"', 'raid = "127.0.0.1:25567"']) assert(proxy.includes(item), item);
}
