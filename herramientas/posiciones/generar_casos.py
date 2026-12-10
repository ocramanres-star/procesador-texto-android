import zipfile, io, struct, zlib, os, itertools, json
from PIL import Image
OUT='/tmp/pos/docs'; os.makedirs(OUT, exist_ok=True)
for f in os.listdir(OUT): os.remove(os.path.join(OUT,f))
W='http://schemas.openxmlformats.org/wordprocessingml/2006/main'
def png(w,h,color):
    im=Image.new('RGB',(w,h),color); b=io.BytesIO(); im.save(b,'PNG'); return b.getvalue()
LOREM=("Texto de relleno para comprobar la posición de las imágenes flotantes en la página. "*6).strip()
EMU=12700
def anchor(i, wrap, h, v, cx, cy, crop=None):
    hx = f'<wp:positionH relativeFrom="{h[0]}">' + (f'<wp:align>{h[1]}</wp:align>' if isinstance(h[1],str) else f'<wp:posOffset>{int(h[1]*EMU)}</wp:posOffset>') + '</wp:positionH>'
    vx = f'<wp:positionV relativeFrom="{v[0]}">' + (f'<wp:align>{v[1]}</wp:align>' if isinstance(v[1],str) else f'<wp:posOffset>{int(v[1]*EMU)}</wp:posOffset>') + '</wp:positionV>'
    behind = '1' if wrap=='behind' else '0'
    wr = {'square':'<wp:wrapSquare wrapText="bothSides"/>','tight':'<wp:wrapTight wrapText="bothSides"><wp:wrapPolygon edited="0"><wp:start x="0" y="0"/><wp:lineTo x="0" y="21600"/><wp:lineTo x="21600" y="21600"/><wp:lineTo x="21600" y="0"/><wp:lineTo x="0" y="0"/></wp:wrapPolygon></wp:wrapTight>',
          'topAndBottom':'<wp:wrapTopAndBottom/>','behind':'<wp:wrapNone/>','front':'<wp:wrapNone/>'}[wrap]
    src = f'<a:srcRect l="{crop[0]}" t="{crop[1]}" r="{crop[2]}" b="{crop[3]}"/>' if crop else ''
    return (f'<w:r><w:drawing><wp:anchor distT="0" distB="0" distL="114300" distR="114300" simplePos="0" relativeHeight="25165{8240+i}" behindDoc="{behind}" locked="0" layoutInCell="1" allowOverlap="1">'
      f'<wp:simplePos x="0" y="0"/>{hx}{vx}<wp:extent cx="{int(cx*EMU)}" cy="{int(cy*EMU)}"/><wp:effectExtent l="0" t="0" r="0" b="0"/>{wr}'
      f'<wp:docPr id="{i+1}" name="Imagen {i+1}"/><wp:cNvGraphicFramePr><a:graphicFrameLocks xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" noChangeAspect="1"/></wp:cNvGraphicFramePr>'
      f'<a:graphic xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture"><pic:pic xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">'
      f'<pic:nvPicPr><pic:cNvPr id="0" name="i{i}.png"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed="rIdImg{i}"/>{src}<a:stretch><a:fillRect/></a:stretch></pic:blipFill>'
      f'<pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="{int(cx*EMU)}" cy="{int(cy*EMU)}"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData></a:graphic></wp:anchor></w:drawing></w:r>')
def para(text, before=0, after=160, run_pre=''):
    return f'<w:p><w:pPr><w:spacing w:before="{before}" w:after="{after}" w:line="259" w:lineRule="auto"/></w:pPr>{run_pre}<w:r><w:t xml:space="preserve">{text}</w:t></w:r></w:p>'
