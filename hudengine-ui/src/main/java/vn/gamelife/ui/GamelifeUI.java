package vn.gamelife.ui;
import vn.gamelife.ui.api.*;
import vn.gamelife.ui.engine.*;
import vn.gamelife.ui.menu.MenuManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.configuration.file.FileConfiguration;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.connection.PlayerGameConnection;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;
import java.util.zip.*;
public final class GamelifeUI implements Listener,CommandExecutor {
 private final JavaPlugin owner;private final BooleanSupplier publish;private final MenuManager menus;private final PlayerData playerData=new PlayerData();
 private record Session(Plugin owner,String token,String screen,Set<String> actions,Consumer<String> callback,long expires){}
 private final Map<UUID,Session> sessions=new HashMap<>();
 private Map<String,CompiledScreenPack.Compiled> compiled=Map.of();
 public GamelifeUI(JavaPlugin owner,BooleanSupplier publish){this.owner=owner;this.publish=publish;this.menus=new MenuManager(this);}
 public JavaPlugin owner(){return owner;}public File getDataFolder(){return owner.getDataFolder();}public FileConfiguration getConfig(){return owner.getConfig();}public PlayerData playerData(){return playerData;}public boolean publishMenus(){return publish.getAsBoolean();}
 public void start() throws IOException{
  Path root=getDataFolder().toPath(),old=root.resolveSibling("GamelifeUI");
  Files.createDirectories(root.resolve("screens"));Files.createDirectories(root.resolve("dialog-engine"));
  for(String dir:List.of("screens","dialog-engine")){Path from=old.resolve(dir);if(!Files.isDirectory(from))continue;try(var walk=Files.walk(from)){for(Path f:walk.filter(Files::isRegularFile).toList()){String name=f.getFileName().toString();if(dir.equals("screens")&&!name.endsWith(".yml")||dir.equals("dialog-engine")&&!name.toLowerCase(Locale.ROOT).endsWith(".png"))continue;Path target=root.resolve(dir).resolve(from.relativize(f));if(Files.exists(target))continue;Files.createDirectories(target.getParent());Files.copy(f,target);}}}
  for(String res:List.of("screens/demo.yml","screens/flow-demo.yml","screens/live-profile.yml","screens/hud-shop.yml"))if(!Files.exists(root.resolve(res)))owner.saveResource(res,false);
  owner.saveResource("studio/index.html",true);
  Bukkit.getPluginManager().registerEvents(this,owner);Bukkit.getPluginManager().registerEvents(menus,owner);var cmd=owner.getCommand("glui");if(cmd!=null)cmd.setExecutor(this);
  Bukkit.getScheduler().runTaskTimer(owner,()->sessions.entrySet().removeIf(e->e.getValue().expires()<System.currentTimeMillis()),200L,200L);
 }
 public void compileInto(Path hudZip)throws Exception{
  var next=CompiledScreenPack.build(getDataFolder().toPath());Path ui=getDataFolder().toPath().resolve("dialog-engine/canvas-ui.zip");Path tmp=Files.createTempFile(hudZip.toAbsolutePath().getParent(),"canvas-merge-",".zip");
  try{Set<String> names=new HashSet<>();try(ZipOutputStream out=new ZipOutputStream(Files.newOutputStream(tmp));ZipInputStream hud=new ZipInputStream(Files.newInputStream(hudZip));ZipInputStream canvas=new ZipInputStream(Files.newInputStream(ui))){
   for(ZipEntry z;(z=hud.getNextEntry())!=null;){if(z.isDirectory())continue;names.add(z.getName());out.putNextEntry(new ZipEntry(z.getName()));hud.transferTo(out);out.closeEntry();}
   for(ZipEntry z;(z=canvas.getNextEntry())!=null;){if(z.isDirectory()||!z.getName().startsWith("assets/gamelifeui/"))continue;if(!names.add(z.getName()))throw new IOException("Canvas asset collision: "+z.getName());out.putNextEntry(new ZipEntry(z.getName()));canvas.transferTo(out);out.closeEntry();}
  }menus.refreshPublished(next);Files.move(tmp,hudZip,StandardCopyOption.REPLACE_EXISTING);compiled=next;}finally{Files.deleteIfExists(tmp);}
 }
 public void testMenu(Player player,String id)throws Exception{if(!player.hasPermission("gamelifeui.admin"))throw new IllegalArgumentException("Player needs gamelifeui.admin");menus.open(player,id);}
 public boolean hasScreen(String id){return compiled.containsKey(id);}
 public boolean isOpen(Player p,String screen){Session s=sessions.get(p.getUniqueId());return s!=null&&s.screen().equals(screen)&&s.expires()>System.currentTimeMillis();}
 public void openScreen(Plugin caller,Player p,Screen screen,Consumer<String> callback){var c=compiled.get(screen.id());if(c==null||!c.screen().equals(screen))throw new IllegalStateException("Menu chưa publish: "+screen.id());openCompiled(caller,p,c,callback);}
 public void open(Plugin caller,Player p,String id,Consumer<String> callback){var c=compiled.get(id);if(c==null)throw new IllegalStateException("Menu chưa publish: "+id);openCompiled(caller,p,c,callback);}
 public void openControlled(Player p,String id,Consumer<String> callback,UnaryOperator<String> resolver){openControlled(p,id,callback,resolver,elementId->null,elementId->null);}
 public void openControlled(Player p,String id,Consumer<String> callback,UnaryOperator<String> resolver,java.util.function.Function<String,String> elementTextResolver,java.util.function.Function<String,String> iconResolver){var c=compiled.get(id);if(c==null)throw new IllegalStateException("Menu chưa publish: "+id);openCompiled(owner,p,c,callback,resolver,elementTextResolver,iconResolver);}
 private void openCompiled(Plugin caller,Player p,CompiledScreenPack.Compiled c,Consumer<String> callback){openCompiled(caller,p,c,callback,UnaryOperator.identity());}
 private void openCompiled(Plugin caller,Player p,CompiledScreenPack.Compiled c,Consumer<String> callback,UnaryOperator<String> resolver){openCompiled(caller,p,c,callback,resolver,elementId->null,elementId->null);}
 private void openCompiled(Plugin caller,Player p,CompiledScreenPack.Compiled c,Consumer<String> callback,UnaryOperator<String> resolver,java.util.function.Function<String,String> elementTextResolver,java.util.function.Function<String,String> iconResolver){
  if(!Bukkit.isPrimaryThread())throw new IllegalStateException("Use Paper main thread");if(!caller.isEnabled()||!p.isOnline())return;
  Set<String> ids=new HashSet<>();for(var el:c.screen().elements())if(el.action()!=null&&!ids.add(el.action()))throw new IllegalArgumentException("Duplicate action: "+el.action());
  String token=UUID.randomUUID().toString();sessions.put(p.getUniqueId(),new Session(caller,token,c.screen().id(),Set.copyOf(ids),callback,System.currentTimeMillis()+120000));
  try{CompiledScreenRenderer.show(p,c,token,v->playerData.resolve(p,resolver.apply(v)),elementTextResolver,iconResolver);}catch(RuntimeException|LinkageError ex){sessions.remove(p.getUniqueId());throw ex;}
 }
 public void close(Plugin caller,Player p){Session s=sessions.get(p.getUniqueId());if(s!=null&&s.owner()==caller){sessions.remove(p.getUniqueId());p.closeDialog();}}
 @EventHandler public void click(PlayerCustomClickEvent event){var key=event.getIdentifier();if(!key.namespace().equals("gamelifeui")||!key.value().startsWith("dialog/"))return;if(!(event.getCommonConnection() instanceof PlayerGameConnection c))return;String[] parts=key.value().split("/",3);if(parts.length!=3)return;Player p=c.getPlayer();long received=System.nanoTime();
 Runnable task=()->{Session s=sessions.get(p.getUniqueId());if(s==null||!p.isOnline()||!s.owner().isEnabled()||s.expires()<System.currentTimeMillis()||!s.token().equals(parts[1])||!s.actions().contains(parts[2]))return;long start=System.nanoTime();try{s.callback().accept(parts[2]);}catch(RuntimeException ex){owner.getLogger().log(java.util.logging.Level.WARNING,"Canvas action failed",ex);close(s.owner(),p);}finally{if(getConfig().getBoolean("debug-click-timing",false))owner.getLogger().info("GLUI click "+parts[2]+" queue="+(start-received)/1e6+"ms handler="+(System.nanoTime()-start)/1e6+"ms");}};
 if(Bukkit.isPrimaryThread())task.run();else Bukkit.getScheduler().runTask(owner,task);}
 @EventHandler public void quit(PlayerQuitEvent e){sessions.remove(e.getPlayer().getUniqueId());menus.clear(e.getPlayer());}
 @EventHandler public void world(PlayerChangedWorldEvent e){invalidate(e.getPlayer());}
 @EventHandler public void death(PlayerDeathEvent e){invalidate(e.getEntity());}
 private void invalidate(Player p){if(sessions.remove(p.getUniqueId())!=null)p.closeDialog();menus.clear(p);}
 @EventHandler public void disableOwner(PluginDisableEvent e){for(var entry:List.copyOf(sessions.entrySet()))if(entry.getValue().owner()==e.getPlugin()){Player p=Bukkit.getPlayer(entry.getKey());if(p!=null)invalidate(p);else sessions.remove(entry.getKey());}}
 public void stop(){for(UUID id:List.copyOf(sessions.keySet())){Player p=Bukkit.getPlayer(id);if(p!=null)invalidate(p);}sessions.clear();HandlerList.unregisterAll(this);HandlerList.unregisterAll(menus);}
 @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){if(!sender.hasPermission("gamelifeui.admin"))return true;try{if(args.length==2&&args[0].equalsIgnoreCase("edit")){String id=args[1].toLowerCase(Locale.ROOT);if(!id.matches("[a-z0-9_-]{1,64}"))throw new IllegalArgumentException("ID menu không hợp lệ");Path screen=getDataFolder().toPath().resolve("screens").resolve(id+".yml");if(!Files.isRegularFile(screen))throw new IllegalArgumentException("Không tìm thấy menu: "+id);String base=getConfig().getString("studio.url","").trim();if(base.isEmpty())throw new IllegalStateException("Chưa cấu hình studio.url trong plugins/GamelifeHUD/config.yml");if(!base.endsWith("/"))base+="/";String link=base+"?menu="+java.net.URLEncoder.encode(id,java.nio.charset.StandardCharsets.UTF_8);if(sender instanceof Player player){player.sendMessage(Component.text("Mở Studio chỉnh menu "+id+"  [BẤM VÀO ĐÂY]").color(NamedTextColor.GREEN).clickEvent(ClickEvent.openUrl(link)));}else sender.sendMessage("Studio menu "+id+": "+link);return true;}if(menus.handle(sender,args))return true;
 if(args.length==1&&args[0].equalsIgnoreCase("reload")){sender.sendMessage(publishMenus()?"Đã cập nhật HUDEngine.zip":"Publish lỗi; xem console");return true;}
 if(args.length==1&&args[0].equalsIgnoreCase("studio")){sender.sendMessage("Mở "+getDataFolder()+"/studio/index.html");return true;}
 if(args.length==2&&args[0].equalsIgnoreCase("preview")){String id=args[1];if(!id.matches("[a-z0-9_-]{1,64}"))throw new IllegalArgumentException("Invalid ID");Path root=getDataFolder().toPath();Screen screen=ScreenLoader.load(root.resolve("screens/"+id+".yml").toFile());ScreenPreview.render(screen,root.resolve("dialog-engine"),root.resolve("previews/"+id+".png"),"");sender.sendMessage("Preview: previews/"+id+".png");return true;}
 if(sender instanceof Player p){if(args.length==2&&args[0].equalsIgnoreCase("open")){String id=args[1].toLowerCase(Locale.ROOT);Path shop=getDataFolder().toPath().resolve("shops").resolve(id+".yml");if(id.matches("[a-z0-9_-]{1,32}")&&Files.isRegularFile(shop)&&!Files.isSymbolicLink(shop)){p.performCommand("shop "+id);return true;}menus.open(p,id);return true;}if(args.length==1&&args[0].equalsIgnoreCase("close")){close(owner,p);return true;}if(args.length==0||args[0].equalsIgnoreCase("test")){menus.open(p,"demo");return true;}}
 }catch(Exception ex){sender.sendMessage("§c"+ex.getMessage());return true;}return false;}
}
