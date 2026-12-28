package io.github.nacvark.hudengine.paper;
import io.github.nacvark.hudengine.paper.model.*;
import org.bukkit.*;import org.bukkit.entity.*;import org.bukkit.event.*;import org.bukkit.event.player.PlayerAnimationEvent;import org.bukkit.inventory.ItemStack;import org.bukkit.inventory.EquipmentSlot;import org.bukkit.inventory.meta.ItemMeta;import org.bukkit.NamespacedKey;import org.bukkit.util.Transformation;import org.joml.Quaternionf;import org.joml.Vector3f;
import java.util.*;import java.util.concurrent.ConcurrentHashMap;
/** Displays independently exported BBModel bones and plays the attack clip on a real player swing. */
final class BbModelRuntime implements Listener{
 private final HudEnginePlugin plugin;private final BbModelManager models;private final Map<UUID,Session> sessions=new ConcurrentHashMap<>();private org.bukkit.scheduler.BukkitTask ticker;
 BbModelRuntime(HudEnginePlugin p,BbModelManager m){plugin=p;models=m;}
 void start(){Bukkit.getPluginManager().registerEvents(this,plugin);ticker=Bukkit.getScheduler().runTaskTimer(plugin,this::tick,1L,1L);}
 void stop(){if(ticker!=null)ticker.cancel();sessions.values().forEach(Session::remove);sessions.clear();}
 @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void onSwing(PlayerAnimationEvent event){
  Player p=event.getPlayer();ItemStack held=p.getInventory().getItemInMainHand();if(held.getType().isAir()||!held.hasItemMeta())return;
  NamespacedKey key=held.getItemMeta().getItemModel();if(key==null||!key.getNamespace().equals("gamelife"))return;
  String id=key.getKey();BbModelData model=models.get(id);if(model==null)return;
  BbModelData.Animation attack=model.animations().entrySet().stream()
   .filter(e->e.getKey().equalsIgnoreCase("attack")||e.getValue().name().equalsIgnoreCase("attack"))
   .map(Map.Entry::getValue).findFirst().orElse(null);
  if(attack==null||attack.keyframes().isEmpty())return;
  Session previous=sessions.remove(p.getUniqueId());if(previous!=null)previous.remove();
  Session next=new Session(p,id,model,attack);
  if(next.spawn()){next.hideHeldItem();sessions.put(p.getUniqueId(),next);event.setCancelled(true);}
 }
 private void tick(){Iterator<Map.Entry<UUID,Session>> it=sessions.entrySet().iterator();while(it.hasNext()){Session s=it.next().getValue();if(!s.player.isOnline()||!s.controller.isPlaying()){s.remove();it.remove();continue;}Map<String,BbModelAnimationSampler.BonePose> pose=s.controller.tick(System.nanoTime()/1e9);if(!s.controller.isPlaying()){s.remove();it.remove();continue;}s.update(pose);}}
 private final class Session{
  final Player player;final String id;final BbModelData model;final BbModelAnimationController controller=new BbModelAnimationController();final List<Node> roots=new ArrayList<>();final double[] center=new double[3];boolean heldItemHidden;int displayCount;
  Session(Player p,String id,BbModelData m,BbModelData.Animation a){player=p;this.id=id;model=m;double[] lo={Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY},hi={Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY};for(var e:m.elements())for(int i=0;i<3;i++){lo[i]=Math.min(lo[i],Math.min(e.from().get(i),e.to().get(i)));hi[i]=Math.max(hi[i],Math.max(e.from().get(i),e.to().get(i)));}for(int i=0;i<3;i++)center[i]=Double.isFinite(lo[i])?(lo[i]+hi[i])/2:8;controller.play("attack",a,System.nanoTime()/1e9,100,true);}
  boolean spawn(){try{for(var b:model.bones())roots.add(spawnNode(b,null));return displayCount>0;}catch(RuntimeException e){remove();plugin.getLogger().warning("Could not render BBModel "+id+": "+e.getMessage());return false;}}
  Node spawnNode(BbModelData.Bone bone,Node parent){Node n=new Node(bone,parent);if(!bone.cubeUuids().isEmpty()){NamespacedKey key=NamespacedKey.fromString("gamelife:bbparts/"+id+"/"+bone.uuid().replaceAll("[^a-zA-Z0-9_-]","_"));if(key!=null){ItemStack stack=new ItemStack(Material.PAPER);ItemMeta meta=stack.getItemMeta();meta.setItemModel(key);stack.setItemMeta(meta);n.display=player.getWorld().spawn(anchor(),ItemDisplay.class,d->{d.setItemStack(stack);d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);d.setPersistent(false);d.setGravity(false);d.setInvulnerable(true);});displayCount++;}}for(var child:bone.children())n.children.add(spawnNode(child,n));return n;}
  void update(Map<String,BbModelAnimationSampler.BonePose> poses){for(Node n:roots)updateNode(n,anchor(),new Quaternionf(),poses);}
  void updateNode(Node n,Location parentLoc,Quaternionf parentRot,Map<String,BbModelAnimationSampler.BonePose> poses){
   var b=n.bone;var p=poses.get(b.uuid());Quaternionf local=new Quaternionf();if(p!=null)local.rotationXYZ((float)Math.toRadians(p.rotation().x()),(float)Math.toRadians(p.rotation().y()),(float)Math.toRadians(p.rotation().z()));Quaternionf worldRot=new Quaternionf(parentRot).mul(local);Location loc;
   if(n.parent==null)loc=anchor().add((b.origin().get(0)-center[0])/16.0,(center[1]-b.origin().get(1))/16.0,(b.origin().get(2)-center[2])/16.0);
   else{var po=n.parent.bone.origin();Vector3f off=new Vector3f((float)((b.origin().get(0)-po.get(0))/16.0),(float)((po.get(1)-b.origin().get(1))/16.0),(float)((b.origin().get(2)-po.get(2))/16.0));parentRot.transform(off);loc=parentLoc.clone().add(off.x,off.y,off.z);}
   if(p!=null){Vector3f shift=new Vector3f((float)(p.position().x()/16),(float)(-p.position().y()/16),(float)(p.position().z()/16));parentRot.transform(shift);loc.add(shift.x,shift.y,shift.z);}
   if(n.display!=null&&n.display.isValid()){n.display.teleport(loc);Vector3f scale=p==null?new Vector3f(1,1,1):new Vector3f((float)p.scale().x(),(float)p.scale().y(),(float)p.scale().z());n.display.setTransformation(new Transformation(new Vector3f(),worldRot,scale,new Quaternionf()));}
   for(Node c:n.children)updateNode(c,loc,worldRot,poses);
  }
  Location anchor(){Location l=player.getLocation();double y=Math.toRadians(l.getYaw());return l.add(-Math.sin(y)*.30+Math.cos(y)*.24,1.22,Math.cos(y)*.30+Math.sin(y)*.24);}
  void hideHeldItem(){if(heldItemHidden)return;ItemStack air=new ItemStack(Material.AIR);for(Player viewer:Bukkit.getOnlinePlayers())viewer.sendEquipmentChange(player,EquipmentSlot.HAND,air);heldItemHidden=true;}
  void restoreHeldItem(){if(!heldItemHidden)return;if(player.isOnline()){ItemStack current=player.getInventory().getItemInMainHand();for(Player viewer:Bukkit.getOnlinePlayers())viewer.sendEquipmentChange(player,EquipmentSlot.HAND,current);}heldItemHidden=false;}
  void remove(){roots.forEach(Node::remove);roots.clear();restoreHeldItem();}
 }
 private static final class Node{final BbModelData.Bone bone;final Node parent;final List<Node> children=new ArrayList<>();ItemDisplay display;Node(BbModelData.Bone b,Node p){bone=b;parent=p;}void remove(){if(display!=null&&display.isValid())display.remove();children.forEach(Node::remove);}}
}
