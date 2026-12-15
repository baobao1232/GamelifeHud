package vn.gamelife.ui.menu;

import vn.gamelife.ui.GamelifeUI;
import vn.gamelife.ui.api.*;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Disk-backed menu definitions. Editing is separate from pack publication. */
public final class MenuManager {
    private final GamelifeUI plugin;
    private final Path root;
    private final Map<UUID,Deque<String>> history=new HashMap<>();
    private record Published(Screen screen,YamlConfiguration config){}
    private Map<String,Published> published=Map.of();
    /** Load definitions once at publish, not on every click. */
    public void refreshPublished(Map<String,vn.gamelife.ui.engine.CompiledScreenPack.Compiled> compiled)throws Exception{
        Map<String,Published> next=new HashMap<>();
        for(var entry:compiled.entrySet())next.put(entry.getKey(),new Published(entry.getValue().screen(),read(entry.getKey())));
        published=Map.copyOf(next);
    }
    private static final Set<String> TYPES=Set.of("OPEN_MENU","BACK","CLOSE","PLAYER_COMMAND","CONSOLE_COMMAND","MESSAGE","API_EVENT","REFRESH");
    public MenuManager(GamelifeUI plugin){this.plugin=plugin;root=plugin.getDataFolder().toPath().resolve("screens");}
    private static String id(String s){if(!s.matches("[a-z0-9_-]{1,64}"))throw new IllegalArgumentException("ID chỉ dùng a-z, 0-9, _ và -");return s;}
    private Path file(String name){return root.resolve(id(name)+".yml");}
    private YamlConfiguration read(String name)throws Exception{
        YamlConfiguration c=new YamlConfiguration();c.load(file(name).toFile());return c;
    }
    private void save(String name,YamlConfiguration c,boolean fresh)throws Exception{
        Files.createDirectories(root);Path target=file(name);
        if(fresh&&Files.exists(target))throw new IllegalArgumentException("Menu đã tồn tại");
        Path temp=Files.createTempFile(root,"edit-",".tmp");
        try{
            c.save(temp.toFile());Screen model=ScreenLoader.load(temp.toFile());
            if(!model.id().equals(name)||model.width()>360||model.height()>216)throw new IllegalArgumentException("Canvas tối đa 360x216 và ID phải khớp");
            Set<String> actions=new HashSet<>();
            for(var el:model.elements())if(el.action()!=null&&(el.action().equals("close")||!actions.add(el.action())))throw new IllegalArgumentException("Action trùng hoặc dùng ID close dành riêng");
            try{Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
            catch(AtomicMoveNotSupportedException ex){Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(temp);}
    }
    private static void element(YamlConfiguration c,String name,String type,int x,int y,int w,int h,int layer,String text,String color){
        String k="elements."+name+".";
        c.set(k+"type",type);c.set(k+"x",x);c.set(k+"y",y);c.set(k+"width",w);c.set(k+"height",h);c.set(k+"layer",layer);c.set(k+"text",text);c.set(k+"color",color);
    }
    private static void button(YamlConfiguration c,String name,int x,int y,int w,int h,String text,String type,String value){
        element(c,name,"TEXT_BUTTON",x,y,w,h,3,text,"#ffdf80");c.set("elements."+name+".action",name);c.set("actions."+name+".type",type);c.set("actions."+name+".value",value);
    }
    private void create(String name,String template)throws Exception{
        id(name);YamlConfiguration c=new YamlConfiguration();c.set("id",name);c.set("width",360);c.set("height",180);
        element(c,"frame","PANEL",0,0,360,180,0,"","#241e19");
        switch(template.toLowerCase(Locale.ROOT)){
            case "blank" -> {}
            case "dialog" -> {
                element(c,"portrait","IMAGE",9,9,72,72,1,"","#ffffff");c.set("elements.portrait.image","portrait.png");
                element(c,"title","TEXT",90,9,252,18,2,"Thợ rèn","#ffdf80");
                element(c,"message","TEXT",90,36,252,45,2,"Xin chào! Bạn cần gì?","#ffffff");
                button(c,"accept",90,90,252,18,"Nhận nhiệm vụ","API_EVENT","accept");
                button(c,"talk",90,117,252,18,"Nói chuyện","MESSAGE","Xin chào!");
            }
            case "grid" -> {
                element(c,"title","TEXT",9,9,342,18,2,"Cửa hàng","#ffdf80");
                for(int i=0;i<15;i++){int x=9+i%5*72,y=36+i/5*36;String n="slot"+(i+1);element(c,n+"_bg","PANEL",x,y,63,27,1,"","#554536");button(c,n,x,y,63,27,"Ô "+(i+1),"API_EVENT",n);}
            }
            case "list" -> {
                element(c,"title","TEXT",9,9,342,18,2,"Danh sách","#ffdf80");
                for(int i=0;i<4;i++)button(c,"row"+(i+1),9,36+i*27,342,18,"Mục "+(i+1),"API_EVENT","row"+(i+1));
            }
            case "profile" -> {
                element(c,"portrait","IMAGE",9,9,90,117,1,"","#ffffff");c.set("elements.portrait.image","portrait.png");
                element(c,"title","TEXT",117,9,225,18,2,"Nhân vật","#ffdf80");
                element(c,"stats","TEXT",117,36,225,90,2,"Level: 1\nHP: 100\nMP: 50","#ffffff");
            }
            default -> throw new IllegalArgumentException("Template: blank, dialog, grid, list, profile");
        }
        button(c,"exit",270,153,81,18,"Đóng","CLOSE","");save(name,c,true);
    }
    public void forget(Player p){history.remove(p.getUniqueId());}
    public void open(Player p,String name)throws Exception{show(p,name);forget(p);}
    private void show(Player p,String name)throws Exception{
        Published menu=published.get(id(name));
        if(menu==null)throw new IllegalArgumentException("Menu chưa publish: "+name);
        Screen screen=menu.screen();
        // Use the same published revision for the visual layout and actions.
        YamlConfiguration config=menu.config();
        plugin.openScreen(plugin.owner(),p,screen,action->{
            try{execute(p,name,action,config);}catch(Exception ex){p.sendMessage("§c"+ex.getMessage());}
        });
    }
    private void execute(Player p,String name,String action,YamlConfiguration c)throws Exception{
        String k="actions."+action+".";
        String type=c.getString(k+"type","API_EVENT").toUpperCase(Locale.ROOT),value=c.getString(k+"value",action);
        switch(type){
            case "OPEN_MENU" -> {show(p,id(value));Deque<String> stack=history.computeIfAbsent(p.getUniqueId(),u->new ArrayDeque<>());if(stack.size()>=32)stack.removeLast();stack.push(name);}
            case "BACK" -> {Deque<String> stack=history.get(p.getUniqueId());if(stack==null||stack.isEmpty()){plugin.close(plugin.owner(),p);forget(p);}else{show(p,stack.peek());stack.pop();}}
            case "CLOSE" -> {plugin.close(plugin.owner(),p);forget(p);}
            case "REFRESH" -> show(p,name);
            case "MESSAGE" -> p.sendMessage(value);
            case "PLAYER_COMMAND" -> {plugin.close(plugin.owner(),p);p.performCommand(command(value));}
            case "CONSOLE_COMMAND" -> {
                // Privileged actions require explicit server-side opt-in AND admin permission.
                if(!plugin.getConfig().getBoolean("allow-console-actions",false)||!p.hasPermission("gamelifeui.admin"))throw new IllegalStateException("Console action bị khóa");
                plugin.close(plugin.owner(),p);Bukkit.dispatchCommand(Bukkit.getConsoleSender(),command(value.replace("{player}",p.getName())));
            }
            case "API_EVENT" -> Bukkit.getPluginManager().callEvent(new MenuActionEvent(p,name,action,value));
            default -> throw new IllegalArgumentException("Action type không hợp lệ");
        }
    }
    private static String command(String value){String s=value.startsWith("/")?value.substring(1):value;if(s.isBlank()||s.contains("\n")||s.contains("\r"))throw new IllegalArgumentException("Lệnh không hợp lệ");return s;}
    public boolean handle(CommandSender sender,String[] a)throws Exception{
        if(a.length==0)return false;
        String cmd=a[0].toLowerCase(Locale.ROOT);
        if(!Set.of("create","list","clone","rename","delete","edit","set","add","remove","duplicate","bind","publish").contains(cmd))return false;
        if(!sender.hasPermission("gamelifeui.admin")){sender.sendMessage("§cKhông có quyền");return true;}
        switch(cmd){
            case "create" -> {if(a.length<2||a.length>3)throw new IllegalArgumentException("/glui create ID [template]");create(a[1],a.length==3?a[2]:"blank");}
            case "list" -> {Files.createDirectories(root);try(var files=Files.list(root)){sender.sendMessage("§6Menu: "+String.join(", ",files.filter(p->p.toString().endsWith(".yml")).map(p->p.getFileName().toString().replaceFirst("\\.yml$","")).sorted().toList()));}return true;}
            case "clone","rename" -> {
                if(a.length!=3)throw new IllegalArgumentException("/glui "+cmd+" OLD NEW");YamlConfiguration c=read(a[1]);c.set("id",id(a[2]));save(a[2],c,true);
                if(cmd.equals("rename"))Files.delete(file(a[1]));
                sender.sendMessage("§eCác liên kết OPEN_MENU tới ID cũ phải chỉnh lại.");
            }
            case "delete" -> {if(a.length!=3||!a[2].equals("confirm"))throw new IllegalArgumentException("/glui delete ID confirm");Files.delete(file(a[1]));}
            case "edit" -> {
                if(a.length!=2)throw new IllegalArgumentException("/glui edit ID");
                Screen screen=ScreenLoader.load(file(a[1]).toFile());
                sender.sendMessage("§6"+screen.id()+" "+screen.width()+"x"+screen.height());
                for(var el:screen.elements())sender.sendMessage("§e"+el.id()+" §7"+el.kind()+" x="+el.x()+" y="+el.y()+" w="+el.width()+" h="+el.height()+" layer="+el.layer());
                sender.sendMessage("§7/glui set ID ELEMENT FIELD VALUE | add | remove | duplicate | bind | publish");return true;
            }
            case "set" -> {
                if(a.length<5)throw new IllegalArgumentException("/glui set ID ELEMENT FIELD VALUE");
                YamlConfiguration c=read(a[1]);String k="elements."+id(a[2])+".",field=a[3].toLowerCase(Locale.ROOT),value=String.join(" ",Arrays.copyOfRange(a,4,a.length));
                if(!c.isConfigurationSection("elements."+a[2]))throw new IllegalArgumentException("Element không tồn tại");
                Object v=switch(field){
                    case "x","y","width","height","layer" -> Integer.parseInt(value);
                    case "progress" -> Double.parseDouble(value);
                    case "color","hover-color" -> {if(!value.matches("#?[0-9a-fA-F]{6}"))throw new IllegalArgumentException("Màu HEX");yield value;}
                    case "align" -> Screen.Align.valueOf(value.toUpperCase(Locale.ROOT)).name();
                    case "type" -> Screen.Kind.valueOf(value.toUpperCase(Locale.ROOT)).name();
                    case "text","image" -> value;
                    default -> throw new IllegalArgumentException("Field không hỗ trợ");
                };c.set(k+field,v);save(a[1],c,false);
            }
            case "add" -> {
                if(a.length!=4)throw new IllegalArgumentException("/glui add ID ELEMENT TYPE");YamlConfiguration c=read(a[1]);String el=id(a[2]);if(c.contains("elements."+el))throw new IllegalArgumentException("Element đã tồn tại");
                String type=Screen.Kind.valueOf(a[3].toUpperCase(Locale.ROOT)).name();element(c,el,type,0,0,Math.min(90,c.getInt("width",360)),Math.min(18,c.getInt("height",180)),3,el,"#ffffff");if(type.equals("IMAGE"))c.set("elements."+el+".image","portrait.png");save(a[1],c,false);
            }
            case "remove" -> {
                if(a.length!=3)throw new IllegalArgumentException("/glui remove ID ELEMENT");YamlConfiguration c=read(a[1]);String k="elements."+id(a[2]);if(!c.contains(k))throw new IllegalArgumentException("Element không tồn tại");String action=c.getString(k+".action");c.set(k,null);if(action!=null)c.set("actions."+action,null);save(a[1],c,false);
            }
            case "duplicate" -> {
                if(a.length!=4)throw new IllegalArgumentException("/glui duplicate ID OLD NEW");YamlConfiguration c=read(a[1]);String old="elements."+id(a[2]),dest="elements."+id(a[3]);var section=c.getConfigurationSection(old);if(section==null||c.contains(dest))throw new IllegalArgumentException("Element nguồn/đích không hợp lệ");var values=new LinkedHashMap<>(section.getValues(false));values.remove("action");c.createSection(dest,values);save(a[1],c,false);
            }
            case "bind" -> {
                if(a.length<4)throw new IllegalArgumentException("/glui bind ID ELEMENT TYPE [VALUE]");YamlConfiguration c=read(a[1]);String el=id(a[2]),k="elements."+el,type=a[3].toUpperCase(Locale.ROOT);if(!c.isConfigurationSection(k)||!TYPES.contains(type))throw new IllegalArgumentException("Element hoặc action type không hợp lệ");String value=String.join(" ",Arrays.copyOfRange(a,4,a.length));if(type.equals("OPEN_MENU"))id(value);if(type.endsWith("_COMMAND"))command(value);String previous=c.getString(k+".action");if(previous!=null&&!previous.equals(el))c.set("actions."+previous,null);c.set(k+".action",el);c.set("actions."+el+".type",type);c.set("actions."+el+".value",value);save(a[1],c,false);
            }
            case "publish" -> {if(!plugin.publishMenus())throw new IllegalStateException("Biên dịch thất bại; xem console");sender.sendMessage("§aĐã cập nhật HUDEngine.zip.");return true;}
        }
        sender.sendMessage("§aĐã lưu menu. /glui publish để cập nhật pack.");return true;
    }
}
