package com.naatvoice.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.atan2
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

private val BG=Color(0xFF070B14)
private val PANEL=Color(0xFF121D2D)
private val accentState=mutableStateOf(Color(0xFF20E6D2))
private val NEON get()=accentState.value
private val MUTED=Color(0xFF91A2B9)
private enum class Page { PEDAL,LIVE,FILES,PRESETS,EQUALIZER,SETTINGS }
private enum class KnobControlMode { VERTICAL_DRAG, ROTARY }
private const val KNOB_SENSITIVITY = 1.0f
private data class Preset(val name:String,val delay:Int,val feedback:Float,val echo:Float,val reverb:Float,val decay:Float)
private val presets=listOf(
Preset("Naat Khawani",380,.35f,.40f,.45f,2.8f),Preset("Hamd",250,.25f,.34f,.30f,2.2f),
Preset("Manqabat",450,.45f,.48f,.55f,3f),Preset("Live Stage",320,.30f,.42f,.60f,3.2f),
Preset("Masjid Hall",520,.28f,.38f,.68f,3.8f),Preset("Short Slap",90,.16f,.30f,.12f,1.1f),
Preset("Warm Voice",290,.24f,.38f,.32f,2f),Preset("Wide Stereo",420,.34f,.48f,.42f,2.7f),
Preset("Deep Hall",610,.40f,.42f,.72f,4f),Preset("Soft Echo",360,.22f,.28f,.38f,2.4f),
Preset("Bright Recital",270,.20f,.35f,.28f,1.9f),Preset("Qawwali Space",480,.48f,.52f,.58f,3.3f),
Preset("Studio Clean",210,.12f,.22f,.18f,1.4f),Preset("Grand Mosque",720,.32f,.44f,.76f,4.2f),
Preset("Analog Repeat",390,.42f,.50f,.24f,2f),Preset("Ping Pong",380,.30f,.46f,.30f,2.1f),
Preset("Long Tail",800,.38f,.38f,.70f,4.5f),Preset("Clear Speech",180,.14f,.25f,.20f,1.5f),
Preset("Warm Stage",340,.30f,.40f,.48f,2.8f),Preset("Mild Room",230,.18f,.28f,.25f,1.8f),
Preset("Open Air",310,.24f,.32f,.16f,1.3f),Preset("Devotional Wide",560,.36f,.48f,.62f,3.5f),
Preset("Custom Default",380,.35f,.40f,.30f,2.8f)
)

