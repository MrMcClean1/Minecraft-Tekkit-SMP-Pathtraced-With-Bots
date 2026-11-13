import sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))  # nbt.py and nbt2.py sit next to this script
from nbt import chunks
W=sys.argv[1]
for i,c in chunks(W+'/region/r.-1.0.mca'):
    L=c['Level']
    if not (-4<=L['xPos']<=-2 and 18<=L['zPos']<=18): continue
    for te in L.get('TileEntities',[]):
        if -60<=te['x']<=-41 and te['y']==63 and 299<=te['z']<=303 and 'pipe' not in te['id']:
            d={k:v for k,v in te.items() if k not in('owner',)}
            print(str({k:v for k,v in d.items() if k not in ('HandlerNBT','Storage') or k=='Storage' and not isinstance(v,dict)})[:600])
