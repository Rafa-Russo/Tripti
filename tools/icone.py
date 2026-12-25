# Gera o ícone: três painéis com uma paisagem só (pip install shapely).
import math
from shapely.geometry import box, Point, Polygon
W, V, H = 15.5, 3, 40
x0 = 54 - (3 * W + 2 * V) / 2; y0 = 54 - H / 2
fim = x0 + 3 * W + 2 * V
def onda(x): return 58 + 6.5 * math.sin((x - x0) / (fim - x0) * 2 * math.pi * .95 + .4)
xs = [x0 - 1 + i * .75 for i in range(int((fim - x0 + 2) / .75) + 2)]
faixa = Polygon([(x, onda(x)) for x in xs] + [(x, onda(x) + 3.2) for x in reversed(xs)])
sol = Point(x0 + 2 * W + V + .5, 45.5).buffer(6.6, 24)
d = ''
for k in range(3):
    p = box(x0 + k * (W + V), y0, x0 + k * (W + V) + W, y0 + H).difference(faixa).difference(sol)
    for g in getattr(p, 'geoms', [p]):
        for r in [g.exterior, *g.interiors]:
            d += 'M' + 'L'.join(f'{x:.2f},{y:.2f}' for x, y in list(r.coords)[:-1]) + 'Z'
open('app/src/main/res/drawable/icone_frente.xml', 'w').write(f'''<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path
        android:fillColor="#000000"
        android:fillType="evenOdd"
        android:pathData="{d}" />
</vector>
''')
open('/tmp/icone.svg', 'w').write(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="18 18 72 72" width="360" height="360"><defs><clipPath id="c"><circle cx="54" cy="54" r="36"/></clipPath></defs><g clip-path="url(#c)"><rect x="18" y="18" width="72" height="72" fill="#FFC533"/><path fill-rule="evenodd" d="{d}"/></g></svg>')
