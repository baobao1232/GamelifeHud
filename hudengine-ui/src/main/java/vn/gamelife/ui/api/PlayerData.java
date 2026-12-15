package vn.gamelife.ui.api;
import org.bukkit.entity.Player;
import org.bukkit.Bukkit;
import java.util.*;
import java.util.function.Function;
/** Registered values are evaluated on the main thread when a dynamic menu opens. */
public final class PlayerData {
    private final Map<String,Function<Player,String>> providers=new HashMap<>();
    public PlayerData(){
        register("player",Player::getName);register("level",p->Integer.toString(p.getLevel()));
        register("health",p->String.format(Locale.ROOT,"%.1f",p.getHealth()));
        register("world",p->p.getWorld().getName());register("online",p->Integer.toString(p.getServer().getOnlinePlayers().size()));
    }
    public void register(String key,Function<Player,String> provider){if(!key.matches("[a-z0-9_]{1,64}"))throw new IllegalArgumentException("Invalid placeholder");providers.put(key,Objects.requireNonNull(provider));}
    public String resolve(Player p,String input){
        var matcher=java.util.regex.Pattern.compile("\\{([a-z0-9_]{1,64})}").matcher(input);
        StringBuilder out=new StringBuilder();
        while(matcher.find()){var provider=providers.get(matcher.group(1));String value=provider==null?matcher.group():Objects.toString(provider.apply(p),"");matcher.appendReplacement(out,java.util.regex.Matcher.quoteReplacement(value));}
        return resolvePlaceholders(p, matcher.appendTail(out).toString());
    }
    /** Only menu display text is expanded; never execute placeholder output as commands. */
    private String resolvePlaceholders(Player p,String input){
        if(input.indexOf('%')<0)return input;
        var plugin=Bukkit.getPluginManager().getPlugin("PlaceholderAPI");
        if(plugin==null||!plugin.isEnabled())return input;
        try{
            var api=Class.forName("me.clip.placeholderapi.PlaceholderAPI",true,plugin.getClass().getClassLoader());
            var method=api.getMethod("setPlaceholders",org.bukkit.OfflinePlayer.class,String.class);
            return Objects.toString(method.invoke(null,p,input),input);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError ex){return input;}
    }
}
