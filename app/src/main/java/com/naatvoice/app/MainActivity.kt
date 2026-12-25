package com.naatvoice.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

private val BG=Color(0xFF070B14)
private val PANEL=Color(0xFF121D2D)
private val accentState=mutableStateOf(Color(0xFF20E6D2))
private val NEON get()=accentState.value
private val MUTED=Color(0xFF91A2B9)
private enum class Page { PEDAL,PRESETS,FILES,THEMES }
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
 private val engine=AudioEngine()
 private var player:MediaPlayer?=null
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState)
 setContent {
  var page by remember{mutableStateOf(Page.PEDAL)}
  var p by remember{mutableStateOf(AudioParameters())}
  var live by remember{mutableStateOf(false)}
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
  var duration by remember{mutableIntStateOf(0)}
  var position by remember{mutableIntStateOf(0)}
  var volume by remember{mutableFloatStateOf(1f)}
  var loop by remember{mutableStateOf(false)}
  var theme by remember{mutableStateOf("Midnight Black")}
  var locked by remember{mutableStateOf(false)}
  var lastTap by remember{mutableLongStateOf(0L)}
  var bpm by remember{mutableIntStateOf(0)}
  val mic=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ok->
   if(ok){live=engine.start();status=if(live)"LIVE AUDIO RUNNING" else engine.lastError}else status="MIC PERMISSION DENIED"
  }
  val btPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ok->if(ok){route="BT CONNECT";routeOutput(true){status=it}}else status="Bluetooth permission denied"}
  val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
   if(uri!=null){
    try{contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)}catch(_:Throwable){}
    fileUri=uri;fileName=uri.lastPathSegment?.substringAfterLast('/')?:"Selected audio"
    fileStatus="Loading audio…";playing=false;player?.release();player=null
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
  LaunchedEffect(p){engine.update(p)}
  LaunchedEffect(live){while(live){inputMeter=engine.inputPeak;checkMeter=engine.checkPeak;outputMeter=engine.outputPeak;delay(80)};inputMeter=0f;checkMeter=0f;outputMeter=0f}
  LaunchedEffect(playing,fileUri){while(playing){try{position=player?.currentPosition?:position}catch(_:Throwable){};delay(250)}}
  DisposableEffect(Unit){onDispose{engine.stop();player?.release();player=null}}
  MaterialTheme(colorScheme=if(theme=="Classic Cream" || theme=="Ivory Silver") lightColorScheme(primary=Color(0xFF9A742F),background=if(theme=="Classic Cream") Color(0xFFF2E8D5) else Color(0xFFE8EDF0),surface=Color.White,onSurface=Color(0xFF24211B),onBackground=Color(0xFF24211B)) else darkColorScheme(primary=NEON,background=if(theme=="Emerald Gold") Color(0xFF071A16) else BG,surface=if(theme=="Emerald Gold") Color(0xFF122A23) else PANEL,onSurface=Color.White,onBackground=Color.White)){
   Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)){
    Header(live,route){val wantsBt=route=="Mobile Speaker";if(wantsBt&&android.os.Build.VERSION.SDK_INT>=31&&ContextCompat.checkSelfPermission(this@MainActivity,Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED)btPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)else{route=if(wantsBt)"BT CONNECT" else "Mobile Speaker";routeOutput(wantsBt){status=it}}}
    when(page){
     Page.PEDAL->Pedal(p,locked,bpm,live,inputMeter,checkMeter,outputMeter,{p=it},{if(live){engine.stop();live=false;status="READY • MIC OFF"}else if(ContextCompat.checkSelfPermission(this@MainActivity,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){live=engine.start();status=if(live)"LIVE AUDIO RUNNING" else engine.lastError}else mic.launch(Manifest.permission.RECORD_AUDIO)},{m->
      val d=when(m){DelayMode.MS50->50;DelayMode.MS200->200;DelayMode.MS800->800;DelayMode.MS3200->3200;else->p.delayMs}
      p=p.copy(mode=m,delayMs=d)
     },{val now=System.currentTimeMillis();if(lastTap!=0L&&now-lastTap<2000){val tempo=(60000L/(now-lastTap)).toInt().coerceIn(30,300);bpm=tempo;p=p.copy(delayMs=(60000/tempo).coerceIn(1,3200),mode=DelayMode.STANDARD)};lastTap=now},{locked=!locked},{p=p.copy(bypass=!p.bypass)})
     Page.THEMES->Fx(p,theme,{p=it},{theme=it;accentState.value=when(it){"Classic Cream"->Color(0xFF9A742F);"Emerald Gold"->Color(0xFF39D6A0);"Midnight Black"->Color(0xFFE7B94D);"Ivory Silver"->Color(0xFF65798D);else->Color(0xFFE7B94D)}})
     Page.PRESETS->PresetPage(selectedPreset){preset->selectedPreset=preset.name;p=p.copy(delayMs=preset.delay,feedback=preset.feedback,echoMix=preset.echo,reverbMix=preset.reverb,reverbDecay=preset.decay,pingPong=preset.name=="Ping Pong",mode=DelayMode.STANDARD);page=Page.PEDAL}
     Page.FILES->Files(fileName,fileStatus,playing,duration,position,volume,loop,{picker.launch(arrayOf("audio/*"))},{
      try {
       val mp=player
       if(mp!=null && playing){mp.pause();playing=false;fileStatus="Processed preview paused"}
       else {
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
            preview.setOnPreparedListener{prepared->duration=prepared.duration.coerceAtLeast(0);position=0;prepared.start();playing=true;fileStatus="Playing processed preview"}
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
     },{position=it;try{player?.seekTo(it)}catch(_:Throwable){}},{volume=it;try{player?.setVolume(it,it)}catch(_:Throwable){}},{loop=it;try{player?.isLooping=it}catch(_:Throwable){}}, { val uri=fileUri; if(uri==null) fileStatus="Select an audio file first" else { fileStatus="Exporting processed WAV…"; WavExporter.export(this@MainActivity,uri,p){fileStatus=it} } }, {try{player?.pause();player?.seekTo(0)}catch(_:Throwable){};playing=false;position=0})
    }
    Nav(page){page=it}
   }
  }
 }
 }
 private fun routeOutput(bt:Boolean,onStatus:(String)->Unit){
  val am=getSystemService(AUDIO_SERVICE) as AudioManager
  val wanted=if(bt) android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP else android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
  val device=am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull{it.type==wanted}
  if(device==null){onStatus(if(bt)"BT CONNECT: device not connected" else "Mobile Speaker unavailable");return}
  val routed=engine.setOutputBluetooth(bt,device)
  onStatus(if(routed) if(bt)"OUTPUT: BT CONNECT" else "OUTPUT: MOBILE SPEAKER" else engine.lastError)
 }
 override fun onDestroy(){engine.stop();player?.release();super.onDestroy()}
}

