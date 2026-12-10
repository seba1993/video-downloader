"""Bounded discovery on broadcaster websites; never changes downloader configuration."""
import concurrent.futures
import datetime
import html
from html.parser import HTMLParser
import json
from pathlib import Path
import re
import requests
import sys
from urllib.parse import urljoin, urlparse

SITES = [
 ('Somoy TV','https://somoynews.tv/'),('Jamuna TV','https://jamunanews.tv/'),
 ('Channel 24','https://www.channel24bd.tv/'),('Ekattor TV','https://ekattor.tv/'),
 ('Independent Television','https://independent24.com/'),('DBC News','https://www.dbcnews.tv/'),
 ('Ekhon TV','https://ekhon.tv/'),('NEWS24','https://www.news24bd.tv/'),
 ('ATN News','https://www.atnnewstv.com/'),('Channel i','https://channeli.tv/'),
 ('NTV','https://www.ntvbd.com/'),('RTV','https://www.rtvonline.com/'),
 ('BanglaVision','https://www.banglavision.tv/'),('Desh TV','https://www.desh.tv/'),
 ('Ekushey Television','https://www.ekushey-tv.com/'),('BTV','https://btv.gov.bd/'),
 ('BTV Live','https://live.btv.gov.bd/'),('ATN Bangla','https://www.atnbangla.tv/'),
 ('Boishakhi TV','https://www.boishakhi.tv/'),('My TV','https://www.mytvbd.tv/'),
 ('Mohona TV','https://mohona.tv/'),('Maasranga TV','https://www.maasranga.tv/'),
 ('Nagorik TV','https://nagoriktv.com/'),('Deepto TV','https://www.deepto.tv/'),
 ('Green TV','https://www.greenbd.tv/'),('SA TV','https://www.satv.tv/'),
 ('Asian TV','https://www.asiantv.com.bd/'),('Bangla TV','https://banglatv.tv/'),
 ('Global Television','https://globaltvbd.com/'),('Nexus TV','https://nexusbd.tv/'),
 ('Star News','https://starnews.com.bd/tv'),('Channel 1 News','https://channelone.news/'),
 ('Bangladesh Betar','https://betar.gov.bd/'),('Radio Today','https://radiotodaybd.fm/'),
 ('Jago FM','https://jago.fm/'),('Dhaka FM','https://www.dhakafm904.com/'),
 ('Radio Ekattor','https://ekattorfm.com/'),('Radio Foorti','https://www.radiofoorti.fm/'),
 ('Radio Bhumi','https://radiobhumi.fm/'),('Radio Shadhin','https://radioshadhin.fm/'),
 ('Peoples Radio','https://peoplesradio.net/'),('Radio Din Raat','https://radiodinraat.fm/'),
 ('Radio Capital','http://www.radiocapital.fm/'),('Spice FM','https://spicefmbd.com/'),
 ('Radio Mahananda','https://radiomahananda.fm/'),('Radio Sarabela','https://radiosarabela.fm/'),
 ('Radio Padma','https://padmanews.com/'),
]
UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36'

class Links(HTMLParser):
 def __init__(self):
  super().__init__(); self.links=[]; self.embeds=[]; self.media=[]; self.scripts=[]
 def handle_starttag(self, tag, attrs):
  a=dict(attrs)
  if tag=='a' and a.get('href'): self.links.append(a['href'])
  if tag=='iframe' and a.get('src'): self.embeds.append(a['src'])
  if tag in ('audio','source','video') and a.get('src'): self.media.append(a['src'])
  if tag=='script' and a.get('src'): self.scripts.append(a['src'])

def scan(name, base, folder):
 result={'name':name,'website':base,'pages':[],'candidates':[],'youtube':[]}
 queue=[base]; seen=set()
 for index in range(4):
  if not queue: break
  url=queue.pop(0)
  if url in seen: continue
  seen.add(url)
  page={'requested':url}
  try:
   with requests.get(url,headers={'User-Agent':UA},timeout=(7,12),stream=True) as r:
    data=r.raw.read(2500000,decode_content=True)
    text=data.decode(r.encoding or 'utf-8',errors='replace')
    page.update(status=r.status_code,url=r.url)
   slug=re.sub(r'[^a-z0-9]+','-',name.lower())
   (folder/f'{slug}-{index}.html').write_text(text,encoding='utf-8')
   if r.status_code != 200: result['pages'].append(page); continue
   p=Links();p.feed(text)
   normalized=html.unescape(text.replace('\\/','/').replace('\\u0026','&'))
   direct=re.findall(r'https?://[^\s<>"\x27\\]+',normalized)
   candidates=list(p.media)
   candidates += [u for u in direct if re.search(r'\.(m3u8|mpd|mp3|aac|m4a|pls)(?:[?#]|$)',u,re.I)]
   candidates += [u for u in direct if re.search(r':\d{4,5}/(?:stream|live|;)',u,re.I)]
   for u in candidates:
    u=urljoin(r.url,html.unescape(u))
    if not any(c['url']==u for c in result['candidates']):result['candidates'].append({'url':u,'source':r.url})
   for u in direct+p.links+p.embeds:
    if re.search(r'(youtube\.com|youtu\.be)/',u) and not any(x in u for x in ['img.youtube','i.ytimg','share?']):
     u=html.unescape(u)
     if u not in result['youtube']:result['youtube'].append(u)
   page['embeds']=p.embeds;page['scripts']=p.scripts
   if index==0:
    live=[urljoin(r.url,u) for u in p.links if re.search(r'(?:/|=)(?:live(?:-tv)?|tv-live|online-tv|streaming|listen|radio-player)(?:[/?#.]|$)',u,re.I)]
    live += [urljoin(r.url,u) for u in p.embeds if 'youtube' not in u and 'facebook' not in u]
    queue.extend(dict.fromkeys(live[:3]))
  except Exception as e:page['error']=str(e)[:400]
  result['pages'].append(page)
 return result

if __name__=='__main__':
 folder=Path(sys.argv[1]);folder.mkdir(parents=True,exist_ok=True)
 results=[]
 with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
  futures=[pool.submit(scan,n,u,folder) for n,u in SITES]
  for future in concurrent.futures.as_completed(futures):
   r=future.result();results.append(r)
   print(f"{r['name']}: pages={len(r['pages'])} media={len(r['candidates'])} youtube={len(r['youtube'])}",flush=True)
   (folder/'discovery.json').write_text(json.dumps(sorted(results,key=lambda x:x['name']),ensure_ascii=False,indent=2),encoding='utf-8')
