"""Make a self-contained silhouette review. Does not change any textures."""
import argparse
import base64
import csv
from functools import lru_cache
import json
import math
import os
from pathlib import Path
import re
import subprocess

import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
RES = ROOT / "code/src/main/resources"
ASSETS = RES / "assets/contribution"
ITEM = ASSETS / "textures/item"
MODELS = ASSETS / "models/item"
LANG = ASSETS / "lang/zh_cn.json"
GRID = 128
FAMILIES = {"sword": "剑", "axe": "斧", "pickaxe": "镐", "hoe": "锄", "shovel": "铲",
            "spear": "矛", "bow": "弓", "crossbow": "弩", "fishing_rod": "钓鱼竿",
            "mace": "重锤", "trident": "三叉戟", "chestplate": "胸甲", "boots": "靴子",
            "helmet": "头盔", "leggings": "护腿", "arrow": "箭"}


def read(path):
    return json.loads(path.read_text(encoding="utf8"))


def source_catalog():
    program = ("import {catalog} from './code/tools/raid/raid-catalog.mjs';"
               "console.log(JSON.stringify(catalog(process.cwd()).entries))")
    data = subprocess.check_output([os.getenv('CONTRIBUTION_DOC_NODE', 'node'),
                                    '--input-type=module', '-e', program], cwd=ROOT)
    return json.loads(data)


@lru_cache(None)
def layer(path):
    with Image.open(path) as img:
        a = np.asarray(img.convert("RGBA"))[:, :, 3]
    h, w = a.shape
    if not Path(str(path)+".mcmeta").is_file():
        return a[None, :, :]
    if h % w:
        raise ValueError(path)
    return a.reshape(-1, w, w)


def view(mask, gui, fitted=False):
    # Project a flat GUI quad using its inherited display transform; nearest texel.
    rx, ry, rz = gui.get("rotation", [0]*3)
    assert rx == 0 and ry % 180 == 0, gui
    c, s = math.cos(math.radians(rz)), math.sin(math.radians(rz))
    sx, sy, _ = gui.get("scale", [1]*3)
    tx, ty, _ = gui.get("translation", [0]*3)
    flip = -1 if ry % 360 else 1
    iy, ix = np.mgrid[:GRID, :GRID]
    x = ((ix+.5)/GRID-.5-tx/16)*flip
    y = (.5-(iy+.5)/GRID-ty/16)
    u = np.floor(((c*x+s*y)/sx+.5)*mask.shape[1]).astype(int)
    v = np.floor((.5-(-s*x+c*y)/sy)*mask.shape[0]).astype(int)
    good = (u >= 0) & (v >= 0) & (u < mask.shape[1]) & (v < mask.shape[0])
    grid = np.zeros((GRID, GRID), dtype=bool)
    grid[good] = mask[v[good], u[good]]
    if not grid.any():
        raise ValueError("Empty projected sprite")
    return grid


def fit(a):
    y, x = np.where(a)
    w, h = np.ptp(x)+1, np.ptp(y)+1
    step = max(w, h)/GRID
    ys = np.floor((np.arange(GRID)+.5-GRID/2)*step + h/2).astype(int)
    xs = np.floor((np.arange(GRID)+.5-GRID/2)*step + w/2).astype(int)
    cropped = a[y.min():y.max()+1, x.min():x.max()+1]
    return (cropped[ys.clip(0,h-1)[:,None],xs.clip(0,w-1)] &
            ((ys>=0)&(ys<h))[:,None] & ((xs>=0)&(xs<w)))


def iou(a, b):
    return round(float((a & b).sum()/(a | b).sum()), 3)


def reference(family):
    if family in ["sword","axe","pickaxe","hoe","shovel","spear","chestplate","boots","leggings","helmet"]:
        return "iron_"+family
    return "crossbow_standby" if family == "crossbow" else family


