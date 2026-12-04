# Icône 512 px et bannière 1024x500 pour la fiche Play, dessinées avec Pillow
from PIL import Image, ImageDraw, ImageFont
import colorsys, math

TEAL=(15,124,123); WHITE=(255,255,255); BG=(14,26,28)

def bulb(d, cx, cy, s, fg=WHITE, note=TEAL):
    # même dessin que l'icône de l'appli (repère 108x108, centre 54,54) mis à l'échelle s
    P=lambda x,y:(cx+(x-54)*s, cy+(y-54)*s)
    d.ellipse([P(36,30),P(72,66)], fill=fg)
    d.polygon([P(40,57),P(68,57),P(64,68),P(44,68)], fill=fg)
    d.rectangle([P(45,71),P(63,75)], fill=fg)
    d.rounded_rectangle([P(47,77),P(61,82)], radius=3*s, fill=fg)
    # note de musique
    d.polygon([P(49,40),P(63,37),P(63,54),P(61,54),P(61,42),P(51,44),P(51,57),P(49,57)], fill=note)
    d.ellipse([P(45,53.5),P(52,60)], fill=note); d.ellipse([P(57,50.5),P(64,57)], fill=note)
    for sgn in (-1,1):
        for r in (1,2):
            x0=54+sgn*(25 if r==1 else 31)
            box=[P(x0-6*r,48-10-5*r),P(x0+6*r,48+10+5*r)]
            d.arc(box, start=(150 if sgn<0 else -30), end=(210 if sgn<0 else 30), fill=fg, width=int(3*s))

ico=Image.new("RGB",(512,512),TEAL); d=ImageDraw.Draw(ico)
bulb(d,256,256,512/108*0.95); ico.save("icone-512.png")

ban=Image.new("RGB",(1024,500),BG); d=ImageDraw.Draw(ban)
# halo arc-en-ciel derrière l'ampoule
for i in range(36):
    h=i/36; r,g,b=[int(c*255) for c in colorsys.hsv_to_rgb(h,0.9,1)]
    a=math.radians(i*10)
    x=250+150*math.cos(a); y=250+150*math.sin(a)
    d.ellipse([x-26,y-26,x+26,y+26], fill=(r,g,b))
d.ellipse([110,110,390,390], fill=TEAL)
bulb(d,250,250,2.2)
try:
    f1=ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",66)
    f2=ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",34)
except Exception:
    f1=f2=ImageFont.load_default()
d.text((450,180),"Hue Musique",font=f1,fill=WHITE)
d.text((454,275),"Tes lampes Hue dansent",font=f2,fill=(157,179,181))
d.text((454,320),"sur ta musique",font=f2,fill=(157,179,181))
ban.save("banniere-1024x500.png")
