package vn.gamelife.ui.engine;

import vn.gamelife.ui.api.Screen;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;

/**
 * Compiles static screen artwork to a namespaced bitmap font. Native text hit regions
 * remain aligned to the glyph advances. This backend does not replace core shaders.
 */
public final class CompiledScreenPack {
    public static final int CELL=9;
    public static final int FIRST=0xE000;
    public static final int BACK=0xF8FF;
    public record Compiled(Screen screen,int columns,int rows,String font,String signature,Map<String,Character> itemGlyphs){}
    private CompiledScreenPack(){}
    public static Map<String,Compiled> build(Path root)throws Exception{
        Path screens=root.resolve("screens"),assets=root.resolve("dialog-engine");
        Files.createDirectories(screens);Files.createDirectories(assets);
        Map<String,Compiled> result=new LinkedHashMap<>();
        // Reserve E400+ for runtime item icons; screen canvas glyphs occupy E000-E3BF.
        Map<String,Character> itemGlyphs=loadShopItemMaterials(root.resolve("shops"));
        Path temp=Files.createTempFile(assets,"compiled-screen-",".tmp");
        Path work=Files.createTempDirectory("gamelifeui-raster-");
        try{
            try(ZipOutputStream zip=new ZipOutputStream(Files.newOutputStream(temp))){
                write(zip,"pack.mcmeta","{\"pack\":{\"pack_format\":64,\"description\":\"GamelifeUI compiled screens\"}}".getBytes(StandardCharsets.UTF_8));
                DialogPack.writeAssets(assets,zip);
                RuntimeGlyphs.write(zip);
                writeItemFonts(zip,itemGlyphs);
                try(var files=Files.list(screens)){
                    for(Path path:files.filter(p->p.getFileName().toString().endsWith(".yml")).sorted().toList()){
                        Screen screen=vn.gamelife.ui.api.ScreenLoader.load(path.toFile());
                        if(!screen.id().matches("[a-z0-9_-]{1,64}"))throw new IOException("Invalid screen id: "+screen.id());
                        // Keep bitmap advances and dialog width within reasonable vanilla UI bounds.
                        if(screen.width()>360||screen.height()>216)throw new IOException("Compiled screen maximum 360x216: "+screen.id());
                        if(result.containsKey(screen.id()))throw new IOException("Duplicate screen: "+screen.id());
                        Path png=work.resolve(screen.id()+".png");
                        // Dynamic text is omitted from the baked image; its glyphs are drawn at open time.
                        Screen baked=new Screen(screen.id(),screen.width(),screen.height(),screen.elements().stream()
                            // icon-N is a runtime data slot: never bake the Studio sample image.
                            // The renderer inserts the catalog item's icon into this exact position.
                            .filter(el->!(el.kind()==Screen.Kind.IMAGE&&el.id().matches("icon-[0-9]{1,2}")))
                            .map(el->el.kind()==Screen.Kind.TEXT&&el.text().contains("{")?el.withText(""):el).toList());
                        ScreenPreview.render(baked,assets,png,"");
                        BufferedImage image=ImageIO.read(png.toFile());
                        int cols=(screen.width()+CELL-1)/CELL,rows=(screen.height()+CELL-1)/CELL;
                        BufferedImage atlas=new BufferedImage(cols*CELL,rows*CELL,BufferedImage.TYPE_INT_ARGB);
                        var g=atlas.createGraphics();try{g.drawImage(image,0,0,null);}finally{g.dispose();}
                        // A nonzero alpha sentinel fixes glyph advance without a visible seam.
                        for(int y=0;y<rows;y++)for(int x=0;x<cols;x++){
                            int px=x*CELL+CELL-1,py=y*CELL+CELL-1;
                            if((atlas.getRGB(px,py)>>>24)==0)atlas.setRGB(px,py,0x01000000);
                        }
                        ByteArrayOutputStream bytes=new ByteArrayOutputStream();ImageIO.write(atlas,"png",bytes);
                        byte[] data=bytes.toByteArray();
                        String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)).substring(0,16);
                        String name=screen.id()+"_"+hash;
                        String texture="font/compiled/"+name+".png";
                        write(zip,"assets/gamelifeui/textures/"+texture,data);
                        StringBuilder json=new StringBuilder("{\"providers\":[{\"type\":\"bitmap\",\"file\":\"gamelifeui:"+texture+"\",\"height\":9,\"ascent\":7,\"chars\":[");
                        for(int y=0;y<rows;y++){
                            if(y>0)json.append(',');
                            json.append('"');
                            for(int x=0;x<cols;x++)json.append((char)(FIRST+y*cols+x));
                            json.append('"');
                        }
                        json.append("]},{\"type\":\"space\",\"advances\":{\"").append((char)BACK).append("\":-1}}");
                        json.append("]}");
                        write(zip,"assets/gamelifeui/font/compiled/"+name+".json",json.toString().getBytes(StandardCharsets.UTF_8));
                        result.put(screen.id(),new Compiled(screen,cols,rows,"compiled/"+name,hash,itemGlyphs));
                    }
                }
            }
            Path target=assets.resolve("canvas-ui.zip");
            try{Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
            catch(AtomicMoveNotSupportedException ex){Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING);}
            // Only delete known obsolete generated packs after the new pack is complete.
            for(String old:List.<String>of()){
                try{Files.deleteIfExists(assets.resolve(old));}catch(IOException ignored){}
            }
            return Map.copyOf(result);
        }finally{
            Files.deleteIfExists(temp);
            try(var files=Files.list(work)){for(Path file:files.toList())Files.deleteIfExists(file);}
            Files.deleteIfExists(work);
        }
    }
    private static Map<String,Character> loadShopItemMaterials(Path folder)throws IOException{
        if(!Files.isDirectory(folder))return Map.of();
        Set<String> materials=new TreeSet<>();
        try(var files=Files.list(folder)){
            for(Path file:files.filter(p->p.getFileName().toString().endsWith(".yml")).toList()){
                YamlConfiguration config=YamlConfiguration.loadConfiguration(file.toFile());
                ConfigurationSection categories=config.getConfigurationSection("categories");
                if(categories==null)continue;
                for(String category:categories.getKeys(false)){
                    ConfigurationSection items=categories.getConfigurationSection(category+".items");
                    if(items==null)continue;
                    for(String itemId:items.getKeys(false)){
                        ConfigurationSection item=items.getConfigurationSection(itemId);
                        if(item==null)continue;
                        org.bukkit.inventory.ItemStack stack=item.getItemStack("item");
                        Material material=stack==null?Material.matchMaterial(item.getString("material","")):stack.getType();
                        if(material!=null&&material.isItem()&&!material.isAir())materials.add(material.name());
                    }
                }
            }
        }
        Map<String,Character> result=new LinkedHashMap<>();
        // Every item has its own font, so the same private-use glyph can be reused safely.
        for(String material:materials) result.put(material,(char)0xE400);
        return Map.copyOf(result);
    }
    private static void writeItemFonts(ZipOutputStream zip,Map<String,Character> itemGlyphs)throws IOException{
        for(var entry:itemGlyphs.entrySet()){
            String material=entry.getKey().toLowerCase(Locale.ROOT);
            Material type=Material.matchMaterial(entry.getKey());
            // Block items usually use block textures; tools/material items use item textures.
            String texture=(type!=null&&type.isBlock()?"block/":"item/")+material;
            String json="{\"providers\":[{\"type\":\"bitmap\",\"file\":\"minecraft:"+texture+"\",\"height\":9,\"ascent\":7,\"chars\":[\""+entry.getValue()+"\"]},{\"type\":\"space\",\"advances\":{\""+(char)BACK+"\":-1}}]}";
            write(zip,"assets/gamelifeui/font/items/"+material+".json",json.getBytes(StandardCharsets.UTF_8));
        }
    }
    private static void write(ZipOutputStream zip,String path,byte[] data)throws IOException{
        zip.putNextEntry(new ZipEntry(path));zip.write(data);zip.closeEntry();
    }
}