class Review:
    def __init__(self, vanilla):
        self.vanilla = vanilla
        self.images = {}
        self.items = []
        self.lang = read(LANG)
        self.sprites = read(RES / "contribution/dialog-sprites.json")

    def image(self, file):
        name = file.relative_to(ITEM).as_posix() if file.is_relative_to(ITEM) else 'vanilla/'+file.name
        if name not in self.images:
            self.images[name] = "data:image/png;base64," + base64.b64encode(file.read_bytes()).decode()
        return name

    def add(self, key, name, category, path, family, kind):
        name = self.lang.get("contribution."+key.replace('/','.')+".name", name)
        row = dict(key=key, name=name, group=category, kind=kind, scenes=[], risk=[], score=None)
        self.items.append(row)
        variants = [("", "物品栏", family)]
        if family in ("bow", "crossbow"):
            variants.extend((f"_pulling_{i}",f"拉弦 {i+1}", family) for i in range(3))
            if family == "crossbow":
                variants.extend([("_arrow","装箭",family),("_firework","装烟花",family)])
        if family == "fishing_rod":
            variants.append(("_cast","抛竿",family))
        if category == "盔甲套装":
            variants.extend(("_"+f,FAMILIES[f],f) for f in ('helmet','chestplate','leggings','boots'))
        if category == "鞘翅":
            variants.append(("_broken","损坏",None))
        for suffix, title, f in variants:
            sub = path+suffix
            model = ({"textures":{"layer0":"minecraft:item/iron_shovel"}} if sub == "iron_shovel"
                     else read(MODELS/(sub+".json")))
            gui = model.get("display",{}).get("gui")
            inherited = model
            while gui is None and inherited.get('parent','').startswith('contribution:item/'):
                inherited = read(MODELS/(inherited['parent'].split('item/')[1]+'.json'))
                gui = inherited.get("display",{}).get("gui")
            gui = gui or {}
            if "elements" in model:
                row["risk"].append("立体模型，显示原始展开图")
                f, gui = None, {}
            names = [v.split("item/")[1] for k,v in model['textures'].items()
                     if (k.startswith('layer') or k == "0") and v.startswith('contribution:item/')]
            paths = [ITEM/(n+'.png') for n in names] if sub != "iron_shovel" else [self.vanilla/"iron_shovel.png"]
            frames = [layer(p) for p in paths]
            count = max(len(a) for a in frames)
            scene = dict(title=title, images=[self.image(p) for p in paths], gui=gui, count=count)
            row['scenes'].append(scene)
            if f is None:
                continue
            base = reference(f) if not suffix or category=="盔甲套装" else f+suffix
            ref = self.vanilla / (base+'.png')
            target = view(layer(ref)[0]>0, {})
            normal = fit(target)
            scene.update(ref=self.image(ref), family=FAMILIES[f], metrics=[])
            for index in range(count):
                mask = np.logical_or.reduce([a[index % len(a)]>0 for a in frames])
                g = view(mask,gui)
                scene["metrics"].append([iou(g,target), iou(fit(g), normal),
                                         round(float(g.sum()/target.sum()), 2)])
        metrics = [(m,s['title'],i+1) for s in row['scenes'] for i,m in enumerate(s.get("metrics", []))]
        if metrics:
            m, title, frame = min(metrics, key=lambda item:sum(item[0][:2]))
            row.update(score=round((m[0]+m[1])*.5,3), worst=title, frame=frame)
            if m[0]<.50 and m[1]<.52:
                row["risk"].append("轮廓差异较大")
            elif m[0]<.46 and m[1]>=.52:
                row["risk"].append("留白或位置不同")
            if m[2]>1.85 or m[2]<.55:
                row["risk"].append("粗细差异较大")
            if m[0]<.32 and category not in ("盔甲套装",):
                row['risk'].append("检查朝向与握柄")

    def collect(self):
        for item in read(RES/"contribution/cosmetics.json"):
            key = item['key']
            if not key.startswith("skin/"):
                continue
            f = key.split("/")[1]
            self.add(key,item['name'],item["category"],self.sprites[key].split("item/")[1].removesuffix("_overlay"),
                     f if f in FAMILIES else None,"生电皮肤")
        for item in source_catalog():
            f = re.sub("^(?:copper|stone|diamond|iron|leather|golden|netherite|chainmail)_","",item['icon'])
            if f not in FAMILIES or (item['type'] not in ("巡检用品","防具","武器") and item['id']!="borer"):
                f = None
            self.add("raid/item/"+item['id'],item['name'],FAMILIES.get(f,item['type']),
                     "raid/"+item['id'], f,"搜打撤")
        fun = (ROOT/"code/src/main/java/cn/contribution/items/FunItems.java").read_text(encoding="utf8")
        for key, name in re.findall(r'new Entry\(\s*"([^"]+)",\s*"([^"]+)"',fun):
            self.add('fun/'+key,name,'趣味物品','atlas/fun/'+key,None,'趣味物品')
        if len({row["key"] for row in self.items}) != len(self.items):
            raise ValueError("Duplicate review key")

    def export(self, folder):
        folder.mkdir(exist_ok=True,parents=True)
        ids = HERE/'item-review-ids.json'
        codes = read(ids) if ids.exists() else {}
        for row in self.items:
            if row['key'] not in codes:
                codes[row['key']] = len(codes)+1
            row["id"] = "%03d"%codes[row['key']]
        assert len(set(codes.values()))==len(codes)
        if not ids.exists() or read(ids)!=codes:
            ids.write_text(json.dumps(codes, indent=2, ensure_ascii=False)+'\n',encoding="utf8",newline="\n")
        html = (HERE/'item-review.html').read_text(encoding='utf8')
        data = json.dumps([self.images,self.items], ensure_ascii=False, separators=(',',':')).replace('<',r'\u003c')
        (folder/'贴图评审.html').write_text(html.replace('/*DATA*/',data), encoding='utf8')
        with (folder/'逐帧指标.csv').open("w", encoding="utf-8-sig", newline='') as stream:
            w = csv.writer(stream)
            w.writerow(['编号','分类','名称','固定键','状态','帧序','对照','原位交并比','等比居中交并比','面积倍数','人工复核提示'])
            for row in self.items:
                for scene in row["scenes"]:
                    for i,values in enumerate(scene.get("metrics") or [["","",""]]):
                        w.writerow(["#"+row["id"],row["group"],row["name"],row['key'],scene['title'],i+1,
                                    scene.get("ref",""),*values,"、".join(row["risk"])])
        print("items",len(self.items),"comparable",sum(r["score"] is not None for r in self.items),
              "review",sum(bool(r["risk"])for r in self.items),"images",len(self.images))


if __name__ == "__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory",type=Path)
    parser.add_argument("--vanilla",type=Path,default=ROOT/"pack/assets/minecraft/textures/item")
    args=parser.parse_args()
    review=Review(args.vanilla)
    review.collect()
    review.export(args.directory)
