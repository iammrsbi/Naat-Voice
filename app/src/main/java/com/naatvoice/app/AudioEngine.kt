package com.naatvoice.app

import android.media.*
import android.content.Context
import java.io.File
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.media.audiofx.AutomaticGainControl
import kotlin.math.*

data class AudioParameters(
    val delayMs:Int=380,val feedback:Float=.35f,val echoMix:Float=.40f,
    val mode:DelayMode=DelayMode.STANDARD,val reverbMix:Float=.30f,val reverbSize:Float=.75f,
    val reverbDecay:Float=2.8f,val eq:List<Float> = listOf(0f,0f,0f,0f,0f),
    val compressor:Boolean=true,val noiseGate:Boolean=false,val noiseReduction:Boolean=true,val pingPong:Boolean=false,val masterGain:Float=.85f,val bypass:Boolean=false
)
enum class DelayMode { MS50,MS200,MS800,MS3200,MODULATE,ANALOG,HOLD,STANDARD }

class AudioEngine {
 @Volatile private var params=AudioParameters()
 @Volatile private var running=false
 val isRunning:Boolean get()=running
 private var input:AudioRecord?=null
 private var output:AudioTrack?=null
 private var thread:Thread?=null
 private val liveRecorder=LiveWavRecorder()
 private var aec:AcousticEchoCanceler?=null
 private var ns:NoiseSuppressor?=null
 private var agc:AutomaticGainControl?=null
 @Volatile var lastError="Ready";private set
 @Volatile var inputPeak:Float=0f;private set
 @Volatile var checkPeak:Float=0f;private set
 @Volatile var outputPeak:Float=0f;private set
 @Volatile private var bluetoothOutput=false
 @Volatile private var preferredOutputDevice:AudioDeviceInfo?=null
 fun update(value:AudioParameters){params=value;try{ns?.enabled=value.noiseReduction}catch(_:Throwable){}}
 fun startRecording(cacheDir:File):Boolean = if(running) liveRecorder.start(cacheDir) else false
 fun stopRecording(context:Context):String = liveRecorder.stop(context)
 @Synchronized fun setOutputBluetooth(enabled:Boolean, device:AudioDeviceInfo?):Boolean {
  bluetoothOutput=enabled
  preferredOutputDevice=device
  if(device==null){lastError=if(enabled)"Bluetooth audio device not connected" else "Phone speaker unavailable";return false}
  val track=output ?: return true
  return try {
   val ok=track.setPreferredDevice(device)
   lastError=if(ok) (if(enabled)"Output: BT CONNECT" else "Output: Mobile Speaker") else "Unable to select output device"
   ok
  } catch(t:Throwable){lastError=t.message?:"Output routing failed";false}
 }
 @Synchronized fun start():Boolean {
  if(running)return true
  val rate=44100
  val im=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
  val om=AudioTrack.getMinBufferSize(rate,AudioFormat.CHANNEL_OUT_STEREO,AudioFormat.ENCODING_PCM_16BIT)
  if(im<=0||om<=0){lastError="Unsupported audio buffer";return false}
  try{
   val rec=AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
    .setBufferSizeInBytes(max(im*2,8192)).build()
   if(rec.state!=AudioRecord.STATE_INITIALIZED){rec.release();lastError="Microphone initialization failed";return false}
   val track=AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
    .setBufferSizeInBytes(max(om*2,16384)).setTransferMode(AudioTrack.MODE_STREAM).build()
   if(track.state!=AudioTrack.STATE_INITIALIZED){rec.release();track.release();lastError="Speaker output initialization failed";return false}
   input=rec;output=track
   val outputRouteReady=applyOutputRoute(track)
   if(AcousticEchoCanceler.isAvailable())aec=AcousticEchoCanceler.create(rec.audioSessionId)
   if(NoiseSuppressor.isAvailable())ns=NoiseSuppressor.create(rec.audioSessionId)
   if(AutomaticGainControl.isAvailable())agc=AutomaticGainControl.create(rec.audioSessionId)
   aec?.enabled=true;ns?.enabled=params.noiseReduction;agc?.enabled=false
   running=true;rec.startRecording();track.play()
   thread=Thread({audioLoop(rec,track,rate)},"NaatVoice-DSP").also{it.start()}
   lastError=if(outputRouteReady)"Live audio running" else "Live audio running • selected output routing failed";return true
  }catch(t:Throwable){lastError=t.message?:"Audio start failed";stop();return false}
 }
 private fun softLimit(sample:Float):Float {
  val x=sample.coerceIn(-4f,4f)
  val magnitude=kotlin.math.abs(x)
  if(magnitude<=0.78f)return x
  val limited=0.78f+0.20f*kotlin.math.tanh(((magnitude-0.78f)/0.20f).toDouble()).toFloat()
  return kotlin.math.sign(x)*limited
 }
 private fun applyOutputRoute(track:AudioTrack):Boolean {
  val device=preferredOutputDevice
  if(device==null) {
   if(bluetoothOutput)lastError="Bluetooth audio device not connected"
   return !bluetoothOutput
  }
  val routed=try{track.setPreferredDevice(device)}catch(t:Throwable){lastError=t.message?:"Output routing failed";false}
  if(!routed)lastError="Unable to route audio to selected output device"
  return routed
 }
 private fun audioLoop(rec:AudioRecord,track:AudioTrack,rate:Int){
  android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
  val dsp=DspProcessor(rate);val src=ShortArray(256);val dst=ShortArray(512);val sampleOut=FloatArray(2)
  while(running){
   try {
    var inPeak=0f;var dspPeak=0f;var outPeak=0f
    val count=rec.read(src,0,src.size,AudioRecord.READ_BLOCKING)
    if(count<0){lastError="Microphone read failed: $count";running=false;break}
    if(count==0)continue
    for(i in 0 until count){
     val raw=src[i]/32768f
     inPeak=max(inPeak,abs(raw))
     dsp.process(raw,params,sampleOut)
     dspPeak=max(dspPeak,max(abs(sampleOut[0]),abs(sampleOut[1])))
     val left=softLimit(sampleOut[0]);val right=softLimit(sampleOut[1])
     outPeak=max(outPeak,max(abs(left),abs(right)))
     dst[i*2]=(left*32767f).toInt().toShort()
     dst[i*2+1]=(right*32767f).toInt().toShort()
    }
    inputPeak=inPeak;checkPeak=dspPeak.coerceAtMost(1f);outputPeak=outPeak
    var sent=0;val total=count*2
    liveRecorder.append(dst,total)
    while(sent<total&&running){
     val n=track.write(dst,sent,total-sent,AudioTrack.WRITE_BLOCKING)
     if(n<0){lastError="Speaker write failed: $n";running=false;break}
     if(n==0)break
     sent+=n
    }
   } catch(t:Throwable) {
    lastError=t.message?: "Live audio processing failed"
    running=false
   }
  }
 }
 @Synchronized fun stop(){
  running=false;liveRecorder.cancel();inputPeak=0f;checkPeak=0f;outputPeak=0f;try{input?.stop()}catch(_:Throwable){}
  try{thread?.join(700)}catch(_:InterruptedException){Thread.currentThread().interrupt()}
  try{output?.pause();output?.flush();output?.stop()}catch(_:Throwable){}
  try{input?.release();output?.release()}catch(_:Throwable){}
  try{aec?.release();ns?.release();agc?.release()}catch(_:Throwable){}
  input=null;output=null;thread=null;aec=null;ns=null;agc=null
 }
}

