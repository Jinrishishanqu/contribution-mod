"""Copy Minecraft and mod textures unmodified. Only composite icons without a flat sprite.
Run manually after changing assets: python code/tools/import-wiki-media.py --assets <extracted-assets-directory>
Normal documentation builds read the snapshot and do not depend on pack/.
"""
import argparse,hashlib,json,math,shutil
from pathlib import Path
import numpy as np
from PIL import Image,ImageEnhance

ROOT=Path(__file__).resolve().parents[2]
DEST=ROOT/'docs/assets/images'
CONTENT=ROOT/'documentation/source/site'
parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--assets',type=Path,required=True,help='Unpacked vanilla assets directory containing minecraft/')
args=parser.parse_args()
SOURCES={'minecraft':args.assets.resolve()/'minecraft','contribution':ROOT/'code/src/main/resources/assets/contribution'}
if not (SOURCES['minecraft']/'items/emerald.json').is_file():
 parser.error('Expected the extracted Java assets folder with minecraft/items/')
RES=ROOT/'code/src/main/resources/data/contribution'
DEST.mkdir(parents=True,exist_ok=True)
provenance={};icons={};models={};missing={};originals={}

def split(id):return id.split(':',1) if ':' in id else ('minecraft',id)
def source(id,kind,suffix):
 ns,key=split(id);return SOURCES[ns]/kind/(key+suffix)
def copied(file):
 file=file.resolve(); ns=next(ns for ns,base in SOURCES.items() if file.is_relative_to(base.resolve()))
 rel=file.relative_to(SOURCES[ns].resolve());out=DEST/'source'/ns/rel
 key=out.relative_to(ROOT/'docs').as_posix()
 originals[key]=(file,ns,rel,out)
 original='assets/minecraft/'+rel.as_posix() if ns=='minecraft' else file.relative_to(ROOT).as_posix()
 provenance[key]={'source':original,'sha256':hashlib.sha256(file.read_bytes()).hexdigest()}
 return out

def load(id):
 if id in models:return models[id]
 file=source(id,'models','.json');copied(file);data=json.loads(file.read_text(encoding='utf-8'))
 parent=data.get('parent');base={}
 if parent and parent not in ('minecraft:builtin/generated','builtin/generated','minecraft:builtin/entity','builtin/entity'):
  base=load(parent)
 merged={**base,**data,'textures':{**base.get('textures',{}),**data.get('textures',{})},'display':{**base.get('display',{}),**data.get('display',{})}}
 models[id]=merged;return merged

def texture_file(ref,textures):
 seen=set()
 while isinstance(ref,str) and ref.startswith('#'):
  if ref in seen:raise ValueError('Cyclic texture '+ref)
  seen.add(ref);ref=textures[ref[1:]]
 if isinstance(ref,dict):ref=ref['sprite']
 return source(ref,'textures','.png')

def texture(ref,textures):
 file=texture_file(ref,textures);copied(file)
 im=Image.open(file).convert('RGBA')
 # Animated textures show the first frame in the static article.
 meta=file.with_suffix('.png.mcmeta')
 if meta.exists():
  info=json.loads(meta.read_text(encoding='utf-8')).get('animation',{})
  w=info.get('width',im.width);h=info.get('height',w)
  im=im.crop((0,0,w,h));copied(meta)
 return im

def choose(node):
 t=node.get('type','').removeprefix('minecraft:')
 if t in ('model','special'):return node
 if t=='condition':return choose(node['on_false'])
 if t=='range_dispatch':return choose(node.get('fallback',node['entries'][0]['model']))
 if t=='composite':return choose(node['models'][0])
 if t=='select':
  if node.get('property')=='minecraft:display_context':
   for c in node.get('cases',[]):
    if 'gui' in (c['when'] if isinstance(c['when'],list) else [c['when']]):return choose(c['model'])
  return choose(node.get('fallback',node.get('cases',[{}])[0].get('model')))
 raise ValueError('Unsupported item selector '+str(node))

def rotation(axis,angle):
 a=math.radians(angle);c=math.cos(a);s=math.sin(a)
 if axis=='x':return np.array([[1,0,0],[0,c,-s],[0,s,c]])
 if axis=='y':return np.array([[c,0,s],[0,1,0],[-s,0,c]])
 return np.array([[c,-s,0],[s,c,0],[0,0,1]])

