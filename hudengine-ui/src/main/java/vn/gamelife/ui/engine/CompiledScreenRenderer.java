package vn.gamelife.ui.engine;

import vn.gamelife.ui.api.Screen;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.set.RegistrySet;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import org.bukkit.entity.Player;
import java.util.*;

/** A single multiline body, each row having the same exact logical advance. */
public final class CompiledScreenRenderer {
    private CompiledScreenRenderer(){}
    public static void show(Player p,CompiledScreenPack.Compiled compiled,String token){
        show(p,compiled,token,java.util.function.UnaryOperator.identity());
    }
    public static void show(Player p,CompiledScreenPack.Compiled compiled,String token,java.util.function.UnaryOperator<String> resolve){
        show(p,compiled,token,resolve,id->null,id->null);
    }
    public static void show(Player p,CompiledScreenPack.Compiled compiled,String token,java.util.function.UnaryOperator<String> resolve,java.util.function.Function<String,String> elementTextResolver,java.util.function.Function<String,String> iconResolver){
        Screen screen=compiled.screen();
        Map<Integer,Component> overlays=new HashMap<>();
        Key font=Key.key("gamelifeui",compiled.font());
        for(Screen.Element el:screen.elements()){
            if(el.kind()==Screen.Kind.IMAGE&&el.id().matches("icon-[0-9]{1,2}")){
                String material=iconResolver.apply(el.id());
                Character glyph=material==null?null:compiled.itemGlyphs().get(material.toUpperCase(Locale.ROOT));
                if(glyph!=null){int cellX=el.x()/CompiledScreenPack.CELL,cellY=el.y()/CompiledScreenPack.CELL;
                    if(cellX>=0&&cellX<compiled.columns()&&cellY>=0&&cellY<compiled.rows())
                        overlays.put(cellY*compiled.columns()+cellX,Component.text(new String(new char[]{glyph, (char)CompiledScreenPack.BACK})).font(Key.key("gamelifeui","items/"+material.toLowerCase(Locale.ROOT))).decoration(TextDecoration.BOLD,false));}
                continue;
            }
            if(el.kind()!=Screen.Kind.TEXT)continue;
            boolean slotText=el.id().matches("(?:itemname|price)-[0-9]{1,2}");
            if(!slotText&&!el.text().contains("{"))continue;
            int left=(el.x()+8)/9,top=(el.y()+8)/9,right=(el.x()+el.width())/9,bottom=(el.y()+el.height())/9;
            int capacity=right-left;if(capacity<1)continue;
            String raw=slotText?Objects.toString(elementTextResolver.apply(el.id()),""):resolve.apply(el.text());
            String value=java.text.Normalizer.normalize(raw,java.text.Normalizer.Form.NFC);
            int row=top;
            for(String line:value.split("\\R",-1)){
                int[] points=line.codePoints().toArray();
                for(int start=0;start<Math.max(1,points.length)&&row<bottom;start+=capacity,row++){
                    int len=Math.min(capacity,points.length-start);int shift=switch(el.align()){case LEFT->0;case CENTER->(capacity-len)/2;case RIGHT->capacity-len;};
                    for(int i=0;i<len;i++)overlays.put(row*compiled.columns()+left+shift+i,RuntimeGlyphs.overlay(points[start+i],el.color()));
                }
            }
        }
        // Batch consecutive cells with identical click styles. Previously every cell
        // produced two distinct components and repeated the same token in the packet.
        var body=Component.text();
        Map<String,ClickEvent> clicks=new HashMap<>();
        StringBuilder run=new StringBuilder();
        String active=null;
        for(int y=0;y<compiled.rows();y++){
            if(y>0)body.append(Component.newline());
            active=null;
            for(int x=0;x<compiled.columns();x++){
                int index=y*compiled.columns()+x;
                String action=screen.hit(x*CompiledScreenPack.CELL+4,y*CompiledScreenPack.CELL+4)
                    .map(Screen.Element::action).orElse(null);
                if(!Objects.equals(action,active)){
                    flush(body,run,font,active,clicks,token);active=action;
                }
                run.append((char)(CompiledScreenPack.FIRST+index)).append((char)CompiledScreenPack.BACK);
                Component overlay=overlays.get(index);
                if(overlay!=null){
                    flush(body,run,font,active,clicks,token);
                    if(active!=null)overlay=overlay.clickEvent(clicks.get(active));
                    body.append(overlay);
                }
            }
            flush(body,run,font,active,clicks,token);
        }
        int width=compiled.columns()*CompiledScreenPack.CELL+8;
        final Component renderedBody=body.build();
        p.showDialog(Dialog.create(d->d.empty()
            .base(DialogBase.builder(Component.empty()).body(List.of(DialogBody.plainMessage(renderedBody,width)))
                .canCloseWithEscape(true).pause(false).afterAction(DialogBase.DialogAfterAction.NONE).build())
            .type(DialogType.dialogList(RegistrySet.valueSet(RegistryKey.DIALOG,List.<Dialog>of()),null,1,100))));
    }
    private static void flush(net.kyori.adventure.text.TextComponent.Builder body,StringBuilder run,Key font,String action,Map<String,ClickEvent> clicks,String token){
        if(run.length()==0)return;
        Component part=Component.text(run.toString(),NamedTextColor.WHITE).font(font).decoration(TextDecoration.BOLD,false);
        if(action!=null)part=part.clickEvent(clicks.computeIfAbsent(action,id->ClickEvent.custom(Key.key("gamelifeui","dialog/"+token+"/"+id),BinaryTagHolder.binaryTagHolder("{}"))));
        body.append(part);run.setLength(0);
    }
}
