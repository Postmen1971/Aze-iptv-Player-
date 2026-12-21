# Übersichtsbild für README (de/en/tr): Logo, Untertitel, 4 Bilder mit Rahmen und Beschriftung
import sys
from PIL import Image, ImageDraw, ImageFont, ImageFilter
SRC=sys.argv[1]; OUT=sys.argv[2]; LANG=sys.argv[3]
BG=(6,21,42); TEAL=(64,214,180)
FB="/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"; FL="/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
T={"de":("Live-TV · Filme · Serien · Fußball – ein Player für Fernseher, Fire TV, Tablet und Handy",
         ["Schnellmenü – alles mit einem Druck","Filme & Serien mit Covern","Entdecken – Filme zu jedem Thema","Fußball: Tore live eingeblendet"]),
   "en":("Live TV · Movies · Series · Football – one player for TV, Fire TV, tablet and phone",
         ["Quick menu – everything in one press","Movies & series with covers","Discover – movies for any topic","Football: live goal alerts"]),
   "tr":("Canlı TV · Filmler · Diziler · Futbol – TV, Fire TV, tablet ve telefon için tek oynatıcı",
         ["Hızlı menü – tek tuşla her şey","Kapaklı filmler ve diziler","Keşfet – her konuya film","Futbol: canlı gol bildirimi"])}
sub,caps=T[LANG]
W,H=1600,1216
im=Image.new("RGB",(W,H),BG); d=ImageDraw.Draw(im)
logo=Image.open(sys.argv[4]).convert("RGB")  # 960×540, Hintergrund wie BG
logo=logo.crop((120,90,900,450)).resize((440,203),Image.LANCZOS)
im.paste(logo,((W-440)//2,30))
f=ImageFont.truetype(FL,24); tw=d.textlength(sub,font=f); d.text(((W-tw)/2,248),sub,font=f,fill=(170,190,215))
files=["schnellmenue.jpg","filme.jpg","entdecken.jpg","liveticker-spiel.jpg"]
tw_,th_=704,396
pos=[(68,298),(828,298),(68,760),(828,760)]
fc=ImageFont.truetype(FB,28)
for (x,y),fn,cap in zip(pos,files,caps):
    shot=Image.open(f"{SRC}/{fn}").convert("RGB").resize((tw_,th_),Image.LANCZOS)
    mask=Image.new("L",(tw_,th_),0); ImageDraw.Draw(mask).rounded_rectangle([0,0,tw_-1,th_-1],22,fill=255)
    # weicher Schein hinter dem Rahmen
    glow=Image.new("RGB",(W,H),BG); gd=ImageDraw.Draw(glow); gd.rounded_rectangle([x-6,y-6,x+tw_+6,y+th_+6],26,fill=(20,90,90))
    glow=glow.filter(ImageFilter.GaussianBlur(10)); im=Image.composite(glow,im,Image.eval(glow.convert("L"),lambda v:255 if v>BG[2]+2 else 0)); d=ImageDraw.Draw(im)
    im.paste(shot,(x,y),mask)
    d=ImageDraw.Draw(im); d.rounded_rectangle([x-2,y-2,x+tw_+1,y+th_+1],24,outline=TEAL,width=3)
    cw=d.textlength(cap,font=fc); d.text((x+(tw_-cw)/2,y+th_+12),cap,font=fc,fill=(255,255,255))
im.save(OUT,quality=90)
