import subprocess,json
def get(u,n=None):
    r=subprocess.run(['curl','-sSL','-m','120','-A','Mozilla/5.0 (Linux; Android) Frosty3D',u],capture_output=True); 
    if n: open('probe/'+n,'wb').write(r.stdout)
    return r.stdout
for i in ('cartridge-images','acfe_20240528_202405','emuvr-ugc','emulationstation-assets'):
    t=get('https://archive.org/metadata/'+i); d=json.loads(t); m=d['metadata']; f=d['files']
    print('##',i,{k:str(m.get(k))[:600] for k in('title','creator','uploader','description','licenseurl','rights','date','mediatype')},len(f))
    json.dump({'m':m,'f':[[x['name'],x.get('size'),x.get('format')] for x in f]},open(f'probe/{i}.json','w'))
    for x in f[:12]: print('   ',x['name'],x.get('size'))
