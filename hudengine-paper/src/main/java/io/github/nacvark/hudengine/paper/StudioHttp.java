package io.github.nacvark.hudengine.paper;

import com.sun.net.httpserver.HttpExchange;
import com.google.gson.Gson;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import vn.gamelife.ui.api.Screen;
import vn.gamelife.ui.api.CanvasControls;
import vn.gamelife.ui.api.ScreenLoader;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;

/** Same-origin Studio API. No arbitrary file access, no command endpoint, no cookies. */
final class StudioHttp {
    private static final Gson JSON=new Gson();
    private static final int MAX_YAML=512*1024,MAX_PNG=8*1024*1024;
    private final HudEnginePlugin plugin;
    private final Path root;
    private final byte[] token;
    private final boolean enabled;
    private final Semaphore requests=new Semaphore(4);
    StudioHttp(HudEnginePlugin plugin,FileConfiguration config){
        this.plugin=plugin;this.root=plugin.getDataFolder().toPath();
        String secret=config.getString("studio.token","");
        token=secret.getBytes(StandardCharsets.UTF_8);
        enabled=config.getBoolean("studio.enabled",false)&&config.getBoolean("studio.allow-insecure-http",false)&&token.length>=32;
        if(config.getBoolean("studio.enabled",false)&&!enabled)plugin.getLogger().warning("Studio API disabled: require studio.allow-insecure-http and token >=32 characters.");
    }
    void handle(HttpExchange x)throws IOException{
        try(x){
            var headers=x.getResponseHeaders();
            headers.set("Cache-Control","no-store");headers.set("X-Content-Type-Options","nosniff");
            headers.set("Referrer-Policy","no-referrer");headers.set("X-Frame-Options","DENY");
            headers.set("Content-Security-Policy","default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src 'self' data: blob:; connect-src 'self' data: blob:; base-uri 'none'; frame-ancestors 'none'; form-action 'none'");
            String path=x.getRequestURI().getPath(),method=x.getRequestMethod();
            if(path.equals("/studio/")||path.equals("/studio/index.html")){
                if(!method.equals("GET")){reply(x,405,"text/plain","Method not allowed");return;}
                try(var in=plugin.getResource("studio/index.html")){if(in==null){reply(x,404,"text/plain","Studio missing");return;}reply(x,200,"text/html; charset=utf-8",in.readAllBytes());}return;
            }
            if(!path.startsWith("/studio/api/")){reply(x,404,"text/plain","Not found");return;}
            if(!enabled){reply(x,403,"text/plain","Studio API disabled. Configure studio.enabled, allow-insecure-http and token (>=32 chars).");return;}
            String auth=x.getRequestHeaders().getFirst("Authorization");
            if(auth==null||!auth.startsWith("Bearer ")||!MessageDigest.isEqual(token,auth.substring(7).getBytes(StandardCharsets.UTF_8))){reply(x,401,"text/plain","Invalid Studio token");return;}
            if(!requests.tryAcquire()){reply(x,429,"text/plain","Studio busy");return;}
            try{
                String route=path.substring("/studio/api/".length());
                if(method.equals("GET")&&route.equals("placeholders")){
                    json(x,main(()->plugin.placeholderApi().registeredPlaceholders()));return;
                }
                if(method.equals("GET")&&route.equals("players")){
                    json(x,main(()->Bukkit.getOnlinePlayers().stream().map(org.bukkit.entity.Player::getName).sorted(String.CASE_INSENSITIVE_ORDER).toList()));return;
                }
                if(method.equals("POST")&&route.equals("preview-values")){
                    String[] args=new String(body(x,8192),StandardCharsets.UTF_8).split("\\n",-1);
                    if(args.length<1||!args[0].matches("[A-Za-z0-9_]{1,16}"))throw new IllegalArgumentException("Invalid player name");
                    List<String> keys=Arrays.stream(args).skip(1).filter(k->!k.isBlank()).distinct().limit(100).toList();
                    if(keys.stream().anyMatch(k->!k.matches("[A-Za-z0-9_:.%-]{1,100}")))throw new IllegalArgumentException("Invalid placeholder key");
                    json(x,main(()->{
                        org.bukkit.entity.Player player=Bukkit.getPlayerExact(args[0]);
                        if(player==null)throw new IllegalArgumentException("Player offline: "+args[0]);
                        if(plugin.values()==null)throw new IllegalStateException("HUD engine is not running");
                        var resolver=plugin.values().forPlayer(player);
                        Map<String,String> resolved=new LinkedHashMap<>();
                        for(String key:keys)resolved.put(key,Objects.toString(resolver.text(key),""));
                        resolved.put("name",player.getName());
                        resolved.put("player",player.getName());
                        return resolved;
                    }));return;
                }
                if(method.equals("GET")&&route.equals("images")){json(x,main(this::listImageIds));return;}
                if(method.equals("GET")&&route.equals("heads")){json(x,main(()->listYaml("heads")));return;}
                if(route.startsWith("head/")){
                    String id=route.substring(5);checkId(id);
                    Path file=root.resolve("heads").resolve(id+".yml").normalize();
                    if(!file.startsWith(root.resolve("heads")))throw new IllegalArgumentException("Invalid head path");
                    if(method.equals("GET")){json(x,main(()->readYaml(file)));return;}
                }
                if(method.equals("GET")&&route.equals("hud-assets")){json(x,listHudAssets());return;}
                if(method.equals("POST")&&route.startsWith("hud-assets/")){
                    String name=route.substring("hud-assets/".length());
                    if(!name.matches("(?:[a-zA-Z0-9_-]+/)*[a-zA-Z0-9_.-]+\\.png")||name.contains("..")||name.length()>200)throw new IllegalArgumentException("Invalid HUD asset filename");
                    byte[] png=body(x,MAX_PNG);checkPng(png);
                    Path base=root.resolve("assets").normalize(),file=base.resolve(name).normalize();
                    if(!file.startsWith(base))throw new IllegalArgumentException("Invalid asset path");
                    for(Path part=file.getParent();part!=null&&part.startsWith(base);part=part.getParent())if(Files.isSymbolicLink(part))throw new IllegalArgumentException("Symlinks not allowed");
                    if(Files.exists(file,LinkOption.NOFOLLOW_LINKS)&&Files.isSymbolicLink(file))throw new IllegalArgumentException("Symlinks not allowed");
                    main(()->{if(Files.exists(file))throw new IllegalArgumentException("Asset already exists: "+name);atomicWrite(file,png);return true;});
                    json(x,Map.of("saved",name));return;
                }
                if(route.startsWith("image/")){String id=route.substring(6);checkId(id);if(method.equals("GET")){json(x,main(()->readImageYaml(id)));return;}if(method.equals("PUT")){byte[] body=body(x,MAX_YAML);main(()->{saveImageYaml(id,body);return true;});json(x,Map.of("saved",id));return;}}
                if(method.equals("POST")&&route.equals("cleanup-presets")){
                    String preferredKeep=new String(body(x,256),StandardCharsets.UTF_8).trim();
                    json(x,main(()->cleanupDuplicatePresets(preferredKeep)));return;
                }
                if(method.equals("GET")&&route.equals("huds")){
                    json(x,main(()->listYaml("huds")));return;
                }
                if(method.equals("GET")&&route.equals("layouts")){
                    json(x,main(()->listYaml("layouts")));return;
                }
                if(route.startsWith("hud/")||route.startsWith("layout/")){
                    boolean hud=route.startsWith("hud/");
                    String id=route.substring(hud?4:7);checkId(id);
                    String folder=hud?"huds":"layouts";
                    Path file=root.resolve(folder).resolve(id+".yml").normalize();
                    if(!file.startsWith(root.resolve(folder)))throw new IllegalArgumentException("Invalid path");
                    if(method.equals("GET")){json(x,main(()->readYaml(file)));return;}
                    if(method.equals("PUT")){
                        byte[] body=body(x,MAX_YAML);
                        main(()->{saveHudYaml(file,id,body,hud);return true;});
                        json(x,Map.of("saved",id,"type",folder));return;
                    }
                }
                if(method.equals("GET")&&route.equals("menus")){
                    json(x,main(()->{try(var files=Files.list(root.resolve("screens"))){return files.filter(f->Files.isRegularFile(f)&&f.getFileName().toString().matches("[a-z0-9_-]{1,64}\\.yml")).map(f->f.getFileName().toString().replaceFirst("\\.yml$","")).sorted().toList();}}));return;
                }
                if(route.startsWith("menu/")){
                    String id=route.substring(5);checkId(id);Path file=root.resolve("screens").resolve(id+".yml");
                    if(method.equals("GET")){json(x,main(()->readMenu(file)));return;}
                    if(method.equals("PUT")){byte[] body=body(x,MAX_YAML);main(()->{saveMenu(file,id,body);return true;});json(x,Map.of("saved",id));return;}
                }
                if(route.startsWith("hud-asset/")){String name=route.substring(10);if(!name.matches("(?:[a-z0-9_-]+/)*[a-z0-9_.-]+\\.png")||name.contains("..")||name.length()>200)throw new IllegalArgumentException("Invalid HUD asset path");Path base=root.resolve("assets"),file=base.resolve(name).normalize();if(!file.startsWith(base))throw new IllegalArgumentException("Invalid path");for(Path p=file;p!=null&&p.startsWith(base);p=p.getParent())if(Files.isSymbolicLink(p))throw new IllegalArgumentException("Symlinks not allowed");if(method.equals("GET")){if(!Files.isRegularFile(file)||Files.size(file)>MAX_PNG){reply(x,404,"text/plain","HUD image missing");return;}reply(x,200,"image/png",Files.readAllBytes(file));return;}}
                if(route.startsWith("asset/")){
                    String name=route.substring(6);Path file=assetPath(name);
                    if(method.equals("GET")){if(!Files.isRegularFile(file)||Files.size(file)>MAX_PNG){reply(x,404,"text/plain","Image missing");return;}reply(x,200,"image/png",Files.readAllBytes(file));return;}
                    if(method.equals("PUT")&&name.startsWith("studio/")){
                        byte[] body=body(x,MAX_PNG);checkPng(body);
                        main(()->{atomicWrite(file,body);return true;});json(x,Map.of("saved",name));return;
                    }
                }
                if(method.equals("POST")&&route.equals("publish")){
                    boolean ok=main(plugin::publishStudio);if(!ok){reply(x,500,"text/plain","Publish failed; see Minecraft console");return;}json(x,Map.of("published",true));return;
                }
                if(method.equals("POST")&&route.equals("hud-test")){
                    String[] args=new String(body(x,256),StandardCharsets.UTF_8).split("\\n",-1);
                    if((args.length!=2&&args.length!=3)||!args[0].matches("[A-Za-z0-9_]{1,16}"))throw new IllegalArgumentException("Invalid player");
                    checkId(args[1]);
                    int seconds=15;
                    if(args.length==3){try{seconds=Integer.parseInt(args[2]);}catch(NumberFormatException ex){throw new IllegalArgumentException("Invalid test duration");}}
                    if(seconds<1||seconds>300)throw new IllegalArgumentException("Test duration must be 1..300 seconds");
                    final int duration=seconds;
                    plugin.getLogger().info("Studio HUD test requested: player="+args[0]+", hud="+args[1]+", duration="+duration+"s");
                    var target=main(()->{var p=Bukkit.getPlayerExact(args[0]);if(p==null)throw new IllegalArgumentException("Player offline");var service=plugin.service();if(service==null)throw new IllegalStateException("HUD engine is not running");if(!service.availableHuds().contains(args[1]))throw new IllegalArgumentException("HUD not found or not published: "+args[1]);return p;});
                    Runnable startPreview=()->target.getScheduler().run(plugin, task->{
                        var service=plugin.service();
                        if(!target.isOnline()||service==null||!service.showHudFor(target,args[1],20*duration)){
                            plugin.getLogger().warning("Could not start Studio HUD preview for "+target.getName()+": HUD unavailable/offline: "+args[1]);
                            return;
                        }
                        plugin.getLogger().info("Studio HUD preview started for "+target.getName()+": "+args[1]+" ("+duration+"s); visible="+service.visibleHuds(target));
                    },()->plugin.getLogger().warning("Studio HUD preview cancelled because player retired: "+args[0]));
                    PackDelivery delivery=plugin.delivery();
                    if(delivery!=null)delivery.whenLoaded(target,startPreview);else main(()->{startPreview.run();return true;});
                    json(x,Map.of("queued",true,"hud",args[1],"durationSeconds",duration,"waitingForPack",delivery!=null));return;
                }
                if(method.equals("POST")&&route.equals("test")){
                    String[] args=new String(body(x,256),StandardCharsets.UTF_8).split("\\n",-1);
                    if(args.length!=2||!args[0].matches("[A-Za-z0-9_]{1,16}"))throw new IllegalArgumentException("Invalid player");checkId(args[1]);
                    main(()->{var p=Bukkit.getPlayerExact(args[0]);if(p==null)throw new IllegalArgumentException("Player offline");plugin.canvasUI().testMenu(p,args[1]);return true;});json(x,Map.of("opened",args[1]));return;
                }
                reply(x,404,"text/plain","Not found");
            }catch(Exception ex){
                Throwable cause=ex instanceof ExecutionException&&ex.getCause()!=null?ex.getCause():ex;
                if(cause instanceof IllegalArgumentException||cause instanceof IOException||cause instanceof org.bukkit.configuration.InvalidConfigurationException)reply(x,400,"text/plain","Invalid request: "+Objects.toString(cause.getMessage(),""));
                else if(cause instanceof TimeoutException)reply(x,503,"text/plain","Server busy; check console before retrying");
                else{plugin.getLogger().log(java.util.logging.Level.WARNING,"Studio request failed",cause);reply(x,500,"text/plain","Studio request failed; see console");}
            }finally{requests.release();}
        }
    }
    private <T>T main(Callable<T> work)throws Exception{
        Future<T> f=Bukkit.getScheduler().callSyncMethod(plugin,work);
        try{return f.get(90,TimeUnit.SECONDS);}catch(TimeoutException ex){f.cancel(false);throw ex;}
    }
    private static void checkId(String id){if(!id.matches("[a-z0-9_-]{1,64}"))throw new IllegalArgumentException("Invalid menu ID");}
    private Path assetPath(String name)throws IOException{
        if(!name.matches("(?:[a-z0-9_-]+/)*[a-z0-9_.-]+\\.png")||name.contains("..")||name.length()>200)throw new IllegalArgumentException("Invalid PNG path");
        Path base=root.resolve("dialog-engine"),file=base.resolve(name).normalize();
        if(!file.startsWith(base))throw new IllegalArgumentException("Invalid path");
        for(Path p=file;p!=null&&p.startsWith(base);p=p.getParent())if(Files.isSymbolicLink(p))throw new IllegalArgumentException("Symlinks not allowed");
        return file;
    }
    private static byte[] body(HttpExchange x,int max)throws IOException{byte[] b=x.getRequestBody().readNBytes(max+1);if(b.length>max)throw new IllegalArgumentException("Upload too large");return b;}
    private static void checkPng(byte[] data)throws IOException{
        if(data.length<8||data[0]!=(byte)137||data[1]!=80||data[2]!=78||data[3]!=71)throw new IllegalArgumentException("PNG only");
        try(var stream=ImageIO.createImageInputStream(new ByteArrayInputStream(data))){
            var readers=ImageIO.getImageReaders(stream);if(!readers.hasNext())throw new IllegalArgumentException("Invalid PNG");
            var reader=readers.next();try{reader.setInput(stream);if(!reader.getFormatName().equalsIgnoreCase("png")||reader.getWidth(0)>2048||reader.getHeight(0)>2048)throw new IllegalArgumentException("PNG max 2048x2048");if(reader.read(0)==null)throw new IllegalArgumentException("Invalid PNG");}finally{reader.dispose();}
        }
    }
    private static void atomicWrite(Path file,byte[] body)throws IOException{
        Files.createDirectories(file.getParent());Path tmp=Files.createTempFile(file.getParent(),".studio-",".tmp");
        try{Files.write(tmp,body);Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}finally{Files.deleteIfExists(tmp);}
    }
    private void saveMenu(Path file,String id,byte[] body)throws Exception{
        if(Files.isSymbolicLink(file)||Files.isSymbolicLink(file.getParent()))throw new IllegalArgumentException("Symlinks not allowed");
        Path tmp=Files.createTempFile(file.getParent(),".validate-",".tmp");
        try{
            Files.write(tmp,body);Screen screen=ScreenLoader.load(tmp.toFile());
            if(!screen.id().equals(id)||screen.width()>360||screen.height()>216||screen.elements().isEmpty()||screen.elements().size()>500)throw new IllegalArgumentException("Invalid canvas");
            Set<String> actions=new HashSet<>();
            for(var el:screen.elements()){
                if(el.action()!=null&&(!actions.add(el.action())||el.action().equals("close")))throw new IllegalArgumentException("Duplicate or reserved action");
                if(el.kind()==Screen.Kind.IMAGE&&!Files.isRegularFile(assetPath(el.image())))throw new IllegalArgumentException("Image missing: "+el.image());
            }
            if(Files.exists(file)){Path backup=root.resolve("studio/backups");Files.createDirectories(backup);atomicWrite(backup.resolve(id+".yml"),Files.readAllBytes(file));}
            atomicWrite(file,body);
        }finally{Files.deleteIfExists(tmp);}
    }
    private List<String> listHudAssets()throws IOException{
        Path base=root.resolve("assets").normalize();
        if(!Files.isDirectory(base)||Files.isSymbolicLink(base))return List.of();
        List<String> result=new ArrayList<>();
        try(var files=Files.walk(base,8)){
            files.filter(f->Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS)&&!Files.isSymbolicLink(f))
                .filter(f->f.getFileName().toString().endsWith(".png"))
                .forEach(f->{String rel=base.relativize(f).toString().replace(File.separatorChar,'/');if(rel.matches("(?:[a-zA-Z0-9_-]+/)*[a-zA-Z0-9_.-]+\\.png")&&rel.length()<=200)result.add(rel);});
        }
        result.sort(String.CASE_INSENSITIVE_ORDER);
        return result.size()>2000?result.subList(0,2000):result;
    }
    private List<String> listImageIds()throws IOException{
        Path dir=root.resolve("images");
        if(!Files.isDirectory(dir)||Files.isSymbolicLink(dir))return List.of();
        Set<String> ids=new TreeSet<>();
        try(var files=Files.list(dir)){
            for(Path file:files.filter(f->Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS)&&!Files.isSymbolicLink(f)&&f.getFileName().toString().matches("[a-z0-9_-]{1,64}\\.yml")).toList()){
                if(Files.size(file)>MAX_YAML)continue;
                YamlConfiguration cfg=YamlConfiguration.loadConfiguration(file.toFile());
                ids.addAll(cfg.getKeys(false));
            }
        }
        return List.copyOf(ids);
    }
    private Path findImageDefinition(String id)throws IOException{
        Path dir=root.resolve("images");
        if(!Files.isDirectory(dir)||Files.isSymbolicLink(dir))throw new IllegalArgumentException("Image definitions folder missing");
        try(var files=Files.list(dir)){
            for(Path file:files.filter(f->Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS)&&!Files.isSymbolicLink(f)&&f.getFileName().toString().matches("[a-z0-9_-]{1,64}\\.yml")).toList()){
                if(Files.size(file)>MAX_YAML)continue;
                YamlConfiguration cfg=YamlConfiguration.loadConfiguration(file.toFile());
                if(cfg.isConfigurationSection(id))return file;
            }
        }
        throw new IllegalArgumentException("Image definition not found: "+id+" (check images/*.yml)");
    }
    private Map<String,Object> readImageYaml(String id)throws Exception{
        Path file=findImageDefinition(id);
        YamlConfiguration source=YamlConfiguration.loadConfiguration(file.toFile());
        var section=source.getConfigurationSection(id);
        YamlConfiguration one=new YamlConfiguration();
        for(var entry:section.getValues(true).entrySet())one.set(entry.getKey(),entry.getValue());
        return Map.of("yaml",one.saveToString());
    }
    private void saveImageYaml(String id,byte[] body)throws Exception{
        YamlConfiguration patch=new YamlConfiguration();patch.loadFromString(new String(body,StandardCharsets.UTF_8));
        String asset=patch.getString("file","");
        if(asset.isBlank()||!asset.matches("(?:[a-zA-Z0-9_-]+/)*[a-zA-Z0-9_.-]+\\.png")||asset.contains(".."))throw new IllegalArgumentException("Image file must be a PNG inside assets/");
        Path base=root.resolve("assets").normalize(),target=base.resolve(asset).normalize();
        if(!target.startsWith(base)||!Files.isRegularFile(target,LinkOption.NOFOLLOW_LINKS))throw new IllegalArgumentException("Asset not found inside assets/");
        for(Path part=target;part!=null&&part.startsWith(base);part=part.getParent())if(Files.isSymbolicLink(part))throw new IllegalArgumentException("Symlinks not allowed inside assets/");
        Path file=findImageDefinition(id);
        YamlConfiguration config=YamlConfiguration.loadConfiguration(file.toFile());
        if(!config.isConfigurationSection(id))throw new IllegalArgumentException("Image definition not found: "+id);
        config.set(id+".file",asset);
        Path backup=root.resolve("studio/backups/images");Files.createDirectories(backup);
        atomicWrite(backup.resolve(file.getFileName().toString()),Files.readAllBytes(file));
        atomicWrite(file,config.saveToString().getBytes(StandardCharsets.UTF_8));
    }
    /**
     * Removes only timestamp-suffixed HUD preset copies. Keeps one per preset type and
     * backs up removed HUD and layout YAML before deleting them.
     */
    private Map<String,Object> cleanupDuplicatePresets(String preferredKeep)throws IOException{
        Path hudDir=root.resolve("huds"),layoutDir=root.resolve("layouts");
        if(!Files.isDirectory(hudDir))return Map.of("kept",List.of(),"removed",List.of(),"removedLayouts",List.of());
        Map<String,List<Path>> groups=new TreeMap<>();
        try(var files=Files.list(hudDir)){
            for(Path file:files.filter(f->Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS)&&!Files.isSymbolicLink(f)).toList()){
                var match=java.util.regex.Pattern.compile("hud_(survival|rpg|minimal|mmorpg|hardcore)_([a-z0-9]+)\\.yml").matcher(file.getFileName().toString());
                if(match.matches())groups.computeIfAbsent(match.group(1),k->new ArrayList<>()).add(file);
            }
        }
        Path backup=root.resolve("studio/backups/preset-cleanup");
        List<String> kept=new ArrayList<>(),removed=new ArrayList<>(),removedLayouts=new ArrayList<>();
        for(var entry:groups.entrySet()){
            List<Path> presets=entry.getValue();
            presets.sort(Comparator.comparing((Path f)->f.getFileName().toString()).reversed());
            String keep=presets.stream().map(p->p.getFileName().toString().replaceFirst("\\.yml$",""))
                    .filter(id->id.equals(preferredKeep)).findFirst()
                    .orElse(presets.get(0).getFileName().toString().replaceFirst("\\.yml$",""));
            kept.add(keep);
            for(Path file:presets){
                String id=file.getFileName().toString().replaceFirst("\\.yml$","");
                if(id.equals(keep))continue;
                Files.createDirectories(backup.resolve("huds"));
                Files.createDirectories(backup.resolve("layouts"));
                atomicWrite(backup.resolve("huds").resolve(file.getFileName()),Files.readAllBytes(file));
                Files.delete(file);removed.add(id);
                if(Files.isDirectory(layoutDir))try(var layouts=Files.list(layoutDir)){
                    for(Path layout:layouts.filter(p->Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)&&!Files.isSymbolicLink(p))
                            .filter(p->p.getFileName().toString().matches("[a-z0-9_-]{1,64}\\.yml"))
                            .filter(p->p.getFileName().toString().startsWith(id+"_")).toList()){
                        atomicWrite(backup.resolve("layouts").resolve(layout.getFileName()),Files.readAllBytes(layout));
                        Files.delete(layout);removedLayouts.add(layout.getFileName().toString().replaceFirst("\\.yml$",""));
                    }
                }
            }
        }
        return Map.of("kept",kept,"removed",removed,"removedLayouts",removedLayouts,
                "backup","studio/backups/preset-cleanup");
    }
    private List<String> listYaml(String folder)throws IOException{
        Path dir=root.resolve(folder);
        if(!Files.isDirectory(dir))return List.of();
        try(var files=Files.list(dir)){
            return files.filter(f->Files.isRegularFile(f)&&!Files.isSymbolicLink(f)
                    &&f.getFileName().toString().matches("[a-z0-9_-]{1,64}\\.yml"))
                    .map(f->f.getFileName().toString().replaceFirst("\\.yml$","")).sorted().toList();
        }
    }
    private Map<String,Object> readYaml(Path file)throws IOException{
        if(!Files.isRegularFile(file)||Files.isSymbolicLink(file)||Files.size(file)>MAX_YAML)
            throw new IllegalArgumentException("HUD config missing or invalid");
        return Map.of("yaml",Files.readString(file,StandardCharsets.UTF_8));
    }
    private void saveHudYaml(Path file,String id,byte[] body,boolean hud)throws Exception{
        Path dir=file.getParent();
        if(Files.isSymbolicLink(dir)||Files.isSymbolicLink(file))throw new IllegalArgumentException("Symlinks not allowed");
        YamlConfiguration yaml=new YamlConfiguration();
        yaml.loadFromString(new String(body,StandardCharsets.UTF_8));
        if(yaml.getKeys(false).isEmpty()||yaml.getKeys(false).size()>100)
            throw new IllegalArgumentException("Empty or oversized YAML document");
        Path temp=Files.createTempFile(dir,".studio-validate-",".yml");
        try{
            Files.write(temp,body);
            // Parse again from disk to reject malformed YAML before touching the live file.
            YamlConfiguration check=new YamlConfiguration();check.load(temp.toFile());
            if(Files.exists(file)){
                Path backup=root.resolve("studio/backups").resolve((hud?"hud-":"layout-")+id+".yml");
                atomicWrite(backup,Files.readAllBytes(file));
            }
            atomicWrite(file,body);
        }finally{Files.deleteIfExists(temp);}
    }
    private Map<String,Object> readMenu(Path file)throws Exception{
        if(!Files.isRegularFile(file)||Files.isSymbolicLink(file)||Files.size(file)>MAX_YAML)throw new IllegalArgumentException("Menu missing or invalid");
        Screen screen=ScreenLoader.load(file.toFile());YamlConfiguration config=new YamlConfiguration();config.load(file.toFile());
        List<Map<String,Object>> items=new ArrayList<>();
        var controls=CanvasControls.readAll(config);
        for(var el:screen.elements()){
            if(controls.keySet().stream().anyMatch(id->el.id().startsWith(id+"/")))continue;
            Map<String,Object> item=new LinkedHashMap<>();
            item.put("id",el.id());item.put("type",el.kind().name());item.put("x",el.x());item.put("y",el.y());item.put("width",el.width());item.put("height",el.height());item.put("layer",el.layer());item.put("text",el.text());item.put("image",el.image());item.put("color",String.format("#%06x",el.color()));item.put("hover-color",String.format("#%06x",el.hoverColor()));item.put("align",el.align().name());item.put("progress",el.progress());
            String k="elements."+el.id()+".";item.put("hover-effect",config.getString(k+"hover-effect",el.action()==null?"NONE":"TEXT"));item.put("hover-strength",config.getInt(k+"hover-strength",2));item.put("hover-duration",config.getInt(k+"hover-duration",120));
            item.put("action",Objects.toString(el.action(),""));item.put("actionType",el.action()==null?"NONE":config.getString("actions."+el.action()+".type","API_EVENT"));item.put("actionValue",el.action()==null?"":config.getString("actions."+el.action()+".value",el.action()));items.add(item);
        }
        for(var c:controls.values()){
            Map<String,Object> item=new LinkedHashMap<>();
            item.put("id",c.id());item.put("type",c.kind());item.put("x",c.x());item.put("y",c.y());item.put("width",c.width());item.put("height",c.height());item.put("layer",c.layer());item.put("color",String.format("#%06x",c.color()));item.put("background",String.format("#%06x",c.background()));item.put("text",c.text());item.put("image",c.image());item.put("options",String.join("\n",c.options()));item.put("min",c.min());item.put("max",c.max());item.put("step",c.step());item.put("initial",c.initial());item.put("action",c.action());item.put("actionType",config.getString("actions."+c.action()+".type","API_EVENT"));item.put("actionValue",config.getString("actions."+c.action()+".value",c.action()));items.add(item);
        }
        return Map.of("id",screen.id(),"width",screen.width(),"height",screen.height(),"items",items,"flattened",config.contains("layout"));
    }
    private static void json(HttpExchange x,Object obj)throws IOException{reply(x,200,"application/json; charset=utf-8",JSON.toJson(obj));}
    private static void reply(HttpExchange x,int code,String type,String message)throws IOException{reply(x,code,type,message.getBytes(StandardCharsets.UTF_8));}
    private static void reply(HttpExchange x,int code,String type,byte[] bytes)throws IOException{x.getResponseHeaders().set("Content-Type",type);x.sendResponseHeaders(code,bytes.length);try(var out=x.getResponseBody()){out.write(bytes);}}
}
