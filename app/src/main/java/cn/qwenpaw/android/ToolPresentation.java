package cn.qwenpaw.android;

import java.util.Locale;
import java.util.Map;

/**
 * Tool name to (group, icon) mapping, ported from the web console's TOOL_PRESENTATION table.
 * Keeping it data-driven means new builtin tools only need a line here, not a branch in the renderer.
 */
final class ToolPresentation {
    enum Group { FILES, WEB, MEDIA, AGENTS, RUNTIME, MIGRATION, OTHER }

    private static final Map<String,Group> GROUPS=Map.ofEntries(
        Map.entry("execute_shell_command",Group.RUNTIME),
        Map.entry("read_file",Group.FILES),
        Map.entry("write_file",Group.FILES),
        Map.entry("edit_file",Group.FILES),
        Map.entry("append_file",Group.FILES),
        Map.entry("grep_search",Group.FILES),
        Map.entry("glob_search",Group.FILES),
        Map.entry("run_code",Group.RUNTIME),
        Map.entry("desktop_screenshot",Group.MEDIA),
        Map.entry("view_image",Group.MEDIA),
        Map.entry("view_video",Group.MEDIA),
        Map.entry("view_audio",Group.MEDIA),
        Map.entry("web_search",Group.WEB),
        Map.entry("web_fetch",Group.WEB),
        Map.entry("browser",Group.WEB),
        Map.entry("list_agents",Group.AGENTS),
        Map.entry("chat_with_agent",Group.AGENTS),
        Map.entry("submit_to_agent",Group.AGENTS),
        Map.entry("check_agent_task",Group.AGENTS),
        Map.entry("spawn_subagent",Group.AGENTS),
        Map.entry("delegate_external_agent",Group.AGENTS),
        Map.entry("send_file_to_user",Group.FILES),
        Map.entry("get_current_time",Group.RUNTIME),
        Map.entry("set_user_timezone",Group.RUNTIME),
        Map.entry("get_token_usage",Group.RUNTIME),
        Map.entry("materialize_skill",Group.RUNTIME),
        Map.entry("run_tool_batch",Group.RUNTIME)
    );

    private ToolPresentation() {}

    static Group group(String name){
        Group known=GROUPS.get(name==null?"":name);
        if(known!=null)return known;
        return legacyGroup(name);
    }

    /** Older/plugin tools have no table entry, so fall back to a name-based guess. */
    private static Group legacyGroup(String name){
        String n=name==null?"":name.toLowerCase(Locale.ROOT);
        if(n.contains("shell")||n.contains("terminal")||n.contains("bash")||n.contains("exec"))return Group.RUNTIME;
        if(n.contains("search")||n.contains("grep")||n.contains("glob"))return Group.WEB;
        if(n.contains("image")||n.contains("video")||n.contains("audio")||n.contains("screenshot"))return Group.MEDIA;
        if(n.contains("file")||n.contains("read")||n.contains("write")||n.contains("edit"))return Group.FILES;
        if(n.contains("agent"))return Group.AGENTS;
        return Group.OTHER;
    }

    static String icon(String name,Group group){
        return switch(group){
            case FILES -> name!=null&&name.contains("write")||name!=null&&name.contains("edit")||name!=null&&name.contains("append")?"filePlus":"file";
            case WEB -> name!=null&&name.contains("fetch")?"link":"search";
            case MEDIA -> mediaIcon(name);
            case AGENTS -> "agent";
            case RUNTIME -> name!=null&&name.contains("shell")||name!=null&&name.contains("exec")?"command":"settings";
            case MIGRATION -> "move";
            default -> "tool";
        };
    }
    private static String mediaIcon(String name){
        String n=name==null?"":name;
        if(n.contains("video"))return "video";
        if(n.contains("audio"))return "audio";
        if(n.contains("screenshot"))return "desktop";
        return "image";
    }
}
