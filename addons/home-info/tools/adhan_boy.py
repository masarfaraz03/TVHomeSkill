"""Draws the boy of the adhan guide as SVG: his body, his hands, and a sheet of heads (each turn of the head by each mouth
opening), so the head can turn and the mouth move without a full picture for each pair.

    uv run --with pillow python tools/adhan_boy.py app/src/main/res/drawable-nodpi 660

The sheet's rows are the turns -3..3 (minus is towards the viewer's left, which is the boy's own right), its columns the
mouths. AdhanGuide.java holds the same numbers."""
import math, os, re, subprocess, sys
from PIL import Image
W, H = 600, 1180
CROP = (24, 60, 576, 1170)   # what the frames keep, in SVG units
N = 8
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"

DEFS = '''
<linearGradient id="skin" x1="0" y1="0" x2="0.25" y2="1"><stop offset="0" stop-color="#F6C79E"/><stop offset=".55" stop-color="#EBB085"/><stop offset="1" stop-color="#D8946A"/></linearGradient>
<radialGradient id="face" cx=".42" cy=".36" r=".75"><stop offset="0" stop-color="#FBD3AE"/><stop offset=".55" stop-color="#F0B88C"/><stop offset="1" stop-color="#D48F66"/></radialGradient>
<linearGradient id="neck" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#B9744F"/><stop offset="1" stop-color="#DE9F76"/></linearGradient>
<linearGradient id="robe" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#D5DCEA"/><stop offset=".22" stop-color="#FBFBFD"/><stop offset=".6" stop-color="#FFFFFF"/><stop offset="1" stop-color="#C4CDE0"/></linearGradient>
<linearGradient id="slv" x1="0" y1="0" x2=".3" y2="1"><stop offset="0" stop-color="#FFFFFF"/><stop offset=".55" stop-color="#F3F5FA"/><stop offset="1" stop-color="#BFC9DD"/></linearGradient>
<linearGradient id="vest" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#2FA79B"/><stop offset="1" stop-color="#136B6C"/></linearGradient>
<linearGradient id="vestR" x1="1" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#1C8482"/><stop offset="1" stop-color="#0F5C61"/></linearGradient>
<radialGradient id="cap" cx=".4" cy=".25" r=".85"><stop offset="0" stop-color="#FFFFFF"/><stop offset=".6" stop-color="#F1F3F8"/><stop offset="1" stop-color="#B9C3D8"/></radialGradient>
<linearGradient id="hair" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#1E1412"/><stop offset="1" stop-color="#4A3028"/></linearGradient>
<radialGradient id="iris" cx=".5" cy=".7" r=".65"><stop offset="0" stop-color="#A9683A"/><stop offset=".6" stop-color="#5E3319"/><stop offset="1" stop-color="#2C160B"/></radialGradient>
<radialGradient id="blush"><stop offset="0" stop-color="#F0735F" stop-opacity=".5"/><stop offset="1" stop-color="#F0735F" stop-opacity="0"/></radialGradient>
<linearGradient id="mouth" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#4A0F16"/><stop offset="1" stop-color="#8C2530"/></linearGradient>
<linearGradient id="shoe" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#9A6238"/><stop offset="1" stop-color="#5C351B"/></linearGradient>
<filter id="b4" x="-50%" y="-50%" width="200%" height="200%"><feGaussianBlur stdDeviation="4"/></filter>
<filter id="b9" x="-50%" y="-50%" width="200%" height="200%"><feGaussianBlur stdDeviation="9"/></filter>
<filter id="b16" x="-50%" y="-50%" width="200%" height="200%"><feGaussianBlur stdDeviation="16"/></filter>
'''

