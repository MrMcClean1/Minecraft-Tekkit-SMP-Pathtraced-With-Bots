import struct, zlib, gzip, io
def rd(b, p, t):
    if t==1: return b[p], p+1
    if t==2: return struct.unpack_from('>h',b,p)[0], p+2
    if t==3: return struct.unpack_from('>i',b,p)[0], p+4
    if t==4: return struct.unpack_from('>q',b,p)[0], p+8
    if t==5: return struct.unpack_from('>f',b,p)[0], p+4
    if t==6: return struct.unpack_from('>d',b,p)[0], p+8
    if t==7: n=struct.unpack_from('>i',b,p)[0]; return b[p+4:p+4+n], p+4+n
    if t==8: n=struct.unpack_from('>H',b,p)[0]; return b[p+2:p+2+n].decode('utf8','replace'), p+2+n
    if t==9:
        et=b[p]; n=struct.unpack_from('>i',b,p+1)[0]; p+=5; l=[]
        for i in range(n): v,p=rd(b,p,et); l.append(v)
        return l,p
    if t==10:
        d={}
        while True:
            tt=b[p]; p+=1
            if tt==0: return d,p
            n=struct.unpack_from('>H',b,p)[0]; name=b[p+2:p+2+n].decode('utf8','replace'); p+=2+n
            v,p=rd(b,p,tt); d[name]=v
    if t==11: n=struct.unpack_from('>i',b,p)[0]; return list(struct.unpack_from('>%di'%n,b,p+4)), p+4+4*n
    if t==12: n=struct.unpack_from('>i',b,p)[0]; return list(struct.unpack_from('>%dq'%n,b,p+4)), p+4+8*n
    raise Exception('tag %d'%t)
def root(b):
    n=struct.unpack_from('>H',b,1)[0]; return rd(b,3+n,10)[0]
def chunks(path):
    f=open(path,'rb').read()
    for i in range(1024):
        off=int.from_bytes(f[i*4:i*4+3],'big')
        if not off: continue
        o=off*4096; ln,ct=struct.unpack_from('>ib',f,o)
        d=f[o+5:o+4+ln]
        d=zlib.decompress(d) if ct==2 else gzip.decompress(d)
        yield i, root(d)
