package io.github.nacvark.hudengine.paper.model;
import java.util.List;
import java.util.Map;
/** Immutable data extracted from a native Blockbench project. */
public record BbModelData(String name,int textureWidth,int textureHeight,List<Element>elements,List<Bone>bones,Map<String,String>cubeBoneUuids,Map<String,Animation>animations){
 public record Element(String uuid,String name,List<Double>from,List<Double>to,List<Double>origin,List<Double>rotation,com.google.gson.JsonObject faces){}
 public record Bone(String uuid,String name,List<Double>origin,List<String>cubeUuids,List<Bone>children){}
 public record Animation(String name,double length,boolean loop,List<Keyframe>keyframes){}
 public record Keyframe(double time,String channel,String interpolation,String animatorUuid,List<List<Double>>dataPoints){}
}