@Composable private fun Meter(label:String,level:Float,modifier:Modifier){Column(modifier){Text(label,color=Color(0xFFE7B94D),fontSize=8.sp,fontWeight=FontWeight.Bold);LinearProgressIndicator(progress={level.coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth().height(6.dp),color=if(level>.88f)Color(0xFFFF5252) else Color(0xFF37D6A5),trackColor=Color(0xFF26364B));Text("%d%%".format((level.coerceIn(0f,1f)*100).toInt()),color=Color(0xFFB7C6D9),fontSize=7.sp)}}
@Composable private fun Header(live:Boolean,route:String,onRoute:()->Unit){
 Row(Modifier.fillMaxWidth().padding(15.dp),verticalAlignment=Alignment.CenterVertically){
  Column(Modifier.weight(1f)){Text("DIGITAL DELAY MAX",color=MaterialTheme.colorScheme.onSurface,fontSize=23.sp,fontWeight=FontWeight.Black,letterSpacing=1.sp);Text("MALEK IDRISH • DIGITAL DELAY PEDAL",color=NEON,fontSize=9.sp,letterSpacing=1.sp)}
  Box(Modifier.size(9.dp).background(if(live)NEON else MUTED,CircleShape));Spacer(Modifier.width(5.dp));Text(if(live)"LIVE" else "OFF",color=if(live)NEON else MUTED,fontSize=10.sp)
  Spacer(Modifier.width(8.dp));OutlinedButton(onClick=onRoute,contentPadding=PaddingValues(horizontal=8.dp)){Text(route,fontSize=9.sp,color=NEON)}
 }
}
@Composable private fun Pedal(p:AudioParameters,locked:Boolean,bpm:Int,live:Boolean,inputMeter:Float,checkMeter:Float,outputMeter:Float,change:(AudioParameters)->Unit,toggleMic:()->Unit,mode:(DelayMode)->Unit,tap:()->Unit,lock:()->Unit,bypass:()->Unit){
 Column(Modifier.fillMaxWidth().padding(horizontal=10.dp),horizontalAlignment=Alignment.CenterHorizontally){
  Column(Modifier.fillMaxWidth().weight(1f).background(Color(0xFF080A0D),RoundedCornerShape(18.dp)).padding(12.dp),horizontalAlignment=Alignment.CenterHorizontally){
   Text("PROFESSIONAL DIGITAL DELAY PEDAL",color=Color(0xFFC8A45B),fontSize=8.sp,letterSpacing=1.5.sp)
   Button(onClick=toggleMic,modifier=Modifier.fillMaxWidth().height(34.dp),colors=ButtonDefaults.buttonColors(containerColor=if(live)Color(0xFFB83C55) else Color(0xFFB99245),contentColor=Color(0xFF080A0D))){Text(if(live)"STOP LIVE MIC" else "START LIVE MIC",fontSize=10.sp,fontWeight=FontWeight.Black)}
   Text("DIGITAL DELAY MAX",color=Color(0xFFE7B94D),fontSize=17.sp,fontWeight=FontWeight.Black,letterSpacing=1.sp)
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)){Meter("IN",inputMeter,Modifier.weight(1f));Meter("CHECK",checkMeter,Modifier.weight(1f));Meter("OUT",outputMeter,Modifier.weight(1f))}
   Spacer(Modifier.height(9.dp))
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)){
    Knob("E.LEVEL",p.echoMix*100,"% ",Modifier.weight(1f),0f,100f,locked){change(p.copy(echoMix=it/100f))}
    Knob("FEEDBACK",p.feedback*100,"% ",Modifier.weight(1f),0f,88f,locked){change(p.copy(feedback=it/100f))}
    Knob("TIME",p.delayMs.toFloat(),"ms",Modifier.weight(1f),1f,3200f,locked){change(p.copy(delayMs=it.toInt(),mode=DelayMode.STANDARD))}
   }
   Spacer(Modifier.height(5.dp))
   Box(Modifier.size(124.dp).background(Brush.radialGradient(listOf(Color(0xFF526D9C),Color(0xFF111B30),Color(0xFF05080D))),CircleShape).padding(7.dp).background(Color(0xFF101827),CircleShape),contentAlignment=Alignment.Center){
    Column(horizontalAlignment=Alignment.CenterHorizontally){
     Text("DELAY MODE",color=Color(0xFFB8C7DA),fontSize=8.sp,letterSpacing=1.sp)
     Text(when(p.mode){DelayMode.MS50->"50 ms";DelayMode.MS200->"200 ms";DelayMode.MS800->"800 ms";DelayMode.MS3200->"3200 ms";DelayMode.MODULATE->"MODULATE";DelayMode.ANALOG->"ANALOG";DelayMode.HOLD->"HOLD";else->"${p.delayMs} ms"},color=Color(0xFF75A9FF),fontSize=18.sp,fontWeight=FontWeight.Black)
     Text("TAP TO SET",color=Color(0xFFE7B94D),fontSize=7.sp,modifier=Modifier.clickable{tap()}.padding(5.dp))
    }
   }
   Spacer(Modifier.height(8.dp))
   val modes=listOf(DelayMode.MS50,DelayMode.MS200,DelayMode.MS800,DelayMode.MS3200,DelayMode.MODULATE,DelayMode.ANALOG,DelayMode.HOLD)
   modes.chunked(4).forEach{row->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){row.forEach{m->val label=when(m){DelayMode.MS50->"50ms";DelayMode.MS200->"200ms";DelayMode.MS800->"800ms";DelayMode.MS3200->"3200ms";DelayMode.MODULATE->"MOD";DelayMode.ANALOG->"ANALOG";else->"HOLD"};Mode(label,p.mode==m,Modifier.weight(1f),!locked){mode(m)}}};Spacer(Modifier.height(4.dp))}
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)){Action(if(locked)"UNLOCK" else "LOCK",Modifier.weight(1f),lock);Action(if(p.bypass)"FX ON" else "BYPASS",Modifier.weight(1f),bypass)}
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)){Mode(if(p.pingPong)"PING-PONG ON" else "PING-PONG OFF",p.pingPong,Modifier.weight(1f),!locked){change(p.copy(pingPong=!p.pingPong))};Mode(if(p.bypass)"FX BYPASSED" else "FX ACTIVE",!p.bypass,Modifier.weight(1f),true){bypass()}}
  }
  Spacer(Modifier.height(7.dp))
  Column(Modifier.fillMaxWidth().background(Color(0xFFF1E8D7),RoundedCornerShape(16.dp)).padding(10.dp)){
   Text("DIGITAL DELAY MAX",color=Color(0xFF17243B),fontSize=13.sp,fontWeight=FontWeight.Black)
   Text("ELVEL  •  FEEDBACK  •  TIME",color=Color(0xFF6E685D),fontSize=8.sp)
   Spacer(Modifier.height(6.dp))
   Text("LIVE MIC SETTINGS",color=Color(0xFF243B5C),fontSize=9.sp,fontWeight=FontWeight.Black)
   Text("Careful: Use earphones or keep speaker away from mic to prevent feedback howl.",color=Color(0xFF8B3E32),fontSize=8.sp)
   Setting("MASTER GAIN",p.masterGain,0f,1.5f,"%.2fx".format(p.masterGain)){change(p.copy(masterGain=it))}
   Setting("REVERB MIX",p.reverbMix,0f,1f,"%.0f%%".format(p.reverbMix*100)){change(p.copy(reverbMix=it))}
   Toggle("NOISE GATE",p.noiseGate){change(p.copy(noiseGate=it))}
   Toggle("COMPRESSOR",p.compressor){change(p.copy(compressor=it))}
   Toggle("PING-PONG STEREO",p.pingPong){change(p.copy(pingPong=it))}
   Setting("REVERB SIZE",p.reverbSize,0f,1f,"%.0f%%".format(p.reverbSize*100)){change(p.copy(reverbSize=it))}
   Setting("REVERB DECAY",p.reverbDecay,.5f,8f,"%.1fs".format(p.reverbDecay)){change(p.copy(reverbDecay=it))}
   Text(if(bpm>0)"TAP TEMPO • $bpm BPM" else "TAP TEMPO • READY",color=Color(0xFF253D61),fontSize=8.sp,modifier=Modifier.align(Alignment.End).clickable{tap()}.padding(top=5.dp))
  }
 }
}
@Composable private fun Live(live:Boolean,status:String,p:AudioParameters,start:()->Unit,change:(AudioParameters)->Unit){
 Column(Modifier.fillMaxWidth().padding(13.dp)){Panel(Modifier.fillMaxSize()){
  Column(Modifier.fillMaxSize().padding(15.dp),horizontalAlignment=Alignment.CenterHorizontally){
   Text("LIVE MICROPHONE",color=Color.White,fontSize=15.sp,fontWeight=FontWeight.Black)
   Spacer(Modifier.height(12.dp));Box(Modifier.size(94.dp).background(if(live)Color(0xFF123C3B) else Color(0xFF202C3C),CircleShape),contentAlignment=Alignment.Center){Text(if(live)"MIC ON" else "MIC OFF",color=if(live)NEON else MUTED,fontWeight=FontWeight.Black)}
   Text(status,color=if(live)NEON else MUTED,fontSize=10.sp);Spacer(Modifier.height(10.dp))
   Button(onClick=start,modifier=Modifier.fillMaxWidth().height(48.dp),colors=ButtonDefaults.buttonColors(containerColor=if(live)Color(0xFFB83C55) else NEON,contentColor=if(live)Color.White else BG)){Text(if(live)"STOP LIVE MIC" else "START LIVE MIC",fontWeight=FontWeight.Black)}
   Spacer(Modifier.height(12.dp))
   Setting("MASTER GAIN",p.masterGain,0f,1.5f,"%.2fx".format(p.masterGain)){change(p.copy(masterGain=it))}
   Setting("REVERB MIX",p.reverbMix,0f,1f,"%.0f%%".format(p.reverbMix*100)){change(p.copy(reverbMix=it))}
   Setting("REVERB DECAY",p.reverbDecay,.5f,5f,"%.1fs".format(p.reverbDecay)){change(p.copy(reverbDecay=it))}
   Toggle("NOISE GATE",p.noiseGate){change(p.copy(noiseGate=it))}
   Toggle("COMPRESSOR",p.compressor){change(p.copy(compressor=it))}
   Text("AEC and Noise Suppressor activate when supported by the phone. Headphones reduce speaker feedback.",color=MUTED,fontSize=9.sp,textAlign=TextAlign.Center)
  }
 }}
}
@Composable private fun Fx(p:AudioParameters,theme:String,change:(AudioParameters)->Unit,setTheme:(String)->Unit){
 Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
  Panel(Modifier.fillMaxWidth().weight(1f)){Column(Modifier.fillMaxSize().padding(12.dp)){
   Text("5-BAND GRAPHIC EQ",color=Color.White,fontWeight=FontWeight.Black,fontSize=14.sp);Text("Gain −12 dB to +12 dB",color=MUTED,fontSize=9.sp)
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
   Divider(color=Color(0xFF2C3B4E));Setting("REVERB MIX",p.reverbMix,0f,1f,"%.0f%%".format(p.reverbMix*100)){change(p.copy(reverbMix=it))}
   Setting("ROOM SIZE",p.reverbSize,0f,1f,"%.0f%%".format(p.reverbSize*100)){change(p.copy(reverbSize=it))}
   Setting("DECAY",p.reverbDecay,.5f,5f,"%.1fs".format(p.reverbDecay)){change(p.copy(reverbDecay=it))}
   Toggle("COMPRESSOR",p.compressor){change(p.copy(compressor=it))};Toggle("NOISE GATE",p.noiseGate){change(p.copy(noiseGate=it))
   }
  }}
  Panel(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){Text("THEME",color=MUTED,fontSize=9.sp);Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){listOf("Classic Cream","Emerald Gold","Midnight Black","Ivory Silver").forEach{Mode(it,theme==it,Modifier.weight(1f),true){setTheme(it)}}}}}
 }
}
@Composable private fun PresetPage(selected:String,apply:(Preset)->Unit){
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
  Text("PRESET RACK • ${presets.size} READY-MADE",color=Color.White,fontWeight=FontWeight.Black,fontSize=15.sp)
  Text("Search and apply a sound setup.",color=MUTED,fontSize=9.sp)
  Spacer(Modifier.height(7.dp))
  OutlinedTextField(value=query,onValueChange={query=it},modifier=Modifier.fillMaxWidth(),singleLine=true,placeholder={Text("Search kalam or preset name…",fontSize=11.sp)},textStyle=MaterialTheme.typography.bodySmall)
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
     Text("APPLY",color=NEON,fontSize=9.sp)
    }
   }
   if(visible.isEmpty()) item { Text("No matching presets",color=MUTED,fontSize=11.sp,modifier=Modifier.padding(12.dp)) }
  }
 }
}
@Composable private fun Files(name:String,status:String,playing:Boolean,duration:Int,position:Int,volume:Float,loop:Boolean,pick:()->Unit,play:()->Unit,seek:(Int)->Unit,setVolume:(Float)->Unit,setLoop:(Boolean)->Unit,export:()->Unit,stop:()->Unit){
 Column(Modifier.fillMaxWidth().padding(13.dp)){Panel(Modifier.fillMaxSize()){Column(Modifier.fillMaxSize().padding(14.dp),horizontalAlignment=Alignment.CenterHorizontally){
 Text("FILE ECHO",color=Color.White,fontWeight=FontWeight.Black,fontSize=15.sp);Spacer(Modifier.height(10.dp));Box(Modifier.fillMaxWidth().height(82.dp).background(Color(0xFF0B1421),RoundedCornerShape(13.dp)),contentAlignment=Alignment.Center){Text("♫",color=NEON,fontSize=40.sp)}
 Text(name,color=Color.White,fontSize=11.sp,fontWeight=FontWeight.Bold,maxLines=2,textAlign=TextAlign.Center);Text(status,color=MUTED,fontSize=9.sp)
 Button(onClick=pick,modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=Color(0xFF263A52))){Text("CHOOSE AUDIO FILE",color=Color.White)}
 Slider(value=position.toFloat().coerceIn(0f,duration.coerceAtLeast(1).toFloat()),onValueChange={seek(it.toInt())},valueRange=0f..duration.coerceAtLeast(1).toFloat())
 Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(clock(position),color=MUTED,fontSize=9.sp);Text(clock(duration),color=MUTED,fontSize=9.sp)}
 Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)){Button(onClick=play,modifier=Modifier.weight(1f),colors=ButtonDefaults.buttonColors(containerColor=NEON,contentColor=BG)){Text(if(playing)"PAUSE" else "PLAY")};OutlinedButton(onClick=stop,modifier=Modifier.weight(1f)){Text("STOP",color=Color.White)}}
 Toggle("LOOP PLAYBACK",loop,setLoop);Setting("TRACK VOLUME",volume,0f,1f,"%.0f%%".format(volume*100),setVolume);Button(onClick=export,modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=NEON,contentColor=BG)){Text("EXPORT EFFECTS AS WAV",fontWeight=FontWeight.Black)}
 Text("MP3 / WAV / M4A import, playback and effect-processed stereo WAV export.",color=MUTED,fontSize=9.sp,textAlign=TextAlign.Center)
 }}}
}
@Composable private fun Nav(page:Page,select:(Page)->Unit){val tabs=listOf(Page.PEDAL to "LIVE MIC",Page.FILES to "FILE ECHO",Page.PRESETS to "PRESETS",Page.THEMES to "THEMES");Row(Modifier.fillMaxWidth().background(Color(0xFF0D1522)).padding(5.dp)){tabs.forEach{(p,label)->Box(Modifier.weight(1f).background(if(page==p)Color(0xFF16343B) else Color.Transparent,RoundedCornerShape(8.dp)).clickable{select(p)}.padding(vertical=11.dp),contentAlignment=Alignment.Center){Text(label,color=if(page==p)NEON else MUTED,fontSize=8.sp,fontWeight=FontWeight.Bold)}}}}
@Composable private fun Panel(modifier:Modifier,content:@Composable ColumnScope.()->Unit){Column(modifier.background(MaterialTheme.colorScheme.surface,RoundedCornerShape(18.dp)),content=content)}
@Composable private fun Knob(label:String,value:Float,unit:String,modifier:Modifier,min:Float,max:Float,disabled:Boolean,onValue:(Float)->Unit){Column(modifier,horizontalAlignment=Alignment.CenterHorizontally){Box(Modifier.size(68.dp).background(Brush.linearGradient(listOf(Color(0xFF526B87),Color(0xFF0B1420))),CircleShape).padding(5.dp).background(Color(0xFF0C1725),CircleShape),contentAlignment=Alignment.Center){Column(horizontalAlignment=Alignment.CenterHorizontally){Text(value.toInt().toString(),color=NEON,fontSize=17.sp,fontWeight=FontWeight.Black);Text(unit,color=MUTED,fontSize=8.sp)}};Text(label,color=Color.White,fontSize=8.sp,fontWeight=FontWeight.Bold);Slider(value=value.coerceIn(min,max),onValueChange=onValue,valueRange=min..max,enabled=!disabled)}}
@Composable private fun Mode(label:String,selected:Boolean,modifier:Modifier,enabled:Boolean,onClick:()->Unit){Box(modifier.height(32.dp).background(if(selected)NEON else Color(0xFF25364C),RoundedCornerShape(8.dp)).clickable(enabled=enabled,onClick=onClick),contentAlignment=Alignment.Center){Text(label,color=if(selected)BG else Color.White,fontSize=8.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)}}
@Composable private fun Action(label:String,modifier:Modifier,onClick:()->Unit){OutlinedButton(onClick=onClick,modifier=modifier.height(36.dp),contentPadding=PaddingValues(3.dp)){Text(label,color=NEON,fontSize=9.sp)}}
@Composable private fun Setting(label:String,value:Float,min:Float,max:Float,display:String,onValue:(Float)->Unit){Column(Modifier.fillMaxWidth()){Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(label,color=Color.White,fontSize=9.sp,fontWeight=FontWeight.Bold);Text(display,color=NEON,fontSize=9.sp)};Slider(value=value.coerceIn(min,max),onValueChange=onValue,valueRange=min..max)}}
@Composable private fun Toggle(label:String,checked:Boolean,onChange:(Boolean)->Unit){Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(label,color=Color.White,fontSize=10.sp,modifier=Modifier.weight(1f));Switch(checked=checked,onCheckedChange=onChange)}}
private fun clock(ms:Int)="%d:%02d".format((ms.coerceAtLeast(0)/1000)/60,(ms.coerceAtLeast(0)/1000)%60)
