package io.github.nacvark.hudengine.paper;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.Base64;

/** Exports a native Blockbench free model as a vanilla item-model resource-pack asset. */
final class BbModelPackExporter {
 private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
 private static final double GEOMETRY_SCALE = 0.25;
 private static final double TARGET_CENTER = 8.0;
 private static final double[] VANILLA_ROTATION_ANGLES = {-45.0, -22.5, 0.0, 22.5, 45.0};

 private BbModelPackExporter() {}

 static void export(Path dataFolder, String id, Path source) throws IOException {
  String safeId = id.replace('\\', '/').replaceAll("[^a-zA-Z0-9_./-]", "_").toLowerCase(Locale.ROOT);
  if (safeId.isBlank() || safeId.contains("../")) throw new IOException("Unsafe BBModel id: " + id);

  JsonObject root;
  try (var reader = Files.newBufferedReader(source)) {
   root = JsonParser.parseReader(reader).getAsJsonObject();
  }

  JsonObject resolution = obj(root, "resolution");
  int baseW = integer(root, "texture_width", integer(resolution, "width", 16));
  int baseH = integer(root, "texture_height", integer(resolution, "height", 16));
  JsonArray textures = arr(root, "textures");
  Path assets = dataFolder.resolve("item-model-assets/assets/gamelife");
  Path modelFile = assets.resolve("models").resolve(safeId + ".json");
  Path itemFile = assets.resolve("items").resolve(safeId + ".json");
  Files.createDirectories(modelFile.getParent());
  Files.createDirectories(itemFile.getParent());

  Map<Integer, String> textureRefs = new LinkedHashMap<>();
  for (int i = 0; i < textures.size(); i++) {
   if (!textures.get(i).isJsonObject()) continue;
   JsonObject texture = textures.get(i).getAsJsonObject();
   String name = str(texture, "name", "texture_" + i)
       .replaceAll("(?i)\\.png$", "")
       .replaceAll("[^a-zA-Z0-9_.-]", "_").toLowerCase(Locale.ROOT);
   if (name.isBlank()) name = "texture_" + i;
   int width = integer(texture, "width", baseW);
   int height = integer(texture, "height", baseH);
   String data = str(texture, "source", "");
   if (!data.startsWith("data:") || !data.contains(";base64,")) continue;

   byte[] png;
   try {
    png = Base64.getDecoder().decode(data.substring(data.indexOf(";base64,") + 8));
   } catch (IllegalArgumentException ex) {
    throw new IOException("Invalid embedded texture: " + name, ex);
   }

   Path pngFile = assets.resolve("textures").resolve("item").resolve(safeId).resolve(name + ".png");
   Files.createDirectories(pngFile.getParent());
   Files.write(pngFile, png);

   int frameWidth = integer(texture, "uv_width", width);
   int frameHeight = integer(texture, "uv_height", height);
   if (frameWidth > 0 && frameHeight > 0 && height > frameHeight && height % frameHeight == 0) {
    int frameCount = height / frameHeight;
    JsonObject animation = new JsonObject();
    animation.addProperty("width", frameWidth);
    animation.addProperty("height", frameHeight);
    animation.addProperty("frametime", Math.max(1, integer(texture, "frame_time", 1)));
    if (bool(texture, "frame_interpolate", false)) animation.addProperty("interpolate", true);

    String orderType = str(texture, "frame_order_type", "loop");
    String customOrder = str(texture, "frame_order", "").trim();
    JsonArray frames = animationFrames(frameCount, orderType, customOrder);
    if (frames != null) animation.add("frames", frames);

    JsonObject mcmeta = new JsonObject();
    mcmeta.add("animation", animation);
    Files.writeString(pngFile.resolveSibling(name + ".png.mcmeta"), GSON.toJson(mcmeta));
   }
   textureRefs.put(i, "gamelife:item/" + safeId + "/" + name);
  }

  JsonObject model = new JsonObject();
  model.addProperty("parent", "minecraft:item/handheld");
  JsonObject textureMap = new JsonObject();
  textureRefs.forEach((index, reference) -> textureMap.addProperty("t" + index, reference));

  // handheld inherits its particle texture from layer0. Without this alias, clients report
  // a missing particle texture even though individual cube faces reference t0/t1 correctly.
  if (!textureRefs.isEmpty()) {
   String firstTexture = textureRefs.values().iterator().next();
   textureMap.addProperty("layer0", firstTexture);
   textureMap.addProperty("particle", firstTexture);
  }
  model.add("textures", textureMap);

  GeometryTransform transform = GeometryTransform.from(arr(root, "elements"));
  JsonArray outputElements = new JsonArray();
  for (JsonElement value : arr(root, "elements")) {
   if (!value.isJsonObject()) continue;
   JsonObject cube = value.getAsJsonObject();
   JsonArray from = transform.position(arr(cube, "from"));
   JsonArray to = transform.position(arr(cube, "to"));
   if (from.size() != 3 || to.size() != 3) continue;

   JsonObject output = new JsonObject();
   output.add("from", from);
   output.add("to", to);
   JsonObject facesOut = new JsonObject();
   JsonObject faces = obj(cube, "faces");
   for (String direction : List.of("north", "south", "east", "west", "up", "down")) {
    if (!faces.has(direction) || !faces.get(direction).isJsonObject()) continue;
    JsonObject face = faces.getAsJsonObject(direction);
    int texture = integer(face, "texture", -1);
    if (!textureRefs.containsKey(texture)) continue;
    JsonObject outFace = new JsonObject();
    JsonArray uv = arr(face, "uv");
    if (uv.size() == 4) {
     int tw = dimension(textures, texture, "uv_width", baseW);
     int th = dimension(textures, texture, "uv_height", baseH);
     JsonArray scaled = new JsonArray();
     scaled.add(number(uv, 0) * 16.0 / tw);
     scaled.add(number(uv, 1) * 16.0 / th);
     scaled.add(number(uv, 2) * 16.0 / tw);
     scaled.add(number(uv, 3) * 16.0 / th);
     outFace.add("uv", scaled);
    }
    outFace.addProperty("texture", "#t" + texture);
    if (face.has("rotation")) outFace.addProperty("rotation", integer(face, "rotation", 0));
    facesOut.add(direction, outFace);
   }
   output.add("faces", facesOut);

   JsonArray rotation = arr(cube, "rotation");
   int nonzero = 0;
   int axis = 0;
   for (int i = 0; i < 3; i++) {
    if (Math.abs(number(rotation, i)) > 0.0001) {
     nonzero++;
     axis = i;
    }
   }
   if (nonzero == 1) {
    JsonObject rotated = new JsonObject();
    rotated.add("origin", transform.position(arr(cube, "origin")));
    rotated.addProperty("axis", List.of("x", "y", "z").get(axis));
    rotated.addProperty("angle", nearestVanillaAngle(number(rotation, axis)));
    rotated.addProperty("rescale", false);
    output.add("rotation", rotated);
   }
   outputElements.add(output);
  }
  model.add("elements", outputElements);

  JsonObject display = new JsonObject();
  for (String context : List.of("thirdperson_righthand", "thirdperson_lefthand",
      "firstperson_righthand", "firstperson_lefthand")) {
   JsonObject settings = new JsonObject();
   settings.add("rotation", vector(0, 90, 0));
   settings.add("translation", vector(0, 1, 0));
   // Geometry is scaled by 1/4, so scale the display by 4x to preserve the old held size.
   settings.add("scale", vector(0.8, 0.8, 0.8));
   display.add(context, settings);
  }
  model.add("display", display);
  Files.writeString(modelFile, GSON.toJson(model));

  JsonObject modelRef = new JsonObject();
  modelRef.addProperty("type", "minecraft:model");
  modelRef.addProperty("model", "gamelife:" + safeId);
  JsonObject item = new JsonObject();
  item.add("model", modelRef);

  Files.writeString(itemFile, GSON.toJson(item));
  exportBoneParts(root, safeId, assets, textureRefs, textures, baseW, baseH);
 }

