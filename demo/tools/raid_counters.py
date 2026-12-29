"""Render the actual sampled attack and escape masks from exportRaidCounterplay."""

import argparse
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
NOTES = {
    "DEPOT": ("分拣中心", "引车撞墩", "沿黑黄车道引它冲向防撞墩。", "横移两格，等车撞停再近战。"),
    "FROST": ("霜港冷库", "踩回冰面", "把冰留在船长够不到的地方。", "沿干道退远，等它追过冰面。"),
    "FORGE": ("熔芯铸造厂", "拆掉连击", "绕背避开火扇。打断能清炉温。", "先开两泵就能切断连续施法。"),
    "GROVE": ("雨冠遗庭", "回身踩芽", "先离开缠根的圆斑。", "施法后回到原位，潜行压芽。"),
    "DUNE": ("余晖王陵", "穿进内圈", "贴近避开日蚀，开面时抢攻。", "举盾时改近战，或绕到背后射击。"),
    "REEF": ("镜潮环宫", "借潮入环", "走进内圈躲两招，或潜行借潮。", "第二圈到来前贴身或退到七格外。"),
    "BLOOM": ("绯灯古镇", "绕墙断灯", "利用折角屏风挡住自己的身形。", "保持半秒，追缉中断时再探头。"),
    "ARCHIVE": ("星轨书库", "对轴引印", "让旧位置与司辰在同一条直线上。", "移入斜角，让后续十字落空并反噬。"),
}
DIR = {"N": (0, -1), "S": (0, 1), "W": (-1, 0), "E": (1, 0)}
COLORS = {"#": "#344a59", "x": "#80919b", "o": "#96734d", "1": "#f5bd91",
          "2": "#bbbae2", "3": "#ca7b94", "0": "#eef3f1"}


def panel(lines, index):
    key, x, z, route, windup = lines[0].split()
    title, action, one, two = NOTES[key]
    assert len(lines) == 39 and all(len(row) == 19 for row in lines[1:])
    sec = int(windup) / 20
    parts = [
        f'<g transform="translate({32 + (index % 4) * 398} {126 + (index // 4) * 505})">',
        '<rect width="383" height="490" rx="10" fill="white"/>',
        f'<text x="22" y="37" font-size="22" font-weight="bold">{title} · {action}</text>',
        f'<text x="360" y="36" text-anchor="end" fill="#526660">{sec:g} 秒</text>',
        f'<text x="22" y="439">{one}</text>',
        f'<text x="22" y="467">{two}</text>',
        '<g transform="translate(20 58)">',
    ]
    paths = {c: [] for c in COLORS}
    for j, (grid, danger) in enumerate(zip(lines[1:20], lines[20:], strict=True)):
        row = "".join(g if g in "#xo" else d for g, d in zip(grid, danger, strict=True))
        for match in re.finditer(r"(.)\1*", row):
            paths[match[0][0]].append(f"M{match.start()*18} {j*18+9}h{len(match[0])*18}")
    for tone, path in paths.items():
        if path:
            parts.append(f'<path fill="none" stroke="{COLORS[tone]}" stroke-width="18" d="{"".join(path)}"/>')
    parts.append('<rect width="342" height="342" fill="url(#grid)"/>')
    parts.append('<path d="M171 160l11 11-11 11-11-11Z" fill="#1f2430" stroke="#fff" stroke-width="2"/>')
    x0, y0 = 171 + int(x)*18, 171 + int(z)*18
    px, py = x0, y0
    cells = [f"M{px} {py}"]
    for move in route:
        dx, dz = DIR[move]
        px += dx * 18
        py += dz * 18
        cells.append(f"L{px} {py}")
    for width, color in [(10, "white"), (6, "#026e5a")]:
        parts.append(f'<path d="{"".join(cells)}" stroke="{color}" stroke-width="{width}" fill="none" stroke-linejoin="round"/>')
    parts.append(f'<circle cx="{x0}" cy="{y0}" r="7" stroke="#026e5a" stroke-width="4" fill="white"/>')
    parts.append(f'<circle cx="{px}" cy="{py}" r="8" stroke="white" stroke-width="2" fill="#026e5a"/>')
    parts.append('</g></g>')
    return "\n".join(parts)


def draw(lines):
    assert len(lines) == len(NOTES) * 39
    parts = [
        '<svg xmlns="http://www.w3.org/2000/svg" width="1640" height="1172" viewBox="0 0 1640 1172">',
        '<title>首领战的八条应对路线</title>',
        '<defs><pattern id="grid" width="18" height="18" patternUnits="userSpaceOnUse">',
        '<path d="M0 18V0H18" stroke="#fff" stroke-width="1.5" opacity=".66" fill="none"/>',
        '</pattern></defs>',
        '<rect width="1640" height="1172" fill="#e4eeeb"/>',
        '<g font-family="Microsoft YaHei, Noto Sans CJK SC, sans-serif" font-size="17" fill="#153b38">',
        '<text x="34" y="50" font-size="31" font-weight="bold">首领出招后，脚下怎么走？</text>',
        '<text x="1606" y="49" text-anchor="end">种子 0  ·  北向上  ·  每格一方块  ·  从空心圆走到实心圆  ·  右上角为蓄力时间</text>',
    ]
    for i, (color, title) in enumerate([
        ("#1f2430","◆ 首领"), ("#026e5a","步行路线"), (COLORS["1"],"首招范围"),
        (COLORS["2"],"后续范围"), (COLORS["3"],"两招重叠"), (COLORS["#"],"墙与高障碍"),
        (COLORS["x"],"排除的地格"), (COLORS["o"],"交互位置"),
    ]):
        x = 35 + i * 198
        parts.append(f'<rect x="{x}" y="82" width="18" height="18" rx="3" fill="{color}"/>')
        parts.append(f'<text x="{x+28}" y="97">{title}</text>')
    for i in range(len(NOTES)):
        parts.append(panel(lines[39*i:39*(i+1)], i))
    parts.append('<text x="34" y="1151">地面投影取自服务器判定，按视线扣除遮挡。示例起点固定，实际战斗会随引怪位置改变。熔芯示例为首轮喷焰，分拣示例从距监工 4.1 格处开始。</text>')
    parts.append('</g></svg>\n')
    return "\n".join(parts)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=ROOT/"code/build/reports/raid/arenas.txt")
    parser.add_argument("--out", type=Path, default=ROOT/"code/build/reports/raid/arenas.svg")
    args = parser.parse_args()
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(draw(args.source.read_text(encoding="utf8").splitlines()), encoding="utf8", newline="\n")
