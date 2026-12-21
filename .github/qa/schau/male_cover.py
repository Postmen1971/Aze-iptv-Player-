import numpy as np, math
from PIL import Image, ImageDraw, ImageFont, ImageFilter
W,H=400,600; S=2
FB="/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"; FS="/usr/share/fonts/truetype/dejavu/DejaVuSerif-Bold.ttf"; FL="/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
def grad(c1,c2,c3=None):
    y=np.linspace(0,1,H*S)[:,None,None]
    if c3 is None: a=np.array(c1)*(1-y)+np.array(c2)*y
    else: a=np.where(y<0.6,np.array(c1)*(1-y/0.6)+np.array(c2)*(y/0.6),np.array(c2)*(1-(y-0.6)/0.4)+np.array(c3)*((y-0.6)/0.4))
    return Image.fromarray(np.repeat(a,W*S,axis=1).astype(np.uint8)).convert("RGBA")
def glow(im,x,y,r,col,a=0.8):
    yy,xx=np.mgrid[0:H*S,0:W*S]; d=np.hypot(xx-x*S,yy-y*S)
    g=(np.exp(-(d/(r*S))**2)*255*a).astype(np.uint8)
    lay=Image.new("RGBA",im.size,col+(0,)); lay.putalpha(Image.fromarray(g)); return Image.alpha_composite(im,lay)
def ridge(dr,base,amp,col,seed,n=30,rough=8):
    r=np.random.default_rng(seed); xs=np.linspace(0,W*S,n); ys=base*S-amp*S*np.abs(np.sin(np.linspace(0,3,n)+seed))-np.cumsum(r.normal(0,rough,n))*0.3*S
    dr.polygon([(0,H*S)]+list(zip(xs,ys))+[(W*S,H*S)],fill=col)
def m_sunset(im,p):
    im=glow(im,200,330,150,p[3]); dr=ImageDraw.Draw(im); dr.ellipse([(200-55)*S,(330-55)*S,(200+55)*S,(330+55)*S],fill=p[3]+(255,))
    for i in range(6): dr.rectangle([0,(345+i*9)*S,W*S,(349+i*9)*S],fill=p[0]+(255,))
    ridge(dr,400,30,p[4]+(255,),2); return im
def m_city(im,p):
    im=glow(im,200,280,180,p[3],0.5); dr=ImageDraw.Draw(im); r=np.random.default_rng(4); x=0
    while x<W:
        w=r.integers(22,50); h=r.integers(120,300); dr.rectangle([x*S,(470-h)*S,(x+w)*S,H*S],fill=p[4]+(255,))
        for wy in range(470-h+10,460,14):
            for wx in range(x+5,x+w-6,10):
                if r.random()<0.4: dr.rectangle([wx*S,wy*S,(wx+4)*S,(wy+6)*S],fill=p[3]+(255,))
        x+=w+3
    return im
def m_forest(im,p):
    im=glow(im,280,150,120,p[3],0.6); dr=ImageDraw.Draw(im)
    for layer,(base,col) in enumerate([(360,p[2]),(420,p[1]),(480,p[4])]):
        r=np.random.default_rng(layer+9)
        for x in range(-20,W+20,int(28+layer*8)):
            h=r.integers(110,200)+layer*30; x0=x+r.integers(-8,8)
            dr.polygon([((x0-22-layer*6)*S,(base+40)*S),((x0+22+layer*6)*S,(base+40)*S),(x0*S,(base-h)*S)],fill=col+(255,))
    return im
def m_planet(im,p):
    dr=ImageDraw.Draw(im); r=np.random.default_rng(1)
    for _ in range(150):
        x,y=r.integers(0,W*S),r.integers(0,H*S); dr.ellipse([x,y,x+2*S*r.random(),y+2*S*r.random()],fill=(255,255,255,int(r.integers(80,255))))
    im=glow(im,200,250,160,p[3],0.55); dr=ImageDraw.Draw(im)
    dr.ellipse([(200-110)*S,(250-110)*S,(200+110)*S,(250+110)*S],fill=p[2]+(255,))
    dr.arc([(200-170)*S,(250-40)*S,(200+170)*S,(250+40)*S],10,170,fill=p[3]+(255,),width=6*S)
    dr.ellipse([(120)*S,(180)*S,(160)*S,(220)*S],fill=p[1]+(120,)); return im
def m_dunes(im,p):
    im=glow(im,300,200,90,p[3]); dr=ImageDraw.Draw(im); dr.ellipse([(300-35)*S,(200-35)*S,(300+35)*S,(200+35)*S],fill=(255,240,200,255))
    for k,(b,c) in enumerate([(380,p[2]),(430,p[1]),(490,p[4])]):
        xs=np.linspace(0,W*S,40); ys=b*S-30*S*np.sin(np.linspace(0,math.pi*(1.2+k*0.4),40)+k)
        dr.polygon([(0,H*S)]+list(zip(xs,ys))+[(W*S,H*S)],fill=c+(255,))
    return im