def geometry(data):
 textures=data.get('textures',{});polygons=[]
 gui=data.get('display',{}).get('gui',{})
 angles=gui.get('rotation',[30,225,0])
 matrix=rotation('z',angles[2])@rotation('x',angles[0])@rotation('y',angles[1])
 for elem in data.get('elements',[]):
  x,y,z=elem['from'];X,Y,Z=elem['to']
  # Vertices correspond to texture TL, TR, BR, BL on each face.
  faces={'south':[(x,Y,Z),(X,Y,Z),(X,y,Z),(x,y,Z)],'north':[(X,Y,z),(x,Y,z),(x,y,z),(X,y,z)],'east':[(X,Y,Z),(X,Y,z),(X,y,z),(X,y,Z)],'west':[(x,Y,z),(x,Y,Z),(x,y,Z),(x,y,z)],'up':[(x,Y,z),(X,Y,z),(X,Y,Z),(x,Y,Z)],'down':[(x,y,Z),(X,y,Z),(X,y,z),(x,y,z)]}
  defaults={'south':[x,16-Y,X,16-y],'north':[16-X,16-Y,16-x,16-y],'east':[16-Z,16-Y,16-z,16-y],'west':[z,16-Y,Z,16-y],'up':[x,z,X,Z],'down':[x,16-Z,X,16-z]}
  for face,attrs in elem.get('faces',{}).items():
   pts=np.array(faces[face],dtype=float)
   if 'rotation' in elem:
    r=elem['rotation'];origin=np.array(r.get('origin',[8,8,8]));axis=r['axis'];rot=rotation(axis,r['angle'])
    pts=(pts-origin)@rot.T
    if r.get('rescale'):
     scale=np.ones(3)/max(math.cos(math.radians(r['angle'])),.01);scale['xyz'.index(axis)]=1;pts*=scale
    pts+=origin
   pts=(pts-np.array([8,8,8]))@matrix.T
   normal=np.cross(pts[1]-pts[0],pts[3]-pts[0])
   if normal[2]>=-1e-6:continue
   im=texture(attrs['texture'],textures);uv=attrs.get('uv',defaults[face]);u,v,U,V=uv
   # Preserve flipped UVs and face rotation.
   crop=im.crop((round(min(u,U)*im.width/16),round(min(v,V)*im.height/16),round(max(u,U)*im.width/16),round(max(v,V)*im.height/16)))
   if crop.width==0 or crop.height==0:continue
   tints=data.get('tints',[])
   if 'tintindex' in attrs and attrs['tintindex']<len(tints):
    tint=tints[attrs['tintindex']]
    if tint.get('type')=='minecraft:grass':
     heat=tint['temperature'];rain=heat*tint['downfall']
     rgb=texture('minecraft:colormap/grass',{}).getpixel((int((1-heat)*255),int((1-rain)*255)))[:3]
     tinted=np.array(crop);tinted[:,:,:3]=(tinted[:,:,:3].astype(float)*rgb/255).astype('uint8')
     crop=Image.fromarray(tinted)
   if u>U:crop=crop.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
   if v>V:crop=crop.transpose(Image.Transpose.FLIP_TOP_BOTTOM)
   if attrs.get('rotation'):crop=crop.rotate(-attrs['rotation'],expand=True)
   norm=normal/np.linalg.norm(normal);light=.66+.34*max(0,float(norm@np.array([-.28,-.74,-.58])))
   if elem.get('shade',True):crop=ImageEnhance.Brightness(crop).enhance(light)
   polygons.append((pts[:,2],pts[:,[0,1]]*np.array([1,-1]),crop))
 if not polygons:raise ValueError('Model has no visible faces')
 allpts=np.concatenate([p[1] for p in polygons]);low=allpts.min(axis=0);high=allpts.max(axis=0)
 scale=112/max(high-low);center=(low+high)/2
 canvas=Image.new('RGBA',(128,128))
 # Larger camera Z is closer. Resolve depth per pixel for intersecting boxes and sloped faces.
 yy,xx=np.mgrid[0:128,0:128]+.5
 depth=np.full((128,128),-np.inf)
 for z,pts,im in sorted(polygons,key=lambda p:p[0].mean()):
  pts=(pts-center)*scale+64
  a=(pts[1]-pts[0])/im.width;b=(pts[3]-pts[0])/im.height
  M=np.column_stack([a,b]);inv=np.linalg.inv(M);off=-inv@pts[0]
  coeff=(inv[0,0],inv[0,1],off[0],inv[1,0],inv[1,1],off[1])
  layer=im.transform((128,128),Image.Transform.AFFINE,coeff,Image.Resampling.NEAREST)
  dz=np.array([(z[1]-z[0])/im.width,(z[3]-z[0])/im.height])
  slope=dz@inv;plane=slope[0]*xx+slope[1]*yy+(dz@off+z[0])
  rgba=np.array(layer)
  visible=(rgba[:,:,3]>0)&(plane>=depth-1e-6)
  depth[visible]=plane[visible];rgba[~visible,3]=0
  canvas=Image.alpha_composite(canvas,Image.fromarray(rgba))
 return canvas

