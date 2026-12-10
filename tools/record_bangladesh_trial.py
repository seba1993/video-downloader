"""Finite media trial only. Does not create or edit downloader configurations."""
import concurrent.futures
import datetime
import html
import json
from pathlib import Path
import re
import sys
import requests
from test_bangladesh_streams import probe
from probe_bangladesh import UA
from probe_bangladesh_youtube import run_bounded

repo=Path(__file__).resolve().parents[1];root=repo.parent
source=repo/'output/bangladesh-20261109'
report=json.loads((source/'RESULTS.json').read_text(encoding='utf-8'))
folder=Path(sys.argv[1])/'_pruebas'/datetime.datetime.now().strftime('%Y%m%d-%H%M%S')
folder.mkdir(parents=True,exist_ok=False)
tests=[]
for row in report['signals']:
 if row['status']!='CONFIRMADO':continue
 tests.append(row)

def record(row):
 name=row['name'];page=row['source']
 item=dict(name=name,number=0,source=page,seconds=15)
 try:
  if row['method']=='YouTube HLS':
   cmd=[str(root/'nuevabranch/youtube/yt-dlp.exe'),'--ignore-config','--cookies-from-browser','firefox',
    '--js-runtimes','node:'+str(root/'nuevabranch/youtube/node.exe'),'--remote-components','ejs:github',
    '--extractor-args','youtube:player_client=mweb','--socket-timeout','10','--retries','0','--extractor-retries','0',
    '--no-playlist','--playlist-end','1','--skip-download','--dump-single-json',page]
   p=run_bounded(cmd,55)
   if p.returncode:raise RuntimeError(p.stderr.decode('utf-8',errors='replace')[-800:])
   info=json.loads(p.stdout)
   if not info.get('is_live'):raise RuntimeError('Source is not currently live')
   formats=[f for f in info.get('formats',[]) if 'm3u8' in f.get('protocol','') and f.get('height',0) and f.get('acodec')!='none']
   if not formats:raise RuntimeError('No audio/video HLS format found')
   selected=min(formats,key=lambda f:f['height'])
   item.update(url=selected['url'],selectedHeight=selected['height'])
  elif name=='SA TV':
   response=requests.get(page,headers={'User-Agent':UA},timeout=(10,15));response.raise_for_status()
   text=response.text
   m=re.search(r'function gttUtprelH\(\)\s*\{\s*return\((\[.*?\])\.join\(""\)\s*\+\s*(\w+)\.join\(""\)\s*\+\s*document.getElementById\("([^"]+)"\)\.innerHTML',text,re.S)
   if not m:raise RuntimeError('Public SA TV player format changed')
   a=re.search(r'var '+re.escape(m.group(2))+r'\s*=\s*(\[.*?\]);',text,re.S)
   s=re.search(r'id='+re.escape(m.group(3))+r'>([^<]+)</span>',text)
   if not a or not s:raise RuntimeError('Public SA TV player fields missing')
   item['url']=''.join(json.loads(m.group(1)))+''.join(json.loads(a.group(1)))+html.unescape(s.group(1))
  else:
   if name=='Radio Foorti':item['url']='https://www.radiofoorti.fm/api/stream'
   else:
    filenames=['direct-tests.json','final-tests.json']
    old=[r for f in filenames for r in json.loads((source/f).read_text(encoding='utf-8')) if r['name']==name and r.get('verified')]
    if not old:raise RuntimeError('No verified source URL')
    item['url']=old[0]['url']
  result=probe(item,folder)
  # Signed manifests are temporary: retain the stable input page in the trial report.
  result['url']=page
  return result
 except Exception as e:return dict(name=name,verified=False,error=str(e),source=page)

results=[]
with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
 for r in pool.map(record,tests):
  results.append(r)
  (folder/'results.json').write_text(json.dumps(results,ensure_ascii=False,indent=2),encoding='utf-8')
  print(r['name']+' verified='+str(r['verified']),flush=True)
lines=['# Bangladesh: prueba de escritura y grabacion','',
 'Prueba finita de 15 segundos por senal. No se incorporaron configuraciones ni se inicio grabacion continua.',
 '', '| Senal | Grabacion validada | Altura de entrada, si aplica | Archivo |','|---|---|---|---|']
for r in results:lines.append('| '+' | '.join([r['name'],str(r['verified']),str(r.get('selectedHeight','')),str(r.get('sample',''))])+' |')
(folder/'SUMMARY.md').write_text('\n'.join(lines)+'\n',encoding='utf-8')
print('VERIFIED='+str(sum(r['verified'] for r in results))+'/'+str(len(results)),flush=True)
print('DESTINATION='+str(folder),flush=True)