# The viewer's left arm and hand (his right, palm to the front, thumb to the ear); the other side is its mirror.
SLEEVE = "M 226 500 C 190 502 160 520 134 546 L 160 446 L 82 434 C 60 492 38 556 38 596 C 40 646 92 654 134 636 C 170 622 196 616 222 628 Z"
def finger(x0, y0, x1, y1, w):
    dx, dy = x1 - x0, y1 - y0
    L = (dx*dx + dy*dy) ** .5
    nx, ny = -dy / L, dx / L
    s = ''.join(f'<path d="M {x0+dx*f-nx*w*.24:.1f} {y0+dy*f-ny*w*.24:.1f} q {nx*w*.24+dx/L*2:.1f} {ny*w*.24+dy/L*2:.1f} {nx*w*.48:.1f} {ny*w*.48:.1f}" stroke="#C57F58" stroke-width="2.4" fill="none" stroke-linecap="round" opacity=".8"/>' for f in (.36, .70))
    return (f'<line x1="{x0}" y1="{y0}" x2="{x1}" y2="{y1}" stroke="#B26B47" stroke-width="{w+5}" stroke-linecap="round"/>'
            f'<line x1="{x0}" y1="{y0}" x2="{x1}" y2="{y1}" stroke="#F0B98F" stroke-width="{w}" stroke-linecap="round"/>'
            f'<line x1="{x0-w*.16}" y1="{y0}" x2="{x1-w*.16}" y2="{y1+1}" stroke="#FBD6B4" stroke-width="{w*.42}" stroke-linecap="round" opacity=".75"/>' + s)
def arm():
    return f'''
<path d="{SLEEVE}" fill="url(#slv)"/>
<clipPath id="sc"><path d="{SLEEVE}"/></clipPath>
<g clip-path="url(#sc)"><path d="M 30 600 C 60 668 130 656 226 634 L 226 670 L 30 670 Z" fill="#8E9DBE" opacity=".55" filter="url(#b9)"/>
<path d="M 134 548 C 112 566 98 580 92 602" stroke="#9AA8C6" stroke-width="7" fill="none" filter="url(#b4)"/>
<path d="M 128 566 C 116 584 112 600 116 616" stroke="#A9B5CF" stroke-width="5" fill="none" filter="url(#b4)"/>
<path d="M 160 446 L 134 548" stroke="#8E9DBE" stroke-width="16" fill="none" filter="url(#b9)" opacity=".7"/></g>
<path d="M 98 392 L 90 446 L 146 454 L 150 392 Z" fill="url(#neck)"/>
<g transform="rotate(8 121 441)"><rect x="76" y="426" width="90" height="28" rx="12" fill="#FFFFFF"/><rect x="76" y="440" width="90" height="14" rx="7" fill="#C9D2E4" opacity=".7"/><path d="M 84 434 H 158" stroke="#D9A441" stroke-width="3.5" stroke-dasharray="7 5" stroke-linecap="round"/></g>'''
def hand():
    f = finger(92, 352, 72, 282, 21) + finger(110, 344, 98, 254, 22.5) + finger(130, 342, 129, 244, 23) + finger(150, 348, 160, 262, 22)
    return f + '''
<path d="M 82 346 C 90 332 152 330 162 344 C 170 366 164 392 152 408 C 140 418 106 418 96 406 C 82 390 76 366 82 346 Z" fill="#B26B47"/>
<path d="M 84.500 348 C 92 334 151 333 159.500 346 C 166 366 161 390 150 405 C 139 415 107 415 98 404 C 85 389 79 366 84.500 348 Z" fill="url(#skin)"/>
<path d="M 86 352 C 96 338 148 336 158 348 L 158 336 L 86 336 Z" fill="#F0B98F"/>
<ellipse cx="108" cy="386" rx="15" ry="19" fill="#FBD3AE" opacity=".6" filter="url(#b4)"/>
<path d="M 92 364 C 108 356 128 358 140 366" stroke="#C57F58" stroke-width="2.800" fill="none" stroke-linecap="round" opacity=".8"/>
<path d="M 98 378 C 112 372 124 374 134 384" stroke="#C57F58" stroke-width="2.400" fill="none" stroke-linecap="round" opacity=".6"/>
<path d="M 142 402 C 158 398 170 384 184 362" stroke="#B26B47" stroke-width="29" fill="none" stroke-linecap="round"/>
<path d="M 138 402 C 156 398 170 384 184 362" stroke="#F0B98F" stroke-width="24" fill="none" stroke-linecap="round"/>
<path d="M 146 394 C 158 390 170 377 180 360" stroke="#FBD6B4" stroke-width="8" fill="none" stroke-linecap="round" opacity=".7"/>
<path d="M 134 378 C 144 382 148 392 146 404" stroke="#C57F58" stroke-width="2.600" fill="none" stroke-linecap="round" opacity=".7"/>'''

