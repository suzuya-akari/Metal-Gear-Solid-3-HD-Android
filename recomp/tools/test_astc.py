import ctypes, numpy as np, texture2ddecoder as td
lib=ctypes.CDLL('/tmp/libt.so')
for f in ('s3tc_para_astc','s3tc_descomprime'): getattr(lib,f).argtypes=[ctypes.c_int]*3+[ctypes.c_char_p,ctypes.c_uint32,ctypes.c_char_p]
lib.s3tc_tamanho.restype=ctypes.c_uint32; lib.s3tc_tamanho.argtypes=[ctypes.c_int]*3
lib.s3tc_astc_tamanho.restype=ctypes.c_uint32; lib.s3tc_astc_tamanho.argtypes=[ctypes.c_int]*2
rng=np.random.default_rng(7)
def run(name,blocks,tipo):
    N=len(blocks); W=4*N; H=4   # one row of N blocks
    data=b''.join(blocks)
    n=lib.s3tc_tamanho(tipo,W,H); assert n==len(data)
    ref=ctypes.create_string_buffer(W*H*4); assert lib.s3tc_descomprime(tipo,W,H,data,n,ref)
    ref=np.frombuffer(ref.raw,np.uint8).reshape(H,W,4).astype(int)
    m=lib.s3tc_astc_tamanho(W,H); dst=ctypes.create_string_buffer(m); assert lib.s3tc_para_astc(tipo,W,H,data,n,dst)
    o=np.frombuffer(td.decode_astc(dst.raw,W,H,4,4),np.uint8).reshape(H,W,4)[...,[2,1,0,3]].astype(int)
    if tipo==1: ref[...,3]=255
    amis=int((o[...,3]!=ref[...,3]).sum())
    op=ref[...,3]>0
    d=(o[op][:,:3]-ref[op][:,:3]); mse=(d**2).mean() if d.size else 0
    print(f'{name:34s} blocks {N:6d}  alpha mismatches {amis:5d}  max RGB err {np.abs(d).max() if d.size else 0:3d}  PSNR {99 if mse==0 else 10*np.log10(255**2/mse):5.1f} dB')
def blk(c0,c1,idx): return bytes([c0&255,c0>>8,c1&255,c1>>8])+int(idx).to_bytes(4,'little')
N=4000
# 1) opaque 4-color blocks, random endpoints (c0>c1), random indices
bl=[]
for _ in range(N):
    a,b=rng.integers(0,65536,2)
    while a==b: b=rng.integers(0,65536)
    bl.append(blk(max(a,b),min(a,b),rng.integers(0,2**32)))
run('4-color opaque (random)',bl,1); run('4-color opaque (random) tipo2',bl,2)
# 2) 3-color mode, indices 0..2 only
bl=[]
for _ in range(N):
    a,b=rng.integers(0,65536,2); a,b=min(a,b),max(a,b)
    idx=0
    for i in range(16): idx|=int(rng.integers(0,3))<<(2*i)
    bl.append(blk(a,b,idx))
run('3-color, no index 3',bl,1); run('3-color, no index 3 (tipo2)',bl,2)
# 2b) 3-color, endpoints with low contrast (typical)
bl=[]
for _ in range(N):
    a=int(rng.integers(0,65536)); b=min(65535,a+int(rng.integers(0,300)))
    idx=0
    for i in range(16): idx|=int(rng.integers(0,3))<<(2*i)
    bl.append(blk(a,b,idx))
run('3-color low contrast',bl,1)
# 3) transparent blocks (tipo 2): 3-color with index 3
bl=[]
for _ in range(N):
    a,b=rng.integers(0,65536,2); a,b=min(a,b),max(a,b)
    idx=0
    for i in range(16): idx|=int(rng.integers(0,4))<<(2*i)
    bl.append(blk(a,b,idx))
run('with index 3 (alpha, tipo2)',bl,2)
# 3b) realistic alpha edges: mostly one color + some transparent
bl=[]
for _ in range(N):
    c=int(rng.integers(0,65536)); idx=0
    for i in range(16): idx|=(3 if rng.random()<.4 else 0)<<(2*i)
    bl.append(blk(c,c,idx))
run('alpha edge, single color',bl,2)
# 4) solid, black, white
run('solid/black/white',[blk(0x1234,0x1234,0),blk(0,0,0),blk(0xFFFF,0xFFFF,0),blk(0xFFFF,0,0xAAAAAAAA)],1)
# 5) whole-image natural test (reuse generator from test_etc2)
W=H=256; y,x=np.mgrid[0:H,0:W]
a=np.stack([128+100*np.sin(x/23.)*np.cos(y/17.),128+90*np.sin((x+y)/31.),100+120*np.cos(x/41.+y/13.)],-1)
a[(x//64+y//64)%2==0]*=.5; a=np.clip(a+rng.normal(0,6,a.shape),0,255).astype(np.uint8)
def q(c): return ((int(c[0])*31+127)//255<<11)|((int(c[1])*63+127)//255<<5)|((int(c[2])*31+127)//255)
def dec(c):
    r=(c>>11)&31;g=(c>>5)&63;b=c&31; return np.array([(r<<3)|(r>>2),(g<<2)|(g>>4),(b<<3)|(b>>2)])
bl=[]
for by in range(0,H,4):
  for bx in range(0,W,4):
    k=a[by:by+4,bx:bx+4].reshape(16,3); c0,c1=q(k.max(0)),q(k.min(0))
    if c0==c1: bl.append(blk(c0,c1,0)); continue
    if c0<c1: c0,c1=c1,c0
    p0,p1=dec(c0),dec(c1); pal=[p0,p1,(2*p0+p1)//3,(p0+2*p1)//3]; idx=0
    for i in range(16): idx|=int(np.argmin([((p-k[i])**2).sum() for p in pal]))<<(2*i)
    bl.append(blk(c0,c1,idx))
Wn=W; data=b''.join(bl); n=lib.s3tc_tamanho(1,W,H)
ref=ctypes.create_string_buffer(W*H*4); lib.s3tc_descomprime(1,W,H,data,n,ref); ref=np.frombuffer(ref.raw,np.uint8).reshape(H,W,4)[...,:3].astype(int)
dst=ctypes.create_string_buffer(lib.s3tc_astc_tamanho(W,H)); lib.s3tc_para_astc(1,W,H,data,n,dst)
o=np.frombuffer(td.decode_astc(dst.raw,W,H,4,4),np.uint8).reshape(H,W,4)[...,[2,1,0]].astype(int)
mse=((o-ref)**2).mean(); print('natural 256x256 DXT1 -> ASTC: PSNR vs DXT1 decode %.1f dB, max err %d'%(10*np.log10(255**2/mse),np.abs(o-ref).max()))
for w,h in [(1,1),(2,2),(6,10),(30,18)]:
    nn=lib.s3tc_tamanho(2,w,h); d=ctypes.create_string_buffer(lib.s3tc_astc_tamanho(w,h)); assert lib.s3tc_para_astc(2,w,h,bytes([5])*nn,nn,d)
print('odd sizes ok')
