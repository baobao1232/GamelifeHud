package vn.gamelife.ui.api;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
/** Value change in a custom canvas control. Fired synchronously on Paper's main thread. */
public final class ControlChangeEvent extends Event {
    private static final HandlerList HANDLERS=new HandlerList();
    private final Player player;private final String menu,control,action,value;
    public ControlChangeEvent(Player player,String menu,String control,String action,String value){this.player=player;this.menu=menu;this.control=control;this.action=action;this.value=value;}
    public Player getPlayer(){return player;}public String getMenu(){return menu;}public String getControl(){return control;}public String getAction(){return action;}public String getValue(){return value;}
    public HandlerList getHandlers(){return HANDLERS;}public static HandlerList getHandlerList(){return HANDLERS;}
}