def eye(x, o, flip=False, t=0):
    s = -1 if x < 300 else 1
    g = -1 if flip else 1   # the glints stay on the side of the light
    q = x - s*3*(1-t) - 7*t   # he looks where he turns
    return f'''
<clipPath id="e{x}"><ellipse cx="{x}" cy="306" rx="27" ry="{31 - 3*o}"/></clipPath>
<ellipse cx="{x}" cy="306" rx="27" ry="{31 - 3*o}" fill="#FFFFFF"/>
<g clip-path="url(#e{x})"><ellipse cx="{x}" cy="276" rx="32" ry="14" fill="#9C7C7C" opacity=".45" filter="url(#b4)"/>
<circle cx="{q}" cy="{307 - 3*o}" r="21" fill="url(#iris)"/><circle cx="{q}" cy="{307 - 3*o}" r="10.500" fill="#130805"/>
<circle cx="{q - 10*g}" cy="{298 - 3*o}" r="7" fill="#FFF"/><circle cx="{q + 8*g}" cy="{317 - 3*o}" r="3.500" fill="#FFF" opacity=".75"/></g>
<path d="M {x-29} {300} C {x-22} {270+3*o} {x+22} {270+3*o} {x+29} {300}" stroke="#2A1814" stroke-width="7" fill="none" stroke-linecap="round"/>
<path d="M {x+s*27} 296 q {s*7} -3 {s*10} -9" stroke="#2A1814" stroke-width="5" fill="none" stroke-linecap="round"/>
<path d="M {x-19} {334-2*o} Q {x} {342-2*o} {x+19} {334-2*o}" stroke="#C57F58" stroke-width="2.500" fill="none" stroke-linecap="round" opacity=".6"/>
<path d="M {x-s*20} {250-11*o} C {x-s*4} {241-13*o} {x+s*16} {243-12*o} {x+s*31} {258-8*o}" stroke="#33211B" stroke-width="9" fill="none" stroke-linecap="round"/>'''

def mouth(o, k):
    top = 380
    if k == 0:
        return f'<path d="M 268 {top+4} C 284 {top+17} 316 {top+17} 332 {top+4}" stroke="#8E3B33" stroke-width="6" fill="none" stroke-linecap="round"/><path d="M 286 {top+24} Q 300 {top+30} 314 {top+24}" stroke="#C57F58" stroke-width="4" fill="none" stroke-linecap="round" opacity=".5"/>'
    w, h = 27 + 13*o, 10 + 66*o
    d = f"M {300-w} {top+h*.24} C {300-w*.8} {top-6*o-2} {300-w*.3} {top-3*o} 300 {top-3*o+1} C {300+w*.3} {top-3*o} {300+w*.8} {top-6*o-2} {300+w} {top+h*.24} C {300+w*1.02} {top+h*.72} {300+w*.6} {top+h} 300 {top+h} C {300-w*.6} {top+h} {300-w*1.02} {top+h*.72} {300-w} {top+h*.24} Z"
    return f'''<clipPath id="mc"><path d="{d}"/></clipPath><path d="{d}" fill="url(#mouth)" stroke="#B9574D" stroke-width="7" stroke-linejoin="round"/>
<g clip-path="url(#mc)"><ellipse cx="300" cy="{top+h*1.02}" rx="{w*.72}" ry="{h*.36}" fill="#EE7F83"/><ellipse cx="294" cy="{top+h*.86}" rx="{w*.35}" ry="{h*.09}" fill="#F9A9A8" opacity=".7"/>
<path d="M {300-w} {top-14} H {300+w} V {top+4+5*o} Q 300 {top+8+8*o} {300-w} {top+4+5*o} Z" fill="#FFFDF8"/></g>
<path d="M 284 {top+h+15} Q 300 {top+h+20} 316 {top+h+15}" stroke="#C57F58" stroke-width="4" fill="none" stroke-linecap="round" opacity=".5"/>'''

