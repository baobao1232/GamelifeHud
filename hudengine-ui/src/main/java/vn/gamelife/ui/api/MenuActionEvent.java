package vn.gamelife.ui.api;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
public final class MenuActionEvent extends Event {
    private static final HandlerList HANDLERS=new HandlerList();
    private final Player player; private final String menu,action,value;
    public MenuActionEvent(Player player,String menu,String action,String value){this.player=player;this.menu=menu;this.action=action;this.value=value;}
    public Player getPlayer(){return player;} public String getMenu(){return menu;} public String getAction(){return action;} public String getValue(){return value;}
    @Override public HandlerList getHandlers(){return HANDLERS;}
    public static HandlerList getHandlerList(){return HANDLERS;}
}
