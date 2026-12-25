"""Index 26.3 inventory sprites for the dedicated server. Only texture IDs are exported."""
import argparse
import json
from pathlib import Path
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / 'code/src/main/resources'
VERSION = next(s.split('=')[1] for s in (ROOT / 'code/gradle.properties').read_text().splitlines()
               if s.startswith('minecraft_version='))
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--jar', type=Path, default=ROOT / '.gradle-home/caches/fabric-loom' / VERSION / 'minecraft-client.jar')
args = parser.parse_args()


def resource(identifier, kind, extension='.json'):
    namespace, key = identifier.split(':') if ':' in identifier else ('minecraft', identifier)
    return f'assets/{namespace}/{kind}/{key}{extension}'


def read_asset(name):
    return json.loads(game.read(name) if name.startswith('assets/minecraft/') else (RES / name).read_bytes())


def inventory_model(data):
    # The idle GUI branch is also used for cast rods, loaded crossbows and 3D hats.
    while True:
        kind = data['type'].split(':')[-1]
        if kind == 'model':
            return data['model']
        if kind == 'select' and data['property'].endswith('display_context'):
            for option in data['cases']:
                contexts = option['when']
                if contexts == 'gui' or isinstance(contexts, list) and 'gui' in contexts:
                    return inventory_model(option['model'])
        if kind == 'condition':
            data = data['on_false']
        elif 'fallback' in data:
            data = data['fallback']
        else:
            return None


def sprite(item):
    key = inventory_model(read_asset(resource(item, 'items'))['model'])
    layers = {}
    while key:
        name = resource(key, 'models')
        if name.startswith('assets/minecraft/') and name not in files:
            break
        model = read_asset(name)
        layers = {**model.get('textures', {}), **layers}
        key = model.get('parent')
    for face in ['layer0', 'front', 'all', 'side', 'top', 'particle', 'texture']:
        value = layers.get(face)
        for _ in range(8):
            if isinstance(value, dict):
                value = value.get('sprite')
            if not isinstance(value, str) or not value.startswith('#'):
                break
            value = layers.get(value[1:])
        if not isinstance(value, str) or value.startswith('#'):
            continue
        path = resource(value, 'textures', '.png')
        if '/textures/item/' not in path and '/textures/block/' not in path:
            continue
        if path in files or (RES / path).is_file():
            return value if ':' in value else 'minecraft:' + value
    return None


with ZipFile(args.jar) as game:
    files = set(game.namelist())
    index = {}
    for file in sorted(files):
        if not file.startswith('assets/minecraft/items/') or not file.endswith('.json'):
            continue
        name = file.split('/')[-1][:-5]
        item = 'minecraft:' + name
        texture = 'minecraft:item/' + name
        if resource(texture, 'textures', '.png') not in files:
            texture = sprite(item)
        if texture:
            index[item] = texture
    for item, image in {'clock': 'clock_00', 'compass': 'compass_00', 'recovery_compass': 'recovery_compass_00'}.items():
        if 'assets/minecraft/textures/item/' + image + '.png' in files:
            index['minecraft:' + item] = 'minecraft:item/' + image
    for entry in json.loads((RES / 'contribution/cosmetics.json').read_text('utf-8')):
        if entry['key'].startswith('skin/'):
            index[entry['key']] = sprite('contribution:wardrobe/' + entry['key'])
    for file in (RES / 'assets/contribution/items/fun').glob('*.json'):
        index['fun/' + file.stem] = sprite('contribution:fun/' + file.stem)
    missing = [k for k, v in index.items() if not v]
    if missing:
        raise ValueError('No inventory sprite: ' + ', '.join(missing))
    out = RES / 'contribution/dialog-sprites.json'
    out.write_text(json.dumps(index, indent=2, sort_keys=True) + '\n', encoding='utf-8', newline='\n')
    print(f'{VERSION}: {len(index)} inventory sprites, {sum(k.startswith("skin/") for k in index)} skins')
