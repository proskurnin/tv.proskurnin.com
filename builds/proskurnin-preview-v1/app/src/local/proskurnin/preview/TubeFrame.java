package local.proskurnin.preview;

/** Scale the raster to a horizontal line, then collapse the beam to its centre. */
final class TubeFrame {
    float width, height, light;
    boolean update(long elapsed,boolean opening,boolean demo) {
        int duration=demo?720:opening?450:240;
        if (elapsed>=duration) return false;
        float t=Math.max(0,elapsed)/(float)duration;
        float fraction=opening?t:1-t;
        width=Math.min(1,fraction/.38f);
        float vertical=Math.max(0,(fraction-.38f)/.62f);
        height=vertical*vertical*(3-2*vertical);
        light=Math.min(1,fraction*10)*Math.max(0,1-vertical/.45f);
        return true;
    }
}