def special(node):
 # Java 26.3 entity boxes. Atlas coordinates are pixels, block-model UVs use 16 units.
 t=node['model']['type'].removeprefix('minecraft:')
 def box(ref,atlas,u,v,x,y,z,w,h,d):
  W,H=atlas
  uv={'north':(u+d,v+d,u+d+w,v+d+h),'south':(u+2*d+w,v+d,u+2*d+2*w,v+d+h),
      'east':(u,v+d,u+d,v+d+h),'west':(u+d+w,v+d,u+2*d+w,v+d+h),
      'up':(u+d,v,u+d+w,v+d)}
  return {'from':[x,y,z],'to':[x+w,y+h,z+d],'faces':{face:{'texture':ref,'uv':[16*p/(W if i%2==0 else H) for i,p in enumerate(rect)]} for face,rect in uv.items()}}
 if t=='chest':
  # ChestModel uses increasing Y from the floor. Flip its side UVs into screen order.
  def chest(u,v,x,y,z,w,h,d):
   elem=box('minecraft:entity/chest/normal',(64,64),u,v,x,y,z,w,h,d)
   for face,attrs in elem['faces'].items():
    if face=='up':
     attrs['uv']=[(u+d+w)/4,v/4,(u+d+2*w)/4,(v+d)/4]
     continue
    a,b,c,e=attrs['uv'];attrs['uv']=[a,e,c,b]
   return elem
  return geometry({'elements':[chest(0,19,1,0,1,14,10,14),chest(0,0,1,9,1,14,5,14),chest(0,0,7,7,0,2,4,1)]})
 if t=='shield':
  ref='minecraft:entity/shield/shield_base_nopattern'
  # The shield item flips Z before display, placing the handle behind its face.
  angles=load(node['base'])['display']['gui']['rotation'].copy();angles[1]+=180
  return geometry({'display':{'gui':{'rotation':angles}},'elements':[
   box(ref,(64,64),0,0,2,-3,6,12,22,1),box(ref,(64,64),26,0,7,5,7,2,6,6)]})
 if t=='decorated_pot':
  side='minecraft:entity/decorated_pot/decorated_pot_side';base='minecraft:entity/decorated_pot/decorated_pot_base'
  body=box(side,(16,16),0,0,1,0,1,14,16,14)
  for face in body['faces'].values():face['uv']=[1,0,15,16]
  # The top plane uses the second tile of the base sheet. The neck is rotated around X.
  body['faces']['up']={'texture':base,'uv':[7,6.5,14,13.5]}
  return geometry({'elements':[body,box(base,(32,32),0,5,5,16,5,6,1,6),box(base,(32,32),0,0,4,17,4,8,3,8)]})
 if t in ('player_head','head'):
  kind=node['model'].get('kind','player')
  refs={'player':'entity/player/wide/steve','skeleton':'entity/skeleton/skeleton','wither_skeleton':'entity/skeleton/wither_skeleton','zombie':'entity/zombie/zombie','creeper':'entity/creeper/creeper','piglin':'entity/piglin/piglin','dragon':'entity/enderdragon/dragon'}
  ref='minecraft:'+refs[kind]
  if kind=='dragon':
   # DragonHeadModel defines the muzzle, skull, paired horns/nostrils and hinged jaw on a 256² atlas.
   def dragon(u,v,x,y,z,w,h,d):
    return box(ref,(256,256),u,v,x,-y-h,z,w,h,d)
   parts=[dragon(176,44,-6,-1,-24,12,5,16),dragon(112,30,-8,-8,-10,16,16,16)]
   for x in (-5,3):
    parts.extend([dragon(0,0,x,-12,-4,2,4,6),dragon(112,0,x,-3,-22,2,2,4)])
   jaw=dragon(176,65,-6,4,-24,12,4,16)
   jaw['rotation']={'axis':'x','angle':-math.degrees(.2),'origin':[0,-4,-8]}
   parts.append(jaw)
   return geometry({'elements':parts})
  return geometry({'elements':[box(ref,texture(ref,{}).size,0,0,4,4,4,8,8,8)]})
 raise ValueError('Unsupported special renderer '+t)

def render_node(node):
 node=choose(node)
 if node['type']=='minecraft:special':return special(node),'model'
 data=load(node['model']);layers=[(k,v) for k,v in data.get('textures',{}).items() if k.startswith('layer')]
 if layers and not data.get('elements'):
  canvas=Image.new('RGBA',(128,128))
  for key,ref in sorted(layers):
   im=texture(ref,data['textures']);n=int(key[5:]);tints=node.get('tints',[])
   if n<len(tints):
    tint=tints[n].get('default',tints[n].get('value',0xffffff))&0xffffff
    a=np.array(im);a[:,:,:3]=(a[:,:,:3].astype(float)*np.array([tint>>16,(tint>>8)&255,tint&255])/255).astype('uint8');im=Image.fromarray(a)
   im=im.resize((112,112),Image.Resampling.NEAREST);canvas.alpha_composite(im,(8,8))
  return canvas,'sprite'
 return geometry({**data,'tints':node.get('tints',[])}),'model'

