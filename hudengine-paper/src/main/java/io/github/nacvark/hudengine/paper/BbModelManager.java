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
 private final Map<String,BbModelData> models=new LinkedHashMap<>();
 private int discoveredFiles,failedFiles;
 BbModelManager(HudEnginePlugin plugin,ItemModelManager itemModels){
  this.plugin=plugin;this.itemModels=itemModels;
  // Always resolve from Bukkit's real plugin data folder; nested model folders are supported.
  directory=plugin.getDataFolder().toPath().toAbsolutePath().normalize().resolve("models");
 }
 void reload(){
  models.clear();discoveredFiles=0;failedFiles=0;
  try{
   Files.createDirectories(directory);
   List<Path> files;
   try(var walk=Files.walk(directory)){
    files=walk.filter(p->!Files.isSymbolicLink(p))
     .filter(p->Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))
     .filter(p->p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".bbmodel"))
     .sorted().toList();
   }
   discoveredFiles=files.size();
   plugin.getLogger().info("Scanning BBModel directory: "+directory+" ("+discoveredFiles+" file(s))");
   for(Path file:files){
    String id=directory.relativize(file).toString().replace('\\','/');
    id=id.substring(0,id.length()-".bbmodel".length());
    try{
     BbModelData model=BbModelParser.parse(file);models.put(id,model);
     plugin.getLogger().info("Loaded BBModel '"+id+"' ("+model.elements().size()+" cubes, "+model.bones().size()+" root bones, "+model.animations().size()+" animations)");
    }catch(Exception ex){
     failedFiles++;plugin.getLogger().log(java.util.logging.Level.WARNING,"Failed to parse BBModel '"+id+"' at "+file+": "+ex.getMessage(),ex);
    }
   }
   if(discoveredFiles==0)plugin.getLogger().warning("No .bbmodel files found. Put files in "+directory+"; subfolders such as models/bbmodel are supported.");
  }catch(IOException|SecurityException ex){
   plugin.getLogger().log(java.util.logging.Level.SEVERE,"Cannot scan BBModel directory: "+directory,ex);
  }
  plugin.getLogger().info("BBModel scan complete: "+models.size()+"/"+discoveredFiles+" loaded; "+failedFiles+" failed.");
 }
 int count(){return models.size();} int discoveredCount(){return discoveredFiles;} int failedCount(){return failedFiles;} Path directory(){return directory;}
 @Override public boolean onCommand(CommandSender s,Command c,String l,String[] a){
  if(!s.hasPermission("gamelifehud.model")){s.sendMessage(Component.text("Bạn không có quyền quản lý Blockbench Models."));return true;}
  String sub=a.length==0?"list":a[0].toLowerCase(Locale.ROOT);
  if(sub.equals("reload")){plugin.reloadModelsAndPublish().forEach(s::sendMessage);return true;}
  if(sub.equals("list")){
   if(models.isEmpty()){
    s.sendMessage(Component.text("Chưa nạp được BBModel. Thư mục đang quét: "+directory));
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