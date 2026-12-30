"""Check single item meshes and assembled rest poses. Face contacts with opposite normals are internal."""
import collections
import json
import math
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
ASSETS = ROOT / 'code/src/main/resources/assets/contribution'
MODELS = ASSETS / 'models/item'
SIDES = {'west': (0, -1), 'east': (0, 1), 'down': (1, -1),
         'up': (1, 1), 'north': (2, -1), 'south': (2, 1)}
EPS = 1e-6


def read(path):
    return json.loads(path.read_text(encoding='utf8'))


def dot(a, b):
    return sum(x * y for x, y in zip(a, b))


def faces(box, offset):
    start, end = box['from'], box['to']
    middle = [(l+h)/2 for l, h in zip(start, end)]
    half = [(h-l)/2 for l, h in zip(start, end)]
    axes = [[float(i==j) for j in range(3)] for i in range(3)]
    rotation = box.get('rotation', {})
    rad = math.radians(rotation.get('angle', 0))
    if rad:
        ca, sa = math.cos(rad), math.sin(rad)
        d = 'xyz'.index(rotation['axis'])
        u, v = (d+1)%3, (d+2)%3
        origin = rotation['origin']
        scale = 1/ca if rotation.get('rescale') else 1
        axes[u][u], axes[u][v] = ca, sa
        axes[v][u], axes[v][v] = -sa, ca
        a, b = middle[u]-origin[u], middle[v]-origin[v]
        middle[u] = origin[u] + scale*(a*ca-b*sa)
        middle[v] = origin[v] + scale*(a*sa+b*ca)
        half[u] *= scale
        half[v] *= scale
    for side in box['faces']:
        d, sign = SIDES[side]
        edges = [(axes[i], half[i]) for i in range(3) if i != d]
        if min(length for axis, length in edges) <= EPS:
            continue
        normal = tuple(sign*x for x in axes[d])
        center = tuple(middle[i]+normal[i]*half[d]+offset[i] for i in range(3))
        yield normal, center, edges


def overlap(a, b):
    # Two parallel rectangles overlap only when all four in-plane projections do.
    c1, e1 = a
    c2, e2 = b
    diff = tuple(x-y for x,y in zip(c1,c2))
    for axis, length in e1+e2:
        if abs(dot(diff, axis)) >= sum(abs(dot(axis,d))*n for d,n in e1+e2)-EPS:
            return False
    return True


def scan(meshes):
    planes = collections.defaultdict(list)
    collisions = 0
    for model, offset in meshes:
        for box in model:
            for normal, center, edges in faces(box, offset):
                plane = tuple(round(x, 6) for x in (*normal,dot(center,normal)))
                rect = (center, edges)
                collisions += sum(overlap(rect, previous) for previous in planes[plane])
                planes[plane].append(rect)
    return collisions


def joints(rig, meshes, step):
    for i, b in enumerate(rig['bones']):
        # Same local depth order as RaidMotion.panelOffset. ItemDisplay NONE reverses X,Z.
        z = step * ((i+1)//2) * (1 if i%2 else -1)
        yield meshes['raid/beast_'+rig['key']+'_'+str(i)], (-b['x']-z, b['y']+z, b['z']-z)


if __name__ == '__main__':
    meshes = {p.relative_to(MODELS).with_suffix('').as_posix(): elements
              for p in MODELS.rglob('*.json') if (elements := read(p).get('elements'))}
    rigs = read(ASSETS/'raid-rigs.json')
    conflicts = {k: n for k, m in meshes.items() if (n:=scan([(m,(0,0,0))]))}
    print('Static meshes', len(meshes), 'overlaps', conflicts)
    for step in [0, 1/16]:
        problems = {rig['key']: n for rig in rigs if (n:=scan(joints(rig,meshes,step)))}
        print('Rest poses',len(rigs),'step',step,'affected',len(problems),'face pairs',sum(problems.values()))
    if conflicts or problems:
        raise SystemExit('Inspect coincident outward faces')
