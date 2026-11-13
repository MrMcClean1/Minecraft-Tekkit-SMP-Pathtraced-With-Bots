import sys, os, struct, zlib, gzip
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))  # nbt.py and nbt2.py sit next to this script
import nbt2
from nbt import rd
W=sys.argv[1]; R=W+'/region/r.-1.0.mca'; DRY=len(sys.argv)>2
lv=gzip.decompress(open(W+'/level.dat','rb').read())
root=rd(lv,3+struct.unpack_from('>H',lv,1)[0],10)[0]
ids={e['K']:e['V'] for e in root['FML']['Registries']['minecraft:blocks']['ids']}
GEN=ids['ic2:blockgenerator']; TANK=ids['enderstorage:ender_storage']
f=open(R,'rb').read()
def chunk(cx,cz):
    i=(cx+32)+cz*32
    off=int.from_bytes(f[i*4:i*4+3],'big'); o=off*4096; ln,ct=struct.unpack_from('>ib',f,o)
    d=f[o+5:o+4+ln]; return i, nbt2.load(zlib.decompress(d) if ct==2 else gzip.decompress(d))
def setblk(L,x,y,z,bid,meta):
    for s in L['Sections'][1][1]:
        if s['Y'][1]!=y>>4: continue
        k=((y&15)<<8)|((z&15)<<4)|(x&15)
        s['Blocks'][1][k]=bid&255
        if 'Add' in s: a=s['Add'][1]; a[k>>1]=(a[k>>1]&(0xF0 if k&1==0 else 0x0F))|(((bid>>8)&15)<<((k&1)*4))
        elif bid>255: raise SystemExit('needs Add')
        D=s['Data'][1]; D[k>>1]=(D[k>>1]&(0xF0 if k&1==0 else 0x0F))|((meta&15)<<((k&1)*4))
        return
    raise SystemExit('no section')
ia,(na,A)=chunk(-4,18); ib,(nb,B)=chunk(-3,18)
LA=A[1]['Level'][1]; LB=B[1]['Level'][1]
tesA=LA['TileEntities'][1][1]; tesB=LB['TileEntities'][1][1]
pos=lambda t:(t['x'][1],t['y'][1],t['z'][1])
gen=[t for t in tesA if pos(t)==(-57,63,302)]; tank=[t for t in tesA if pos(t)==(-58,63,302)]
assert len(gen)==1 and len(tank)==1, (len(gen),len(tank))
print('gen', gen[0]['id'][1], 'tank', tank[0]['id'][1])
LA['TileEntities']=(9,(10,[t for t in tesA if pos(t) not in [(-57,63,302),(-58,63,302)]]))
old=[t for t in tesB if pos(t) in [(-42,63,300),(-42,63,301)]]; print('replacing', [t['id'][1] for t in old])
tesB=[t for t in tesB if pos(t) not in [(-42,63,300),(-42,63,301)]]
g=gen[0]; g['x']=(3,-42); g['z']=(3,300)
k=tank[0]; k['x']=(3,-42); k['z']=(3,301)
tesB+= [g,k]; LB['TileEntities']=(9,(10,tesB))
setblk(LA,-57,63,302,0,0); setblk(LA,-58,63,302,0,0)
setblk(LB,-42,63,300,GEN,1); setblk(LB,-42,63,301,TANK,1)
if DRY: print('dry run ok'); sys.exit()
new={ia:zlib.compress(nbt2.dump(na,A)), ib:zlib.compress(nbt2.dump(nb,B))}
head=f[:8192]; out=bytearray(8192); sector=2
for i in range(1024):
    off=int.from_bytes(f[i*4:i*4+3],'big')
    if not off: continue
    if i in new: raw=new[i]; ct=2
    else: o=off*4096; ln,ct=struct.unpack_from('>ib',f,o); raw=f[o+5:o+4+ln]
    blob=struct.pack('>ib',len(raw)+1,ct)+raw; ns=(len(blob)+4095)//4096
    out[i*4:i*4+3]=sector.to_bytes(3,'big'); out[i*4+3]=ns
    out[4096+i*4:4096+i*4+4]=head[4096+i*4:4096+i*4+4]
    out+=blob+bytes(ns*4096-len(blob)); sector+=ns
open(R,'wb').write(out); print('written', len(out))