class MainActivity:ComponentActivity(){
 private val engine get()=AudioRuntime.engine
 private var player:MediaPlayer?=null
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState)
 setContent {
  var page by remember{mutableStateOf(Page.PEDAL)}
  var p by remember{mutableStateOf(AudioParameters())}
  var live by remember{mutableStateOf(false)}
  var recording by remember{mutableStateOf(false)}
  var hindiUi by remember{mutableStateOf(false)}
  var inputMeter by remember{mutableFloatStateOf(0f)}
  var checkMeter by remember{mutableFloatStateOf(0f)}
  var outputMeter by remember{mutableFloatStateOf(0f)}
  var status by remember{mutableStateOf("READY • MIC OFF")}
  var route by remember{mutableStateOf("Mobile Speaker")}
  var selectedPreset by remember{mutableStateOf("Custom Default")}
  var fileUri by remember{mutableStateOf<Uri?>(null)}
  var fileName by remember{mutableStateOf("No audio selected")}
  var fileStatus by remember{mutableStateOf("Choose an audio file")}
  var playing by remember{mutableStateOf(false)}
  var processedPreviewReady by remember{mutableStateOf(false)}
  var duration by remember{mutableIntStateOf(0)}
  var position by remember{mutableIntStateOf(0)}
  var volume by remember{mutableFloatStateOf(1f)}
  var loop by remember{mutableStateOf(false)}
  var theme by remember{mutableStateOf("Midnight Black")}
  var locked by remember{mutableStateOf(false)}
  var knobControlMode by remember{mutableStateOf(KnobControlMode.VERTICAL_DRAG)}
  var lastTap by remember{mutableLongStateOf(0L)}
  var bpm by remember{mutableIntStateOf(0)}
  val mic=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ok->
   if(ok){live=startAudio();status=if(live)"STARTING MICROPHONE…" else lastStartFailure}else status="MIC PERMISSION DENIED"
  }
  val btPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ok->if(ok){route="BT CONNECT";routeOutput(true){status=it}}else status="Bluetooth permission denied"}
  val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->
   if(uri!=null){
    fileUri=uri;fileName=contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{c->if(c.moveToFirst())c.getString(0) else null}?:uri.lastPathSegment?.substringAfterLast('/')?:"Selected audio"
    fileStatus="Loading audio…";playing=false;processedPreviewReady=false;player?.release();player=null
    try{
     val mp=MediaPlayer()
     mp.setDataSource(this@MainActivity,uri)
     mp.setOnPreparedListener{duration=it.duration.coerceAtLeast(0);fileStatus="Ready • "+(duration/1000)+" sec"}
     mp.setOnCompletionListener{playing=false;position=0}
     mp.setOnErrorListener{_,what,extra->playing=false;fileStatus="Playback error "+what+"/"+extra;true}
     mp.prepareAsync();player=mp
    }catch(t:Throwable){fileStatus=t.message?:"Unable to open audio"}
   }
  }
  LaunchedEffect(p,fileUri){engine.update(p);if(fileUri!=null){processedPreviewReady=false;if(playing){try{player?.pause()}catch(_:Throwable){};playing=false;fileStatus="Effects changed • tap PLAY to rebuild preview"}}}
  LaunchedEffect(live){if(live){var waited=0;while(live&&!engine.isRunning&&waited<60){delay(50);waited++};if(live&&engine.isRunning)status="LIVE AUDIO RUNNING";if(live&&!engine.isRunning){status=engine.lastError.ifBlank{lastStartFailure};live=false};while(live&&engine.isRunning){inputMeter=engine.inputPeak;checkMeter=engine.checkPeak;outputMeter=engine.outputPeak;if(!engine.isRunning){if(recording){status=engine.stopRecording(this@MainActivity);recording=false}else{status=engine.lastError.ifBlank{"MIC STOPPED"}};live=false};delay(80)}};inputMeter=0f;checkMeter=0f;outputMeter=0f}
  LaunchedEffect(playing,fileUri){while(playing){try{position=player?.currentPosition?:position}catch(_:Throwable){};delay(250)}}
  DisposableEffect(Unit){onDispose{player?.release();player=null}}
  MaterialTheme(colorScheme=if(theme=="Classic Cream" || theme=="Ivory Silver") lightColorScheme(primary=Color(0xFF9A742F),background=if(theme=="Classic Cream") Color(0xFFF2E8D5) else Color(0xFFE8EDF0),surface=Color.White,onSurface=Color(0xFF24211B),onBackground=Color(0xFF24211B)) else darkColorScheme(primary=NEON,background=if(theme=="Emerald Gold") Color(0xFF071A16) else BG,surface=if(theme=="Emerald Gold") Color(0xFF122A23) else PANEL,onSurface=Color.White,onBackground=Color.White)){
   Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)){
    Header(live,route,hindiUi){val wantsBt=route=="Mobile Speaker";if(wantsBt&&android.os.Build.VERSION.SDK_INT>=31&&ContextCompat.checkSelfPermission(this@MainActivity,Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED)btPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)else{route=if(wantsBt)"BT CONNECT" else "Mobile Speaker";routeOutput(wantsBt){status=it}}}
    when(page){
     Page.PEDAL->Pedal(p,locked,bpm,live,recording,hindiUi,inputMeter,checkMeter,outputMeter,knobControlMode,{knobControlMode=if(knobControlMode==KnobControlMode.VERTICAL_DRAG)KnobControlMode.ROTARY else KnobControlMode.VERTICAL_DRAG},{p=it},{if(live){if(recording){status=engine.stopRecording(this@MainActivity);recording=false}else{status="READY • MIC OFF"};stopAudio();live=false}else if(ContextCompat.checkSelfPermission(this@MainActivity,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){live=startAudio();status=if(live)"STARTING MICROPHONE…" else lastStartFailure}else mic.launch(Manifest.permission.RECORD_AUDIO)},{m->
      val d=when(m){DelayMode.MS50->50;DelayMode.MS200->200;DelayMode.MS800->800;DelayMode.MS3200->3200;else->p.delayMs}
      p=p.copy(mode=m,delayMs=d)
     },{val now=System.currentTimeMillis();if(lastTap!=0L&&now-lastTap<2000){val tempo=(60000L/(now-lastTap)).toInt().coerceIn(30,300);bpm=tempo;p=p.copy(delayMs=(60000/tempo).coerceIn(1,3200),mode=DelayMode.STANDARD)};lastTap=now},{locked=!locked},{p=p.copy(bypass=!p.bypass)},{if(!live)status="Start live mic before recording" else if(recording){status=engine.stopRecording(this@MainActivity);recording=false}else{recording=engine.startRecording(cacheDir);status=if(recording)"RECORDING PROCESSED AUDIO" else "Recording could not start"}},{hindiUi=!hindiUi},{page=Page.FILES})
     Page.SETTINGS->Fx(p,theme,hindiUi,{p=it},{theme=it;accentState.value=when(it){"Classic Cream"->Color(0xFF9A742F);"Emerald Gold"->Color(0xFF39D6A0);"Midnight Black"->Color(0xFFE7B94D);"Ivory Silver"->Color(0xFF65798D);else->Color(0xFFE7B94D)}})
     Page.EQUALIZER->EqualizerPage(p,hindiUi){p=it}
     Page.LIVE->Live(live,status,p,hindiUi,{if(live){if(recording){status=engine.stopRecording(this@MainActivity);recording=false}else{status="READY • MIC OFF"};stopAudio();live=false}else if(ContextCompat.checkSelfPermission(this@MainActivity,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){live=startAudio();status=if(live)"STARTING MICROPHONE…" else lastStartFailure}else mic.launch(Manifest.permission.RECORD_AUDIO)},{p=it})
     Page.PRESETS->PresetPage(selectedPreset,hindiUi){preset->selectedPreset=preset.name;p=p.copy(delayMs=preset.delay,feedback=preset.feedback,echoMix=preset.echo,reverbMix=preset.reverb,reverbDecay=preset.decay,pingPong=preset.name=="Ping Pong",mode=DelayMode.STANDARD);page=Page.PEDAL}
     Page.FILES->Files(p,fileName,fileStatus,playing,duration,position,volume,loop,hindiUi,{picker.launch("audio/*")},{
      try {
       val mp=player
       if(mp!=null && playing){mp.pause();playing=false;fileStatus="Processed preview paused"}
       else if(mp!=null && processedPreviewReady){
        if(position>=duration)try{mp.seekTo(0)}catch(_:Throwable){}
        mp.start();playing=true;fileStatus="Playing processed preview"
       } else {
        val source=fileUri
        if(source==null) fileStatus="Select an audio file first"
        else {
         fileStatus="Processing effects for preview…"
         WavExporter.export(this@MainActivity,source,p,previewOnly=true){result->
          if(result.startsWith("PREVIEW_FILE:")){
           try {
            player?.release()
            val preview=MediaPlayer()
            preview.setDataSource(result.removePrefix("PREVIEW_FILE:"))
            preview.setVolume(volume,volume)
            preview.isLooping=loop
            preview.setOnPreparedListener{prepared->duration=prepared.duration.coerceAtLeast(0);position=0;processedPreviewReady=true;prepared.start();playing=true;fileStatus="Playing processed preview"}
            preview.setOnCompletionListener{playing=false;position=0}
            preview.setOnErrorListener{_,what,extra->playing=false;fileStatus="Preview playback error $what/$extra";true}
            player=preview
            preview.prepareAsync()
           } catch(t:Throwable){playing=false;fileStatus="Preview failed: "+(t.message?:"MediaPlayer error")}
          } else {playing=false;fileStatus=result}
         }
        }
       }
      } catch(t:Throwable){playing=false;fileStatus=t.message?:"Processed preview failed"}
     },{position=it;try{player?.seekTo(it)}catch(_:Throwable){}},{volume=it;try{player?.setVolume(it,it)}catch(_:Throwable){}},{loop=it;try{player?.isLooping=it}catch(_:Throwable){}}, { val uri=fileUri; if(uri==null) fileStatus="Select an audio file first" else { fileStatus="Exporting processed WAV…"; WavExporter.export(this@MainActivity,uri,p){fileStatus=it} } }, {try{player?.pause();player?.seekTo(0)}catch(_:Throwable){};playing=false;position=0},{p=it})
    }
    Nav(page,hindiUi){page=it}
   }
  }
 }
 }
 private fun startAudio():Boolean {
  return try {
   ContextCompat.startForegroundService(this,Intent(this,MicKeepAliveService::class.java))
   true
  } catch(t:Throwable) {
   lastStartFailure=t.message?: "Foreground microphone service could not start"
   false
  }
 }
 private var lastStartFailure:String="Foreground microphone service could not start"
 private fun stopAudio() {
  try { stopService(Intent(this,MicKeepAliveService::class.java)) } catch(_:Throwable) {}
 }
 private fun routeOutput(bt:Boolean,onStatus:(String)->Unit){
  val am=getSystemService(AUDIO_SERVICE) as AudioManager
  val outputs=am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
  val device=if(bt) {
   outputs.firstOrNull{it.type==android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP}
    ?: if(android.os.Build.VERSION.SDK_INT>=31) outputs.firstOrNull{it.type==android.media.AudioDeviceInfo.TYPE_BLE_HEADSET} else null
    ?: outputs.firstOrNull{it.type==android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO}
  } else {
   outputs.firstOrNull{it.type==android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER}
  }
  if(device==null){onStatus(if(bt)"BT CONNECT: device not connected" else "Mobile Speaker unavailable");return}
  val routed=engine.setOutputBluetooth(bt,device)
  onStatus(if(routed) if(bt)"OUTPUT: BT CONNECT" else "OUTPUT: MOBILE SPEAKER" else engine.lastError)
 }
 override fun onDestroy(){player?.release();super.onDestroy()}
}

