import concurrent.futures
import json
from pathlib import Path
import sys
from probe_bangladesh import scan
from test_bangladesh_streams import probe

p=Path(sys.argv[1]);f=p/'final-checks';f.mkdir(exist_ok=True)
sites=[('Boishakhi TV','https://boishakhionline.com/boishakhitv_web_player.html'),
       ('My TV','https://mytvbd.tv/'),('Deepto TV','https://www.deeptoplay.com/live-tvs/deepto-tv-live')]
discovery=[];tests=[]
with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:
 for d in pool.map(lambda pair:scan(*pair,f),sites):
  discovery.append(d)
  for i,c in enumerate(d['candidates']):
   if '.mp4' not in c['url']:tests.append(dict(name=d['name'],number=i,**c))
  print(d['name']+' candidates='+str(len(d['candidates'])),flush=True)
(p/'final-discovery.json').write_text(json.dumps(discovery,ensure_ascii=False,indent=2),encoding='utf-8')
results=[]
with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:
 for r in pool.map(lambda t:probe(t,p/'samples'),tests):
  results.append(r);print(r['name']+' verified='+str(r['verified']),flush=True)
(p/'final-tests.json').write_text(json.dumps(results,ensure_ascii=False,indent=2),encoding='utf-8')
