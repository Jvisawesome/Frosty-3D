import subprocess,re,html,os,random
def sh(c): r=subprocess.run(c,shell=True,capture_output=True); return r.stdout.decode(errors='replace')
A='https://archive.org/download/emuvr-ugc/Nintendo%203DS%20Labels.rar'
sh(f"curl -sSL -m 200 -A 'Frosty3D' -o probe/view.html '{A}/'"); t=open('probe/view.html',errors='replace').read(); print('view',len(t)); L=re.findall(r'href="([^"]+)"',t); print(len(L),L[:12])
print(sh(f"curl -sSL -m 600 -A 'Frosty3D' -o /tmp/l.rar -w '%{{http_code}} %{{size_download}}' '{A}'"))
sh('mkdir -p /tmp/l; cd /tmp/l; unar -q -o . /tmp/l.rar'); fs=[os.path.join(d,f) for d,_,g in os.walk('/tmp/l') for f in g]; print(len(fs))
open('probe/labels.txt','w').write('\n'.join(f'{f[7:]}\t{os.path.getsize(f)}' for f in sorted(fs)))
import shutil
for i,f in enumerate(sorted(fs)[::max(1,len(fs)//12)]): shutil.copy(f,f'probe/s{i:02d}-'+os.path.basename(f))
png=[x for x in L if x.lower().endswith(('.png','.jpg'))]
if png:
    u=png[0]; u=('https:'+u) if u.startswith('//') else u; print(u,sh(f"curl -sSL -m 100 -A 'Frosty3D' -o probe/one.bin -w '%{{http_code}} %{{size_download}} %{{time_total}} %{{url_effective}}' '{html.unescape(u)}'"))
