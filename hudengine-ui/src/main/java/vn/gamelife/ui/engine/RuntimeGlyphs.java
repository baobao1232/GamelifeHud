package vn.gamelife.ui.engine;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;
import javax.imageio.ImageIO;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

/** Fixed nine-pixel cells shared by every dynamic canvas label. */
public final class RuntimeGlyphs {
    private RuntimeGlyphs(){}
    public static final int FIRST=32,LAST=0x1EFF;
    public static final Key FONT=Key.key("gamelifeui","runtime");
    public static void write(ZipOutputStream zip)throws IOException{
        // Use only Latin and Vietnamese characters; other codepoints fall back to '?'.
        StringBuilder chars=new StringBuilder();
        for(int cp=32;cp<=126;cp++)chars.append((char)cp);
        for(int cp=160;cp<=0x24f;cp++)chars.append((char)cp);
        for(int cp=0x1e00;cp<=0x1eff;cp++)chars.append((char)cp);
        int cols=32,rows=(chars.length()+cols-1)/cols;
        BufferedImage image=new BufferedImage(cols*9,rows*9,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=image.createGraphics();
        try{
            g.setFont(new Font(Font.MONOSPACED,Font.PLAIN,9));g.setColor(Color.WHITE);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
            for(int i=0;i<chars.length();i++){
                int x=i%cols*9,y=i/cols*9;
                Graphics2D cell=(Graphics2D)g.create(x,y,9,9);
                try{cell.drawString(String.valueOf(chars.charAt(i)),1,7);}finally{cell.dispose();}
                image.setRGB(x+8,y+8,0x01ffffff);
            }
        }finally{g.dispose();}
        ByteArrayOutputStream data=new ByteArrayOutputStream();ImageIO.write(image,"png",data);
        entry(zip,"assets/gamelifeui/textures/font/runtime.png",data.toByteArray());
        StringBuilder json=new StringBuilder("{\"providers\":[{\"type\":\"bitmap\",\"file\":\"gamelifeui:font/runtime.png\",\"height\":9,\"ascent\":7,\"chars\":[");
        for(int y=0;y<rows;y++){if(y>0)json.append(',');json.append('"');for(int x=0;x<cols;x++){int i=y*cols+x;json.append(String.format("\\u%04x",i<chars.length()?(int)chars.charAt(i):0));}json.append('"');}
        json.append("]},{\"type\":\"space\",\"advances\":{\"\\uf8ff\":-1,\"\\uf8fe\":-9}}]}");
        entry(zip,"assets/gamelifeui/font/runtime.json",json.toString().getBytes(StandardCharsets.UTF_8));
    }
    private static void entry(ZipOutputStream z,String path,byte[] data)throws IOException{z.putNextEntry(new ZipEntry(path));z.write(data);z.closeEntry();}
    public static Component overlay(int cp,int rgb){
        if(!((cp>=32&&cp<=126)||(cp>=160&&cp<=0x24f)||(cp>=0x1e00&&cp<=0x1eff)))cp='?';
        return Component.text("\uf8fe"+(char)cp+"\uf8ff",TextColor.color(rgb)).font(FONT).decoration(TextDecoration.BOLD,false);
    }
}
