# Integración opcional con el orquestador local

La app puede registrar el cierre de sus capturas mediante la API local de PC1.
No escribe SQLite ni requiere código Python en su runtime. El cliente HTTP Java
y la cola son parte de este repositorio. No modifica comandos de captura ni
implementa concatenación/borrado automático en este cambio.

## Activación

Copiar `orchestrator.properties.example` a `orchestrator.properties`, junto al JAR.
Configurar endpoint, credentialFile, instanceId, hostId y spoolDirectory. La
credencial es un JSON privado con token; no versionarla ni escribirla en logs.
La configuración es opcional: sin archivo o enabled=false se conserva el arranque
anterior. Un fallo de configuración deshabilita sólo la entrega, no la captura.

En PC1 se preparó un JAR `Downloader-orchestrator.jar` y un lanzador separado
`run-downloader-orchestrator.bat` en la carpeta portable. El JAR/launcher anteriores
permanecen intactos. Activar la variante al próximo cierre/reinicio normal de
la aplicación; no iniciar una segunda instancia junto a la captura actual.

## Flujo y persistencia

Un observador propio revisa las tareas FFMPEG cada 2 s y congela UID, alias y
nombres de salida. ProcessHandle.onExit registra el cierre natural o provocado
del proceso; no depende únicamente de onTaskStop. Los avisos quedan en una cola
persistente fuera de las carpetas multimedia. Si la app termina abruptamente,
la cola detecta que el proceso ya no existe, con comprobación de su hora de inicio
para evitar confundir un PID reutilizado.

La entrega se ejecuta en hilos daemon propios, espera 60 s de estabilidad, mide
el tipo de pistas con ffprobe y publica file.closed por HTTP. Una API caída conserva
el evento y aplica espera creciente; los fallos no bloquean la grabación ni la GUI.
HTTP 202 significa encolado. Sólo el recibo accepted marca la entrega confirmada.
No elimina ni mueve multimedia. Un bloqueo de archivo evita dos dueños de cola.

Los estados watching/closed/submitted/accepted/needs_attention y errorType están
en los archivos .capture.json de spoolDirectory. status.json resume pendientes y
confirmados. Un evento mal formado o un archivo no verificable necesita revisión;
no se interpreta como archivo procesado por existir en disco.

## Compatibilidad con el adaptador externo

instanceId y hostId deben coincidir con el adaptador de PC1. UID se serializa
como cadena; la ruta se normaliza de forma canónica y sin distinguir mayúsculas
en Windows. La identidad SHA-256 y el envelope coinciden con el sidecar existente.
Así pueden reenviar el mismo cierre sin crear otra fuente ni otra copia lógica.
No cambiar esos identificadores para un mismo archivo sin coordinar la migración.

Se admiten nombres Alias_YYYY_MM_DD_HH_MM_SS.ext con fecha válida. Los MKV se
clasifican por pistas reales, pudiendo ser audio solamente. La fecha es la etiqueta
del productor; no se inventa cobertura de 24 horas ni se fusionan partes/alternativas.
Las raíces de datos permitidas siguen administradas por el orquestador; actualizarlas
cuando se cambie la carpeta de capturas, antes de habilitar entregas.

## Prueba

`OrchestratorBridgeSmokeTest` es un main de prueba: usa una API local simulada,
datos temporales propios y un proceso Java corto. Cubre cierre natural, exclusión
de cola, API caída, persistencia entre instancias, backoff, recibo y ausencia de
duplicados; verifica que la fuente no cambie y la identidad Unicode sea canónica.
No ejecutar Downloader.main para esta prueba: el arranque normal gestiona los
PIDs de capturas reales.

## Ejecutor explícito de planes

`run-composition-plan.bat ID_PLAN "D:\carpeta\salida.opus"` ejecuta un plan desde
`Downloader-orchestrator-tools.jar`. No arranca Downloader.main, GUI ni limpieza
global de PIDs: puede ejecutarse mientras la GUI continúa grabando. Requiere
allowPlanExecution=true en orchestrator.properties; el ejemplo lo deja desactivado.

Consulta el plan y resuelve sus assets por la API local. Comprueba hashes y tamaños
de las fuentes, respeta su orden, prepara el archivo ffconcat en la carpeta de
control y ejecuta FFmpeg con -c copy y -n. Una reserva por plan evita ejecuciones
simultáneas en PC1. No recodifica ni sobrescribe archivos existentes, y conserva
parciales fallidos para revisión en lugar de borrar originales.

Control y logs: spoolDirectory/compositions/ID_PLAN. job.json conserva estado,
destino y deliveryId. La lista de fuentes y el log FFmpeg se guardan allí, nunca
junto a los clips originales. Los temporales multimedia quedan junto al destino
para poder renombrarlos en el mismo disco sin otra copia completa.

Al terminar emite composition.completed y espera el recibo accepted. La API y
su consumidor verifican duración, codecs y muestras de contenido/tiempos antes
de registrar el resultado. Si la API está caída o tarda, conserva la salida:
repetir el mismo comando retoma la entrega, sin generar otra vez el archivo.
Un resultado needs_attention requiere revisión; no se fuerza como completado.

La herramienta fue probada con dos Opus sintéticos, rutas con espacios/apóstrofos,
fuente alterada, caída de API después de producir la salida, recuperación y
repetición idempotente. No altera horarios ni tareas de captura de la GUI.

La selección y los pedidos desde pantalla están descritos debajo. Siguen pendientes
la asociación automática de resultados editoriales y retención/borrado. Este comando
no instala un scheduler de concatenación ni elimina fuentes automáticamente.

Actualización: existe panel local de PC1 con selección, orden y pedidos. El worker
`OrchestratorCompositionQueueMain`, iniciado mediante run-composition-queue.bat,
consume esos pedidos de la API local. Usa reserva de 120 s, heartbeat cada 25 s
y cancelación cooperativa antes del vencimiento si no logra renovar. Una reserva
por plan protege la escritura local y la API comprueba el resultado canónico al
finalizar. No inicia la GUI ni agrega sus procesos a RunningPids. Una instancia
de cola tiene lock exclusivo; puede convivir con las capturas.

Panel y API pertenecen al proyecto orquestador; el Downloader se comunica sólo
por HTTP y no importa su código. Si el worker está apagado, los pedidos permanecen
en cola. Aún no tiene inicio automático de Windows. No hay borrado automático.