def wrap(inner):
    return f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}"><defs>{DEFS}</defs>{inner}</svg>'

def hands():
    return f'{hand()}<g transform="translate(600 0) scale(-1 1)">{hand()}</g>'

def body():
    robe = "M 232 486 C 214 494 202 510 200 540 C 198 700 176 900 158 1076 C 204 1098 396 1098 442 1076 C 424 900 402 700 400 540 C 398 510 386 494 368 486 Z"
    vestL = "M 250 478 C 222 488 202 498 199 540 C 200 640 192 730 184 800 C 214 814 252 818 282 812 C 284 700 280 590 250 478 Z"
    return f'''<ellipse cx="300" cy="1142" rx="190" ry="20" fill="#0B1A14" opacity=".38" filter="url(#b9)"/>
<g id="shoe1"><path d="M 226 1070 L 224 1118 L 280 1118 L 278 1070 Z" fill="url(#neck)"/><path d="M 196 1140 C 194 1112 222 1100 252 1102 C 280 1102 290 1118 288 1140 Z" fill="url(#skin)"/>
<path d="M 200 1128 C 212 1106 270 1100 288 1124 L 288 1136 L 198 1138 Z" fill="url(#shoe)"/><rect x="190" y="1134" width="102" height="14" rx="7" fill="#3E2413"/><path d="M 214 1120 C 232 1110 260 1110 274 1118" stroke="#D9A441" stroke-width="3" fill="none" stroke-dasharray="6 5" stroke-linecap="round"/></g>
<use href="#shoe1" transform="translate(600 0) scale(-1 1)"/>
<path d="{robe}" fill="url(#robe)"/><clipPath id="rc"><path d="{robe}"/></clipPath>
<g clip-path="url(#rc)"><g stroke="#93A2C2" fill="none" filter="url(#b9)" stroke-linecap="round"><path d="M 232 810 C 226 920 214 1000 210 1100" stroke-width="13" opacity=".75"/><path d="M 372 810 C 376 920 388 1000 392 1100" stroke-width="15" opacity=".85"/><path d="M 312 860 C 318 960 322 1010 326 1100" stroke-width="10" opacity=".6"/><path d="M 268 900 C 266 980 262 1040 262 1100" stroke-width="7" opacity=".5"/></g>
<path d="M 180 800 C 240 836 360 836 420 800 L 420 830 C 360 862 240 862 176 830 Z" fill="#7F8FB3" opacity=".6" filter="url(#b9)"/>
<path d="M 152 1058 C 204 1080 396 1080 448 1058" stroke="#D9A441" stroke-width="4" fill="none" stroke-dasharray="9 6" stroke-linecap="round" opacity=".9"/></g>
<path d="M 300 500 V 800" stroke="#B9C4DA" stroke-width="4"/><path d="M 290 500 V 700 H 310 V 500" fill="none" stroke="#CBD4E5" stroke-width="3"/>
<circle cx="300" cy="566" r="6" fill="#D9A441"/><circle cx="300" cy="614" r="6" fill="#D9A441"/><circle cx="300" cy="662" r="6" fill="#D9A441"/>
{arm()}<g transform="translate(600 0) scale(-1 1)">{arm().replace('id="sc"','id="sc2"').replace('#sc)','#sc2)')}</g>
<g><path d="{vestL}" fill="url(#vest)"/><g transform="translate(600 0) scale(-1 1)"><path d="{vestL}" fill="url(#vestR)"/></g>
<path d="M 250 478 C 280 590 284 700 282 812" stroke="#D9A441" stroke-width="4.500" fill="none"/><path d="M 350 478 C 320 590 316 700 318 812" stroke="#D9A441" stroke-width="4.500" fill="none"/>
<path d="M 212 540 C 212 630 206 720 200 780" stroke="#7FE0D2" stroke-width="9" fill="none" opacity=".35" filter="url(#b4)"/>
<path d="M 206 706 q 26 9 52 7" stroke="#0E5458" stroke-width="5" fill="none" stroke-linecap="round"/><path d="M 394 706 q -26 9 -52 7" stroke="#0A454A" stroke-width="5" fill="none" stroke-linecap="round"/></g>
<path d="M 262 420 L 258 486 C 272 512 328 512 342 486 L 338 420 Z" fill="url(#neck)"/>
<path d="M 250 476 C 256 500 280 516 300 518 C 320 516 344 500 350 476 L 358 490 C 350 520 322 536 300 538 C 278 536 250 520 242 490 Z" fill="#FFFFFF"/><path d="M 242 492 C 250 521 278 537 300 539 C 322 537 350 521 358 492" stroke="#B4C0D8" stroke-width="3" fill="none"/>'''

