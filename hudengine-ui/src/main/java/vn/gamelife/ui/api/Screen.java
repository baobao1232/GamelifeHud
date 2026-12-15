package vn.gamelife.ui.api;
import java.util.*;
/** Immutable declarative screen, independent of Paper. Coordinates are logical pixels. */
public record Screen(String id,int width,int height,List<Element> elements) {
    public enum Kind { PANEL, IMAGE, TEXT, BUTTON, TEXT_BUTTON, PROGRESS }
    public enum Align { LEFT,CENTER,RIGHT }
    public record Element(String id,Kind kind,int x,int y,int width,int height,int layer,
                          String text,String image,int color,int hoverColor,Align align,String action,double progress) {
        public Element {
            Objects.requireNonNull(id);Objects.requireNonNull(kind);Objects.requireNonNull(align);
            if(!id.matches("[a-z0-9_/-]{1,64}")||x<0||y<0||width<1||height<1)throw new IllegalArgumentException("Invalid element "+id);
            text=Objects.requireNonNullElse(text,"");image=Objects.requireNonNullElse(image,"");
            if(action!=null&&!action.matches("[a-z0-9_/-]{1,64}"))throw new IllegalArgumentException("Invalid action");
            if(!Double.isFinite(progress)||progress<0||progress>1)throw new IllegalArgumentException("Invalid progress");
        }
        public Element withText(String value){return new Element(id,kind,x,y,width,height,layer,value,image,color,hoverColor,align,action,progress);}
    }
    public Screen {
        if(id==null||!id.matches("[a-z0-9_/-]{1,64}")||width<1||width>2048||height<1||height>2048)throw new IllegalArgumentException("Invalid screen");
        Set<String> ids=new HashSet<>();
        for(Element el:elements)if(!ids.add(el.id())||(long)el.x()+el.width()>width||(long)el.y()+el.height()>height)throw new IllegalArgumentException("Invalid bounds: "+el.id());
        elements=elements.stream().sorted(Comparator.comparingInt(Element::layer)).toList();
    }
    public Screen withText(String element,String value){
        if(elements.stream().noneMatch(e->e.id().equals(element)))throw new IllegalArgumentException("Unknown element: "+element);
        return new Screen(id,width,height,elements.stream().map(e->e.id().equals(element)?e.withText(value):e).toList());
    }
    public Optional<Element> hit(int x,int y){
        for(int i=elements.size()-1;i>=0;i--){Element e=elements.get(i);if(e.action()!=null&&x>=e.x()&&y>=e.y()&&x<e.x()+e.width()&&y<e.y()+e.height())return Optional.of(e);}
        return Optional.empty();
    }
}
