package cn.qwenpaw.android;

import org.json.JSONObject;

import java.util.Locale;

/** Maps plugin/tool rows to the compact file/terminal/search cards used by the chat UI. */
final class ToolCardClassifier {
    enum Kind { FILE, TERMINAL, SEARCH, GENERIC }

    private ToolCardClassifier() {}

    static Kind kind(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (n.contains("shell") || n.contains("terminal") || n.contains("bash")
            || n.contains("exec") || n.contains("command")) return Kind.TERMINAL;
        if (n.contains("search") || n.contains("grep") || n.contains("glob")
            || n.contains("find") || n.contains("query")) return Kind.SEARCH;
        if (n.contains("file") || n.contains("read") || n.contains("write")
            || n.contains("patch") || n.contains("edit") || n.contains("diff")
            || n.contains("upload") || n.contains("download") || n.contains("directory"))
            return Kind.FILE;
        return Kind.GENERIC;
    }

    static String field(String json, String... keys) {
        if (json == null || !json.trim().startsWith("{")) return "";
        try {
            JSONObject object = new JSONObject(json);
            for (String key : keys) {
                String value = Json.str(object, key);
                if (!value.isEmpty()) return value;
            }
        } catch (Exception ignored) {}
        return "";
    }

    static String command(Transcript.Row row) {
        return field(row.params, "command", "cmd", "script");
    }

    static String path(Transcript.Row row) {
        return field(row.params, "path", "file_path", "filename", "file", "target");
    }

    static String query(Transcript.Row row) {
        return field(row.params, "query", "q", "pattern", "keyword", "search");
    }

    /**
     * Human-readable label for a tool row, following the console's own wording.
     *
     * <p>The console prefers the call's {@code title} argument (a one-line description the agent
     * writes, e.g. "修正 field 调用并编译"), falls back to the command/path/query argument, and only
     * then to the bare tool name. Mirroring that keeps rows readable instead of repeating
     * "execute_shell_command".
     */
    static String label(Transcript.Row row){
        String name=row.title==null?"":row.title;
        String explicit=field(row.params,"title");
        String file=path(row),command=command(row),query=query(row);
        if(command.isEmpty())command=field(row.params,"command","cmd","script");
        // Media tools name their argument image_path / video_path / audio_path rather than "path".
        if(file.isEmpty())file=field(row.params,"image_path","video_path","audio_path","file_path","path");
        // The console prefixes the shell verb by state: 已执行 when done, 执行 while running.
        // An interrupted call never finished, so it must not claim 已执行 — the suffix says 已中断.
        if(!explicit.isEmpty()){
            if(name.equals("execute_shell_command")){
                if(row.interrupted)return explicit;
                return (row.done?"已执行 ":"执行 ")+explicit;
            }
            return explicit;
        }
        // Remaining wording is taken verbatim from the console's zh locale.
        switch(name){
            case "execute_shell_command":
                if(command.isEmpty())return row.done&&!row.interrupted?"已执行命令":"执行命令";
                if(row.interrupted)return middleTruncate(command);
                return (row.done?"已执行 ":"执行 ")+middleTruncate(command);
            case "read_file": return file.isEmpty()?"读取文件":"阅读 "+baseName(file);
            case "write_file": case "append_file": return file.isEmpty()?"写入文件":"创建 "+baseName(file);
            case "edit_file": return file.isEmpty()?"编辑文件":"编辑 "+baseName(file);
            case "grep_search": return query.isEmpty()?"文本匹配":"文本匹配 "+query;
            case "glob_search": return query.isEmpty()?"文件匹配":"文件匹配 "+query;
            case "web_search": return query.isEmpty()?"搜索网页":"搜索 "+query;
            case "view_image": return file.isEmpty()?"查看图片":"查看图片 "+baseName(file);
            case "view_video": return file.isEmpty()?"查看视频":"查看视频 "+baseName(file);
            case "view_audio": return file.isEmpty()?"查看音频":"查看音频 "+baseName(file);
            case "desktop_screenshot": return "截图桌面";
            case "send_file_to_user": return file.isEmpty()?"发送文件":"发送 "+baseName(file);
            case "list_agents": return "列出代理";
            case "chat_with_agent": return "对话 "+Json.str(Json.object(Json.parse(row.params)),"to_agent","代理");
            case "spawn_subagent": return "派生子代理";
            case "run_code": return "运行代码";
            default: return name.isEmpty()?"执行工具":name;
        }
    }
    /** Last path segment, so a row shows "core.js" rather than the whole absolute path. */
    private static String baseName(String path){
        String clean=path.replace('\\','/');
        int slash=clean.lastIndexOf('/');
        String name=slash>=0?clean.substring(slash+1):clean;
        return name.isEmpty()?path:name;
    }
    /**
     * The console abbreviates long commands by keeping both ends: "head … tail". A plain cut loses
     * the decisive flag at the end, which is often the only part that differs between two commands.
     */
    private static String middleTruncate(String value){
        int limit=56;
        if(value.length()<=limit)return value;
        int keep=limit-3,head=(int)Math.ceil(keep/2.0),tail=keep-head;
        return value.substring(0,head)+"…"+value.substring(value.length()-tail);
    }

    static String title(Transcript.Row row) {
        switch (kind(row.title)) {
            case FILE:
                String path = path(row);
                if (!path.isEmpty()) {
                    String clean = path.replace('\\', '/');
                    int slash = clean.lastIndexOf('/');
                    return slash >= 0 ? clean.substring(slash + 1) : clean;
                }
                return row.title;
            case TERMINAL:
                String command = command(row);
                return command.isEmpty() ? row.title : command;
            case SEARCH:
                String query = query(row);
                return query.isEmpty() ? row.title : query;
            default:
                return row.title;
        }
    }

    static String subtitle(Transcript.Row row) {
        String status = row.interrupted ? "已中断" : row.failed ? "执行失败" : !row.done ? "运行中" : "已完成";
        Kind kind = kind(row.title);
        if (kind == Kind.FILE) {
            String path = path(row);
            return (path.isEmpty() ? status : path + " · " + status);
        }
        if (kind == Kind.TERMINAL) {
            String first = firstLine(row.text);
            return first.isEmpty() ? status : status + " · " + first;
        }
        if (kind == Kind.SEARCH) {
            int lines = outputLines(row.text);
            return (lines > 0 ? lines + " 行结果" : status) + (row.failed ? " · 执行失败" : row.interrupted ? " · 已中断" : "");
        }
        return status;
    }

    static String firstLine(String text) {
        if (text == null || text.isBlank()) return "";
        for (String line : text.split("\n")) {
            String value = line.trim();
            if (!value.isEmpty()) return value;
        }
        return "";
    }

    static int outputLines(String text) {
        if (text == null || text.isBlank()) return 0;
        int count = 0;
        for (String line : text.split("\n")) if (!line.trim().isEmpty()) count++;
        return count;
    }
}
