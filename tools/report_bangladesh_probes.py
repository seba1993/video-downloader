import datetime
import json
from pathlib import Path
import sys
from probe_bangladesh import SITES

p=Path(sys.argv[1])
def load(name,default=None):
 f=p/name
 return json.loads(f.read_text(encoding='utf-8')) if f.exists() else default
aliases={'Independent TV':'Independent Television','Channel One':'Channel 1 News','News24':'NEWS24','Banglavision':'BanglaVision','Global TV':'Global Television'}
def canonical(name):return aliases.get(name,name)
verified={};attempts={}
for filename in ['direct-tests.json','youtube-tests.json','youtube-channel-tests.json','final-tests.json','radio-followup-tests.json']:
 for r in load(filename,[]):
  name=canonical(r['name']);attempts.setdefault(name,[]).append(r)
  if r.get('verified'):verified[name]=r
for filename in ['satv-test.json','foorti-test.json']:
 r=load(filename)
 if r:
  attempts.setdefault(r['name'],[]).append(r)
  if r.get('verified'):verified[r['name']]=r
discovery={r['name']:r for r in load('discovery.json',[])}
rows=[]
for index,(name,website) in enumerate(SITES):
 r=verified.get(name)
 status='CONFIRMADO' if r else 'PENDIENTE'
 method='';note='No se confirmo un stream grabable con las rutas inspeccionadas.'
 source=website;sample=None;command=None
 if r:
  method='YouTube HLS' if r.get('recordingTest') else 'HLS' if '.m3u8' in r['url'] else 'Audio directo'
  source=r['url'] if r.get('recordingTest') else r['source']
  recording=r.get('recordingTest',r);sample=recording.get('sample')
  note='Muestra Opus >=5 segundos, salida FFmpeg correcta y ffprobe valido.'
  if r.get('recordingTest'):
   command='"nuevabranch\\youtube\\yt-dlp.exe" --ignore-config --cookies-from-browser firefox --js-runtimes "node:nuevabranch\\youtube\\node.exe" --remote-components ejs:github --extractor-args "youtube:player_client=mweb" --no-playlist -F "'+r['url']+'"'
  elif name=='SA TV':note+=' URL firmada temporal; resolver desde el reproductor cada vez. Tambien se valido MKV con H.264 y AAC.'
  else:
   options='-allowed_extensions ALL -allowed_segment_extensions ALL -extension_picky 0 ' if '.m3u8' in r['url'] else ''
   command='"nuevabranch\\tools\\ffmpeg.exe" -nostdin -rw_timeout 10000000 '+options+'-headers "Referer: '+r['source']+'" -i "'+r['url']+'" -t 15 -map 0:a:0 -vn -c:a libopus -b:a 64k "'+name.replace(' ','_')+'_test.opus"'
 else:
  entries=attempts.get(name,[])
  if any('not currently live' in t.get('log','') for t in entries):
   status='SIN DIRECTO YOUTUBE';note='La ruta YouTube probada no tenia directo; no prueba que la emision web este offline.'
  elif any('not available' in t.get('log','') for t in entries):note='El embed inspeccionado apunta a una emision no disponible.'
  if name=='Radio Sarabela':status='ERROR';note='Endpoint publicado devuelve HTTP 401; la alternativa IP no conecta.'
  if name=='Radio Bhumi':status='DOMINIO NO APTO';note='El dominio provisto redirige a jitaaceapk.com, una web de apuestas; no se acepta como fuente oficial.'
  if name=='Radio Capital':note='El endpoint publicado no entrego audio reconocible; no se verifico identidad ni emision.'
  if name=='BTV Live':note='live.btv.gov.bd no resuelve por DNS desde esta PC. No se conto como otra senal verificada.'
  if name=='Nexus TV':note='Dominio oficial pendiente de confirmar; los dominios candidatos no resolvieron. No se puede concluir que la senal este offline.'
  if name=='Deepto TV':note='Se encontro HLS en DeeptoPlay, pero la prueba de grabacion fallo; ver final-tests.json.'
 rows.append(dict(name=name,category='TV' if index<32 else 'Radio',website=website,status=status,method=method,source=source,note=note,sample=sample,command=command))
summary={'testedAtUtc':datetime.datetime.now(datetime.timezone.utc).isoformat(),'entries':len(rows),'confirmedTV':sum(r['category']=='TV' and r['status']=='CONFIRMADO' for r in rows),'confirmedRadio':sum(r['category']=='Radio' and r['status']=='CONFIRMADO' for r in rows)}
(p/'RESULTS.json').write_text(json.dumps(dict(summary=summary,signals=rows),ensure_ascii=False,indent=2),encoding='utf-8')
lines=['# Pruebas de streams de Bangladesh','',f"Fecha UTC: {summary['testedAtUtc']}",'',f"Entradas revisadas: {len(rows)}. Confirmadas: {summary['confirmedTV']} TV y {summary['confirmedRadio']} radios.",'',
 'No se agregaron configuraciones ni se modificaron plugins/JAR del downloader. Las muestras son pruebas breves, no garantizan continuidad 24/7 ni identidad editorial por inspeccion visual.',
 'En TV se comprobo extraccion de audio a Opus; ademas SA TV se grabo en MKV y se verificaron pistas H.264/AAC. No se comprobo video de cada TV.',
 'Las fuentes descubiertas via Bangla Media Hub se identifican en los JSON de pruebas. No se asume que cada dominio original publique directamente HLS.',
 'Todas las pruebas yt-dlp solicitaron cookies Firefox + Node + EJS. yt-dlp advirtio cookies de cuenta no validas aunque varias extracciones funcionaron; no se cambio ni se eludio autenticacion.',
 'Las URLs HLS de YouTube/SA TV son temporales; usar la pagina/canal como entrada, no guardar un manifiesto firmado como configuracion permanente. Un canal sin directo en YouTube puede tener otra emision web.',
 '', '| Medio | Tipo | Resultado | Via | Fuente/pagina |', '|---|---|---|---|---|']
for r in rows:lines.append('| '+' | '.join([r['name'],r['category'],r['status'],r['method'],r['source']])+' |')
lines+=['','## Observaciones por medio','']
for r in rows:lines.append('- **'+r['name']+'**: '+r['note'])
lines+=['','## Comandos de prueba','', 'Ejecutar desde C:\\Users\\whisperx\\Downloads\\videodownloader. Los comandos directos graban hasta 15 segundos; los de YouTube listan formatos y requieren las herramientas portatiles y Firefox con cookies disponibles.','']
for r in rows:
 if r['command']:lines+=['### '+r['name'],'','```bat',r['command'],'```','']
(p/'REPORT.md').write_text('\n'.join(lines)+'\n',encoding='utf-8')
print(json.dumps(summary))
for r in rows:
 if r['status']=='CONFIRMADO':print(r['category']+' '+r['name']+' '+r['method'])
