package io.github.nacvark.hudengine.paper;
import io.github.nacvark.hudengine.paper.model.*;
import net.kyori.adventure.text.Component;
import org.bukkit.command.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
/** Discovers and parses native Blockbench projects; rendering comes in the runtime stage. */
final class BbModelManager implements CommandExecutor,TabCompleter {
 private final HudEnginePlugin plugin; private final ItemModelManager itemModels; private final Path directory;
 private final List<Path> scanDirectories;
 private final Map<String,BbModelData> models=new LinkedHashMap<>();
 private int discoveredFiles,failedFiles;
 BbModelManager(HudEnginePlugin plugin,ItemModelManager itemModels){
  this.plugin=plugin;this.itemModels=itemModels;
  Path data=plugin.getDataFolder().toPath().toAbsolutePath().normalize();
  // Support both the dedicated model folder and BBModels stored beside resource-pack assets.
  directory=data.resolve("models");
  scanDirectories=List.of(directory,data.resolve("item-model-assets/assets/gamelife/models"));
 }
 void reload(){
  models.clear();discoveredFiles=0;failedFiles=0;
  Map<String,Path> filesById=new TreeMap<>();
  for(Path root:scanDirectories){
   try{
    Files.createDirectories(root);
    try(var walk=Files.walk(root)){
     walk.filter(p->!Files.isSymbolicLink(p))
      .filter(p->Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))
      .filter(p->p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".bbmodel"))
      .sorted().forEach(file->{
       String id=root.relativize(file).toString().replace('\\','/');
       id=id.substring(0,id.length()-".bbmodel".length());
       Path previous=filesById.putIfAbsent(id,file);
       if(previous!=null)plugin.getLogger().warning("Duplicate BBModel id '"+id+"': using "+previous+"; ignored "+file);
      });
    }
   }catch(IOException|SecurityException ex){
    plugin.getLogger().log(java.util.logging.Level.SEVERE,"Cannot scan BBModel directory: "+root,ex);
   }
  }
  discoveredFiles=filesById.size();
  plugin.getLogger().info("Scanning BBModel directories: "+scanDirectories+" ("+discoveredFiles+" unique file(s))");
  for(var entry:filesById.entrySet()){
   String id=entry.getKey();Path file=entry.getValue();
   try{
    BbModelData model=BbModelParser.parse(file);models.put(id,model);
    try { BbModelPackExporter.export(plugin.getDataFolder().toPath(), id, file); }
    catch (Exception exportError) { plugin.getLogger().log(java.util.logging.Level.WARNING, "Could not export BBModel '" + id + "' to item assets: " + exportError.getMessage(), exportError); }
    plugin.getLogger().info("Loaded BBModel '"+id+"' from "+file+" ("+model.elements().size()+" cubes, "+model.bones().size()+" root bones, "+model.animations().size()+" animations, "+model.cubeBoneUuids().size()+" bone-bound cubes, attack="+model.animations().containsKey("attack")+")");
   }catch(Exception ex){
    failedFiles++;plugin.getLogger().log(java.util.logging.Level.WARNING,"Failed to parse BBModel '"+id+"' at "+file+": "+ex.getMessage(),ex);
   }
  }
  if(discoveredFiles==0)plugin.getLogger().warning("No .bbmodel files found. Checked: "+scanDirectories);
  plugin.getLogger().info("BBModel scan complete: "+models.size()+"/"+discoveredFiles+" loaded; "+failedFiles+" failed.");
 }
 BbModelData get(String id){return models.get(id);}
 int count(){return models.size();} int discoveredCount(){return discoveredFiles;} int failedCount(){return failedFiles;} Path directory(){return directory;}
 @Override public boolean onCommand(CommandSender s,Command c,String l,String[] a){
  if(!s.hasPermission("gamelifehud.model")){s.sendMessage(Component.text("Bạn không có quyền quản lý Blockbench Models."));return true;}
  String sub=a.length==0?"list":a[0].toLowerCase(Locale.ROOT);
  if(sub.equals("reload")){plugin.reloadModelsAndPublish().forEach(s::sendMessage);return true;}
  if(sub.equals("list")){
   if(models.isEmpty()){
    s.sendMessage(Component.text("Chưa nạp được BBModel. Thư mục đã kiểm tra: "+scanDirectories));
    s.sendMessage(Component.text("Tìm thấy "+discoveredFiles+" file .bbmodel; lỗi parse: "+failedFiles+". Kiểm tra console để xem nguyên nhân."));
   }else{
    s.sendMessage(Component.text("Blockbench Models ("+models.size()+"):"));
    models.forEach((id,m)->s.sendMessage(Component.text("§e"+id+" §7| §f"+m.elements().size()+" cubes, "+m.bones().size()+" root bones, "+m.animations().size()+" animations")));
   }return true;
  }
  if(sub.equals("info")&&a.length>1){
   BbModelData m=models.get(a[1]);
   if(m==null)s.sendMessage(Component.text("Không tìm thấy model: "+a[1]));
   else{
    s.sendMessage(Component.text("§6"+m.name()));s.sendMessage(Component.text("§7Texture: §f"+m.textureWidth()+"x"+m.textureHeight()));
    s.sendMessage(Component.text("§7Cubes: §f"+m.elements().size()+" §7| Root bones: §f"+m.bones().size()));
    s.sendMessage(Component.text("§7Animations: §f"+(m.animations().isEmpty()?"none":String.join(", ",m.animations().keySet()))));
    s.sendMessage(Component.text("§7Bone-bound cubes: §f"+m.cubeBoneUuids().size()));
    s.sendMessage(Component.text("§7Attack animation: §f"+(m.animations().containsKey("attack")?"detected (server-side bone playback enabled)":"not found; vanilla swing remains")));
    m.animations().values().forEach(x->s.sendMessage(Component.text(" §8- §f"+x.name()+" §7("+x.length()+"s, "+x.keyframes().size()+" keyframes, loop="+x.loop()+")")));
   }return true;
  }
  s.sendMessage(Component.text("Sử dụng: /glmodel [list|info <id>|reload]"));return true;
 }
 @Override public List<String> onTabComplete(CommandSender s,Command c,String a,String[] args){
  if(args.length==1)return filter(List.of("list","info","reload"),args[0]);
  if(args.length==2&&args[0].equalsIgnoreCase("info"))return filter(models.keySet().stream().toList(),args[1]);
  return List.of();
 }
 private static List<String> filter(List<String> v,String p){String q=p.toLowerCase(Locale.ROOT);return v.stream().filter(x->x.toLowerCase(Locale.ROOT).startsWith(q)).toList();}
}