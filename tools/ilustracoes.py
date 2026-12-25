# Desenha as paisagens usadas nas imagens do README (pip install cairocffi). Saída em /tmp.
import cairocffi as c, random, math, sys
def cena(W,H,sem,cores,sol,arq):
    s=c.ImageSurface(c.FORMAT_RGB24,W,H); g=c.Context(s); r=random.Random(sem)
    L=c.LinearGradient(0,0,0,H*.72)
    for i,k in enumerate(cores): L.add_color_stop_rgb(i/(len(cores)-1),*k)
    g.set_source(L); g.paint()
    sx,sy,sr=sol[0]*W,sol[1]*H,sol[2]*H
    R=c.RadialGradient(sx,sy,sr*.6,sx,sy,sr*5); R.add_color_stop_rgba(0,1,.93,.75,.55); R.add_color_stop_rgba(1,1,.8,.6,0); g.set_source(R); g.paint()
    g.arc(sx,sy,sr,0,7); g.set_source_rgb(1,.95,.82); g.fill()
    base=cores[-1]
    for n in range(4):   # serras
        t=(n+1)/5; y0=H*(.50+.06*n); g.move_to(0,H)
        ph=[r.random()*9 for _ in range(5)]
        for x in range(0,W+20,20):
            u=x/H; g.line_to(x,y0-H*.10*(1-t*.5)*sum(math.sin(u*(1.3*1.9**k)+ph[k])/1.8**k for k in range(5)))
        g.line_to(W,H); g.close_path(); d=(.10,.12,.24)
        g.set_source_rgb(*[base[i]*(1-t)*.85+d[i]*t for i in range(3)]); g.fill()
    x=-20   # predios
    while x<W:
        w=r.uniform(.05,.13)*H; h=r.uniform(.12,.42)*H*(.75+.35*math.sin(x/W*9)); y=H-h
        q=r.uniform(.03,.065); g.rectangle(x,y,w+1,h); g.set_source_rgb(q,q*1.1,q*1.9); g.fill()
        if r.random()<.3: g.rectangle(x+w*.45,y-H*.05,H*.003,H*.05); g.fill()
        cw,ch=H*.0105,H*.015; yy=y+ch
        while yy<H-ch:
            xx=x+cw
            while xx<x+w-cw*1.3:
                if r.random()<.33:
                    k=r.uniform(.55,1); g.rectangle(xx,yy,cw*.62,ch*.62); g.set_source_rgb(k,k*.8,k*.45); g.fill()
                xx+=cw*1.25
            yy+=ch*1.3
        x+=w+r.choice([0,0,.01])*H
    s.write_to_png(arq)
cena(6000,2667,4,[(.09,.12,.33),(.45,.25,.50),(.93,.48,.40),(.99,.78,.52)],(.58,.44,.05),'/tmp/pan.png')
cena(4000,3000,11,[(.05,.20,.32),(.18,.48,.56),(.66,.80,.72),(.97,.90,.72)],(.3,.34,.045),'/tmp/a.png')
cena(3000,4000,21,[(.10,.07,.20),(.38,.12,.30),(.85,.30,.28),(.98,.62,.36)],(.62,.46,.05),'/tmp/b.png')