internal class DspProcessor(private val rate:Int){
 private val left=FloatArray(rate*4);private val right=FloatArray(rate*4)
 private val revL=FloatArray(rate/5);private val revR=FloatArray(rate/4)
 private var pos=0;private var revPosL=0;private var revPosR=0;private var holdStart=0;private var holdPosition=0;private var holdLength=1;private var holding=false;private var lfo=0;private var envelope=0f;private var noiseEnvelope=0f
 private val filters=Array(5){Biquad()};private val freqs=floatArrayOf(80f,250f,1000f,4000f,10000f);private val prev=FloatArray(5){999f}
 fun process(input:Float,p:AudioParameters,out:FloatArray){
  require(out.size >= 2) { "DSP output buffer must contain left and right samples" }
  val safeInput=if(input.isFinite()) input.coerceIn(-1f,1f) else 0f
  var dry=safeInput
  // Smooth the detector envelope to avoid sample-to-sample gain modulation and audible distortion.
  val magnitude=abs(dry)
  noiseEnvelope += (magnitude-noiseEnvelope) * if(magnitude>noiseEnvelope) .08f else .002f
  if(p.noiseReduction){val level=noiseEnvelope;val reduction=when{level<=.003f->.12f;level>=.018f->1f;else->.12f+(level-.003f)/.015f*.88f};dry*=reduction}
  if(p.noiseGate){envelope=envelope*.995f+abs(dry)*.005f;if(envelope<.009f)dry=0f}
  for(i in 0..4){val g=p.eq.getOrElse(i){0f};if(prev[i]!=g){filters[i].setPeaking(rate.toFloat(),freqs[i],1f,g);prev[i]=g};dry=filters[i].process(dry)}
  if(p.compressor&&abs(dry)>.42f)dry=sign(dry)*(.42f+(abs(dry)-.42f)*.42f)
  val delay=when(p.mode){DelayMode.MS50->50;DelayMode.MS200->200;DelayMode.MS800->800;DelayMode.MS3200->3200;else->p.delayMs.coerceIn(1,3200)}
  val wobble=if(p.mode==DelayMode.MODULATE)(sin(lfo*.012)*12.0).toInt() else 0;lfo++
  val samples=((delay+wobble)*rate/1000).coerceIn(1,left.size-1);val read=(pos-samples+left.size)%left.size
  var dl=left[read];var dr=right[read]
  if(p.mode==DelayMode.HOLD){if(!holding){holdStart=read;holdLength=samples;holdPosition=0;holding=true};val holdIndex=(holdStart+holdPosition)%left.size;dl=left[holdIndex];dr=right[holdIndex];holdPosition=(holdPosition+1)%holdLength}
  else{holding=false;val fb=p.feedback.coerceIn(0f,.88f);if(!p.pingPong){left[pos]=dry+dl*fb;right[pos]=dry+dr*fb}else{left[pos]=dry+dr*fb;right[pos]=dl*fb}}
  val wetL=if(p.mode==DelayMode.ANALOG)dl*.92f else dl;val wetR=if(p.mode==DelayMode.ANALOG)dr*.92f else dr
  val size=p.reverbSize.coerceIn(0f,1f);val revTapL=(revL.size*(.30f+.70f*size)).toInt().coerceIn(1,revL.size-1);val revTapR=(revR.size*(.30f+.70f*size)).toInt().coerceIn(1,revR.size-1);val rl=revL[(revPosL-revTapL+revL.size)%revL.size];val rr=revR[(revPosR-revTapR+revR.size)%revR.size];val decay=10f.pow((-3f*(max(revTapL,revTapR).toFloat()/rate.toFloat())/p.reverbDecay.coerceIn(.5f,8f)))
  val reverbInput=if(p.mode==DelayMode.HOLD)0f else dry;revL[revPosL]=(reverbInput+rr*decay).coerceIn(-1f,1f);revR[revPosR]=(reverbInput+rl*decay).coerceIn(-1f,1f)
  revPosL=(revPosL+1)%revL.size;revPosR=(revPosR+1)%revR.size
  val hold=p.mode==DelayMode.HOLD;val dryMix=if(hold)0f else dry;val rv=if(hold)0f else p.reverbMix.coerceIn(0f,1f)*p.reverbSize.coerceIn(0f,1f);val echo=if(hold)1f else p.echoMix.coerceIn(0f,1f);val gain=p.masterGain.coerceIn(0f,1.5f)
  var l=(dryMix*(1f-echo*.45f)+wetL*echo+rl*rv)*gain;var r=(dryMix*(1f-echo*.45f)+wetR*echo+rr*rv)*gain
  if(p.bypass){l=safeInput*gain;r=safeInput*gain};if(p.mode!=DelayMode.HOLD)pos=(pos+1)%left.size;out[0]=l;out[1]=r
 }
}
private class Biquad{
 private var b0=1f;private var b1=0f;private var b2=0f;private var a1=0f;private var a2=0f
 private var x1=0f;private var x2=0f;private var y1=0f;private var y2=0f
 fun setPeaking(sr:Float,f:Float,q:Float,db:Float){val a=10.0.pow((db.coerceIn(-12f,12f)/40f).toDouble()).toFloat();val w=(2.0*Math.PI*f/sr).toFloat();val al=sin(w)/(2f*q);val c=cos(w);val a0=1f+al/a;b0=(1f+al*a)/a0;b1=(-2f*c)/a0;b2=(1f-al*a)/a0;a1=(-2f*c)/a0;a2=(1f-al/a)/a0}
 fun process(x:Float):Float{val y=b0*x+b1*x1+b2*x2-a1*y1-a2*y2;x2=x1;x1=x;y2=y1;y1=y;return y}
}
