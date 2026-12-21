import numpy as np
from PIL import Image, ImageDraw, ImageFilter
W,H=1920,1080; S=2
rng=np.random.default_rng(7)
def lerp(a,b,t): return a+(b-a)*t
# Himmel: Abenddämmerung, oben Nachtblau, unten warmes Orange
y=np.linspace(0,1,H*S)[:,None]
top=np.array([8,18,48.]); mid=np.array([46,64,128.]); low=np.array([246,150,92.]); hor=np.array([255,206,140.])
sky=np.where(y<0.35, lerp(top,mid,y/0.35), np.where(y<0.55, lerp(mid,low,(y-0.35)/0.2), lerp(low,hor,np.clip((y-0.55)/0.07,0,1))))
img=np.repeat(sky.reshape(H*S,1,3),W*S,axis=1).astype(np.float32)
# Sonne + Glanz
yy,xx=np.mgrid[0:H*S,0:W*S].astype(np.float32)
cx,cy=W*S*0.66,H*S*0.585
d=np.hypot(xx-cx,yy-cy)
glow=np.exp(-(d/(260*S))**2)*0.85+np.exp(-(d/(70*S))**2)
img+=glow[...,None]*np.array([255,190,120.])*0.55
sun=np.clip((48*S-d)/(2*S),0,1)
img=img*(1-sun[...,None])+sun[...,None]*np.array([255,240,210.])
# Sterne oben
for _ in range(260):
    sx,sy=rng.integers(0,W*S),rng.integers(0,int(H*S*0.33))
    r=rng.uniform(0.6,1.6)*S; b=rng.uniform(0.4,1)*(1-sy/(H*S*0.33))
    m=np.hypot(xx[max(0,sy-6):sy+6,max(0,sx-6):sx+6]-sx,yy[max(0,sy-6):sy+6,max(0,sx-6):sx+6]-sy)
    img[max(0,sy-6):sy+6,max(0,sx-6):sx+6]+=(np.clip(r-m,0,1)*b*220)[...,None]
img=np.clip(img,0,255)
im=Image.fromarray(img.astype(np.uint8)).convert("RGBA")
dr=ImageDraw.Draw(im,"RGBA")
horizon=int(H*S*0.62)
def ridge(base,amp,rough,col,seed):
    r=np.random.default_rng(seed); n=W//8+2
    pts=np.cumsum(r.normal(0,rough,n)); pts-=pts.mean()
    xs=np.linspace(0,W*S,n)
    ys=base-amp*np.sin(np.linspace(0,np.pi*r.uniform(1.5,3),n)+r.uniform(0,6))**2 - pts*S
    poly=[(0,horizon)]+[(x,y) for x,y in zip(xs,ys)]+[(W*S,horizon)]
    dr.polygon(poly,fill=col)
ridge(horizon-30*S,260*S,4,(88,72,120,255),3)
ridge(horizon-10*S,190*S,5,(54,46,92,255),11)
ridge(horizon,120*S,6,(26,28,58,255),21)
im=im.convert("RGB")
a=np.array(im).astype(np.float32)
# See: Spiegelung, dunkler und leicht bläulich, mit Wellenlinien
top_part=a[:horizon]
refl=top_part[::-1][:H*S-horizon]
waves=(np.sin(np.arange(H*S-horizon)[:,None]*0.9/S+np.sin(np.arange(W*S)[None,:]/(40*S))*2)*0.5+0.5)
lake=refl*0.55+np.array([10,24,52.])*0.45
lake*= (0.95+0.05*waves)[...,None]
# Sonnenspur auf dem Wasser
tr=np.exp(-((np.arange(W*S)[None,:]-cx)/(60*S))**2)*np.clip(waves*1.3-0.3,0,1)*np.linspace(1,0.2,H*S-horizon)[:,None]
lake+=tr[...,None]*np.array([255,190,120.])*0.6
a[horizon:]=lake
# Ufer vorne
im=Image.fromarray(np.clip(a,0,255).astype(np.uint8))
dr=ImageDraw.Draw(im)
r=np.random.default_rng(5)
xs=np.linspace(0,W*S,60); ys=H*S*0.93-np.abs(np.cumsum(r.normal(0,6,60)))*S*0.6
dr.polygon([(0,H*S)]+list(zip(xs,ys))+[(W*S,H*S)],fill=(8,12,26))
# Tannen links/rechts
def tree(x,base,h):
    for k in range(5):
        w=h*0.32*(1-k/6); y0=base-h*k/6
        dr.polygon([(x-w,y0),(x+w,y0),(x,y0-h*0.38)],fill=(8,12,26))
for x,hh in [(80,330),(190,250),(300,180),(1640,260),(1760,360),(1870,290)]:
    tree(x*S,H*S*0.95,hh*S)
im=im.resize((W,H),Image.LANCZOS)
im=im.filter(ImageFilter.GaussianBlur(0.4))
im.save("/home/claude/art/schau.png")
im.resize((640,360),Image.LANCZOS).save("/home/claude/art/schau_small.png")
