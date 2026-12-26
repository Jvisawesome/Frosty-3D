import zipfile,json,collections,os,re,subprocess,time
import xml.etree.ElementTree as ET
os.makedirs('probe',exist_ok=True)
G={};T=collections.Counter();im={}
with zipfile.ZipFile('/tmp/m.zip') as z:
    n=next(n for n in z.namelist() if n.lower().endswith('metadata.xml'))
    for _,el in ET.iterparse(z.open(n)):
        if el.tag=='Game':
            if el.findtext('Platform')=='Nintendo 3DS': G[el.findtext('DatabaseID')]=[el.findtext('Name') or '']
            el.clear()
        elif el.tag=='GameAlternateName':
            i=el.findtext('DatabaseID')
            if i in G: G[i].append(el.findtext('AlternateName') or '')
            el.clear()
        elif el.tag=='GameImage':
            i=el.findtext('DatabaseID')
            if i in G:
                t=el.findtext('Type'); T[t]+=1; im.setdefault(i,[]).append([t,el.findtext('Region') or 'World',el.findtext('FileName')])
            el.clear()
print(len(G),T.most_common())
json.dump({i:{'n':G[i],'i':[x for x in im.get(i,[]) if x[0].startswith('Cart') or x[0] in('Box - Front','Fanart - Cart - Front','Fanart - Box - Front')]} for i in G},open('probe/lb.json','w'))
try:
    z=zipfile.ZipFile('/tmp/t.zip'); out={}
    for _,el in ET.iterparse(z.open(z.namelist()[0])):
        if el.tag=='game':
            out[el.findtext('id')]=[el.findtext('type'),el.findtext('region'),[ (l.get('lang'),l.findtext('title')) for l in el.findall('locale')]]; el.clear()
    print('tdb',len(out)); json.dump(out,open('probe/tdb.json','w'))
except Exception as e: print('tdb failed',e, open('/tmp/t.zip','rb').read(200))
def st(u,save=None):
    r=subprocess.run(['curl','-sSL','-A','Mozilla/5.0 (Linux; Android) Frosty3D','-o',save or '/dev/null','-w','%{http_code} %{size_download} %{content_type}',u],capture_output=True,text=True); return r.stdout
for code,reg in (('AREE','US'),('AQNE','US'),('EKJA','US'),('AMKE','US'),('AMKP','EN'),('ECLE','US'),('EGDJ','JA'),('BNEE','US')):
    for kind,ext in (('cart','png'),('cart','jpg'),('coverHQ','jpg'),('coverM','jpg'),('cover','jpg'),('box','png')):
        print(code,kind,ext,st(f'https://art.gametdb.com/3ds/{kind}/{reg}/{code}.{ext}',f'probe/{code}-{kind}.{ext}')); time.sleep(.7)
print(st('https://thumbnails.libretro.com/Nintendo%20-%20Nintendo%203DS/Named_Boxarts/Mario%20Kart%207%20(USA).png','probe/lr.png'))
