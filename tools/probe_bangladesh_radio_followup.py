import concurrent.futures
import json
from pathlib import Path
import re
import requests
import sys
from urllib.parse import urljoin, urlparse
from probe_bangladesh import scan, Links, UA
from test_bangladesh_streams import probe

folder=Path(sys.argv[1]);extra=folder/'radio-followup';extra.mkdir(exist_ok=True)
data=json.loads((folder/'discovery.json').read_text(encoding='utf-8'))
betar=Links();betar.feed((folder/'bangladesh-betar-0.html').read_text(encoding='utf-8'))
urls=[urljoin('https://betar.gov.bd/',u) for u in betar.links if '69671027' in u or '69672387' in u]
results=[];candidates=[]
for url in dict.fromkeys(urls):
 r=scan('Bangladesh Betar',url,extra);results.append(r)
 candidates.extend(dict(name='Bangladesh Betar',**c) for c in r['candidates'] if 'anthem' not in c['url'])
for name in ['Radio Foorti','Radio Shadhin','Spice FM','Peoples Radio']:
 s=next(s for s in data if s['name']==name)
 js=[]
 for page in s['pages']:
  for u in page.get('scripts',[]):
   url=urljoin(page['url'],u)
   if urlparse(url).hostname==urlparse(page['url']).hostname:js.append(url)
 def fetch(url):
  try:
   r=requests.get(url,timeout=(5,8),headers={'User-Agent':UA});return url,r.text[:2500000] if r.status_code==200 else ''
  except requests.RequestException:return url,''
 with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
  for index,(url,text) in enumerate(pool.map(fetch,list(dict.fromkeys(js))[:14])):
   (extra/(name.replace(' ','-')+'-'+str(index)+'.js')).write_text(text,encoding='utf-8')
   for u in re.findall(r'https?://[^\s<>"\x27\\`]+',text.replace('\\/','/')):
    if re.search(r'\.(?:m3u8|mp3|aac)(?:[?#]|$)|:\d{4,5}/(?:stream|;|live)|zeno\.fm/',u):
     candidates.append(dict(name=name,url=u,source=s['website']))
 print(name+' scripts='+str(len(js)),flush=True)
(folder/'radio-followup-discovery.json').write_text(json.dumps(dict(pages=results,candidates=candidates),ensure_ascii=False,indent=2),encoding='utf-8')
tests=[];seen=set()
for index,c in enumerate(candidates):
 if c['url'] in seen:continue
 seen.add(c['url']);c['number']=index;tests.append(c)
results=[]
with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:
 for r in pool.map(lambda c:probe(c,folder/'samples'),tests):
  results.append(r);print(r['name']+' verified='+str(r['verified']),flush=True)
  (folder/'radio-followup-tests.json').write_text(json.dumps(results,ensure_ascii=False,indent=2),encoding='utf-8')