def doc(name, images, anchor_para=2, nparas=8, before=0, cols=1, anchor_mid=False):
    body=[]
    imgs={}
    runs=''.join(anchor(k,*img) for k,img in enumerate(images))
    for p in range(nparas):
        if p==anchor_para:
            if anchor_mid:
                body.append(f'<w:p><w:pPr><w:spacing w:before="{before}" w:after="160"/></w:pPr><w:r><w:t xml:space="preserve">Inicio del párrafo con el ancla en medio </w:t></w:r>{runs}<w:r><w:t xml:space="preserve"> {LOREM}</w:t></w:r></w:p>')
            else:
                body.append(para(f'P{p}. '+LOREM, before, run_pre=runs))
        else: body.append(para(f'P{p}. '+LOREM, before))
    colsx = f'<w:cols w:num="{cols}" w:space="708"/>' if cols>1 else '<w:cols w:space="708"/>'
    d=(f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<w:document xmlns:w="{W}" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" '
       'xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"><w:body>'+''.join(body)+
       f'<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1417" w:right="1701" w:bottom="1417" w:left="1701" w:header="708" w:footer="708" w:gutter="0"/>{colsx}</w:sectPr></w:body></w:document>')
    styles=f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<w:styles xmlns:w="{W}"><w:docDefaults><w:pPrDefault><w:pPr><w:widowControl/></w:pPr></w:pPrDefault><w:rPrDefault><w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri"/><w:sz w:val="22"/></w:rPr></w:rPrDefault></w:docDefaults></w:styles>'
    rels='<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rIdS" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/><Relationship Id="rIdT" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/settings" Target="settings.xml"/>'+''.join(f'<Relationship Id="rIdImg{k}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/i{k}.png"/>' for k in range(len(images)))+'</Relationships>'
    ct='<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Default Extension="png" ContentType="image/png"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/><Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/><Override PartName="/word/settings.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.settings+xml"/></Types>'
    root='<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>'
    colors=[(200,40,40),(40,160,40),(40,40,200),(200,160,0)]
    with zipfile.ZipFile(f'{OUT}/{name}.docx','w',zipfile.ZIP_DEFLATED) as z:
        z.writestr('[Content_Types].xml',ct); z.writestr('_rels/.rels',root); z.writestr('word/document.xml',d)
        z.writestr('word/styles.xml',styles); z.writestr('word/settings.xml', f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<w:settings xmlns:w="{W}"><w:defaultTabStop w:val="708"/><w:compat><w:compatSetting w:name="compatibilityMode" w:uri="http://schemas.microsoft.com/office/word" w:val="15"/></w:compat></w:settings>'); z.writestr('word/_rels/document.xml.rels',rels)
        for k in range(len(images)): z.writestr(f'word/media/i{k}.png', png(60,40,colors[k%4]))

n=0
wraps=['square','tight','topAndBottom','behind','front']
H=[('column',36),('margin',72),('page',150),('character',20),('margin','center'),('margin','right'),('page','left'),('column','right')]
V=[('paragraph',10),('paragraph',0),('margin',100),('page',300),('line',5),('margin','bottom'),('page','center'),('margin','top')]
# 1) wraps x H x V subset
for wi,w in enumerate(wraps):
    for hi,h in enumerate(H):
        v=V[(hi+wi)%len(V)]
        doc(f'a{wi}{hi}_{w}_{h[0]}-{h[1]}_{v[0]}-{v[1]}', [(w,h,v,120,80)])
for vi,v in enumerate(V):
    doc(f'b{vi}_square_v_{v[0]}-{v[1]}', [('square',('column',100),v,100,70)])
# space before, anchor in middle, page 2, columns, crop, sizes, several images
doc('c1_espacioAntes_parrafo', [('square',('column',0),('paragraph',0),100,70)], before=480)
doc('c2_anclaEnMedio_caracter_linea', [('square',('character',0),('line',0),90,60)], anchor_mid=True)
doc('c3_pagina2_parrafo', [('square',('column',50),('paragraph',20),100,70)], anchor_para=10, nparas=16)
doc('c4_pagina2_margen', [('topAndBottom',('margin','center'),('margin',50),150,90)], anchor_para=11, nparas=16)
doc('c5_columnas_col', [('square',('column',10),('paragraph',10),80,60)], anchor_para=9, nparas=14, cols=2)
doc('c6_columnas_pagina', [('front',('page',300),('page',400),80,60)], anchor_para=1, nparas=10, cols=2)
doc('c7_recorte', [('square',('column',30),('paragraph',5),140,60,(10000,20000,15000,5000))])
doc('c8_grande', [('topAndBottom',('margin','center'),('paragraph',0),400,250)])
doc('c9_varias', [('square',('column',0),('paragraph',0),80,60),('square',('margin','right'),('paragraph',100),90,50),('behind',('page',20),('page',20),60,60)])
doc('c10_desplazNegativo', [('square',('column',-20),('paragraph',-15),100,70)], anchor_para=3)
print(len(os.listdir(OUT)))
