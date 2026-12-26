package vn.gamelife.ui.engine;
import vn.gamelife.ui.api.Screen;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.imageio.ImageIO;
import java.io.IOException;
/** Offline reference renderer. Does not modify the Minecraft client. */
public final class ScreenPreview {
    private ScreenPreview(){}
    public static void render(Screen screen,Path assets,Path output,String hovered)throws IOException{
        BufferedImage img=new BufferedImage(screen.width(),screen.height(),BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=img.createGraphics();
        try{
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,12));
            Path root=assets.toAbsolutePath().normalize();
            for(Screen.Element e:screen.elements()){
                Graphics2D cell=(Graphics2D)g.create(e.x(),e.y(),e.width(),e.height());
                try{
                    boolean hover=e.id().equals(hovered);
                    cell.setColor(new Color(e.color()));
                    switch(e.kind()){
                        case PANEL -> cell.fillRect(0,0,e.width(),e.height());
                        case IMAGE -> {
                            if(e.id().matches("icon-[0-9]{1,2}"))break;
                            Path path=root.resolve(e.image()).normalize();
                            if(!path.startsWith(root)||!Files.isRegularFile(path)||!path.toRealPath().startsWith(root.toRealPath()))throw new IOException("Invalid asset: "+e.image());
                            BufferedImage icon=ImageIO.read(path.toFile());if(icon==null)throw new IOException("Invalid image "+path);
                            cell.drawImage(icon,0,0,e.width(),e.height(),null);
                        }
                        case PROGRESS -> {cell.setColor(new Color(40,40,40));cell.fillRect(0,0,e.width(),e.height());cell.setColor(new Color(e.color()));cell.fillRect(0,0,(int)(e.width()*e.progress()),e.height());}
                        default -> {
                            if(e.kind()==Screen.Kind.BUTTON||hover&&e.kind()==Screen.Kind.TEXT_BUTTON){cell.setColor(new Color(hover?e.hoverColor():0x38332b));cell.fillRect(0,0,e.width(),e.height());}
                            cell.setColor(new Color(e.color()));FontMetrics fm=cell.getFontMetrics();int y=fm.getAscent();
                            for(String paragraph:e.text().split("\\R",-1)){
                                String line="";
                                for(String word:paragraph.split(" ")){
                                    String next=line.isEmpty()?word:line+" "+word;
                                    if(!line.isEmpty()&&fm.stringWidth(next)>e.width()){draw(cell,e,line,y);y+=fm.getHeight();line=word;}else line=next;
                                }
                                draw(cell,e,line,y);y+=fm.getHeight();if(y>e.height()+fm.getAscent())break;
                            }
                        }
                    }
                }finally{cell.dispose();}
            }
        }finally{g.dispose();}
        Files.createDirectories(output.toAbsolutePath().getParent());ImageIO.write(img,"png",output.toFile());
    }
    private static void draw(Graphics2D g,Screen.Element e,String line,int y){
        int w=g.getFontMetrics().stringWidth(line);int x=switch(e.align()){case LEFT->0;case CENTER->(e.width()-w)/2;case RIGHT->e.width()-w;};g.drawString(line,x,y);
    }
}
