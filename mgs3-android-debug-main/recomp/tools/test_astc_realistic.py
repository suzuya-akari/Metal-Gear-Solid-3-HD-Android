import ctypes, numpy as np, texture2ddecoder as td
src=open('test_astc.py').read().split("rng=")[0]; exec(src)
rng=np.random.default_rng(5)
W=H=256; y,x=np.mgrid[0:H,0:W]
a=np.stack([128+100*np.sin(x/23.)*np.cos(y/17.),128+90*np.sin((x+y)/31.),100+120*np.cos(x/41.+y/13.)],-1)
a[(x//64+y//64)%2==0]*=.5; a=np.clip(a+rng.normal(0,6,a.shape),0,255).astype(np.uint8)
def q(c): return ((int(c[0])*31+127)//255<<11)|((int(c[1])*63+127)//255<<5)|((int(c[2])*31+127)//255)
def dec(c):
    r=(c>>11)&31;g=(c>>5)&63;b=c&31; return np.array([(r<<3)|(r>>2),(g<<2)|(g>>4),(b<<3)|(b>>2)])
def blk(c0,c1,idx): return bytes([c0&255,c0>>8,c1&255,c1>>8])+int(idx).to_bytes(4,'little')
def evalimg(name,tipo,mkblock):
    bl=[mkblock(a[by:by+4,bx:bx+4].reshape(16,3), (by//4*W//4+bx//4)) for by in range(0,H,4) for bx in range(0,W,4)]
    data=b''.join(bl); n=lib.s3tc_tamanho(tipo,W,H)
    ref=ctypes.create_string_buffer(W*H*4); lib.s3tc_descomprime(tipo,W,H,data,n,ref); ref=np.frombuffer(ref.raw,np.uint8).reshape(H,W,4).astype(int)
    dst=ctypes.create_string_buffer(lib.s3tc_astc_tamanho(W,H)); lib.s3tc_para_astc(tipo,W,H,data,n,dst)
    o=np.frombuffer(td.decode_astc(dst.raw,W,H,4,4),np.uint8).reshape(H,W,4)[...,[2,1,0,3]].astype(int)
    if tipo==1: ref[...,3]=255
    m=ref[...,3]>0; d=o[m][:,:3]-ref[m][:,:3]; mse=(d**2).mean()
    print(f'{name:40s} PSNR vs DXT decode {10*np.log10(255**2/mse):5.1f} dB  max {np.abs(d).max():3d}  alpha mismatches {int((o[...,3]!=ref[...,3]).sum())}')
def mk3(k,_):   # 3-color mode fit (c0<=c1, mid = average)
    c0,c1=q(k.min(0)),q(k.max(0))
    if c0>c1: c0,c1=c1,c0
    if c0==c1: return blk(c0,c1,0)
    p0,p1=dec(c0),dec(c1); pal=[p0,p1,(p0+p1)//2]; idx=0
    for i in range(16): idx|=int(np.argmin([((p-k[i])**2).sum() for p in pal]))<<(2*i)
    return blk(c0,c1,idx)
evalimg('natural, all blocks 3-color mode',1,mk3)
def mkedge(k,bi):   # half the blocks get a diagonal alpha edge (transparent idx3 + opaque natural colors)
    if bi%2: return mk3(k,bi)
    c0,c1=q(k.min(0)),q(k.max(0)); c0,c1=min(c0,c1),max(c0,c1)
    if c0==c1: c1=min(65535,c0+1)
    p0,p1=dec(c0),dec(c1); pal=[p0,p1,(p0+p1)//2]; idx=0
    for i in range(16):
        if (i%4)+(i//4)<3: idx|=3<<(2*i)
        else: idx|=int(np.argmin([((p-k[i])**2).sum() for p in pal]))<<(2*i)
    return blk(c0,c1,idx)
evalimg('natural + alpha-edge blocks (opaque px only)',2,mkedge)
