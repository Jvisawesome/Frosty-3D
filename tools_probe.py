import subprocess,json,time
def st(u,o='/dev/null'):
    return subprocess.run(['curl','-sSL','-m','30','-A','Mozilla/5.0 (Linux; Android) Frosty3D','-o',o,'-w','%{http_code} %{size_download} %{time_total}',u],capture_output=True,text=True).stdout
for i,f in enumerate(json.load(open('in/samp.json'))): print(i,f,st('https://images.launchbox-app.com/'+f,f'probe/c{i:02d}.img'))
R=dict(E='US',P='EN',J='JA',K='KO',D='DE',F='FR',S='ES',I='IT',W='ZH',C='ZHCN'); out={}
for c in json.load(open('in/sib.json')):
    r=st(f'https://art.gametdb.com/3ds/cart/{R.get(c[3],"EN")}/{c}.png'); out[c]=r.split()[0]; time.sleep(.6)
    if out[c] in('403','429','503'): print('refused at',c,r); break
json.dump(out,open('probe/gt.json','w')); import collections; print(collections.Counter(out.values()))
A='https://archive.org/download/emuvr-ugc/Nintendo%203DS%20Labels.rar/Nintendo%203DS%2F'
print('archive',st(A+'50%20Classic%20Games%203D%20%28USA%29.PNG','probe/one.png'))
print('libretro raw',st('https://raw.githubusercontent.com/libretro-thumbnails/Nintendo_-_Nintendo_3DS/master/Named_Boxarts/12-Sai.%20Honto%20no%20Kimochi%20%28Japan%29.png','probe/lr.png'))
print('libretro',st('https://thumbnails.libretro.com/Nintendo%20-%20Nintendo%203DS/Named_Boxarts/12-Sai.%20Honto%20no%20Kimochi%20%28Japan%29.png'))
