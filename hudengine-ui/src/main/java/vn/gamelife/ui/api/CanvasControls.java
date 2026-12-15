package vn.gamelife.ui.api;

import org.bukkit.configuration.ConfigurationSection;
import java.util.*;

/** Custom controls expand to fixed canvas cells; only text changes at runtime. */
public final class CanvasControls {
    public static final Set<String> KINDS=Set.of("DROPDOWN","SWITCH","CHECKBOX","SLIDER","NUMBER_INPUT","RADIO_GROUP","TAB_VIEW","ITEM_SLOT","IMAGE_BUTTON","PAGINATION","TEXT_INPUT","SEARCH_BOX");
    public static final Set<String> STATEFUL=Set.of("DROPDOWN","SWITCH","CHECKBOX","SLIDER","NUMBER_INPUT","RADIO_GROUP","TAB_VIEW","PAGINATION","TEXT_INPUT","SEARCH_BOX");
    private CanvasControls(){}
    public record Control(String id,String kind,int x,int y,int width,int height,int layer,int color,int background,List<String> options,int min,int max,int step,String initial,String action,String image,String text){
        public Control{
            if(!id.matches("[a-z0-9_-]{1,48}")||!KINDS.contains(kind)||x<0||y<0||width<9||height<9||x%9!=0||y%9!=0||width%9!=0||height%9!=0)throw new IllegalArgumentException("Control requires 9px grid: "+id);
            if((kind.equals("DROPDOWN")||kind.equals("RADIO_GROUP")||kind.equals("TAB_VIEW"))&&(options.size()<2||options.size()>8||options.stream().anyMatch(s->s.isBlank()||s.length()>64)))throw new IllegalArgumentException("Control needs 2-8 options: "+id);
            if(min>max||min< -1000000||max>1000000||step<1||step>1000000)throw new IllegalArgumentException("Invalid control range: "+id);
            if(initial.length()>64||text.length()>128)throw new IllegalArgumentException("Control text too long");
            if(action==null||!action.matches("[a-z0-9_-]{1,48}"))throw new IllegalArgumentException("Invalid control action: "+id);
            if(STATEFUL.contains(kind)&&width<45)throw new IllegalArgumentException("Control requires width >=45px: "+id);
            if(kind.equals("DROPDOWN")&&height<9*(options.size()+1))throw new IllegalArgumentException("Dropdown needs one row per option plus header: "+id);
            if((kind.equals("RADIO_GROUP")||kind.equals("TAB_VIEW"))&&width<18*options.size())throw new IllegalArgumentException("Control needs 18px per choice: "+id);
            options=List.copyOf(options);
        }
        public String key(){return "control_"+id;}
        public String hit(String op){return "ctl/"+id+"/"+op;}
        public String defaultValue(){
            return switch(kind){
                case "SWITCH","CHECKBOX" -> Boolean.toString(Boolean.parseBoolean(initial));
                case "DROPDOWN","RADIO_GROUP","TAB_VIEW" -> options.contains(initial)?initial:options.getFirst();
                case "SLIDER","NUMBER_INPUT","PAGINATION" -> Integer.toString(clamp(parse(initial,min)));
                default -> initial;
            };
        }
        private int clamp(long n){return (int)Math.max(min,Math.min(max,n));}
        public String next(String value,String op){
            if(kind.equals("SWITCH")||kind.equals("CHECKBOX"))return op.equals("toggle")?Boolean.toString(!Boolean.parseBoolean(value)):value;
            if(kind.equals("DROPDOWN")||kind.equals("RADIO_GROUP")||kind.equals("TAB_VIEW")){
                int i=parse(op,-1);return i>=0&&i<options.size()?options.get(i):value;
            }
            if(kind.equals("SLIDER")||kind.equals("NUMBER_INPUT")||kind.equals("PAGINATION")){
                int old=parse(value,min);return switch(op){case "minus"->Integer.toString(clamp((long)old-step));case "plus"->Integer.toString(clamp((long)old+step));default->value;};
            }
            return value;
        }
        public String label(String value,String part,boolean expanded){
            return switch(kind){
                case "SWITCH" -> Boolean.parseBoolean(value)?"ON":"OFF";
                case "CHECKBOX" -> Boolean.parseBoolean(value)?"[x] "+text:"[ ] "+text;
                case "DROPDOWN" -> part.equals("value")?value+(expanded?" ^":" v"):expanded?options.get(Integer.parseInt(part)):"";
                case "RADIO_GROUP","TAB_VIEW" -> {String opt=options.get(Integer.parseInt(part));yield (opt.equals(value)?">":" ")+opt;}
                case "SLIDER" -> {int cells=Math.max(1,(width-18)/9);int fill=(int)Math.round((parse(value,min)-min)/(double)Math.max(1,max-min)*Math.max(0,cells-1));yield value+" "+"=".repeat(Math.min(fill,Math.max(0,cells-value.length()-1)));}
                case "NUMBER_INPUT","PAGINATION" -> value;
                case "TEXT_INPUT","SEARCH_BOX" -> value.isEmpty()?text:value;
                default -> text;
            };
        }
        public List<Screen.Element> expand(){
            List<Screen.Element> out=new ArrayList<>();
            if(kind.equals("IMAGE_BUTTON")||kind.equals("ITEM_SLOT")){
                out.add(el("bg",Screen.Kind.PANEL,x,y,width,height,layer,background,"",null));
                if(!image.isBlank())out.add(new Screen.Element(id+"/icon",Screen.Kind.IMAGE,x,y,width,height,layer+1,"",image,color,color,Screen.Align.CENTER,action,0));
                else out.add(el("label",Screen.Kind.TEXT,x,y,width,height,layer+1,color,text,action));
                return out;
            }
            out.add(el("bg",Screen.Kind.PANEL,x,y,width,height,layer,background,"",null));
            switch(kind){
                case "DROPDOWN" -> {
                    out.add(dynamic("value",x,y,width,9,hit("expand")));
                    for(int i=0;i<options.size();i++)out.add(dynamic(""+i,x,y+9*(i+1),width,9,hit(""+i)));
                }
                case "RADIO_GROUP","TAB_VIEW" -> {
                    int cells=width/9;
                    for(int i=0;i<options.size();i++){int l=9*(cells*i/options.size()),rr=9*(cells*(i+1)/options.size());out.add(dynamic(""+i,x+l,y,rr-l,height,hit(""+i)));}
                }
                case "SLIDER","NUMBER_INPUT","PAGINATION" -> {
                    out.add(el("minus",Screen.Kind.TEXT,x,y,9,height,layer+1,color,"-",hit("minus")));
                    out.add(dynamic("value",x+9,y,width-18,height,null));
                    out.add(el("plus",Screen.Kind.TEXT,x+width-9,y,9,height,layer+1,color,"+",hit("plus")));
                }
                case "TEXT_INPUT","SEARCH_BOX" -> out.add(dynamic("value",x,y,width,height,hit("input")));
                default -> out.add(dynamic("value",x,y,width,height,hit("toggle")));
            }
            return out;
        }
        private Screen.Element dynamic(String part,int px,int py,int w,int h,String click){return el(part,Screen.Kind.TEXT,px,py,w,h,layer+1,color,"{"+key()+"_"+part+"}",click);}
        private Screen.Element el(String suffix,Screen.Kind kind,int px,int py,int w,int h,int z,int rgb,String label,String click){return new Screen.Element(id+"/"+suffix,kind,px,py,w,h,z,label,"",rgb,rgb,Screen.Align.CENTER,click,0);}
    }
    private static int parse(String s,int fallback){try{return Integer.parseInt(s);}catch(Exception ex){return fallback;}}
    private static int color(String v){return Integer.parseInt(v.replace("#",""),16)&0xffffff;}
    public static Control read(String id,ConfigurationSection v){
        String type=v.getString("type","").toUpperCase(Locale.ROOT);
        return new Control(id,type,v.getInt("x"),v.getInt("y"),v.getInt("width",90),v.getInt("height",18),v.getInt("layer"),color(v.getString("color","#ffffff")),color(v.getString("background","#253244")),v.getStringList("options"),v.getInt("min",0),v.getInt("max",100),v.getInt("step",1),v.getString("initial",""),v.getString("action",id),v.getString("image",""),v.getString("text",""));
    }
    public static Map<String,Control> readAll(ConfigurationSection c){
        Map<String,Control> out=new LinkedHashMap<>();var elements=c.getConfigurationSection("elements");
        if(elements!=null)for(String id:elements.getKeys(false)){var v=elements.getConfigurationSection(id);if(v!=null&&KINDS.contains(v.getString("type","").toUpperCase(Locale.ROOT)))out.put(id,read(id,v));}
        return Map.copyOf(out);
    }
}
