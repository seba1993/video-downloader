import json
from pathlib import Path
import re
import subprocess
import sys
from urllib.parse import urlparse, parse_qs
from test_bangladesh_streams import probe

def run_bounded(command, timeout):
 p=subprocess.Popen(command,stdout=subprocess.PIPE,stderr=subprocess.PIPE)
 try:
  out,err=p.communicate(timeout=timeout)
  return subprocess.CompletedProcess(command,p.returncode,out,err)
 except BaseException:
  subprocess.run(['taskkill.exe','/PID',str(p.pid),'/T','/F'],capture_output=True,timeout=8)
  try:p.communicate(timeout=5)
  except subprocess.TimeoutExpired:p.stdout.close();p.stderr.close()
  raise

if __name__=='__main__':
 folder=Path(sys.argv[1]);root=Path(__file__).resolve().parents[2]
 data=json.loads((folder/'discovery.json').read_text(encoding='utf-8'))
 tests=[]
 for station in data:
  for page in station['pages']:
   if not re.search(r'(live|/tv$)',page.get('url',''),re.I):continue
   for u in page.get('embeds',[]):
    m=re.search(r'youtube\.com/embed/([\w-]{11})(?:[?"/]|$)',u)
    if m:
     t=(station['name'],'https://www.youtube.com/watch?v='+m.group(1),page['url'])
     if t not in tests:tests.append(t)
 tests.append(('Channel 1 News','https://www.youtube.com/@ChannelOneNewsBD/live','https://channelone.news/'))
 resultFile=folder/'youtube-tests.json'
 if len(sys.argv)>2 and sys.argv[2]=='directory':
  text=(folder/'directory.html').read_text(encoding='utf-8')
  tests=[]
  names={'Somoy TV','Jamuna TV','Independent TV','Channel 24','Ekattor TV','DBC News','ATN News','Ekhon TV','Channel One','Star News','ATN Bangla','Channel i','Ekushey TV','NTV','RTV','Boishakhi TV','Banglavision','Desh TV','My TV','Mohona TV','Maasranga TV','Nagorik TV','Deepto TV','Green TV','SA TV','Asian TV','Bangla TV','Global TV','Nexus TV','News24','NEWS24','BTV'}
  for m in re.finditer(r'<a class="ltv-ch" href="([^"]+)"[^>]*>(.*?)</a>',text,re.S):
   n=re.search(r'<span class="ltv-nm">([^<]+)</span>',m.group(2))
   if n and n.group(1) in names and 'youtube.com' in m.group(1):
    u=m.group(1).rstrip('/')
    if '/watch?' not in u and not u.endswith('/live'):u+='/live'
    tests.append((n.group(1),u,'https://banglamediahub.com/live-tv'))
  resultFile=folder/'youtube-channel-tests.json'
 results=json.loads(resultFile.read_text(encoding='utf-8')) if resultFile.exists() else []
 done={r['url'] for r in results}
 for name,url,source in tests:
  if url in done:continue
  result={'name':name,'url':url,'source':source}
  command=[str(root/'nuevabranch/youtube/yt-dlp.exe'),'--ignore-config','--cookies-from-browser','firefox',
    '--js-runtimes','node:'+str(root/'nuevabranch/youtube/node.exe'),'--remote-components','ejs:github',
    '--extractor-args','youtube:player_client=mweb','--socket-timeout','10','--retries','0',
    '--extractor-retries','0','--no-playlist','--playlist-end','1','--skip-download','--dump-single-json',url]
  try:
   p=run_bounded(command,timeout=55)
   result['exit']=p.returncode;result['log']=p.stderr.decode('utf-8',errors='replace')[-2500:]
   if p.returncode==0:
    info=json.loads(p.stdout);formats=info.get('formats',[])
    result.update(title=info.get('title'),channel=info.get('channel'),channel_id=info.get('channel_id'),live_status=info.get('live_status'),formatCount=len(formats))
    hls=[f for f in formats if 'm3u8' in f.get('protocol','') and f.get('height',0) and f.get('acodec')!='none']
    if hls and info.get('is_live'):
     selected=min(hls,key=lambda f:f.get('height',9999))
     result['selectedHeight']=selected.get('height')
     result['recordingTest']=probe(dict(name=name,url=selected['url'],source=url,number=0),folder/'samples')
    result['verified']=bool(result.get('recordingTest',{}).get('verified'))
  except subprocess.TimeoutExpired:result['error']='yt-dlp timeout after 55s'
  except Exception as e:result['error']=str(e)
  results.append(result)
  resultFile.write_text(json.dumps(results,ensure_ascii=False,indent=2),encoding='utf-8')
  print(name+': verified='+str(result.get('verified',False))+' live='+str(result.get('live_status'))+' error='+str(result.get('error',result.get('log','')))[-250:].replace('\n',' '),flush=True)
