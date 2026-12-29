"""Draw a comparable plan from exportRaidWalks. No game assets or live world reads."""
import argparse
import base64
import json
import re
from html import escape
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
NOTES = {
    "DEPOT": "沿黄陶货轨串四库，两侧货垛可换线。",
    "FROST": "穿冰道过三站，也能从两边木岸绕行。",
    "FORGE": "检修管折返，上层跨墙，下层钻管。",
    "GROVE": "两群树屋连成高路，桥下仍能通行。",
    "DUNE": "沿陵廊走拱门，解锁后横穿侧墙。",
    "REEF": "八座潮庭相连，内环常开口可抄近路。",
    "BLOOM": "两条商街，走铺面或沿屋檐连续取货。",
    "ARCHIVE": "南北书廊，三对紫砖随种子改变去向。",
}


def walls(data):
    """Java BitSet uses the low bit first. Combine one run of cells into a single stroke."""
    bits = "".join(f"{byte:08b}"[::-1] for byte in base64.b64decode(data["walls"]))
    w, h = data["width"], data["height"]
    paths = []
    for y in range(h):
        for segment in re.finditer(r"1+", bits[y * w : (y + 1) * w]):
            paths.append(f"M{segment.start()-w//2} {y-h//2}h{segment.end()-segment.start()}")
    return '<path fill="none" stroke="#b6c7c5" d="' + "".join(paths) + '"/>'


def legend(x, color, name):
    return f'<circle cx="{x}" cy="86" r="6" fill="{color}"/><text x="{x+16}" y="92">{name}</text>'


def draw(scenes):
    parts = [
        '<svg xmlns="http://www.w3.org/2000/svg" width="1616" height="1076" viewBox="0 0 1616 1076">',
        '<title>八个行动区的地面障碍和聚落交通</title>',
        '<rect width="1616" height="1076" fill="#eef3ef"/>',
        '<g font-family="Microsoft YaHei, Noto Sans CJK SC, sans-serif" font-size="17" fill="#163e3a">',
        '<text x="34" y="49" font-weight="700" font-size="30">聚落之间，怎么走？</text>',
        f'<text text-anchor="end" x="1576" y="47">同一比例 · 北向上 · 种子 {scenes[0]["seed"]}</text>',
    ]
    for i, (color, name) in enumerate([
        ("#b6c7c5","地面阻挡"), ("#6a817b","独立聚落"), ("#00756c","相连聚落与街道"),
        ("#a65d0c","上层藏匣"), ("#8f4bc2","折页换馆"), ("#d34943","停机核心"),
        ("#18569b","常开出口"), ("#6c84ba","起点"),
    ]):
        parts.append(legend(44+i*195, color, name))
    for i, s in enumerate(scenes):
        parts.append(f'<g transform="translate({24+394*(i%4)} {116+468*(i//4)})">')
        parts.append('<rect fill="white" width="385" height="456" rx="10"/>')
        parts.append(f'<text x="17" y="33" font-size="22" font-weight="700">{escape(s["title"])}</text>')
        parts.append(f'<text x="367" y="32" text-anchor="end">{(s["width"]+1)//16} × {(s["height"]+1)//16} 区块</text>')
        parts.append(f'<text x="17" y="436" font-size="16">{escape(NOTES[s["key"]])}</text>')
        parts.extend(['<g transform="translate(192 228)">', walls(s)])
        linked = []
        for road in s["streets"] + s["folds"]:
            a,b = road["from"],road["to"]
            linked.extend([a,b])
            style = 'stroke="#8f4bc2" stroke-width="2.5" stroke-dasharray="5 4"' if road in s["folds"] else 'stroke="#00756c" stroke-width="3.5"'
            parts.append(f'<path {style} d="M{a["x"]} {a["z"]}L{b["x"]} {b["z"]}"/>')
        for stop in s["outposts"]:
            p = stop["at"]
            color = "#00756c" if p in linked else "#6a817b"
            parts.append(f'<circle cx="{p["x"]}" cy="{p["z"]}" r="5" stroke="white" fill="{color}"><title>{escape(stop["name"])}</title></circle>')
        for p in s["drops"]:
            parts.append(f'<path d="M{p["x"]} {p["z"]-5}l5 9h-10Z" fill="#6c84ba"/>')
        for p in s["upper"]:
            parts.append(f'<circle cx="{p["x"]}" cy="{p["z"]}" r="2.7" fill="#a65d0c" stroke="white"/>')
        for p in s["landmarks"]:
            if p["kind"] == "CORE":
                parts.append(f'<path d="M{p["x"]} {p["z"]-8}l8 8-8 8-8-8Z" fill="#d34943" stroke="white"/>')
            if p["kind"] == "EXIT" and p["value"] == 0:
                parts.append(f'<rect x="{p["x"]-6}" y="{p["z"]-6}" width="12" height="12" fill="#18569b" stroke="white"/>')
        parts.append('</g></g>')
    parts.append('</g></svg>\n')
    return "\n".join(parts)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=ROOT/"code/build/reports/raid/atlas.json")
    parser.add_argument("--out", type=Path, default=ROOT/"code/build/reports/raid/districts.svg")
    args = parser.parse_args()
    args.out.parent.mkdir(parents=True,exist_ok=True)
    args.out.write_text(draw(json.loads(args.source.read_text(encoding="utf8"))), encoding="utf8", newline="\n")
