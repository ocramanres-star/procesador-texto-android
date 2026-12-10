import pdfplumber, glob, os, sys
docs = sys.argv[1] if len(sys.argv)>1 else '/tmp/pos/docs'
lo = sys.argv[2] if len(sys.argv)>2 else '/tmp/pos/lo'
ok=bad=0
for f in sorted(glob.glob(docs+'/*.docx')):
    n=os.path.basename(f)[:-5]
    ours=[tuple(map(float,l.split())) for l in open(f'{docs}/{n}.imagenes.txt').read().split('\n') if l.strip()]
    pdf=pdfplumber.open(f'{lo}/{n}.pdf')
    theirs=[]
    for pi,pg in enumerate(pdf.pages):
        for im in pg.images: theirs.append((pi+1, im['x0'], im['top'], im['x1']-im['x0'], im['bottom']-im['top']))
    # match by size order
    res=[]
    worst=0
    import zipfile, re
    xml=zipfile.ZipFile(f).read('word/document.xml').decode()
    crops=re.findall(r'<a:srcRect l="(\d+)" t="(\d+)" r="(\d+)" b="(\d+)"/>',xml)
    if crops and len(ours)==1:
        l,t,r,b=[int(v)/100000 for v in crops[0]]
        p,x,y,w,h=ours[0]; W=w/(1-l-r); H=h/(1-t-b)
        ours=[(p,x-l*W,y-t*H,W,H)]
    for o in ours:
        cand=[t for t in theirs if abs(t[3]-o[3])<2 and abs(t[4]-o[4])<2] or theirs
        if not cand: res.append('FALTA'); worst=999; continue
        t=min(cand,key=lambda t:(t[0]!=o[0])*1000+abs(t[1]-o[1])+abs(t[2]-o[2]))
        d=max(abs(t[1]-o[1]),abs(t[2]-o[2])) + (1000 if t[0]!=o[0] else 0)
        worst=max(worst,d); res.append(f'nuestra p{int(o[0])} ({o[1]:.0f},{o[2]:.0f}) LO p{t[0]} ({t[1]:.0f},{t[2]:.0f})')
    status='OK ' if worst<=3 else 'MAL'
    if worst<=3: ok+=1
    else: bad+=1
    print(status, n, ' | '.join(res))
print('OK',ok,'MAL',bad)
