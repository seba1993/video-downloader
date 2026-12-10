import concurrent.futures
import html
import json
from pathlib import Path
import re
import sys
from probe_bangladesh import scan
from test_bangladesh_streams import probe

folder=Path(sys.argv[1]);extra=folder/'followup';extra.mkdir(exist_ok=True)
sites=[('Jamuna TV','https://www.jamunanews.tv/live'),('Channel 24','https://www.channel24bd.tv/live'),
       ('Somoy TV','https://www.somoynews.tv/tv'),('DBC News','https://www.dbcnews.tv/live'),
       ('Ekattor TV','https://ekattor.tv/live'),('Independent Television','https://www.independent24.com/live'),
       ('Radio Foorti','https://www.radiofoorti.fm/player/'),('Bangladesh Betar','https://betar.gov.bd/'),
       ('Radio Padma','https://radiopadma.fm/'),('Nexus TV','https://www.nexusbd.tv/')]
results=[]
with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
 for result in pool.map(lambda pair:scan(*pair,extra),sites):
  results.append(result)
  print(result['name']+': candidates='+str(len(result['candidates']))+' youtube='+str(len(result['youtube'])),flush=True)
(folder/'followup.json').write_text(json.dumps(results,ensure_ascii=False,indent=2),encoding='utf-8')

# Reconstruct only the public player's string/array concatenation, without evaluating JavaScript.
path=folder/'embedded/sa-tv-0.html'
text=path.read_text(encoding='utf-8')
pattern=r'function gttUtprelH\(\)\s*\{\s*return\((\[.*?\])\.join\(""\)\s*\+\s*(\w+)\.join\(""\)\s*\+\s*document.getElementById\("([^"]+)"\)\.innerHTML'
m=re.search(pattern,text,re.S)
if m:
 prefix=''.join(json.loads(m.group(1)))
 a=re.search(r'var '+re.escape(m.group(2))+r'\s*=\s*(\[.*?\]);',text,re.S)
 s=re.search(r'id='+re.escape(m.group(3))+r'>([^<]+)</span>',text)
 if a and s:
  url=prefix+''.join(json.loads(a.group(1)))+html.unescape(s.group(1))
  result=probe(dict(name='SA TV',url=url,source='https://mcaster.tv/channel/satv.php?u=satv',number=0),folder/'samples')
  (folder/'satv-test.json').write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf-8')
  print('SA TV verified='+str(result['verified']),flush=True)
