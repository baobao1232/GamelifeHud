package io.github.nacvark.hudengine.paper;
import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.Base64;
/** Exports a native Blockbench free model as a vanilla item-model resource-pack asset. */
final class BbModelPackExporter {
 private static final Gson GSON=new GsonBuilder().setPrettyPrinting().create();
 private BbModelPackExporter(){}
 static void export(Path dataFolder,String id,Path source)throws IOException{
  String safeId=id.replace('\\','/').replaceAll("[^a-zA-Z0-9_./-]","_").toLowerCase(Locale.ROOT);
  if(safeId.isBlank()||safeId.contains("../"))throw new IOException("Unsafe BBModel id: "+id);
  JsonObject root;try(var reader=Files.newBufferedReader(source)){root=JsonParser.parseReader(reader).getAsJsonObject();}
  JsonObject resolution=obj(root,"resolution");
  int baseW=integer(root,"texture_width",integer(resolution,"width",16)),baseH=integer(root,"texture_height",integer(resolution,"height",16));
  JsonArray textures=arr(root,"textures");Path assets=dataFolder.resolve("item-model-assets/assets/gamelife");
  Path modelFile=assets.resolve("models").resolve(safeId+".json"),itemFile=assets.resolve("items").resolve(safeId+".json");
  Files.createDirectories(modelFile.getParent());Files.createDirectories(itemFile.getParent());
  Map<Integer,String> textureRefs=new HashMap<>();
  for(int i=0;i<textures.size();i++){
   if(!textures.get(i).isJsonObject())continue;JsonObject t=textures.get(i).getAsJsonObject();
   String name=str(t,"name","texture_"+i).replaceAll("(?i)\\.png$","").replaceAll("[^a-zA-Z0-9_.-]","_").toLowerCase(Locale.ROOT);
   if(name.isBlank())name="texture_"+i;
   int width=integer(t,"width",baseW),height=integer(t,"height",baseH);String data=str(t,"source","");
   if(!data.startsWith("data:")||!data.contains(";base64,"))continue;
   byte[] png;try{png=Base64.getDecoder().decode(data.substring(data.indexOf(";base64,")+8));}
   catch(IllegalArgumentException ex){throw new IOException("Invalid embedded texture: "+name,ex);}
   Path pngFile=assets.resolve("textures").resolve(safeId).resolve(name+".png");Files.createDirectories(pngFile.getParent());Files.write(pngFile,png);
   if(height>width&&height%12==0){
    JsonObject animation=new JsonObject();animation.addProperty("width",width);animation.addProperty("height",height/12);animation.addProperty("frametime",2);
    JsonObject mcmeta=new JsonObject();mcmeta.add("animation",animation);Files.writeString(pngFile.resolveSibling(name+".png.mcmeta"),GSON.toJson(mcmeta));
   }
   textureRefs.put(i,"gamelife:"+safeId+"/"+name);
  }
  JsonObject model=new JsonObject();model.addProperty("parent","minecraft:item/handheld");
  JsonObject textureMap=new JsonObject();textureRefs.forEach((i,ref)->textureMap.addProperty("t"+i,ref));model.add("textures",textureMap);
  JsonArray outputElements=new JsonArray();
  for(JsonElement value:arr(root,"elements")){
   if(!value.isJsonObject())continue;JsonObject cube=value.getAsJsonObject();
   JsonArray from=position(arr(cube,"from")),to=position(arr(cube,"to"));if(from.size()!=3||to.size()!=3)continue;
   JsonObject output=new JsonObject();output.add("from",from);output.add("to",to);
   JsonObject facesOut=new JsonObject(),faces=obj(cube,"faces");
   for(String direction:List.of("north","south","east","west","up","down")){
    if(!faces.has(direction)||!faces.get(direction).isJsonObject())continue;
    JsonObject face=faces.getAsJsonObject(direction);int texture=integer(face,"texture",-1);if(!textureRefs.containsKey(texture))continue;
    JsonObject outFace=new JsonObject();JsonArray uv=arr(face,"uv");
    if(uv.size()==4){
     int tw=dimension(textures,texture,"width",baseW),th=dimension(textures,texture,"height",baseH);JsonArray scaled=new JsonArray();
     scaled.add(number(uv,0)*16.0/tw);scaled.add(number(uv,1)*16.0/th);scaled.add(number(uv,2)*16.0/tw);scaled.add(number(uv,3)*16.0/th);outFace.add("uv",scaled);
    }
    outFace.addProperty("texture","#t"+texture);if(face.has("rotation"))outFace.addProperty("rotation",integer(face,"rotation",0));facesOut.add(direction,outFace);
   }
   output.add("faces",facesOut);
   JsonArray rotation=arr(cube,"rotation");int nonzero=0,axis=0;
   for(int i=0;i<3;i++)if(Math.abs(number(rotation,i))>0.0001){nonzero++;axis=i;}
   if(nonzero==1){JsonObject r=new JsonObject();r.add("origin",position(arr(cube,"origin")));r.addProperty("axis",List.of("x","y","z").get(axis));r.addProperty("angle",number(rotation,axis));r.addProperty("rescale",false);output.add("rotation",r);}
   outputElements.add(output);
  }
  model.add("elements",outputElements);
  JsonObject display=new JsonObject();
  for(String context:List.of("thirdperson_righthand","thirdperson_lefthand","firstperson_righthand","firstperson_lefthand")){
   JsonObject t=new JsonObject();t.add("rotation",vector(0,90,0));t.add("translation",vector(0,1,0));t.add("scale",vector(0.2,0.2,0.2));display.add(context,t);
  }
  model.add("display",display);Files.writeString(modelFile,GSON.toJson(model));
  JsonObject modelRef=new JsonObject();modelRef.addProperty("type","minecraft:model");modelRef.addProperty("model","gamelife:"+safeId);
  JsonObject item=new JsonObject();item.add("model",modelRef);Files.writeString(itemFile,GSON.toJson(item));
 }
 private static JsonArray position(JsonArray a){JsonArray o=new JsonArray();if(a.size()<3)return o;o.add(number(a,0)+8);o.add(number(a,1)-34.5);o.add(number(a,2)+8);return o;}
 private static JsonArray vector(double x,double y,double z){JsonArray a=new JsonArray();a.add(x);a.add(y);a.add(z);return a;}
 private static int dimension(JsonArray a,int i,String k,int d){return i<0||i>=a.size()||!a.get(i).isJsonObject()?d:Math.max(1,integer(a.get(i).getAsJsonObject(),k,d));}
 private static JsonArray arr(JsonObject o,String k){return o.has(k)&&o.get(k).isJsonArray()?o.getAsJsonArray(k):new JsonArray();}
 private static JsonObject obj(JsonObject o,String k){return o.has(k)&&o.get(k).isJsonObject()?o.getAsJsonObject(k):new JsonObject();}
 private static String str(JsonObject o,String k,String d){return o.has(k)&&o.get(k).isJsonPrimitive()?o.get(k).getAsString():d;}
 private static int integer(JsonObject o,String k,int d){try{return o.has(k)?o.get(k).getAsInt():d;}catch(RuntimeException e){return d;}}
 private static double number(JsonArray a,int i){try{return i<a.size()?a.get(i).getAsDouble():0;}catch(RuntimeException e){return 0;}}
}