"""Probe only media advertised by inspected broadcaster pages, with strict deadlines."""
import concurrent.futures
import json
from pathlib import Path
import re
import subprocess
import sys
from urllib.parse import urljoin
from probe_bangladesh import scan, UA

ROOT=Path(__file__).resolve().parents[2]
FFMPEG=ROOT/'nuevabranch/tools/ffmpeg.exe'
FFPROBE=ROOT/'nuevabranch/tools/ffprobe.exe'

def probe(item, folder):
 name=item['name'];url=item['url'];ref=item['source']
 result=dict(item)
 slug=re.sub(r'[^a-z0-9]+','-',name.lower())+'-'+str(item['number'])
 video=item.get('mode')=='video'
 duration=int(item.get('seconds',6))
 output=folder/(slug+('.mkv' if video else '.opus'))
 hls_options=['-allowed_extensions','ALL','-allowed_segment_extensions','ALL','-extension_picky','0'] if '.m3u8' in url else []
 command=[str(FFMPEG),'-nostdin','-hide_banner','-loglevel','warning','-rw_timeout','10000000',
          '-user_agent',UA,'-headers','Referer: '+ref+'\r\n',*hls_options,'-i',url,
          '-t',str(duration),*(['-map','0:v:0','-map','0:a:0','-c','copy'] if video else ['-map','0:a:0','-vn','-c:a','libopus','-b:a','64k']),'-y',str(output)]
 try:
  p=subprocess.run(command,capture_output=True,timeout=duration+28)
  result['exit']=p.returncode;result['log']=p.stderr.decode('utf-8',errors='replace')[-3500:]
  if output.exists() and output.stat().st_size>0:
   q=subprocess.run([str(FFPROBE),'-v','error','-show_entries','format=duration,size:stream=codec_name,codec_type,sample_rate,channels','-of','json',str(output)],capture_output=True,timeout=8)
   result['sample']=str(output);result['probe']=json.loads(q.stdout) if q.returncode==0 else {}
   result['verified']=p.returncode==0 and float(result['probe'].get('format',{}).get('duration',0))>=duration-1
 except subprocess.TimeoutExpired: result['error']='Timeout after '+str(duration+28)+' seconds'
 except Exception as e: result['error']=str(e)
 result.setdefault('verified',False)
 return result

if __name__=='__main__':
 folder=Path(sys.argv[1]);data=json.loads((folder/'discovery.json').read_text(encoding='utf-8'))
 extra=[]
 for station in data:
  urls=[]
  for page in station['pages']:
   for u in page.get('embeds',[]):
    if 'mcaster.tv' in u:urls.append(urljoin(page['url'],u))
  if station['name']=='Dhaka FM':urls.append('https://play.dhakafm904.com/')
  for u in dict.fromkeys(urls):extra.append((station['name'],u))
 extraFolder=folder/'embedded';extraFolder.mkdir(exist_ok=True)
 with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
  for result in pool.map(lambda pair:scan(*pair,extraFolder),extra):
   extraFolder.joinpath(re.sub(r'[^a-z0-9]+','-',result['name'].lower())+'.json').write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf-8')
   next(s for s in data if s['name']==result['name'])['candidates'].extend(result['candidates'])
   print('EMBED '+result['name']+' candidates='+str(len(result['candidates'])),flush=True)
 (folder/'discovery-expanded.json').write_text(json.dumps(data,ensure_ascii=False,indent=2),encoding='utf-8')
 tests=[]
 for station in data:
  for index,candidate in enumerate(station['candidates']):
   u=candidate['url']
   if 'anthem' in u or '.mp4' in u:continue
   tests.append(dict(name=station['name'],number=index,**candidate))
 samples=folder/'samples';samples.mkdir(exist_ok=True)
 results=[]
 with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:
  for result in pool.map(lambda item:probe(item,samples),tests):
   results.append(result)
   print(result['name']+': verified='+str(result['verified'])+' '+result.get('error',result.get('log',''))[-180:].replace('\n',' '),flush=True)
   (folder/'direct-tests.json').write_text(json.dumps(results,ensure_ascii=False,indent=2),encoding='utf-8')
