package io.github.nacvark.hudengine.paper.model;
import com.google.gson.*;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
/** Reads native Blockbench .bbmodel JSON and retains geometry, bone and keyframe data. */
public final class BbModelParser {
 private BbModelParser() {}
 public static BbModelData parse(Path file)throws IOException{try(Reader r=Files.newBufferedReader(file)){return parse(JsonParser.parseReader(r).getAsJsonObject());}}
 public static BbModelData parse(JsonObject root){
  String name=str(root,"name","unnamed");JsonObject resolution=obj(root,"resolution");int tw=integer(root,"texture_width",integer(resolution,"width",16)),th=integer(root,"texture_height",integer(resolution,"height",16));
  List<BbModelData.Element> elements=new ArrayList<>();
  for(JsonElement v:arr(root,"elements"))if(v.isJsonObject()){JsonObject e=v.getAsJsonObject();elements.add(new BbModelData.Element(str(e,"uuid",""),str(e,"name","cube"),vec(e.getAsJsonArray("from")),vec(e.getAsJsonArray("to")),vec(e.getAsJsonArray("origin")),vec(e.getAsJsonArray("rotation")),e.has("faces")&&e.get("faces").isJsonObject()?e.getAsJsonObject("faces").deepCopy():new JsonObject()));}
  List<BbModelData.Bone>bones=new ArrayList<>();for(JsonElement n:arr(root,"outliner")){BbModelData.Bone b=bone(n);if(b!=null)bones.add(b);}
  Map<String,String> cubeBoneUuids=new LinkedHashMap<>();for(BbModelData.Bone b:bones)collectCubeBones(b,cubeBoneUuids);
  Map<String,BbModelData.Animation> animations=new LinkedHashMap<>();
  JsonElement animationData=root.get("animations");List<Map.Entry<String,JsonElement>> animationEntries=new ArrayList<>();
  if(animationData!=null&&animationData.isJsonArray()){int i=0;for(JsonElement a:animationData.getAsJsonArray())animationEntries.add(Map.entry("animation_"+(i++),a));}
  else if(animationData!=null&&animationData.isJsonObject())for(var e:animationData.getAsJsonObject().entrySet())animationEntries.add(e);
  for(var ae:animationEntries)if(ae.getValue().isJsonObject()){
   JsonObject a=ae.getValue().getAsJsonObject();String an=str(a,"name",ae.getKey());List<BbModelData.Keyframe>frames=new ArrayList<>();
   for(var animatorEntry:obj(a,"animators").entrySet())if(animatorEntry.getValue().isJsonObject())for(JsonElement fv:arr(animatorEntry.getValue().getAsJsonObject(),"keyframes"))if(fv.isJsonObject()){
    JsonObject f=fv.getAsJsonObject();List<List<Double>>points=new ArrayList<>();
    for(JsonElement pv:arr(f,"data_points"))if(pv.isJsonObject()){JsonObject p=pv.getAsJsonObject();points.add(List.of(num(p,"x",0),num(p,"y",0),num(p,"z",0)));}
    frames.add(new BbModelData.Keyframe(num(f,"time",0),str(f,"channel","rotation"),str(f,"interpolation","linear"),animatorEntry.getKey(),List.copyOf(points)));
   }
   frames.sort(Comparator.comparingDouble(BbModelData.Keyframe::time));JsonElement loop=a.get("loop");
   boolean looping=loop!=null&&!loop.isJsonNull()&&(loop.isJsonPrimitive()&&loop.getAsJsonPrimitive().isBoolean()?loop.getAsBoolean():!"once".equalsIgnoreCase(loop.getAsString()));
   animations.put(an,new BbModelData.Animation(an,num(a,"length",0),looping,List.copyOf(frames)));
  }
  return new BbModelData(name,tw,th,List.copyOf(elements),List.copyOf(bones),Map.copyOf(cubeBoneUuids),Map.copyOf(animations));
 }
 private static void collectCubeBones(BbModelData.Bone bone,Map<String,String> result){for(String cube:bone.cubeUuids())result.put(cube,bone.uuid());for(BbModelData.Bone child:bone.children())collectCubeBones(child,result);}
 private static BbModelData.Bone bone(JsonElement v){if(!v.isJsonObject())return null;JsonObject n=v.getAsJsonObject();List<String>cubes=new ArrayList<>();List<BbModelData.Bone>children=new ArrayList<>();for(JsonElement c:arr(n,"children"))if(c.isJsonPrimitive())cubes.add(c.getAsString());else{BbModelData.Bone b=bone(c);if(b!=null)children.add(b);}return new BbModelData.Bone(str(n,"uuid",""),str(n,"name","bone"),vec(n.getAsJsonArray("origin")),List.copyOf(cubes),List.copyOf(children));}
 private static JsonArray arr(JsonObject o,String k){return o.has(k)&&o.get(k).isJsonArray()?o.getAsJsonArray(k):new JsonArray();}
 private static JsonObject obj(JsonObject o,String k){return o.has(k)&&o.get(k).isJsonObject()?o.getAsJsonObject(k):new JsonObject();}
 private static String str(JsonObject o,String k,String d){return o.has(k)&&o.get(k).isJsonPrimitive()?o.get(k).getAsString():d;}
 private static int integer(JsonObject o,String k,int d){try{return o.has(k)?o.get(k).getAsInt():d;}catch(RuntimeException e){return d;}}
 private static double num(JsonObject o,String k,double d){try{return o.has(k)?o.get(k).getAsDouble():d;}catch(RuntimeException e){return d;}}
 private static List<Double>vec(JsonArray a){List<Double>v=new ArrayList<>(3);for(int i=0;i<3;i++){try{v.add(a!=null&&i<a.size()?a.get(i).getAsDouble():0d);}catch(RuntimeException e){v.add(0d);}}return List.copyOf(v);}
}