def stackkey(stack):
 if isinstance(stack,str):return 'minecraft:oak_log' if stack=='#minecraft:logs' else stack
 if isinstance(stack,list):return stackkey(stack[0])
 comp=stack.get('components',{});return 'model:'+comp['minecraft:item_model'] if comp.get('minecraft:item_model') else stackkey(stack.get('id',stack.get('item',stack.get('items',''))))

def raw_icon(key,file):
 # The browser scales the exact game pixels. Do not tint, crop, pad or re-encode them.
 out=copied(file)
 with Image.open(file) as im:
  icons[key]={'src':out.relative_to(ROOT/'docs').as_posix(),'kind':'original','width':im.width,'height':im.height}

def register(key,node=None):
 if key in icons:return
 try:
  if node is None:
   itemkey=key.removeprefix('model:');file=source(itemkey,'items','.json');copied(file)
   node=json.loads(file.read_text(encoding='utf-8'))['model']
  selected=choose(node)
  if selected['type']=='minecraft:model' and not selected.get('tints'):
   model=load(selected['model'])
   layers=[v for k,v in model['textures'].items() if k.startswith('layer')]
   if len(layers)==1 and not model.get('elements'):
    file=texture_file(layers[0],model['textures'])
    meta=file.with_suffix('.png.mcmeta')
    if not meta.exists() or 'animation' not in json.loads(meta.read_text(encoding='utf-8')):
     if meta.exists():copied(meta)
     raw_icon(key,file)
     return
  image,kind=render_node(selected)
  name=key.replace(':','-').replace('/','-');out=DEST/'icons'/(name+'.png');out.parent.mkdir(parents=True,exist_ok=True);image.save(out)
  icons[key]={'src':out.relative_to(ROOT/'docs').as_posix(),'kind':kind,'width':128,'height':128}
 except (KeyError,FileNotFoundError,ValueError) as e:missing[key]=str(e)

requests=set()
for file in (RES/'recipe/items').rglob('*.json'):
 data=json.loads(file.read_text(encoding='utf-8'))
 requests.add(stackkey(data['result']))
 for k in ['template','base','addition','input','material']:
  if k in data:requests.add(stackkey(data[k]))
 for value in data.get('key',{}).values():requests.add(stackkey(value))
for file in (RES/'advancement').rglob('*.json'):
 data=json.loads(file.read_text(encoding='utf-8'))
 if data.get('display'):requests.add(stackkey(data['display']['icon']))
requests.update('minecraft:'+key for key in ['bundle','knowledge_book','emerald','gold_ingot','diamond','paper','book','writable_book','clock','compass','chest','crafting_table','smithing_table','anvil','iron_pickaxe','diamond_pickaxe','wheat','redstone','bread','torch','ender_pearl','nether_star','experience_bottle','enchanted_book','barrier','recovery_compass','map','golden_spear','copper_ingot','brewing_stand','minecart','oak_boat'])
for key in sorted(requests):register(key)
for name,sprite in {
 'search':'gui/sprites/icon/search',
 'check':'gui/sprites/icon/checkmark',
 'moon':'item/clock_32',
 'sun':'item/clock_00',
}.items():raw_icon('gui:'+name,source('minecraft:'+sprite,'textures','.png'))
skins={}
for family in ['sword','axe','pickaxe','hoe','shovel','spear']:
 file=SOURCES['contribution']/f'items/weapon_skin/{family}.json';copied(file)
 definition=json.loads(file.read_text(encoding='utf-8'))
 register('model:contribution:weapon_skin/'+family)
 skins[family]=[]
 for entry in definition['model']['cases']:
  for label in entry['when'] if isinstance(entry['when'],list) else [entry['when']]:
   key='skin:'+family+'/'+label;register(key,entry['model']);skins[family].append({'key':key,'label':label})
# Source inventory records exactly which originals were copied. Browser paths are wiki-local.
if missing:raise SystemExit(f'Unresolved icons: {missing}')
# Only publish the original PNGs that are displayed directly. Models, metadata
# and the input layers of composited icons stay in the source tree.
visible={icon['src'] for icon in icons.values() if icon['kind']=='original'}
for key,(file,ns,rel,out) in originals.items():
 if key not in visible:out=ROOT/'documentation/source/media'/ns/rel
 out.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(file,out)
manifest={'schemaVersion':1,'origin':'Extracted Minecraft Java assets/minecraft and contribution mod assets','icons':icons,'skins':skins,'sources':provenance,'unresolved':missing}
(CONTENT/'media.json').write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
print(json.dumps({'icons':len(icons),'sourceFiles':len(provenance),'unresolved':missing},ensure_ascii=False,indent=2))
