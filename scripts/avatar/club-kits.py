"""Render original club series panels in torso, thigh mesh and ankle space. Requires CairoSVG."""
from pathlib import Path
import re
import cairosvg

root = Path(__file__).resolve().parents[2] / 'app/src/main'
specs = (root/'java/com/runmoni/app/domain/RunningSet.kt').read_text()
out = root/'assets/avatars/sets'
ink = '#351e35'
white = '#fff8ee'

def path(d, fill='none', stroke='none', w=2, opacity=1):
    return f'<path d="{d}" fill="{fill}" stroke="{stroke}" stroke-width="{w}" opacity="{opacity}"/>'

def disc(x,y,r,color,edge='none'):
    return f'<circle cx="{x}" cy="{y}" r="{r}" fill="{color}" stroke="{edge}" stroke-width="2"/>'

def seam(d,color,w=2):
    return path(d,'none',color,w)

def save(part,s,shape,w=100,h=100):
    svg=f"""<svg xmlns="http://www.w3.org/2000/svg" width="{w*2}" height="{h*2}" viewBox="0 0 {w} {h}" stroke-linejoin="round" stroke-linecap="round">
    <defs><clipPath id="cut">{path(shape,'black')}</clipPath>
    <linearGradient id="light" x1="0" x2=".86" y1=".6" y2=".12">
    <stop stop-color="{ink}" stop-opacity=".56"/><stop offset=".26" stop-color="{ink}" stop-opacity=".25"/>
    <stop offset=".42" stop-color="{ink}" stop-opacity="0"/><stop offset=".79" stop-color="white" stop-opacity=".04"/>
    <stop offset="1" stop-color="white" stop-opacity=".42"/></linearGradient></defs>
    {path(shape,a,ink,6 if part!='shorts' else 0)}
    <g clip-path="url(#cut)">{s}{path(shape,'url(#light)')}</g></svg>"""
    cairosvg.svg2png(bytestring=svg.encode(),write_to=str(out/f'{idx}-{part}.png'))

