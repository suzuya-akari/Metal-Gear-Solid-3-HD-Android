import ctypes, numpy as np, texture2ddecoder as td, io
from PIL import Image
lib = ctypes.CDLL('/tmp/libt.so')
lib.s3tc_para_etc2.argtypes=[ctypes.c_int]*3+[ctypes.c_char_p,ctypes.c_uint32,ctypes.c_char_p]
lib.s3tc_descomprime.argtypes=[ctypes.c_int]*3+[ctypes.c_char_p,ctypes.c_uint32,ctypes.c_char_p]
lib.s3tc_tamanho.restype=ctypes.c_uint32
lib.s3tc_tamanho.argtypes=[ctypes.c_int]*3

def img(w,h,seed=1):
    rng=np.random.default_rng(seed)
    y,x=np.mgrid[0:h,0:w]
    a=np.stack([128+100*np.sin(x/23.0)*np.cos(y/17.0),128+90*np.sin((x+y)/31.0),100+120*np.cos(x/41.0+y/13.0)],-1)
    a[(x//64+y//64)%2==0]*=0.5                     # hard edges
    a+=rng.normal(0,6,a.shape)                      # texture noise
    return np.clip(a,0,255).astype(np.uint8)

def enc_dxt_color(blk):   # blk 16x3 -> 8 bytes (min/max bbox endpoints, 4-color mode)
    mn=blk.min(0).astype(int); mx=blk.max(0).astype(int)
    def q(c): return ((c[0]*31+127)//255<<11)|((c[1]*63+127)//255<<5)|((c[2]*31+127)//255)
    c0,c1=q(mx),q(mn)
    if c0==c1: return bytes([c0&255,c0>>8,c1&255,c1>>8,0,0,0,0])
    if c0<c1: c0,c1=c1,c0
    def d(c): 
        r=(c>>11)&31;g=(c>>5)&63;b=c&31
        return np.array([(r<<3)|(r>>2),(g<<2)|(g>>4),(b<<3)|(b>>2)])
    p0,p1=d(c0),d(c1); pal=np.array([p0,p1,(2*p0+p1)//3,(p0+2*p1)//3])
    idx=0
    for i in range(16):
        k=np.argmin(((pal-blk[i])**2).sum(1)); idx|=int(k)<<(2*i)
    return bytes([c0&255,c0>>8,c1&255,c1>>8])+idx.to_bytes(4,'little')
def enc_alpha(v):
    a0,a1=int(v.max()),int(v.min())
    if a0==a1: return bytes([a0,a1])+bytes(6)
    pal=[a0,a1]+[((7-k)*a0+k*a1)//7 for k in range(1,7)]
    idx=0
    for i in range(16): idx|=int(np.argmin([abs(p-int(v[i])) for p in pal]))<<(3*i)
    return bytes([a0,a1])+idx.to_bytes(6,'little')

def make(tipo,a):
    h,w=a.shape[:2]; out=b''
    for by in range(0,h,4):
        for bx in range(0,w,4):
            blk=a[by:by+4,bx:bx+4].reshape(16,-1)
            if tipo==1: out+=enc_dxt_color(blk[:,:3])
            elif tipo==4: out+=enc_alpha(blk[:,0])+enc_dxt_color(blk[:,:3])   # alpha := red channel
            elif tipo==3:
                al=(blk[:,0]//17).astype(int); ab=bytes(al[2*i]|(al[2*i+1]<<4) for i in range(8))
                out+=ab+enc_dxt_color(blk[:,:3])
            elif tipo==5: out+=enc_alpha(blk[:,0])
            elif tipo==6: out+=enc_alpha(blk[:,0])+enc_alpha(blk[:,1])
    return out

def psnr(a,b):
    m=((a.astype(float)-b.astype(float))**2).mean(); return 99 if m==0 else 10*np.log10(255**2/m)

import time
W=H=256
src=img(W,H)
names={1:'DXT1',3:'DXT3',4:'DXT5',5:'BC4',6:'BC5'}
for tipo in (1,3,4,5,6):
    data=make(tipo,src); n=lib.s3tc_tamanho(tipo,W,H); assert n==len(data)
    bpp={1:4,3:4,4:4,5:1,6:2}[tipo]
    ref=ctypes.create_string_buffer(W*H*bpp)
    assert lib.s3tc_descomprime(tipo,W,H,data,n,ref)
    ref=np.frombuffer(ref.raw,np.uint8).reshape(H,W,bpp)
    dst=ctypes.create_string_buffer(n)
    t=time.time(); assert lib.s3tc_para_etc2(tipo,W,H,data,n,dst); dt=time.time()-t
    d=dst.raw
    if tipo==1: o=np.frombuffer(td.decode_etc2(d,W,H),np.uint8).reshape(H,W,4)[...,[2,1,0]]; r=ref[...,:3]
    elif tipo in (3,4): o=np.frombuffer(td.decode_etc2a8(d,W,H),np.uint8).reshape(H,W,4)[...,[2,1,0,3]]; r=ref
    elif tipo==5: o=np.frombuffer(td.decode_eacr(d,W,H),np.uint8).reshape(H,W,-1); o=o[...,:1] if o.shape[-1]!=1 else o; 
    else: o=np.frombuffer(td.decode_eacrg(d,W,H),np.uint8).reshape(H,W,-1)
    if tipo==5: 
        # decoder returns 16-bit or BGRA? inspect
        pass
    print(names[tipo], 'out', o.shape, 'ref', ref.shape, 'time/MB px %.2fs'%(dt/(W*H/1e6)), end=' ')
    if tipo in (1,3,4): print('PSNR vs DXT decode: RGB %.1f dB'%psnr(o[...,:3],r[...,:3]), 'A %.1f'%psnr(o[...,3],r[...,3]) if tipo>1 else '')
    else: print(o.dtype, o[:2,:4].tolist()[0][:4], ref[:2,:4].tolist()[0][:4])
print('--- R11/RG11 channel check')
for tipo in (5,6):
    data=make(tipo,src); n=lib.s3tc_tamanho(tipo,W,H); bpp={5:1,6:2}[tipo]
    ref=ctypes.create_string_buffer(W*H*bpp); lib.s3tc_descomprime(tipo,W,H,data,n,ref)
    ref=np.frombuffer(ref.raw,np.uint8).reshape(H,W,bpp)
    dst=ctypes.create_string_buffer(n); lib.s3tc_para_etc2(tipo,W,H,data,n,dst)
    o=np.frombuffer((td.decode_eacr if tipo==5 else td.decode_eacrg)(dst.raw,W,H),np.uint8).reshape(H,W,4)
    print('BC%d'%(tipo-1), 'R PSNR %.1f'%psnr(o[...,2],ref[...,0]), ('G PSNR %.1f'%psnr(o[...,1],ref[...,1])) if tipo==6 else '')
# non-multiple-of-4 sizes and tiny mips
for (w,h) in [(2,2),(1,1),(6,10),(4,4),(30,18)]:
    s=img(max(w,4),max(h,4))[:h,:w]
    sp=np.zeros((((h+3)//4)*4,((w+3)//4)*4,3),np.uint8); sp[:h,:w]=s
    data=make(4,sp); n=lib.s3tc_tamanho(4,w,h); assert n==len(data),(n,len(data))
    dst=ctypes.create_string_buffer(n); assert lib.s3tc_para_etc2(4,w,h,data,n,dst)
print('odd sizes ok')
# constant + extreme blocks
for val in (0,255,128):
    flat=np.full((8,8,3),val,np.uint8); data=make(4,flat); dst=ctypes.create_string_buffer(len(data)); lib.s3tc_para_etc2(4,8,8,data,len(data),dst)
    o=np.frombuffer(td.decode_etc2a8(dst.raw,8,8),np.uint8).reshape(8,8,4); print('flat',val,'->',o[0,0].tolist(), 'maxdev',int(abs(o[...,:3].astype(int)-val).max()))