R = 116   # the head as a cylinder, for where a feature goes when it turns
FULL = 34  # degrees at the full turn
def turned(x, t):
    """Where a feature at x on the front of the head goes at turn t (0 front, 1 full, towards the viewer's left), and its width."""
    a0 = math.asin(max(-1, min(1, (x - 300) / R))); a = a0 - math.radians(FULL) * t
    return 300 + R * math.sin(a), max(.05, math.cos(a) / math.cos(a0)), a
def place(inner, x, t, dx=0):
    X, w, _ = turned(x, t)
    return f'<g transform="translate({X+dx:.2f} 0) scale({w:.4f} 1) translate({-x} 0)">{inner}</g>'
def mix(a, b, t):
    """Two paths with the same commands, blended."""
    na = [float(v) for v in re.findall(r'-?[0-9.]+', a)]; nb = iter(float(v) for v in re.findall(r'-?[0-9.]+', b)); ia = iter(na)
    return re.sub(r'-?[0-9.]+', lambda m: f'{(lambda p, q: p + (q - p) * t)(next(ia), next(nb)):.2f}', a)

def head(k, turn):
    """The head at a turn of -1 (viewer's left) to 1; the right side is the left one mirrored, with the light kept where it is."""
    o = k / (N - 1)
    j = 34 * o
    t = abs(turn); m = turn > 0
    light = 344 if m else 256
    face0 = f"M 188 268 C 184 150 416 150 412 268 C 415 330 404 {382+j*.5} 368 {418+j*.9} C 342 {444+j} 258 {444+j} 232 {418+j*.9} C 196 {382+j*.5} 185 330 188 268 Z"
    face1 = f"M 189 268 C 184 150 414 150 408 268 C 408 330 396 {372+j*.4} 356 {408+j*.8} C 318 {442+j} 236 {448+j} 211 {420+j*.9} C 187 {386+j*.5} 180 330 189 268 Z"
    face = mix(face0, face1, t)
    kufi = "M 186 232 C 176 130 226 76 300 74 C 374 76 424 130 414 232 C 380 202 220 202 186 232 Z"
    band = "M 186 236 C 183 214 183 200 185 184 C 224 152 376 152 415 184 C 417 200 417 214 414 236 C 380 206 220 206 186 236 Z"
    hair0 = "M 186 222 C 184 260 186 284 194 304 C 200 290 202 270 212 252 C 222 244 232 240 240 226 C 248 240 262 238 276 224 C 286 238 304 238 314 222 C 326 238 344 238 354 224 C 362 240 378 244 388 252 C 398 270 400 290 406 304 C 414 284 416 260 414 222 C 380 196 220 196 186 222 Z"
    # Turned: the far temple goes out of sight, the near one comes round with the hair in front of and behind the ear.
    hair1 = "M 186 222 C 185 230 186 238 187 246 C 188 244 189 240 190 236 C 192 234 194 232 197 226 C 202 238 212 238 222 224 C 232 238 246 238 258 222 C 270 238 290 238 304 224 C 316 240 334 244 346 252 C 356 270 360 292 366 312 C 378 296 400 280 414 222 C 380 196 220 196 186 222 Z"
    hair = mix(hair0, hair1, t)
    dia = ''
    for i in range(-9, 18):   # the band's pattern goes round the cap
        x0 = 206 + 23.5 * i
        a0 = (i - 4) * 23.5 / 100          # the angle round the cap
        a = a0 - math.radians(FULL) * t
        front = 206 + i * 23.5 if 0 <= i <= 8 else None
        x = 300 + 116 * math.sin(a)
        w = math.cos(a)
        if t == 0:
            if front is None: continue
            x, w = front, 1
        else:
            if abs(a) > 1.25: continue
        y = 205 - 17 * (1 - ((x - 300) / 94) ** 2) - 9
        dia += f'<path d="M {x:.2f} {y-9:.2f} l {8*w:.2f} 9 l {-8*w:.2f} 9 l {-8*w:.2f} -9 Z" fill="{"#1F8F88" if i % 2 else "#D9A441"}"/>'
    seam = lambda x: (lambda X: f'M 300 78 C {300+(X-300)*.68:.1f} 98 {X+(300-X)*.04:.1f} 130 {X:.1f} 158')(turned(x, t)[0])
    ear = '<ellipse cx="186" cy="318" rx="26" ry="35" fill="url(#skin)"/><path d="M 176 300 C 166 312 170 334 184 338" stroke="#B9704B" stroke-width="5" fill="none" stroke-linecap="round" opacity=".7"/>'
    near = f'<g transform="translate({600 - 24*t:.1f} 0) scale(-1 1)">{ear}</g>'
    far = f'<g transform="translate({22*t:.1f} 0)">{ear}</g>'
    # The back of the head, seen behind the near ear once it turns.
    back = f'<path d="M 340 222 L 414 222 C {416+3*t:.1f} 280 {414+2*t:.1f} 326 {396+4*t:.1f} 356 L 340 350 Z" fill="url(#hair)" opacity="{min(1, t*3):.2f}"/>' if t else ''
    nose = '<path d="M 288 350 C 292 360 308 360 312 350" stroke="#BC6F49" stroke-width="5" fill="none" stroke-linecap="round"/><ellipse cx="297" cy="338" rx="9" ry="6" fill="#FFE3C6" opacity=".8" filter="url(#b4)"/>'
    side = f'<path d="M {turned(300,t)[0]+12:.1f} 300 C {turned(300,t)[0]+4:.1f} 322 {turned(300,t)[0]-14:.1f} 336 {turned(300,t)[0]-15:.1f} 347" stroke="#BC6F49" stroke-width="4" fill="none" stroke-linecap="round" opacity="{.55*t:.2f}"/>' if t else ''
    bx, bw, _ = turned(228, t); cx, cw, _ = turned(372, t)
    ns = turned(300, t)[0]
    g = f'''<clipPath id="nc"><path d="M 262 420 L 258 486 C 272 512 328 512 342 486 L 338 420 Z"/><path d="M 250 476 C 256 500 280 516 300 518 C 320 516 344 500 350 476 L 358 490 C 350 520 322 536 300 538 C 278 536 250 520 242 490 Z"/></clipPath><g clip-path="url(#nc)"><ellipse cx="{300-20*t:.1f}" cy="{462+j}" rx="84" ry="20" fill="#5E2F1C" opacity=".4" filter="url(#b9)"/></g>
{far}{back}{near if t == 0 else ''}
<path d="{face}" fill="url(#face)"/><clipPath id="fc"><path d="{face}"/></clipPath>
<g clip-path="url(#fc)"><path d="M 184 220 C 260 196 340 196 416 220 L 416 252 C 350 226 250 226 184 252 Z" fill="#8A4B30" opacity=".5" filter="url(#b9)"/>
<ellipse cx="{bx:.1f}" cy="{362+j*.3}" rx="{36*max(bw,.3):.1f}" ry="26" fill="url(#blush)"/><ellipse cx="{cx:.1f}" cy="{362+j*.3}" rx="{36*min(cw,1.15):.1f}" ry="26" fill="url(#blush)"/>
<path d="{mix(f'M 412 268 C 415 330 404 382 368 {418+j} C 342 {444+j} 300 {444+j} 280 {440+j}', f'M 408 268 C 408 330 396 372 356 {408+j} C 318 {442+j} 270 {446+j} 250 {444+j}', t)}" stroke="#B9683F" stroke-width="16" fill="none" opacity=".35" filter="url(#b9)"/></g>
<path d="{hair}" fill="url(#hair)"/>
{near if t else ''}
<path d="{kufi}" fill="url(#cap)"/><path d="{band}" fill="#FFFFFF"/><path d="{band}" fill="url(#cap)" opacity=".7"/>{dia}
<path d="M 186 184 C 224 152 376 152 414 184" stroke="#C3CCDF" stroke-width="4" fill="none"/><path d="M 187 232 C 220 204 380 204 413 232" stroke="#D9A441" stroke-width="4" fill="none"/>
<path d="{seam(244)} {seam(356)} {seam(300)}" stroke="#CDD5E5" stroke-width="3" fill="none"/>
<ellipse cx="{light}" cy="112" rx="30" ry="14" transform="rotate({32 if m else -32} {light} 112)" fill="#FFF" opacity=".9" filter="url(#b4)"/>
<g clip-path="url(#fc)">{place(eye(250, o, m, t), 250, t, 5*t)}</g>{place(eye(350, o, m, t), 350, t)}
{side}{place(nose, 300, t, -9*t)}
{'<g clip-path="url(#fc)">' if t else '<g>'}{place(mouth(o, k), 300, t, 13*t)}</g>'''
    return f'<g transform="translate(600 0) scale(-1 1)">{g}</g>' if m else g

