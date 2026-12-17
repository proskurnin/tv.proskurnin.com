package local.proskurnin.preview;

/** Time and position are supplied by the player. Never convert an idle session into a view. */
final class PlaybackSample {
    final String title;
    final long position,duration,reported;
    PlaybackSample(String title,long position,long duration,long reported){
        this.title=title;this.position=position;this.duration=duration;this.reported=reported;
    }
    static PlaybackSample capture(String title,long position,long duration,long changed,long elapsed,long now){
        if(title==null||title.trim().isEmpty()||title.length()>240||position<=0||changed<=0||
           changed>elapsed||elapsed-changed>86400000L||duration>0&&position>duration)return null;
        return new PlaybackSample(title.trim(),position,Math.max(0,duration),now-(elapsed-changed));
    }
}
