import sys, os, glob
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))  # nbt.py and nbt2.py sit next to this script
from nbt import chunks
W=sys.argv[1]
def short(v,d=0):
    if isinstance(v,dict): return '{'+', '.join(f'{k}:{short(x,d+1)}' for k,x in v.items() if k not in('owner',))+'}'
    if isinstance(v,(list,bytearray)) and len(v)>12: return f'[{len(v)} items]'
    return repr(v)
for f in glob.glob(W+'/region/*.mca'):
    for i,c in chunks(f):
        for te in c['Level'].get('TileEntities',[]):
            id=te.get('id','')
            if any(k in id.lower() for k in ('engine','electric','forestry')) :
                print(id,te['x'],te['y'],te['z'], short(te)[:900])