 private static void exportBoneParts(JsonObject root,String id,Path assets,Map<Integer,String> textureRefs,JsonArray textures,int baseW,int baseH)throws IOException{
  Map<String,JsonObject> cubes=new HashMap<>();
  for(JsonElement v:arr(root,"elements"))if(v.isJsonObject()){JsonObject c=v.getAsJsonObject();cubes.put(str(c,"uuid",""),c);}
  for(JsonElement v:arr(root,"outliner"))if(v.isJsonObject())exportBoneTree(v.getAsJsonObject(),id,assets,textureRefs,textures,baseW,baseH,cubes);
 }
 private static void exportBoneTree(JsonObject bone,String id,Path assets,Map<Integer,String> textureRefs,JsonArray textures,int baseW,int baseH,Map<String,JsonObject> cubes)throws IOException{
  String uuid=str(bone,"uuid",""),safeBone=uuid.replaceAll("[^a-zA-Z0-9_-]","_");JsonArray pivot=arr(bone,"origin");
  if(!uuid.isBlank()){
   JsonObject model=new JsonObject();model.addProperty("parent","minecraft:item/handheld");JsonObject tm=new JsonObject();textureRefs.forEach((i,r)->tm.addProperty("t"+i,r));
   if(!textureRefs.isEmpty()){String first=textureRefs.values().iterator().next();tm.addProperty("layer0",first);tm.addProperty("particle",first);}model.add("textures",tm);
   JsonArray output=new JsonArray();
   for(JsonElement child:arr(bone,"children"))if(child.isJsonPrimitive()){
    JsonObject cube=cubes.get(child.getAsString());if(cube==null)continue;
    JsonArray from=localPosition(arr(cube,"from"),pivot),to=localPosition(arr(cube,"to"),pivot);if(from.size()!=3||to.size()!=3)continue;
    JsonObject out=new JsonObject();out.add("from",from);out.add("to",to);JsonObject fs=new JsonObject();
    for(String dir:List.of("north","south","east","west","up","down"))if(obj(cube,"faces").has(dir)){
     JsonObject face=obj(cube,"faces").getAsJsonObject(dir);int ti=integer(face,"texture",-1);if(!textureRefs.containsKey(ti))continue;
     JsonObject fo=new JsonObject();JsonArray uv=arr(face,"uv");
     if(uv.size()==4){int tw=dimension(textures,ti,"uv_width",baseW),th=dimension(textures,ti,"uv_height",baseH);JsonArray su=new JsonArray();su.add(number(uv,0)*16.0/tw);su.add(number(uv,1)*16.0/th);su.add(number(uv,2)*16.0/tw);su.add(number(uv,3)*16.0/th);fo.add("uv",su);}
     fo.addProperty("texture","#t"+ti);if(face.has("rotation"))fo.addProperty("rotation",integer(face,"rotation",0));fs.add(dir,fo);
    }
    out.add("faces",fs);JsonArray rot=arr(cube,"rotation");int count=0,axis=0;for(int i=0;i<3;i++)if(Math.abs(number(rot,i))>.0001){count++;axis=i;}
    if(count==1){JsonObject ro=new JsonObject();ro.add("origin",localPosition(arr(cube,"origin"),pivot));ro.addProperty("axis",List.of("x","y","z").get(axis));ro.addProperty("angle",nearestVanillaAngle(number(rot,axis)));ro.addProperty("rescale",false);out.add("rotation",ro);}
    output.add(out);
   }
   model.add("elements",output);String part="bbparts/"+id+"/"+safeBone;Path mf=assets.resolve("models").resolve(part+".json"),inf=assets.resolve("items").resolve(part+".json");Files.createDirectories(mf.getParent());Files.createDirectories(inf.getParent());Files.writeString(mf,GSON.toJson(model));
   JsonObject ref=new JsonObject();ref.addProperty("type","minecraft:model");ref.addProperty("model","gamelife:"+part);JsonObject item=new JsonObject();item.add("model",ref);Files.writeString(inf,GSON.toJson(item));
  }
  for(JsonElement child:arr(bone,"children"))if(child.isJsonObject())exportBoneTree(child.getAsJsonObject(),id,assets,textureRefs,textures,baseW,baseH,cubes);
 }
 private static JsonArray localPosition(JsonArray src,JsonArray pivot){JsonArray out=new JsonArray();if(src.size()<3||pivot.size()<3)return out;for(int i=0;i<3;i++)out.add((number(src,i)-number(pivot,i))*GEOMETRY_SCALE+8.0);return out;}

 }

 private static JsonArray animationFrames(int frameCount, String orderType, String customOrder) {
  List<Integer> order = new ArrayList<>();
  if (!customOrder.isBlank()) {
   for (String token : customOrder.split("[,;\\s]+")) {
    if (token.isBlank()) continue;
    try {
     int index = Integer.parseInt(token.trim());
     if (index >= 0 && index < frameCount) order.add(index);
    } catch (NumberFormatException ignored) {}
   }
  }
  if (order.isEmpty() && "pingpong".equalsIgnoreCase(orderType) && frameCount > 2) {
   for (int i = 0; i < frameCount; i++) order.add(i);
   for (int i = frameCount - 2; i > 0; i--) order.add(i);
  }
  if (order.isEmpty()) return null;
  JsonArray frames = new JsonArray();
  for (int index : order) frames.add(index);
  return frames;
 }

 private static double nearestVanillaAngle(double angle) {
  double best = VANILLA_ROTATION_ANGLES[0];
  for (double candidate : VANILLA_ROTATION_ANGLES) {
   if (Math.abs(candidate - angle) < Math.abs(best - angle)) best = candidate;
  }
  return best;
 }

 private record GeometryTransform(double centerX, double centerY, double centerZ) {
  static GeometryTransform from(JsonArray elements) {
   double[] min = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
   double[] max = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
   for (JsonElement element : elements) {
    if (!element.isJsonObject()) continue;
    JsonObject cube = element.getAsJsonObject();
    JsonArray from = arr(cube, "from");
    JsonArray to = arr(cube, "to");
    if (from.size() < 3 || to.size() < 3) continue;
    for (int axis = 0; axis < 3; axis++) {
     double a = number(from, axis);
     double b = number(to, axis);
     min[axis] = Math.min(min[axis], Math.min(a, b));
     max[axis] = Math.max(max[axis], Math.max(a, b));
    }
   }
   for (int axis = 0; axis < 3; axis++) {
    if (!Double.isFinite(min[axis]) || !Double.isFinite(max[axis])) {
     min[axis] = 0;
     max[axis] = 16;
    }
   }
   return new GeometryTransform((min[0] + max[0]) / 2.0,
       (min[1] + max[1]) / 2.0, (min[2] + max[2]) / 2.0);
  }

  JsonArray position(JsonArray source) {
   JsonArray output = new JsonArray();
   if (source.size() < 3) return output;
   double[] centers = {centerX, centerY, centerZ};
   for (int axis = 0; axis < 3; axis++) {
    output.add((number(source, axis) - centers[axis]) * GEOMETRY_SCALE + TARGET_CENTER);
   }
   return output;
  }
 }

 private static JsonArray vector(double x, double y, double z) {
  JsonArray array = new JsonArray();
  array.add(x); array.add(y); array.add(z);
  return array;
 }
 private static int dimension(JsonArray array, int index, String key, int fallback) {
  return index < 0 || index >= array.size() || !array.get(index).isJsonObject()
      ? fallback : Math.max(1, integer(array.get(index).getAsJsonObject(), key, fallback));
 }
 private static JsonArray arr(JsonObject object, String key) {
  return object.has(key) && object.get(key).isJsonArray()
      ? object.getAsJsonArray(key) : new JsonArray();
 }
 private static JsonObject obj(JsonObject object, String key) {
  return object.has(key) && object.get(key).isJsonObject()
      ? object.getAsJsonObject(key) : new JsonObject();
 }
 private static String str(JsonObject object, String key, String fallback) {
  return object.has(key) && object.get(key).isJsonPrimitive()
      ? object.get(key).getAsString() : fallback;
 }
 private static boolean bool(JsonObject object, String key, boolean fallback) {
  try { return object.has(key) ? object.get(key).getAsBoolean() : fallback; }
  catch (RuntimeException ignored) { return fallback; }
 }
 private static int integer(JsonObject object, String key, int fallback) {
  try { return object.has(key) ? object.get(key).getAsInt() : fallback; }
  catch (RuntimeException ignored) { return fallback; }
 }
 private static double number(JsonArray array, int index) {
  try { return index < array.size() ? array.get(index).getAsDouble() : 0; }
  catch (RuntimeException ignored) { return 0; }
 }
}
