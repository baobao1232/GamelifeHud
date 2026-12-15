package vn.gamelife.ui.engine;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.zip.*;
import javax.imageio.ImageIO;

/** Standalone asset pack; deliberately does not replace vanilla widget sprites or shaders. */
public final class DialogPack {
    private DialogPack(){}
    private static void entry(ZipOutputStream z,String name,byte[] data)throws IOException{
        z.putNextEntry(new ZipEntry(name));z.write(data);z.closeEntry();
    }
    private static void ensure(Path p,int w,int h,boolean portrait)throws IOException{
        if(Files.exists(p))return;
        BufferedImage image=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=image.createGraphics();
        try{
            g.setColor(new Color(30,26,23,235));g.fillRect(0,0,w,h);
            g.setColor(new Color(156,120,66));g.drawRect(0,0,w-1,h-1);
            if(portrait){g.setColor(new Color(67,56,45));g.fillRect(2,2,w-4,h-4);}
        }finally{g.dispose();}
        ImageIO.write(image,"png",p.toFile());
    }
    public static void writeAssets(Path folder,ZipOutputStream z)throws IOException{
        Files.createDirectories(folder);
        Path bg=folder.resolve("background.png"),portrait=folder.resolve("portrait.png");
        ensure(bg,320,200,false);ensure(portrait,68,68,true);
        for(Path p:new Path[]{bg,portrait}){
            BufferedImage image=ImageIO.read(p.toFile());
            if(image==null||image.getWidth()>2048||image.getHeight()>2048)throw new IOException("Invalid PNG "+p);
        }
    }
}
