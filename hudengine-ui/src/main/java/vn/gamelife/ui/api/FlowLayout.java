package vn.gamelife.ui.api;
import java.util.*;
/** Deterministic nested layout compiler; output remains compatible with the canvas backend. */
public final class FlowLayout {
    private FlowLayout(){}
    public static List<Screen.Element> compile(Map<?,?> root,int width,int height){
        List<Screen.Element> result=new ArrayList<>();
        place(root,0,0,width,height,result,0);return result;
    }
    private static int number(Map<?,?> m,String k,int fallback){Object v=m.get(k);return v==null?fallback:Integer.parseInt(v.toString());}
    private static String str(Map<?,?> m,String k,String fallback){Object v=m.get(k);return v==null?fallback:v.toString();}
    private static int color(Map<?,?> m,String k,String fallback){return Integer.parseInt(str(m,k,fallback).replace("#",""),16)&0xffffff;}
    private static void place(Map<?,?> m,int x,int y,int w,int h,List<Screen.Element> out,int depth){
        if(depth>16||out.size()>2048||w<1||h<1)throw new IllegalArgumentException("Invalid layout size/depth");
        String kind=str(m,"type","COLUMN").toUpperCase(Locale.ROOT);
        if(Set.of("ROW","COLUMN","GRID","CONTAINER").contains(kind)){
            int pad=number(m,"pad",0),gap=number(m,"gap",0);
            if(pad<0||gap<0||pad*2>=w||pad*2>=h)throw new IllegalArgumentException("Invalid padding");
            if(m.containsKey("color"))out.add(new Screen.Element(str(m,"id","panel"+out.size()),Screen.Kind.PANEL,x,y,w,h,number(m,"layer",0),"","",color(m,"color","241e19"),0,Screen.Align.LEFT,null,0));
            if(!(m.get("children") instanceof List<?> children)||children.isEmpty())return;
            int n=children.size(),iw=w-2*pad,ih=h-2*pad;
            int cols=kind.equals("GRID")?number(m,"columns",3):kind.equals("ROW")?n:1;
            if(cols<1||cols>n)throw new IllegalArgumentException("Invalid columns");
            int rows=(n+cols-1)/cols;
            int cw=(iw-gap*(cols-1))/cols,ch=(ih-gap*(rows-1))/rows;
            if(cw<1||ch<1)throw new IllegalArgumentException("Layout children do not fit");
            for(int i=0;i<n;i++){
                if(!(children.get(i) instanceof Map<?,?> child))throw new IllegalArgumentException("Invalid child");
                place(child,x+pad+i%cols*(cw+gap),y+pad+i/cols*(ch+gap),cw,ch,out,depth+1);
            }return;
        }
        out.add(new Screen.Element(str(m,"id","element"+out.size()),Screen.Kind.valueOf(kind),x,y,w,h,number(m,"layer",depth),str(m,"text",""),str(m,"image",""),color(m,"color","ffffff"),color(m,"hover-color","ffd700"),Screen.Align.valueOf(str(m,"align","LEFT").toUpperCase(Locale.ROOT)),m.containsKey("action")?str(m,"action",""):null,Double.parseDouble(str(m,"progress","0"))));
    }
}
