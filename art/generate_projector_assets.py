"""Generate the flat Fluix access dock. Only the in-game renderer adds AE2's terminal."""
import base64
import json
from pathlib import Path
from uuid import uuid5, NAMESPACE_URL
from PIL import Image

ART = Path(__file__).resolve().parent
RES = ART.parent / 'src/main/resources/assets/meprojector'
atlas = Image.new('RGBA', (32, 32))
colors = dict(zip('kdsm lcwv pabfot'.replace(' ', ''), (
    '252135','413f54','65637b','9194aa','b3b6c6','d5d6dc','f2f2f2','341756',
    '5a479e','915dcd','e2a3e3','ffe2ff','ca7628','f5be51')))
regions = {}


def tile(name, x, y, rows):
    width = len(rows[0])
    assert all(len(row) == width for row in rows)
    for j, row in enumerate(rows):
        for i, char in enumerate(row):
            atlas.putpixel((x+i, y+j), tuple(bytes.fromhex(colors[char])) + (255,))
    regions[name] = [v / 2 for v in (x, y, x + width, y + len(rows))]


def mirror(name, x, y, quarter):
    half = [row + row[::-1] for row in quarter]
    tile(name, x, y, half + half[::-1])


# Four tapered inlays share one UV island. The lens is flush with the surrounding rim.
mirror('plinth',0,0,['smlllm','mwcccl','lclmms','lcmdkk','lcmkvp','mlskpa'])
mirror('aperture',12,0,['dssssm','slcccl','scdkvd','sckpab','scvabf','mldbff'])
tile('fin',24,0,['clpaaplc','clabbalc','clabbalc','clpaaplc','llpaapll','mlvppvlm','msvppvsm','msvvvvsm'])
tile('rim',0,12,['mlcccccccccccc lm'.replace(' ',''),'mllllllllllllllm','smmllmssssmllmms',
    'smmmmsottosmmmms','smmmmsottosmmmms','dssssddddddssssd'])
tile('body',16,12,['wccccccccccccl','cllllllllllllm','cllllllllllllm','cllllllllllllm',
    'cllllllllllllm','cllllllllllllm','lmmmmmmmmmmmms','mssssssssssssd'])
tile('rail',0,19,['dsssmssssd','dsssdssssd','dsssdssssd','kddddddddk'])
tile('band',0,24,['dsvppaappvsd','kkvvppppvvkk'])
tile('side',14,22,['cl','cl','cl','lm','lm','lm','ms','ms'])
mirror('bottom',18,20,['kddssk','dmmmms','dmdddk','smdkkp','smdkva','kskpap'])
tile('foot',0,27,['dssssssssssd','kddddddddddk'])


def uid(name):
    return str(uuid5(NAMESPACE_URL, 'meprojector:dock/' + name))


parts, groups, elements = [], {}, []


def cube(group, name, lo, hi, side, top, bottom=None, rotation=None, **overrides):
    materials = dict.fromkeys(('north','south','east','west'), side)
    materials.update(up=top, down=bottom, **overrides)
    part = {'name':name, 'from':lo, 'to':hi, 'faces':{face:{'uv':regions[key], 'texture':'#dock'}
            for face,key in materials.items() if key}}
    edit = {'name':name,'from':lo,'to':hi,'uuid':uid(name),'type':'cube','autouv':0,'box_uv':False,
            'faces':{face:{'uv':regions[key], 'texture':0} if key else {'uv':[0,0,0,0],'texture':None}
                     for face,key in materials.items()}}
    if rotation:
        axis, angle, origin = rotation
        part['rotation'] = {'axis':axis,'angle':angle,'origin':origin}
        edit['origin'] = origin
        edit['rotation'] = [angle if axis == a else 0 for a in 'xyz']
    parts.append(part)
    elements.append(edit)
    groups.setdefault(group, []).append(uid(name))


cube('01 · 连接座','ME coupling',[5,0,5],[11,1,11],'foot',None,'bottom')
cube('01 · 连接座','Channel indicators',[3.5,1,3.5],[12.5,3.5,12.5],'rim','plinth','bottom')
cube('02 · 石英外壳','Quartz core',[5,3.5,5],[11,7,11],'body','plinth')
# Rotate around the foot of each shoulder so the base flares out and the crown stays flat.
for face,lo,hi,axis,angle,origin in [
    ('north',[6,3.2,3.55],[10,6.85,4.8],'x',22.5,[8,3.5,3.55]),
    ('south',[6,3.2,11.2],[10,6.85,12.45],'x',-22.5,[8,3.5,12.45]),
    ('west',[3.55,3.2,6],[4.8,6.85,10],'z',-22.5,[3.55,3.5,8]),
    ('east',[11.2,3.2,6],[12.45,6.85,10],'z',22.5,[12.45,3.5,8])]:
    cube('02 · 石英外壳',face+' fluix inlay',lo,hi,'side','body',rotation=(axis,angle,origin),**{face:'fin'})
cube('03 · 平口投射盘','Lower collar',[4.75,7,4.75],[11.25,7.75,11.25],'rail','bottom','bottom')
cube('03 · 平口投射盘','Fluix band',[5.5,7.75,5.5],[10.5,8.25,10.5],'band',None)
cube('03 · 平口投射盘','Flat lens',[5,8.25,5],[11,9,11],'rail','aperture','bottom')


def save(path, doc):
    path.write_text(json.dumps(doc, ensure_ascii=False, indent=2)+'\n',encoding='utf-8')


atlas.save(ART/'projector_base.png')
atlas.save(RES/'textures/block/projector_base.png')
# 光束使用中性亮度，以便运行时按线缆颜色精确染色。
beam = Image.new('RGBA', (32, 32))
for y in range(32):
    for x in range(32):
        t = y / 31
        fade = (1 - abs(x - 15.5) / 16) ** 2
        intensity = (95 + 115 * t) * fade + (35 if x in (2, 29) else 0)
        beam.putpixel((x, y), (230, int(238 + 17 * t), 255, int(min(255, intensity))))
beam.save(RES/'textures/block/projection_beam.png')
save(RES/'models/block/me_projector.json', {'parent':'minecraft:block/block',
    'textures':{'dock':'meprojector:block/projector_base','particle':'#dock'},'elements':parts})
save(RES/'models/item/me_projector.json', {'parent':'meprojector:block/me_projector','display':{
    'gui':{'rotation':[28,225,0],'translation':[0,3,0],'scale':[1.04]*3},
    'ground':{'translation':[0,3,0],'scale':[.5]*3},
    'fixed':{'rotation':[0,180,0],'translation':[0,2,0],'scale':[.88]*3}}})
save(ART/'projector_terminal.bbmodel',{'meta':{'format_version':'5.0','model_format':'java_block','box_uv':False},
    'name':'Fluix Access Dock','resolution':{'width':16,'height':16},'elements':elements,
    'groups':[{'name':k,'uuid':uid(k),'origin':[8,0,8],'children':[]} for k in groups],
    'outliner':[{'uuid':uid(k),'isOpen':True,'children':v} for k,v in groups.items()],
    'textures':[{'name':'projector_base.png','id':'dock','uuid':uid('atlas'),'namespace':'meprojector',
        'folder':'block','width':32,'height':32,'uv_width':16,'uv_height':16,'internal':True,
        'source':'data:image/png;base64,'+base64.b64encode((ART/'projector_base.png').read_bytes()).decode()}]})
