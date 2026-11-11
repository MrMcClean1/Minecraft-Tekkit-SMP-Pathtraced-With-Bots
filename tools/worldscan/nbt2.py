# typed NBT: every value is (type, value); compounds are dicts of name -> (type, value); lists are (9, (elemType, [values]))
import struct
def rd(b,p,t):
    if t==1: return (1,struct.unpack_from('>b',b,p)[0]),p+1
    if t==2: return (2,struct.unpack_from('>h',b,p)[0]),p+2
    if t==3: return (3,struct.unpack_from('>i',b,p)[0]),p+4
    if t==4: return (4,struct.unpack_from('>q',b,p)[0]),p+8
    if t==5: return (5,struct.unpack_from('>f',b,p)[0]),p+4
    if t==6: return (6,struct.unpack_from('>d',b,p)[0]),p+8
    if t==7: n=struct.unpack_from('>i',b,p)[0]; return (7,bytearray(b[p+4:p+4+n])),p+4+n
    if t==8: n=struct.unpack_from('>H',b,p)[0]; return (8,b[p+2:p+2+n].decode('utf8')),p+2+n
    if t==9:
        et=b[p]; n=struct.unpack_from('>i',b,p+1)[0]; p+=5; l=[]
        for i in range(n): v,p=rd(b,p,et); l.append(v[1])
        return (9,(et,l)),p
    if t==10:
        d={}
        while True:
            tt=b[p]; p+=1
            if tt==0: return (10,d),p
            n=struct.unpack_from('>H',b,p)[0]; name=b[p+2:p+2+n].decode('utf8'); p+=2+n
            v,p=rd(b,p,tt); d[name]=v
    if t==11: n=struct.unpack_from('>i',b,p)[0]; return (11,list(struct.unpack_from('>%di'%n,b,p+4))),p+4+4*n
    if t==12: n=struct.unpack_from('>i',b,p)[0]; return (12,list(struct.unpack_from('>%dq'%n,b,p+4))),p+4+8*n
    raise Exception(t)
def wr(t,v,o):
    if t==1: o+=struct.pack('>b',v)
    elif t==2: o+=struct.pack('>h',v)
    elif t==3: o+=struct.pack('>i',v)
    elif t==4: o+=struct.pack('>q',v)
    elif t==5: o+=struct.pack('>f',v)
    elif t==6: o+=struct.pack('>d',v)
    elif t==7: o+=struct.pack('>i',len(v))+bytes(v)
    elif t==8: e=v.encode('utf8'); o+=struct.pack('>H',len(e))+e
    elif t==9:
        et,l=v; o+=struct.pack('>bi',et if l else (et or 0),len(l))
        for x in l: wr(et,x,o)
    elif t==10:
        for k,(tt,vv) in v.items():
            e=k.encode('utf8'); o+=struct.pack('>bH',tt,len(e))+e; wr(tt,vv,o)
        o+=b'\x00'
    elif t==11: o+=struct.pack('>i%di'%len(v),len(v),*v)
    elif t==12: o+=struct.pack('>i%dq'%len(v),len(v),*v)
def load(b):
    n=struct.unpack_from('>H',b,1)[0]; name=b[3:3+n].decode('utf8'); return name, rd(b,3+n,10)[0]
def dump(name,root):
    o=bytearray(); e=name.encode('utf8'); o+=struct.pack('>bH',10,len(e))+e; wr(10,root[1],o); return bytes(o)
