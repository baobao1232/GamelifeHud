package io.github.nacvark.hudengine.paper.model;

import java.util.*;

/** Pure Blockbench keyframe evaluator. Produces local bone poses for a render adapter. */
public final class BbModelAnimationSampler {
    private BbModelAnimationSampler() {}

    public record Vector(double x, double y, double z) {
        static Vector zero() { return new Vector(0, 0, 0); }
        static Vector one() { return new Vector(1, 1, 1); }
        Vector lerp(Vector b, double t) { return new Vector(mix(x,b.x,t),mix(y,b.y,t),mix(z,b.z,t)); }
    }
    public record BonePose(Vector position, Vector rotation, Vector scale) {
        static BonePose identity() { return new BonePose(Vector.zero(),Vector.zero(),Vector.one()); }
    }

    public static Map<String, BonePose> sample(BbModelData.Animation animation, double seconds) {
        Objects.requireNonNull(animation, "animation");
        if (animation.keyframes().isEmpty()) return Map.of();
        double time = Math.max(0, seconds);
        if (animation.length() > 0) time = animation.loop()
                ? time % animation.length() : Math.min(time, animation.length());

        Map<String,Map<String,List<BbModelData.Keyframe>>> tracks = new LinkedHashMap<>();
        for (var frame : animation.keyframes()) tracks
                .computeIfAbsent(frame.animatorUuid(), k -> new LinkedHashMap<>())
                .computeIfAbsent(frame.channel().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(frame);

        Map<String,BonePose> result = new LinkedHashMap<>();
        for (var bone : tracks.entrySet()) {
            BonePose pose = BonePose.identity();
            for (var track : bone.getValue().entrySet()) {
                Vector v = sampleTrack(track.getValue(), track.getKey(), time);
                pose = switch (track.getKey()) {
                    case "position" -> new BonePose(v,pose.rotation(),pose.scale());
                    case "rotation" -> new BonePose(pose.position(),v,pose.scale());
                    case "scale" -> new BonePose(pose.position(),pose.rotation(),v);
                    default -> pose;
                };
            }
            result.put(bone.getKey(),pose);
        }
        return Collections.unmodifiableMap(result);
    }

    private static Vector sampleTrack(List<BbModelData.Keyframe> source,String channel,double time) {
        List<BbModelData.Keyframe> frames=source.stream().sorted(Comparator.comparingDouble(BbModelData.Keyframe::time)).toList();
        if(frames.isEmpty()) return defaultValue(channel);
        if(time<=frames.getFirst().time()) return point(frames.getFirst(),channel);
        for(int i=1;i<frames.size();i++) {
            var next=frames.get(i);
            if(time>next.time()) continue;
            var before=frames.get(i-1);
            double duration=next.time()-before.time();
            if(duration<=0) return point(next,channel);
            double t=Math.clamp((time-before.time())/duration,0.0,1.0);
            String mode=before.interpolation().toLowerCase(Locale.ROOT);
            if(mode.equals("step")) return point(before,channel);
            Vector a=point(before,channel), b=point(next,channel);
            if(mode.equals("catmullrom")||mode.equals("catmull_rom")) {
                Vector p0=i>=2?point(frames.get(i-2),channel):a;
                Vector p3=i+1<frames.size()?point(frames.get(i+1),channel):b;
                return catmull(p0,a,b,p3,t);
            }
            return a.lerp(b,t);
        }
        return point(frames.getLast(),channel);
    }

    private static Vector defaultValue(String channel) { return channel.equals("scale")?Vector.one():Vector.zero(); }
    private static Vector point(BbModelData.Keyframe frame,String channel) {
        if(frame.dataPoints().isEmpty()) return defaultValue(channel);
        List<Double> p=frame.dataPoints().getFirst();
        return new Vector(p.size()>0?p.get(0):0,p.size()>1?p.get(1):0,p.size()>2?p.get(2):0);
    }
    private static Vector catmull(Vector p0,Vector p1,Vector p2,Vector p3,double t) {
        return new Vector(cat(p0.x(),p1.x(),p2.x(),p3.x(),t),cat(p0.y(),p1.y(),p2.y(),p3.y(),t),cat(p0.z(),p1.z(),p2.z(),p3.z(),t));
    }
    private static double cat(double p0,double p1,double p2,double p3,double t) {
        double t2=t*t,t3=t2*t;
        return .5*((2*p1)+(-p0+p2)*t+(2*p0-5*p1+4*p2-p3)*t2+(-p0+3*p1-3*p2+p3)*t3);
    }
    private static double mix(double a,double b,double t) { return a+(b-a)*t; }
}