for idstr,primary,secondary,accent in re.findall(r'\((\d+), "[^"]+", 0x(\w+), trim = 0x(\w+), detail = 0x(\w+)',specs):
    idx=int(idstr)
    a,b,c=['#'+x for x in (primary,secondary,accent)]
    shirt='M7 35 Q7 16 36 10 L65 11 Q94 21 96 52 Q95 65 89 74 L91 91 Q66 101 13 93 L13 80 L8 71 Z'
    if idx in (25,27,33,36,39,41):
        shirt='M4 43 Q3 15 34 9 L71 9 Q93 17 96 53 L92 72 Q99 83 88 90 L88 95 Q48 101 9 93 L9 86 Q1 85 5 72 Z'
    if idx in (26,28,29,31,37,40):
        shirt='M11 34 Q18 13 40 9 L67 12 Q92 26 96 51 L89 70 L96 92 Q60 99 12 94 Q18 77 11 64 Z'
    s=path('M0 16 Q56 42 30 79 L42 99 H0Z',ink,opacity=.32)
    s+=path('M88 59 L60 73 L83 68 L76 79 L93 72 M4 79 L47 86 L16 87',ink,opacity=.36)
    s+=seam('M8 88 Q51 97 95 88',ink,4)+seam('M9 87 Q51 95 96 87',b)
    # Bound neck and piping
    v=41 if idx in (29,38) else 30
    neck=f'M35 7 Q48 {v} 65 {v} Q73 {v-4} 74 9'
    s+=seam(neck,ink,11)+seam(neck,b,8)+seam(neck,c,2)+path(neck,'#ffc38d',ink,2)
    if idx==25:
        s+=seam('M4 23 L43 14 M39 48 H52 L39 76 M60 48 H73 L60 76',b,6)+path('M77 39 H89 L85 46 H73Z',c)
    elif idx==26:
        s+=path('M30 15 Q53 13 57 26 L54 74 L33 72 Q43 36 30 15',b,ink)
        s+=seam('M38 64 L53 66 M43 27 L48 59',a,3)+seam('M36 68 L53 70',c,4)
        s+=seam('M66 43 L85 40 L71 53',c,4)
    elif idx==27:
        s+=path('M0 42 L95 36 L94 47 L4 60Z',b,ink)+path('M1 48 L98 42 L100 93 H0Z','#d6f3ff',opacity=.55)
        s+=seam('M72 26 Q85 57 70 94',ink,6)+seam('M72 26 Q85 57 70 94',c,3)
        s+=seam('M9 71 L30 62 M36 60 L42 57 M83 29 L90 40',white,3)
    elif idx==28:
        s+=path('M0 42 L98 78 V60 L0 19Z',b)+seam('M0 50 L93 84',c,5)+seam('M53 50 L75 58',white,4)
    elif idx==29:
        s+=''.join(seam(f'M{x} 98 l4 -40',b,1) for x in range(15,90,7))
        s+=path('M63 49 L68 54 L78 48 L75 61 H65Z',c,ink)
    elif idx==30:
        s+=seam('M89 17 L16 90',ink,17)+seam('M89 17 L16 90',c,12)+seam('M80 25 L58 47',b,4)
        s+=path('M46 46 L58 56 L48 65 L36 55Z',b,ink,3)
    elif idx==31:
        for x in (45,78):
            s+=path(f'M{x-10} 19 l16 4 5 51 -24 5Z',c,ink)
            s+=path(f'M{x-8} 43 h17 v20 l-14 4Z',b,ink)+disc(x,40,6,white,ink)+seam(f'M{x-6} 54 l13 -3',ink)
        s+=seam('M53 46 H70 M55 67 H71',white,3)
    elif idx==32:
        s+=path('M0 39 Q32 62 67 42 Q92 30 105 42 V67 Q72 54 52 71 T0 63Z',b)
        s+=seam('M0 58 Q29 77 63 55 Q78 44 96 51',c,6)
    elif idx==33:
        for y in (29,48,67):
            s+=seam(f'M0 {y} q50 13 98 -1',b,4)+seam(f'M0 {y+4} q50 13 98 -1',white,4)
        s+=seam('M71 12 L78 94',b,6)+seam('M80 42 L81 54',c,5)
    elif idx==34:
        s+=disc(44,60,24,c)+path('M0 59 H99 V80 H0Z',b)+seam('M0 65 H89 M0 72 H90',a,3)
    elif idx==35:
        s+=seam('M86 16 L35 91 M16 66 H101',b,13)+seam('M86 16 L35 91 M16 66 H101',c,5)
    elif idx==36:
        s+=path('M8 0 H34 L60 29 L81 71 L37 40 L9 56Z',b)+seam('M80 24 L72 90 M12 57 L37 42',c,4)
    elif idx==37:
        s+=path('M32 57 H84 L78 82 H33Z',white,ink)+seam('M42 66 H68 M42 73 H60',a,4)+path('M70 82 L78 73 V82Z',b)
        s+=seam('M39 14 L72 52 L80 16',c,10)+seam('M39 14 L72 52 L80 16',white,2)
        s+=disc(72,54,14,b,ink)+disc(72,54,10,c,b)+path('M72 45 L75 52 L81 54 L75 57 L72 63 L69 56 L64 54 L69 51Z',white)
    elif idx==38:
        s+=seam('M26 10 L75 55 L96 55 M80 19 L35 90',b,9)+seam('M79 18 L32 90',c,2)
        s+=path('M44 51 Q15 35 27 59 L44 54 Q73 72 57 48Z',c,ink)+seam('M44 53 L28 83 M44 53 L54 73',c,6)
    elif idx==39:
        s+=path('M0 6 L73 50 L98 21 V63 L67 78 L0 46Z',b)+seam('M0 47 L65 83 L102 65',c,8)+seam('M70 25 L70 90',white,3)
    elif idx==40:
        s+=path('M25 13 L50 10 L68 32 L52 42Z',b,ink)+seam('M70 25 V59',c,5)
        s+=path('M40 70 Q59 65 95 66 L89 86 L39 84Z',c,ink,3)+seam('M45 74 H88',ink)+disc(78,77,3,b)
    elif idx==41:
        s+=path('M0 10 Q40 8 60 35 Q21 64 0 45Z',b,ink)+seam('M58 29 L62 65 M77 21 L82 51',ink,3)
        s+=disc(62,65,6,c,ink)+disc(82,51,5,c,ink)+seam('M20 74 L44 62 L69 74',b,5)
    elif idx==42:
        s+=path('M0 5 L80 31 L0 74Z',b,ink)
        s+=path('M68 19 L74 31 L88 33 L78 43 L80 57 L68 50 L55 56 L58 42 L48 32 L62 30Z',c,ink,3)
        s+=disc(65,35,4,white)+seam('M45 75 L85 57 M50 82 L67 73',b,3)
    save('top',s,shirt)
    # The shorts are a borderless fabric tile deformed with the near thigh.
    p=path('M0 0 H100 V100 H0Z',b if idx in (26,28,32,34,38,41) else a)
    p+=path('M0 0 H26 L42 85 L32 100 H0Z',ink,opacity=.45)
    p+=seam('M0 9 Q50 19 100 9',ink,12)+seam('M0 8 Q50 18 100 8',c,4)
    if idx in (30,31,40):
        p+=path('M27 27 L70 30 L67 72 L33 78Z',b,ink,4)+path('M27 28 L71 30 L60 47 L36 46Z',c,ink,3)+disc(50,39,4,white,ink)
    elif idx in (29,33,38,41):
        p+=''.join(path(f'M{x} 16 l2 75 -9 7Z',ink,opacity=.45) for x in range(26,100,14))
    elif idx in (27,32,39):
        p+=path('M0 14 Q38 75 100 72 V94 Q33 72 0 39Z',c,ink,3)
    else:
        p+=seam('M27 5 L36 65 L25 100',c,8)+seam('M36 15 L43 66 L32 100',white,3)
    p+=seam('M0 86 Q57 99 100 78',ink,9)+seam('M0 83 Q57 96 100 75',c,5)
    save('shorts',p,'M0 0 H100 V100 H0Z')
    shoe='M5 15 L8 6 Q20 20 35 11 L44 5 L63 20 Q93 18 96 32 Q93 48 47 45 L7 42 Q1 31 5 15Z'
    p=path('M0 30 Q61 40 99 26 V50 H0Z',white,ink,3)+seam('M5 39 L64 42 L90 37',b,4)
    p+=path('M5 10 L22 19 L28 31 L5 29Z',c,ink)+path('M30 29 L44 17 L50 21 L74 20 L43 32Z',b,ink)
    p+=seam('M34 13 L44 18 M41 10 L51 15 M50 13 L57 18',white,3)
    p+=seam('M9 13 L9 5 M68 26 L80 25',c,5)
    save('shoe',p,shoe,h=50)
