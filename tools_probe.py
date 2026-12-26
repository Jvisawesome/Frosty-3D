
import subprocess,json,urllib.parse as U
def get(u,n=None):
    r=subprocess.run(['curl','-sSL','-m','60','-A','Mozilla/5.0 (Linux; Android) Frosty3D','-w','\n%{http_code}',u],capture_output=True); t=r.stdout.decode(errors='replace'); print(u,t[-3:],len(t),r.stderr.decode()[:100]); 
    if n: open('probe/'+n,'w').write(t)
    return t
get('https://www.gametdb.com/3DS/Downloads','dl.html')
for q in ('3ds AND (cartridge OR cart) AND (scans OR labels OR images)','"nintendo 3ds" AND cart AND mediatype:image','launchbox AND 3ds','emumovies AND 3ds','hyperspin AND 3ds','skraper OR screenscraper AND 3ds'):
    t=get('https://archive.org/advancedsearch.php?q='+U.quote(q)+'&fl[]=identifier&fl[]=title&fl[]=item_size&rows=40&output=json')
    try:
        for d in json.loads(t[:-4])['response']['docs']: print('   ',d.get('identifier'),'|',str(d.get('title'))[:90],d.get('item_size'))
    except Exception as e: print(e)
