import glob,os
ok=bad=0
for f in sorted(glob.glob('/tmp/pos/moved/*.pedido.txt')):
    n=f[:-11]
    p,x,y,w,h=map(float,open(f).read().split())
    got=[tuple(map(float,l.split())) for l in open(n+'.imagenes.txt') if l.strip()]
    hit=[g for g in got if abs(g[3]-w)<1 and abs(g[4]-h)<1]
    g=hit[0] if hit else None
    good = g and g[0]==p and abs(g[1]-x)<0.6 and abs(g[2]-y)<0.6
    if good: ok+=1
    else: bad+=1; print('MAL', os.path.basename(n), 'pedido', (p,x,y), 'app', g)
print('app OK',ok,'MAL',bad)