@Composable private fun Meter(label:String,level:Float,modifier:Modifier){Column(modifier){Text(label,color=Color(0xFFE7B94D),fontSize=8.sp,fontWeight=FontWeight.Bold);LinearProgressIndicator(progress={level.coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth().height(6.dp),color=if(level>.88f)Color(0xFFFF5252) else Color(0xFF37D6A5),trackColor=Color(0xFF26364B));Text("%d%%".format((level.coerceIn(0f,1f)*100).toInt()),color=Color(0xFFB7C6D9),fontSize=7.sp)}}
@Composable private fun Header(live:Boolean,route:String,hindiUi:Boolean,onRoute:()->Unit){
 Row(Modifier.fillMaxWidth().padding(15.dp),verticalAlignment=Alignment.CenterVertically){
  Column(Modifier.weight(1f)){Text("NAAT VOICE",color=MaterialTheme.colorScheme.onSurface,fontSize=23.sp,fontWeight=FontWeight.Black,letterSpacing=1.sp);Text("MAIN DELAY PEDAL",color=NEON,fontSize=9.sp,letterSpacing=1.sp)}
  Box(Modifier.size(9.dp).background(if(live)NEON else MUTED,CircleShape));Spacer(Modifier.width(5.dp));Text(if(live)"MIC ON" else "MIC OFF",color=if(live)Color(0xFF39E58C) else Color(0xFFFF6677),fontSize=11.sp,fontWeight=FontWeight.Black)
  Spacer(Modifier.width(8.dp));OutlinedButton(onClick=onRoute,contentPadding=PaddingValues(horizontal=8.dp)){Text(route,fontSize=9.sp,color=NEON)}
 }
}
@Composable private fun Pedal(p:AudioParameters,locked:Boolean,bpm:Int,live:Boolean,recording:Boolean,hindiUi:Boolean,inputMeter:Float,checkMeter:Float,outputMeter:Float,knobControlMode:KnobControlMode,toggleKnobControlMode:()->Unit,change:(AudioParameters)->Unit,toggleMic:()->Unit,mode:(DelayMode)->Unit,tap:()->Unit,lock:()->Unit,bypass:()->Unit,toggleRecord:()->Unit,toggleLanguage:()->Unit,openFiles:()->Unit){
 val gold=Color(0xFFD5B66F); val cream=Color(0xFFF1E5C9); val ink=Color(0xFF17191E)
 Column(Modifier.fillMaxSize().padding(horizontal=10.dp,vertical=2.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
   Column { Text(if(hindiUi)"बॉस DD-3 स्टाइल • डिजिटल डिले" else "BOSS DD-3 STYLE • DIGITAL DELAY",color=Color(0xFF008EB9),fontSize=8.sp,letterSpacing=1.2.sp,fontWeight=FontWeight.Bold);Text("NAAT VOICE",color=Color(0xFF27343C),fontSize=20.sp,fontWeight=FontWeight.Black,letterSpacing=1.3.sp) }
   Column(horizontalAlignment=Alignment.End){Text(if(live)"● LIVE" else "○ STANDBY",color=if(live)Color(0xFF43D8A8) else MUTED,fontSize=10.sp,fontWeight=FontWeight.Bold);Text(if(hindiUi)"लाइव इको" else "REAL-TIME ECHO",color=MUTED,fontSize=8.sp)}
  }
  Column(Modifier.fillMaxWidth().weight(1f).shadow(18.dp,RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(Color(0xFFF7F9FA),Color(0xFFD6DADD),Color(0xFF9DA5AB),Color(0xFFE8EBED))),RoundedCornerShape(18.dp)).padding(4.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){
   Row(Modifier.fillMaxWidth().height(14.dp).padding(horizontal=5.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){MetalJack();Text(if(hindiUi)"क्रोम इनपुट / आउटपुट" else "CHROME I/O JACKS",color=Color(0xFF58636B),fontSize=5.sp,fontWeight=FontWeight.Bold,letterSpacing=1.sp);MetalJack()}
   Row(Modifier.fillMaxWidth().padding(horizontal=4.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text("← OUTPUT",color=Color(0xFF008EB9),fontSize=7.sp,fontWeight=FontWeight.Black);Text(if(hindiUi)"डिजिटल डिले  DD-3" else "DIGITAL DELAY  DD-3",color=Color(0xFF008EB9),fontSize=9.sp,fontWeight=FontWeight.Black);Text("INPUT ←  DIRECT OUT →",color=Color(0xFF008EB9),fontSize=6.sp,fontWeight=FontWeight.Black)}
   Column(Modifier.fillMaxWidth().weight(1f).shadow(7.dp,RoundedCornerShape(12.dp)).background(Brush.verticalGradient(listOf(Color(0xFF101113),Color(0xFF25282B),Color(0xFF17191B))),RoundedCornerShape(12.dp)).padding(horizontal=6.dp,vertical=4.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Row(verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(7.dp).background(if(live)Color(0xFFE64B4B) else Color(0xFF632B30),CircleShape));Spacer(Modifier.width(4.dp));Text(if(hindiUi)"जाँच" else "CHECK",color=Color(0xFFE7DCC5),fontSize=7.sp,fontWeight=FontWeight.Black)};Text(if(live){if(hindiUi)"सिग्नल चालू" else "SIGNAL ACTIVE"}else{if(hindiUi)"तैयार" else "READY"},color=if(live)Color(0xFF49D9A1) else Color(0xFF9AA3AA),fontSize=7.sp,fontWeight=FontWeight.Bold)}
   Row(Modifier.fillMaxWidth().padding(horizontal=5.dp),horizontalArrangement=Arrangement.SpaceBetween){Text(if(hindiUi)"इन" else "IN",color=Color(0xFFE7C66A),fontSize=8.sp,fontWeight=FontWeight.Bold);Text(if(hindiUi)"लेवल" else "LEVEL",color=Color(0xFFE7C66A),fontSize=8.sp,fontWeight=FontWeight.Bold);Text(if(hindiUi)"आउट" else "OUT",color=Color(0xFFE7C66A),fontSize=8.sp,fontWeight=FontWeight.Bold)}
   Row(Modifier.fillMaxWidth().heightIn(min=142.dp),horizontalArrangement=Arrangement.spacedBy(7.dp),verticalAlignment=Alignment.CenterVertically){
    Knob("E.LEVEL",p.echoMix*100,"% ",Modifier.weight(1f),0f,100f,locked,knobControlMode){change(p.copy(echoMix=it/100f))}
    Knob("F.BACK",p.feedback*100,"% ",Modifier.weight(1f),0f,88f,locked,knobControlMode){change(p.copy(feedback=it/100f))}
    Knob("D.TIME",p.delayMs.toFloat(),"ms",Modifier.weight(1f),12f,800f,locked,knobControlMode){change(p.copy(delayMs=it.toInt().coerceIn(12,800)))}
   }
   Row(Modifier.fillMaxWidth().heightIn(min=116.dp),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
    Knob("MODE",when(p.mode){DelayMode.MS50->0f;DelayMode.MS200->1f;DelayMode.MS800->2f;DelayMode.HOLD->3f;else->2f},"S/M/L/H",Modifier.fillMaxWidth(.34f),0f,3f,locked,knobControlMode){v->mode(when(v.toInt().coerceIn(0,3)){0->DelayMode.MS50;1->DelayMode.MS200;2->DelayMode.MS800;else->DelayMode.HOLD})}
   }
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(if(hindiUi)"न्यूनतम" else "MIN",color=Color(0xFFB7C2C9),fontSize=6.sp);Text(if(hindiUi)"L: 200–800 • M: 50–200 • S: 12.5–80 ms" else "L: 200–800  •  M: 50–200  •  S: 12.5–80 ms",color=Color(0xFFD5DDE1),fontSize=6.sp);Text(if(hindiUi)"अधिकतम" else "MAX",color=Color(0xFFB7C2C9),fontSize=6.sp)}
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(if(hindiUi)"S. 50ms" else "S. 50ms",color=Color.White,fontSize=7.sp);Text(if(hindiUi)"M. 200ms" else "M. 200ms",color=Color.White,fontSize=7.sp);Text(if(hindiUi)"L. 800ms" else "L. 800ms",color=Color.White,fontSize=7.sp);Text(if(hindiUi)"होल्ड" else "HOLD",color=Color.White,fontSize=7.sp)}
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){listOf(DelayMode.MS50,DelayMode.MS200,DelayMode.MS800,DelayMode.MS3200).forEach{m->val label=when(m){DelayMode.MS50->"50ms";DelayMode.MS200->"200ms";DelayMode.MS800->"800ms";else->"3200ms"};Mode(label,p.mode==m,Modifier.weight(1f),!locked){mode(m)}}}
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){Mode(if(hindiUi)"मॉड" else "MOD",p.mode==DelayMode.MODULATE,Modifier.weight(1f),!locked){mode(DelayMode.MODULATE)};Mode(if(hindiUi)"एनालॉग" else "ANALOG",p.mode==DelayMode.ANALOG,Modifier.weight(1f),!locked){mode(DelayMode.ANALOG)};Mode(if(hindiUi)"होल्ड इको" else "HOLD ECHO",p.mode==DelayMode.HOLD,Modifier.weight(1f),!locked){mode(DelayMode.HOLD)}}
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){Action(if(hindiUi)"TAAL TAP" else "TAP TEMPO",Modifier.weight(1f)){tap()};Action(if(recording){if(hindiUi)"ROK REC" else "STOP REC"}else "RECORD",Modifier.weight(1f)){toggleRecord()};Action(if(p.mode==DelayMode.HOLD){if(hindiUi)"LOOP ON" else "LOOP ON"}else "LOOP",Modifier.weight(1f)){mode(if(p.mode==DelayMode.HOLD)DelayMode.STANDARD else DelayMode.HOLD)};Action(if(hindiUi)"RESET" else "RESET",Modifier.weight(1f)){change(AudioParameters())}}
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){Action("FILE UPLOAD",Modifier.weight(1f)){openFiles()};Action(if(hindiUi)"LANGUAGE: HINDI" else "LANGUAGE: ENGLISH",Modifier.weight(1.5f)){toggleLanguage()}}
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){Mode(if(hindiUi)"पिंग-पोंग" else "PING-PONG",p.pingPong,Modifier.weight(1f),!locked){change(p.copy(pingPong=!p.pingPong))};Mode(if(p.bypass){if(hindiUi)"बायपास चालू" else "BYPASS ON"}else{if(hindiUi)"बायपास बंद" else "BYPASS OFF"},p.bypass,Modifier.weight(1f),true){bypass()};Mode(if(locked){if(hindiUi)"अनलॉक" else "UNLOCK"}else{if(hindiUi)"लॉक" else "LOCK"},locked,Modifier.weight(1f),true){lock()}}
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(if(p.mode==DelayMode.HOLD)"HOLD ECHO • ACTIVE" else "READY",color=gold,fontSize=9.sp,fontWeight=FontWeight.Bold);Text(if(bpm>0)"TAP TEMPO • $bpm BPM" else "TAP TEMPO • READY",color=MUTED,fontSize=9.sp)}
   }
   Box(Modifier.fillMaxWidth().height(54.dp).shadow(10.dp,RoundedCornerShape(9.dp)).background(Brush.linearGradient(listOf(Color(0xFF51575C),Color(0xFF282D31),Color(0xFF111416))),RoundedCornerShape(9.dp))){
    Canvas(Modifier.fillMaxSize()){
     for(y in 0..13) for(x in 0..75){
      val px=size.width*x/75f;val py=size.height*y/14f
      drawCircle(Color.White.copy(alpha=if((x+y)%2==0).035f else .012f),.55.dp.toPx(),Offset(px,py))
     }
     drawLine(Color.White.copy(alpha=.18f),Offset(8.dp.toPx(),3.dp.toPx()),Offset(size.width-8.dp.toPx(),3.dp.toPx()),strokeWidth=1.dp.toPx())
    }
    Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){Text("B O S S",color=Color(0xFF111417),fontSize=20.sp,fontWeight=FontWeight.Black,letterSpacing=4.sp);Text(if(hindiUi)"डिजिटल डिले • फुटस्विच पैड" else "DIGITAL DELAY • FOOTSWITCH PAD",color=Color(0xFF9CA4AA),fontSize=6.sp,letterSpacing=1.sp)}
   }
   Box(Modifier.fillMaxWidth().height(15.dp),contentAlignment=Alignment.Center){Box(Modifier.size(13.dp).background(Brush.radialGradient(listOf(Color(0xFFF8FBFC),Color(0xFF78838A),Color(0xFF343B40))),CircleShape),contentAlignment=Alignment.Center){Box(Modifier.size(5.dp).background(Color(0xFF4A5359),CircleShape))}}
  }
  Button(onClick=toggleMic,modifier=Modifier.fillMaxWidth().height(40.dp),colors=ButtonDefaults.buttonColors(containerColor=if(live)Color(0xFFB83C55) else Color(0xFFB99245),contentColor=Color(0xFF080A0D))){Text(if(live){if(hindiUi)"माइक बंद करें" else "STOP LIVE MIC"}else{if(hindiUi)"लाइव माइक शुरू करें" else "START LIVE MIC"},fontSize=12.sp,fontWeight=FontWeight.Black)}
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically){
   Text(if(knobControlMode==KnobControlMode.VERTICAL_DRAG) "VERTICAL DRAG" else "ROTARY",color=MUTED,fontSize=8.sp,fontWeight=FontWeight.Bold)
   Spacer(Modifier.width(6.dp))
   TextButton(onClick=toggleKnobControlMode,contentPadding=PaddingValues(horizontal=8.dp,vertical=0.dp),modifier=Modifier.heightIn(min=48.dp)){
    Text("😊",fontSize=23.sp)
   }
  }
 }
}
@Composable private fun Live(live:Boolean,status:String,p:AudioParameters,hindiUi:Boolean,start:()->Unit,change:(AudioParameters)->Unit){
 Column(Modifier.fillMaxWidth().padding(13.dp)){Panel(Modifier.fillMaxSize()){
  Column(Modifier.fillMaxSize().padding(15.dp),horizontalAlignment=Alignment.CenterHorizontally){
   Text(if(hindiUi)"लाइव माइक्रोफोन" else "LIVE MICROPHONE",color=Color.White,fontSize=15.sp,fontWeight=FontWeight.Black)
   Spacer(Modifier.height(12.dp));Box(Modifier.size(94.dp).background(if(live)Color(0xFF123C3B) else Color(0xFF202C3C),CircleShape),contentAlignment=Alignment.Center){Text(if(live)"MIC ON" else "MIC OFF",color=if(live)NEON else MUTED,fontWeight=FontWeight.Black)}
   Text(status,color=if(live)NEON else MUTED,fontSize=10.sp);Spacer(Modifier.height(10.dp))
   Button(onClick=start,modifier=Modifier.fillMaxWidth().height(48.dp),colors=ButtonDefaults.buttonColors(containerColor=if(live)Color(0xFFB83C55) else NEON,contentColor=if(live)Color.White else BG)){Text(if(live){if(hindiUi)"लाइव माइक बंद करें" else "STOP LIVE MIC"}else{if(hindiUi)"लाइव माइक शुरू करें" else "START LIVE MIC"},fontWeight=FontWeight.Black)}
   Spacer(Modifier.height(12.dp))
   Setting(if(hindiUi)"मास्टर गेन" else "MASTER GAIN",p.masterGain,0f,1.5f,"%.2fx".format(p.masterGain)){change(p.copy(masterGain=it))}
   Setting(if(hindiUi)"रीवर्ब मिक्स" else "REVERB MIX",p.reverbMix,0f,1f,"%.0f%%".format(p.reverbMix*100)){change(p.copy(reverbMix=it))}
   Setting(if(hindiUi)"रीवर्ब अवधि" else "REVERB DECAY",p.reverbDecay,.5f,5f,"%.1fs".format(p.reverbDecay)){change(p.copy(reverbDecay=it))}
   Toggle(if(hindiUi)"नॉइज़ कम करें (फोन सपोर्ट)" else "NOISE REDUCTION (DEVICE SUPPORTED)",p.noiseReduction){change(p.copy(noiseReduction=it))}
   Toggle(if(hindiUi)"नॉइज़ गेट" else "NOISE GATE",p.noiseGate){change(p.copy(noiseGate=it))}
   Toggle(if(hindiUi)"कंप्रेसर" else "COMPRESSOR",p.compressor){change(p.copy(compressor=it))}
   Text(if(hindiUi)"AEC और नॉइज़ सप्रेसर फोन सपोर्ट होने पर काम करते हैं। हेडफोन से स्पीकर फीडबैक कम होता है।" else "AEC and Noise Suppressor activate when supported by the phone. Headphones reduce speaker feedback.",color=MUTED,fontSize=9.sp,textAlign=TextAlign.Center)
  }
 }}
}
@Composable private fun Fx(p:AudioParameters,theme:String,hindiUi:Boolean,change:(AudioParameters)->Unit,setTheme:(String)->Unit){
 Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
  Panel(Modifier.fillMaxWidth().weight(1f)){Column(Modifier.fillMaxSize().padding(12.dp)){
   Text(if(hindiUi)"5-बैंड ग्राफिक EQ" else "5-BAND GRAPHIC EQ",color=Color.White,fontWeight=FontWeight.Black,fontSize=14.sp);Text(if(hindiUi)"गेन −12 dB से +12 dB" else "Gain −12 dB to +12 dB",color=MUTED,fontSize=9.sp)
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
    listOf("NAAT VOICE","FLAT","BASS BOOST","CLEAR VOCAL").forEach { preset ->
     Mode(preset,false,Modifier.weight(1f),true) {
      val values=when(preset) {
       "NAAT VOICE" -> listOf(2f,1f,0f,2f,3f)
       "BASS BOOST" -> listOf(6f,4f,0f,-1f,-2f)
       "CLEAR VOCAL" -> listOf(-2f,-1f,2f,4f,3f)
       else -> listOf(0f,0f,0f,0f,0f)
      }
      change(p.copy(eq=values))
     }
    }
   }
   val names=listOf("80 Hz","250 Hz","1 kHz","4 kHz","10 kHz")
   Row(Modifier.fillMaxWidth().weight(1f),horizontalArrangement=Arrangement.spacedBy(4.dp)){names.forEachIndexed{i,n->Column(Modifier.weight(1f).fillMaxHeight(),horizontalAlignment=Alignment.CenterHorizontally){Text("%+.0f".format(p.eq[i]),color=NEON,fontSize=10.sp);Slider(value=p.eq[i],onValueChange={v->change(p.copy(eq=p.eq.toMutableList().also{it[i]=v}))},valueRange=-12f..12f,modifier=Modifier.weight(1f));Text(n,color=MUTED,fontSize=8.sp)}}}
   Divider(color=Color(0xFF2C3B4E));Setting(if(hindiUi)"रिवर्ब मिक्स" else "REVERB MIX",p.reverbMix,0f,1f,"%.0f%%".format(p.reverbMix*100)){change(p.copy(reverbMix=it))}
   Setting(if(hindiUi)"रूम साइज" else "ROOM SIZE",p.reverbSize,0f,1f,"%.0f%%".format(p.reverbSize*100)){change(p.copy(reverbSize=it))}
   Setting(if(hindiUi)"डिके" else "DECAY",p.reverbDecay,.5f,5f,"%.1fs".format(p.reverbDecay)){change(p.copy(reverbDecay=it))}
   Toggle(if(hindiUi)"कंप्रेसर" else "COMPRESSOR",p.compressor){change(p.copy(compressor=it))};Toggle(if(hindiUi)"नॉइज़ गेट" else "NOISE GATE",p.noiseGate){change(p.copy(noiseGate=it))};Toggle(if(hindiUi)"पिंग-पोंग स्टीरियो" else "PING-PONG STEREO",p.pingPong){change(p.copy(pingPong=it))}
  }}
  Panel(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){Text(if(hindiUi)"थीम" else "THEME",color=MUTED,fontSize=9.sp);Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){listOf("Classic Cream","Emerald Gold","Midnight Black","Ivory Silver").forEach{Mode(it,theme==it,Modifier.weight(1f),true){setTheme(it)}}}}}
 }
}
@Composable private fun PresetPage(selected:String,hindiUi:Boolean,apply:(Preset)->Unit){
 var query by remember { mutableStateOf("") }
 var filter by remember { mutableStateOf("All") }
 val visible = presets.filter { pr ->
  val matchesText = pr.name.contains(query.trim(), ignoreCase = true)
  val n = pr.name.lowercase()
  val matchesGroup = when(filter) {
   "Naat" -> n.contains("naat") || n.contains("hamd") || n.contains("manqabat") || n.contains("devotional") || n.contains("recital")
   "Qasida" -> n.contains("qasida") || n.contains("qawwali") || n.contains("mosque") || n.contains("hall")
   "Studio FX" -> n.contains("studio") || n.contains("analog") || n.contains("ping") || n.contains("slap") || n.contains("wide") || n.contains("echo") || n.contains("room")
   else -> true
  }
  matchesText && matchesGroup
 }
 Column(Modifier.fillMaxWidth().padding(horizontal=13.dp)) {
  Text(if(hindiUi)"प्रीसेट • ${presets.size} तैयार सेटअप" else "PRESET RACK • ${presets.size} READY-MADE",color=Color.White,fontWeight=FontWeight.Black,fontSize=15.sp)
  Text(if(hindiUi)"साउंड सेटअप खोजें और लागू करें।" else "Search and apply a sound setup.",color=MUTED,fontSize=9.sp)
  Spacer(Modifier.height(7.dp))
  OutlinedTextField(value=query,onValueChange={query=it},modifier=Modifier.fillMaxWidth(),singleLine=true,placeholder={Text(if(hindiUi)"कलाम या प्रीसेट खोजें…" else "Search kalam or preset name…",fontSize=11.sp)},textStyle=MaterialTheme.typography.bodySmall)
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
   listOf("All","Naat","Qasida","Studio FX").forEach { item ->
    Mode(item,filter==item,Modifier.weight(1f),true){filter=item}
   }
  }
  Spacer(Modifier.height(6.dp))
  LazyColumn(verticalArrangement=Arrangement.spacedBy(6.dp)) {
   items(visible) { pr ->
    Row(Modifier.fillMaxWidth().background(if(selected==pr.name)Color(0xFF14343B) else PANEL,RoundedCornerShape(11.dp)).clickable{apply(pr)}.padding(11.dp),verticalAlignment=Alignment.CenterVertically) {
     Column(Modifier.weight(1f)) {
      Text(pr.name,color=if(selected==pr.name)NEON else Color.White,fontWeight=FontWeight.Bold,fontSize=11.sp)
      Text(pr.delay.toString()+" ms • FB "+(pr.feedback*100).toInt()+"% • Reverb "+(pr.reverb*100).toInt()+"%",color=MUTED,fontSize=9.sp)
     }
     Text(if(hindiUi)"लागू करें" else "APPLY",color=NEON,fontSize=9.sp)
    }
   }
   if(visible.isEmpty()) item { Text(if(hindiUi)"कोई प्रीसेट नहीं मिला" else "No matching presets",color=MUTED,fontSize=11.sp,modifier=Modifier.padding(12.dp)) }
  }
 }
}
@Composable private fun Files(params:AudioParameters,name:String,status:String,playing:Boolean,duration:Int,position:Int,volume:Float,loop:Boolean,hindiUi:Boolean,pick:()->Unit,play:()->Unit,seek:(Int)->Unit,setVolume:(Float)->Unit,setLoop:(Boolean)->Unit,export:()->Unit,stop:()->Unit,change:(AudioParameters)->Unit){
 Column(Modifier.fillMaxWidth().padding(13.dp).verticalScroll(rememberScrollState())){Panel(Modifier.fillMaxWidth()){Column(Modifier.fillMaxWidth().padding(14.dp),horizontalAlignment=Alignment.CenterHorizontally){
 Text(if(hindiUi)"फाइल इको" else "FILE ECHO",color=Color.White,fontWeight=FontWeight.Black,fontSize=15.sp);Spacer(Modifier.height(10.dp));Box(Modifier.fillMaxWidth().height(82.dp).background(Color(0xFF0B1421),RoundedCornerShape(13.dp)),contentAlignment=Alignment.Center){Text("♫",color=NEON,fontSize=40.sp)}
 Text(name,color=Color.White,fontSize=11.sp,fontWeight=FontWeight.Bold,maxLines=2,textAlign=TextAlign.Center);Text(status,color=MUTED,fontSize=9.sp)
 Button(onClick=pick,modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=Color(0xFF263A52))){Text(if(hindiUi)"ऑडियो फाइल चुनें" else "CHOOSE AUDIO FILE",color=Color.White)}
 Slider(value=position.toFloat().coerceIn(0f,duration.coerceAtLeast(1).toFloat()),onValueChange={seek(it.toInt())},valueRange=0f..duration.coerceAtLeast(1).toFloat())
 Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(clock(position),color=MUTED,fontSize=9.sp);Text(clock(duration),color=MUTED,fontSize=9.sp)}
 Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)){Button(onClick=play,modifier=Modifier.weight(1f),colors=ButtonDefaults.buttonColors(containerColor=NEON,contentColor=BG)){Text(if(playing){if(hindiUi)"रोकें" else "PAUSE"}else{if(hindiUi)"चलाएं" else "PLAY"})};OutlinedButton(onClick=stop,modifier=Modifier.weight(1f)){Text(if(hindiUi)"बंद करें" else "STOP",color=Color.White)}}
 Toggle(if(hindiUi)"लूप प्लेबैक" else "LOOP PLAYBACK",loop,setLoop);Setting(if(hindiUi)"ट्रैक वॉल्यूम" else "TRACK VOLUME",volume,0f,1f,"%.0f%%".format(volume*100),setVolume);Divider(color=Color(0xFF34445A));Text(if(hindiUi)"ऑडियो इफेक्ट • बदलें और फिर सुनें" else "AUDIO EFFECTS • CHANGE AND RE-PREVIEW",color=NEON,fontSize=10.sp,fontWeight=FontWeight.Black);Setting(if(hindiUi)"डिले टाइम" else "DELAY TIME",params.delayMs.toFloat(),50f,3200f,"${params.delayMs} ms"){change(params.copy(delayMs=it.toInt(),mode=DelayMode.STANDARD))};Setting(if(hindiUi)"इको मिक्स" else "ECHO MIX",params.echoMix,0f,1f,"%.0f%%".format(params.echoMix*100)){change(params.copy(echoMix=it))};Setting(if(hindiUi)"फीडबैक" else "FEEDBACK",params.feedback,0f,.88f,"%.0f%%".format(params.feedback*100)){change(params.copy(feedback=it))};Setting(if(hindiUi)"रिवर्ब मिक्स" else "REVERB MIX",params.reverbMix,0f,1f,"%.0f%%".format(params.reverbMix*100)){change(params.copy(reverbMix=it))};Setting("REVERB DECAY",params.reverbDecay,.5f,8f,"%.1f sec".format(params.reverbDecay)){change(params.copy(reverbDecay=it))};Toggle(if(hindiUi)"पिंग-पोंग स्टीरियो" else "PING-PONG STEREO",params.pingPong){change(params.copy(pingPong=it))};Text(if(hindiUi)"इफेक्ट में बदलाव अगली प्रीव्यू और WAV एक्सपोर्ट पर लागू होंगे।" else "Effect changes apply to the next processed preview and WAV export.",color=MUTED,fontSize=8.sp,textAlign=TextAlign.Center);Button(onClick=export,modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=NEON,contentColor=BG)){Text(if(hindiUi)"इफेक्ट WAV में एक्सपोर्ट करें" else "EXPORT EFFECTS AS WAV",fontWeight=FontWeight.Black)}
 Text(if(hindiUi)"MP3 / WAV / M4A इम्पोर्ट, प्लेबैक और इफेक्ट वाला स्टीरियो WAV एक्सपोर्ट।" else "MP3 / WAV / M4A import, playback and effect-processed stereo WAV export.",color=MUTED,fontSize=9.sp,textAlign=TextAlign.Center)
 }}}
}
@Composable private fun Nav(page:Page,hindiUi:Boolean,select:(Page)->Unit){val tabs=listOf(Page.PEDAL to if(hindiUi)"पेडल" else "PEDAL",Page.LIVE to if(hindiUi)"लाइव माइक" else "LIVE MIC",Page.FILES to if(hindiUi)"फाइल इको" else "FILE ECHO",Page.PRESETS to if(hindiUi)"प्रीसेट" else "PRESETS",Page.EQUALIZER to "EQ",Page.SETTINGS to if(hindiUi)"सेटिंग्स" else "SETTINGS");Row(Modifier.fillMaxWidth().background(Color(0xFF0D1522)).padding(3.dp)){tabs.forEach{(p,label)->Box(Modifier.weight(1f).background(if(page==p)Color(0xFF16343B) else Color.Transparent,RoundedCornerShape(7.dp)).clickable{select(p)}.padding(vertical=10.dp),contentAlignment=Alignment.Center){Text(label,color=if(page==p)NEON else MUTED,fontSize=7.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)}}}}
@Composable private fun EqualizerPage(p:AudioParameters,hindiUi:Boolean,change:(AudioParameters)->Unit){Column(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){Panel(Modifier.fillMaxWidth().weight(1f)){Column(Modifier.fillMaxSize().padding(14.dp)){Text(if(hindiUi)"5-बैंड इक्वलाइज़र" else "5-BAND EQUALIZER",color=Color(0xFFD5B66F),fontSize=17.sp,fontWeight=FontWeight.Black);Text("80 Hz • 250 Hz • 1 kHz • 4 kHz • 10 kHz",color=MUTED,fontSize=9.sp);Row(Modifier.fillMaxWidth().weight(1f),horizontalArrangement=Arrangement.spacedBy(5.dp)){listOf("80","250","1k","4k","10k").forEachIndexed{i,n->Column(Modifier.weight(1f).fillMaxHeight(),horizontalAlignment=Alignment.CenterHorizontally){Text("%+.0f dB".format(p.eq[i]),color=NEON,fontSize=9.sp);Slider(value=p.eq[i],onValueChange={v->change(p.copy(eq=p.eq.toMutableList().also{it[i]=v}))},valueRange=-12f..12f,modifier=Modifier.weight(1f));Text(n,color=MUTED,fontSize=9.sp)}}}}}}}
@Composable private fun Panel(modifier:Modifier,content:@Composable ColumnScope.()->Unit){Column(modifier.background(MaterialTheme.colorScheme.surface,RoundedCornerShape(18.dp)),content=content)}
@Composable private fun Knob(label:String,value:Float,unit:String,modifier:Modifier,min:Float,max:Float,disabled:Boolean,controlMode:KnobControlMode,onValue:(Float)->Unit){
 val fraction=((value-min)/(max-min)).coerceIn(0f,1f)
 val latestFraction by rememberUpdatedState(fraction)
 val latestOnValue by rememberUpdatedState(onValue)
 val dragRangePx = with(LocalDensity.current) { 180.dp.toPx() }
 Column(modifier,horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(2.dp)){
  Text(label,color=Color.White,fontSize=8.sp,fontWeight=FontWeight.Black,letterSpacing=.25.sp,maxLines=1)
  Box(Modifier.fillMaxWidth().sizeIn(minWidth=48.dp,minHeight=48.dp).aspectRatio(1f).padding(2.dp).shadow(7.dp,CircleShape).pointerInput(disabled,min,max,controlMode){
   if(!disabled) {
    awaitEachGesture {
     val down=awaitFirstDown(requireUnconsumed=false)
     down.consume()
     var dragFraction=latestFraction
     var lastY=down.position.y
     val cx=size.width/2f
     val cy=size.height/2f
     val initialRadius = kotlin.math.hypot(down.position.x-cx,down.position.y-cy)
     var lastAngle:Float? = if(initialRadius >= minOf(size.width,size.height)*.22f) Math.toDegrees(atan2((down.position.y-cy).toDouble(),(down.position.x-cx).toDouble())).toFloat() else null
     val rotaryDeadZone = minOf(size.width,size.height)*.22f
     while(true) {
      val event=awaitPointerEvent()
      val change=event.changes.firstOrNull{it.id==down.id} ?: break
      if(!change.pressed) break
      val point=change.position
      when(controlMode) {
       KnobControlMode.VERTICAL_DRAG -> {
        val deltaY=lastY-point.y
        lastY=point.y
        dragFraction=(dragFraction+deltaY/dragRangePx*KNOB_SENSITIVITY).coerceIn(0f,1f)
       }
       KnobControlMode.ROTARY -> {
        val radius=kotlin.math.hypot(point.x-cx,point.y-cy)
        if(radius < rotaryDeadZone) {
         lastAngle=null
        } else {
         val angle=Math.toDegrees(atan2((point.y-cy).toDouble(),(point.x-cx).toDouble())).toFloat()
         val previousAngle=lastAngle
         if(previousAngle!=null) {
          var delta=angle-previousAngle
          if(delta>180f) delta-=360f
          if(delta< -180f) delta+=360f
          dragFraction=(dragFraction+delta/270f*KNOB_SENSITIVITY).coerceIn(0f,1f)
         }
         lastAngle=angle
        }
       }
      }
      latestOnValue(min+(max-min)*dragFraction)
      change.consume()
     }
    }
   }
  },contentAlignment=Alignment.Center){
   Canvas(Modifier.fillMaxSize()){
    val c=center;val r=minOf(size.width,size.height)*.47f
    drawCircle(Brush.radialGradient(listOf(Color(0xFF343A3F),Color(0xFF080A0C),Color(0xFF020304)),c,r),r,c)
    // Deep machined flutes around the black skirt: alternating raised ribs and shadow grooves.
    repeat(72){i->
     val angle=Math.toRadians(i*5.0)
     val inner=r*.70f;val outer=r*.985f
     val bright=i%2==0
     drawLine(if(bright)Color(0xFF8D969C) else Color(0xFF030506),Offset(c.x+cos(angle).toFloat()*inner,c.y+sin(angle).toFloat()*inner),Offset(c.x+cos(angle).toFloat()*outer,c.y+sin(angle).toFloat()*outer),strokeWidth=if(bright)1.45.dp.toPx() else 1.05.dp.toPx())
    }
    drawCircle(Brush.sweepGradient(listOf(Color(0xFF080A0C),Color(0xFF9AA3A9),Color(0xFF202428),Color(0xFF626B71),Color(0xFF080A0C))),r*.76f,c)
    drawCircle(Color(0xFF030405),r*.685f,c)
    drawCircle(Color(0xFF89939A).copy(alpha=.55f),r*.665f,c,style=Stroke(1.1.dp.toPx()))
    drawCircle(Brush.radialGradient(listOf(Color(0xFF59DFFF),Color(0xFF0095D9),Color(0xFF005F91)),Offset(c.x-r*.24f,c.y-r*.3f),r*.84f),r*.615f,c)
    drawCircle(Color(0xFFB8F2FF).copy(alpha=.95f),r*.615f,c,style=Stroke(1.7.dp.toPx()))
    drawCircle(Color(0xFF003E60).copy(alpha=.8f),r*.585f,c,style=Stroke(.8.dp.toPx()))
    drawCircle(Color.White.copy(alpha=.22f),r*.17f,Offset(c.x-r*.23f,c.y-r*.31f))
    val angle=Math.toRadians(-90.0+(fraction-.5f)*250.0)
    val x=c.x+cos(angle).toFloat()*r*.43f;val y=c.y+sin(angle).toFloat()*r*.43f
    drawLine(Color(0xFF05090C),Offset(c.x+cos(angle).toFloat()*r*.13f,c.y+sin(angle).toFloat()*r*.13f),Offset(x,y),strokeWidth=5.dp.toPx(),cap=androidx.compose.ui.graphics.StrokeCap.Round)
    drawLine(Color(0xFF53636A),Offset(c.x+cos(angle).toFloat()*r*.15f,c.y+sin(angle).toFloat()*r*.15f),Offset(x,y),strokeWidth=1.1.dp.toPx(),cap=androidx.compose.ui.graphics.StrokeCap.Round)
    drawCircle(Color(0xFF004B63),r*.055f,c)
    repeat(11){i->val tick=Math.toRadians(-140.0+i*28.0);val ri=r*.84f;val ro=r*.90f
     drawLine(Color.White.copy(alpha=.9f),Offset(c.x+cos(tick).toFloat()*ri,c.y+sin(tick).toFloat()*ri),Offset(c.x+cos(tick).toFloat()*ro,c.y+sin(tick).toFloat()*ro),strokeWidth=.8.dp.toPx())
    }
   }
  }
  Text(if(unit.trim().isEmpty())value.toInt().toString() else "${value.toInt()} ${unit.trim()}",color=Color(0xFFE7E9EA),fontSize=6.sp,fontWeight=FontWeight.Bold)
  if(disabled)Text("LOCKED",color=Color(0xFFFF7474),fontSize=5.sp)
 }
}
@Composable private fun Mode(label:String,selected:Boolean,modifier:Modifier,enabled:Boolean,onClick:()->Unit){Box(modifier.height(38.dp).background(if(selected)NEON else Color(0xFF25364C),RoundedCornerShape(8.dp)).clickable(enabled=enabled,onClick=onClick),contentAlignment=Alignment.Center){Text(label,color=if(selected)BG else Color.White,fontSize=8.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)}}
@Composable private fun Action(label:String,modifier:Modifier,onClick:()->Unit){OutlinedButton(onClick=onClick,modifier=modifier.height(42.dp),contentPadding=PaddingValues(3.dp)){Text(label,color=NEON,fontSize=9.sp)}}
@Composable private fun Setting(label:String,value:Float,min:Float,max:Float,display:String,onValue:(Float)->Unit){Column(Modifier.fillMaxWidth()){Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(label,color=Color.White,fontSize=9.sp,fontWeight=FontWeight.Bold);Text(display,color=NEON,fontSize=9.sp)};Slider(value=value.coerceIn(min,max),onValueChange=onValue,valueRange=min..max)}}
@Composable private fun Toggle(label:String,checked:Boolean,onChange:(Boolean)->Unit){Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(label,color=Color.White,fontSize=10.sp,modifier=Modifier.weight(1f));Switch(checked=checked,onCheckedChange=onChange)}}
private fun clock(ms:Int)="%d:%02d".format((ms.coerceAtLeast(0)/1000)/60,(ms.coerceAtLeast(0)/1000)%60)

@Composable private fun MetalJack(){Box(Modifier.size(12.dp).background(Brush.sweepGradient(listOf(Color(0xFF454D53),Color(0xFFF7FAFC),Color(0xFF7D888F),Color(0xFFEAF0F3),Color(0xFF454D53))),CircleShape),contentAlignment=Alignment.Center){Box(Modifier.size(6.dp).background(Color(0xFF343B40),CircleShape),contentAlignment=Alignment.Center){Box(Modifier.size(2.dp).background(Color(0xFF0C1115),CircleShape))}}}
