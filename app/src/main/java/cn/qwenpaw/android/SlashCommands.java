package cn.qwenpaw.android;

import java.util.*;

/**
 * Inline autocomplete for a leading "/" in the composer, mirroring the desktop console.
 *
 * <p>The console shows its command/skill list as soon as "/" is typed and narrows it while the
 * token is still being written. Once the user adds a space the token is complete, so the popup
 * must step aside and let them type arguments.
 */
final class SlashCommands {
    private SlashCommands(){}

    /** Console order: the four built-ins first, then Loop modes and skills. */
    private static final List<String> PRIORITY=List.of("/new","/clear","/compact","/skills");

    /** The partial token after "/", or null when the popup should stay closed. */
    static String query(String text){
        if(text==null||!text.startsWith("/"))return null;
        String rest=text.substring(1);
        for(int i=0;i<rest.length();i++){
            char c=rest.charAt(i);
            if(c==' '||c=='\n'||c=='\t')return null;
        }
        return rest;
    }

    static List<CommandCatalog.Entry> filter(List<CommandCatalog.Entry> all,String query){
        ArrayList<CommandCatalog.Entry> ordered=new ArrayList<>(all);
        ordered.sort(Comparator.comparingInt(e->{
            int index=PRIORITY.indexOf(e.command());
            return index<0?PRIORITY.size():index;
        }));
        String needle=query==null?"":query.trim().toLowerCase(Locale.ROOT);
        if(needle.isEmpty())return ordered;
        ArrayList<CommandCatalog.Entry> head=new ArrayList<>(),tail=new ArrayList<>();
        for(CommandCatalog.Entry entry:ordered){
            String name=entry.command().startsWith("/")?entry.command().substring(1):entry.command();
            String lower=name.toLowerCase(Locale.ROOT);
            if(lower.startsWith(needle)||entry.title().toLowerCase(Locale.ROOT).contains(needle))head.add(entry);
            else if(lower.contains(needle)||entry.description().toLowerCase(Locale.ROOT).contains(needle))tail.add(entry);
        }
        head.addAll(tail);
        return head;
    }
}
