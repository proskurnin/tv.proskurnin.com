package local.proskurnin.preview;

import android.media.*;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;

/** Short synthesized PCM notes. Never change the device volume or request exclusive focus. */
final class HomeSounds {
    private final HandlerThread thread = new HandlerThread("home-sounds");
    private Handler audio;
    private AudioTrack click, chime;
    private long last;
    private volatile int epoch;

    void play(boolean celebration) {
        long now = SystemClock.uptimeMillis();
        if (!celebration && now-last<85) return;
        last=now;
        if (audio==null) {
            thread.start();
            audio=new Handler(thread.getLooper());
        }
        int token=epoch;
        audio.post(()->{
            if (token!=epoch) return;
            try {
                if (celebration && chime==null) chime=track(true);
                if (!celebration && click==null) click=track(false);
                AudioTrack sound=celebration?chime:click;
                if (token!=epoch) return;
                sound.stop();
                sound.reloadStaticData();
                sound.play();
            } catch (RuntimeException ignored) { release(); }
        });
    }

    private static AudioTrack track(boolean celebration) {
        int rate=24000;
        double[] notes=celebration?new double[]{659,831,988,1319}:new double[]{740};
        int step=celebration?2400:840;
        short[] samples=new short[step*notes.length];
        for (int i=0;i<samples.length;i++) {
            double t=(i%step)/(double)step;
            double shape=Math.min(1,t*12)*Math.pow(1-t,2);
            samples[i]=(short)(4600*shape*Math.sin(2*Math.PI*notes[i/step]*(i%step)/rate));
        }
        AudioTrack result=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(samples.length*2).build();
        if (result.write(samples,0,samples.length)!=samples.length) {
            result.release();
            throw new IllegalStateException();
        }
        return result;
    }

    private void release() {
        if (click!=null) click.release();
        if (chime!=null) chime.release();
        click=chime=null;
    }
    void stop() { epoch++; if(audio!=null) audio.post(this::release); }
    void close() { stop(); if(audio!=null) thread.quitSafely(); }
}
