import zipfile, sys
M='xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math"'
W='xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"'
RPR='<w:rPr><w:rFonts w:ascii="Cambria Math" w:hAnsi="Cambria Math"/></w:rPr>'
def r(t, sty=None):
    pr = f'<m:rPr><m:sty m:val="{sty}"/></m:rPr>' if sty else ''
    sp = ' xml:space="preserve"' if t.strip()!=t else ''
    return f'<m:r>{pr}{RPR}<m:t{sp}>{t}</m:t></m:r>'
def e(*xs,tag='e'): return f'<m:{tag}>'+''.join(xs)+f'</m:{tag}>'
def sup(b,s): return '<m:sSup>'+e(b)+e(s,tag='sup')+'</m:sSup>'
def sub(b,s): return '<m:sSub>'+e(b)+e(s,tag='sub')+'</m:sSub>'
def subsup(b,s,p): return '<m:sSubSup>'+e(b)+e(s,tag='sub')+e(p,tag='sup')+'</m:sSubSup>'
def f(n,d): return '<m:f>'+e(n,tag='num')+e(d,tag='den')+'</m:f>'
def rad(x,deg=None):
    pr='<m:radPr><m:degHide m:val="1"/></m:radPr>' if deg is None else ''
    return '<m:rad>'+pr+e(deg or '',tag='deg')+e(x)+'</m:rad>'
def nary(ch,s,p,x,loc='undOvr'):
    c = f'<m:chr m:val="{ch}"/>' if ch!='∫' else ''
    return f'<m:nary><m:naryPr>{c}<m:limLoc m:val="{loc}"/></m:naryPr>'+e(s,tag='sub')+e(p,tag='sup')+e(x)+'</m:nary>'
def d(*items,beg=None,end=None):
    pr=''
    if beg is not None or end is not None:
        pr='<m:dPr>'+(f'<m:begChr m:val="{beg}"/>' if beg is not None else '')+(f'<m:endChr m:val="{end}"/>' if end is not None else '')+'</m:dPr>'
    return '<m:d>'+pr+''.join(e(i) for i in items)+'</m:d>'
def mat(rows):
    return '<m:m>'+''.join('<m:mr>'+''.join(e(c) for c in row)+'</m:mr>' for row in rows)+'</m:m>'
def func(n,x): return '<m:func>'+e(n,tag='fName')+e(x)+'</m:func>'
def limlow(b,l): return '<m:limLow>'+e(b)+e(l,tag='lim')+'</m:limLow>'
def acc(x,ch): return f'<m:acc><m:accPr><m:chr m:val="{ch}"/></m:accPr>'+e(x)+'</m:acc>'
def bar(x): return '<m:bar><m:barPr><m:pos m:val="top"/></m:barPr>'+e(x)+'</m:bar>'
def omath(*xs): return '<m:oMath>'+''.join(xs)+'</m:oMath>'
def para(*xs): return '<w:p>'+''.join(xs)+'</w:p>'
def text(t): return f'<w:r><w:t xml:space="preserve">{t}</w:t></w:r>'
def disp(*xs): return para('<m:oMathPara>'+omath(*xs)+'</m:oMathPara>')

body = [
 para(text('Una ecuación en línea: '), omath(sup(r('x'),r('2')),r('+'),sup(r('y'),r('2')),r('='),sup(r('r'),r('2'))), text(' dentro del párrafo.')),
 para(text('Fórmula de la ecuación de segundo grado:')),
 disp(r('x='), f(r('−b±')+rad(sup(r('b'),r('2'))+r('−4ac')), r('2a'))),
 para(text('Suma de los primeros números:')),
 disp(nary('∑', r('i=1'), r('n'), r('i')), r('='), f(r('n')+d(r('n+1')), r('2'))),
 para(text('Integral de Gauss:')),
 disp(nary('∫', r('0'), r('∞'), sup(r('e'),r('−')+sup(r('x'),r('2')))+r('dx'), 'subSup'), r('='), f(rad(r('π')), r('2'))),
 para(text('Matriz y límite:')),
 disp(r('A='), d(mat([[r('a'),r('b')],[r('c'),r('d')]])), r(',  '), func(limlow(r('lim','p'), r('n→∞')), sup(d(r('1+')+f(r('1'),r('n'))), r('n'))), r('=e')),
 para(text('Acentos, raíz cúbica y funciones:')),
 disp(acc(r('x'),'̂'), r('+'), acc(r('v'),'⃗'), r('+'), bar(r('AB')), r('+'), rad(r('8'), r('3')), r('+'), func(r('sin','p'), r('θ')), r('+'), func(sup(r('cos','p'),r('2')), r('θ')), r('=1+'), sub(r('a'),r('ij'))),
 para(text('Fin.')),
]
doc = f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<w:document {W} {M}><w:body>'+''.join(body)+'<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1417" w:right="1701" w:bottom="1417" w:left="1701" w:header="708" w:footer="708" w:gutter="0"/></w:sectPr></w:body></w:document>'
ct='<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>'
rels='<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>'
with zipfile.ZipFile(sys.argv[1],'w',zipfile.ZIP_DEFLATED) as z:
    z.writestr('[Content_Types].xml',ct); z.writestr('_rels/.rels',rels); z.writestr('word/document.xml',doc)