def m_waves(im,p):
    im=glow(im,200,180,140,p[3],0.6); dr=ImageDraw.Draw(im)
    for k in range(9):
        y0=300+k*34; xs=np.linspace(0,W*S,80); ys=y0*S+12*S*np.sin(np.linspace(0,math.pi*4,80)+k*0.8)
        c=tuple(int(p[2][i]*(1-k/9)+p[4][i]*(k/9)) for i in range(3))
        dr.polygon([(0,H*S)]+list(zip(xs,ys))+[(W*S,H*S)],fill=c+(255,))
    return im
def m_road(im,p):
    im=glow(im,200,300,170,p[3],0.7); dr=ImageDraw.Draw(im)
    ridge(dr,330,40,p[2]+(255,),5)
    dr.polygon([(0,H*S),(W*S,H*S),(212*S,320*S),(188*S,320*S)],fill=p[4]+(255,))
    for k in range(8):
        t=k/8; y=320+t*t*130; w=2+t*8
        dr.rectangle([(200-w/2)*S,y*S,(200+w/2)*S,(y+4+t*22)*S],fill=p[3]+(255,))
    return im
def m_mount(im,p):
    im=glow(im,120,160,70,(255,255,255),0.5); dr=ImageDraw.Draw(im)
    dr.polygon([(-40*S,480*S),(170*S,170*S),(380*S,480*S)],fill=p[2]+(255,))
    dr.polygon([(170*S,170*S),(130*S,230*S),(150*S,225*S),(175*S,250*S),(195*S,222*S),(214*S,235*S)],fill=(240,245,255,255))
    dr.polygon([(150*S,480*S),(330*S,230*S),(470*S,480*S)],fill=p[1]+(255,))
    ridge(dr,520,20,p[4]+(255,),3); return im
MOT=[m_sunset,m_city,m_forest,m_planet,m_dunes,m_waves,m_road,m_mount]
PAL=[((20,24,60),(120,40,90),(60,40,90),(255,140,80),(15,12,30)),
     ((6,10,30),(30,30,80),(50,40,100),(255,200,90),(10,12,28)),
     ((14,40,40),(20,70,60),(30,90,70),(240,230,160),(8,24,22)),
     ((5,5,20),(40,60,140),(200,90,60),(120,200,255),(5,5,20)),
     ((250,170,90),(220,120,60),(200,100,50),(255,220,150),(120,50,30)),
     ((10,40,80),(20,90,130),(40,140,170),(200,240,255),(5,20,40)),
     ((40,10,60),(150,40,120),(60,20,80),(255,80,160),(15,5,25)),
     ((30,60,110),(70,110,160),(40,70,120),(255,255,255),(15,30,55))]
TITLES=[("Nordlicht","Ein Sommer, der alles ändert"),("Stadt der Lichter","Niemand schläft"),("Der stille Wald","Was zwischen den Bäumen wartet"),
 ("Sternenfahrer","Die Reise beginnt"),("Wüstenwind","Ein Weg ohne Rückkehr"),("Wellenreiter","Die Küste ruft"),("Mondstraße","Nur eine Nacht"),
 ("Gipfelsturm","Höher als je zuvor"),("Der letzte Hafen","Ein Abenteuer"),("Neonnacht","Gefährlich schön"),("Tiefer Grund","Was der Fluss verbirgt"),
 ("Kometenjagd","Sie haben 48 Stunden"),("Goldene Dünen","Eine Liebesgeschichte"),("Blaue Bucht","Familienabenteuer"),("Die lange Fahrt","Nach Hause"),("Eisgipfel","Nur die Mutigen")]
for i,(t,sub) in enumerate(TITLES):
    p=PAL[(i+i//8)%8]; im=grad(p[0],p[1],p[4]); im=MOT[i%8](im,p)
    # Schrift unten mit Schatten
    shade=Image.new("RGBA",im.size,(0,0,0,0)); sd=ImageDraw.Draw(shade)
    for k in range(120): sd.rectangle([0,(H-120+k)*S,W*S,(H-119+k)*S],fill=(0,0,0,int(k*1.6)))
    im=Image.alpha_composite(im,shade); dr=ImageDraw.Draw(im)
    f=ImageFont.truetype(FS if i%2 else FB,int((40 if len(t)<12 else 32)*S)); fs=ImageFont.truetype(FL,13*S)
    tw=dr.textlength(t.upper() if i%3==0 else t,font=f); tt=t.upper() if i%3==0 else t
    dr.text(((W*S-tw)/2,(H-92)*S),tt,font=f,fill=(255,255,255,255))
    sw=dr.textlength(sub,font=fs); dr.text(((W*S-sw)/2,(H-40)*S),sub,font=fs,fill=(220,220,230,255))
    im.convert("RGB").resize((W,H),Image.LANCZOS).save("/home/claude/art/poster%02d.jpg"%i,quality=88)
# Übersicht zum Ansehen
sheet=Image.new("RGB",(8*200,2*300))
for i in range(16): sheet.paste(Image.open("/home/claude/art/poster%02d.jpg"%i).resize((200,300)),((i%8)*200,(i//8)*300))
sheet.save("/home/claude/art/sheet.jpg")