TURNS = 3                       # pictures from the front to the full turn, each side
HEAD = (158, 66, 442, 542)      # what a head keeps, in SVG units

def shot(inner, box, size):
    open('f.html', 'w').write('<body style="margin:0">' + wrap(inner))
    subprocess.run([CHROME, '--headless', '--disable-gpu', '--hide-scrollbars', '--default-background-color=00000000',
                    f'--window-size={W},{H}', '--force-device-scale-factor=2', f'--screenshot={os.getcwd()}/f.png', f'file://{os.getcwd()}/f.html'],
                   stderr=subprocess.DEVNULL, timeout=60)
    im = Image.open('f.png').convert('RGBA').convert('RGBa')
    return im.crop(tuple(2 * v for v in box)).resize(size, Image.LANCZOS).convert('RGBA')

if __name__ == '__main__':
    out = sys.argv[1]
    h = int(sys.argv[2]); scale = h / (CROP[3] - CROP[1]); w = round((CROP[2] - CROP[0]) * scale)
    hw, hh = round((HEAD[2] - HEAD[0]) * scale), round((HEAD[3] - HEAD[1]) * scale)
    save = dict(quality=90, method=6)
    shot(body(), CROP, (w, h)).save(f'{out}/adhan_boy_body.webp', **save)
    shot(hands(), CROP, (w, h)).crop((0, 0, w, h // 2)).save(f'{out}/adhan_boy_hands.webp', **save)
    sheet = Image.new('RGBA', (hw * N, hh * (2 * TURNS + 1)))
    for r in range(2 * TURNS + 1):
        for k in range(N): sheet.paste(shot(head(k, (r - TURNS) / TURNS), HEAD, (hw, hh)), (k * hw, r * hh))
    sheet.save(f'{out}/adhan_boy_heads.webp', **save)
    print('head', hw, hh, 'body', w, h)
