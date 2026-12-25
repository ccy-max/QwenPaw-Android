package cn.qwenpaw.android;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Session project-directory sheet, matching the console's "智能体工作区" panel.
 *
 * <p>The console edits two scopes: the chat's own ordered directory list and the agent default.
 * The first entry is primary. The checkbox mirrors the console's "以后新任务默认使用此工作区配置"
 * and writes the same list to the agent default when applying.
 */
final class ChatWorkspaceSheet {
    private final MainActivity activity;
    private final ChatController c;
    private final Ui ui;
    private final String chatId;
    private final JSONArray dirs = new JSONArray();
    private JSONArray projects = new JSONArray();
    private JSONObject browse = new JSONObject();
    private BottomSheetDialog dialog;
    private LinearLayout dirsBox, projectsBox, browseBox, newFolderRow;
    private TextView count, browsePath, error;
    private EditText pathInput, folderName;
    private CheckBox syncDefault;
    private boolean hidden, loading, showingFolder;

    ChatWorkspaceSheet(MainActivity activity, ChatController c) {
        this.activity = activity;
        this.c = c;
        this.ui = new Ui(activity);
        this.chatId = c.chat == null ? "" : Json.str(c.chat, "id");
    }

    void show() {
        if (chatId.isEmpty()) {
            activity.notice("发送第一条消息后可设置会话专属目录");
            return;
        }
        LinearLayout body = activity.column();
        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content = activity.column();
        content.setPadding(0, 0, 0, ui.dp(8));
        scroll.addView(content);

        LinearLayout heading = ui.row();
        TextView title = ui.heading("目录", 13);
        title.setTextColor(Ui.MUTED);
        heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        count = ui.text("", 11, Ui.MUTED);
        heading.addView(count);
        content.addView(heading);

        LinearLayout add = ui.row();
        pathInput = activity.field("输入绝对目录路径", "");
        add.addView(pathInput, new LinearLayout.LayoutParams(0, ui.dp(48), 1));
        MaterialButton addButton = ui.compactPill("添加", Ui.TINT, Ui.ACCENT, v -> addTyped());
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(-2, ui.dp(44));
        addParams.leftMargin = ui.dp(8);
        add.addView(addButton, addParams);
        content.addView(add, new LinearLayout.LayoutParams(-1, -2));
        ui.gap(content, 10);

        dirsBox = activity.column();
        content.addView(dirsBox);
        ui.gap(content, 18);

        content.addView(section("工作区项目"));
        projectsBox = activity.column();
        content.addView(projectsBox);
        ui.gap(content, 18);

        content.addView(section("浏览目录"));
        LinearLayout browseBar = ui.row();
        LinearLayout.LayoutParams tiny = new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40));
        browseBar.addView(ui.iconButton("用户主目录", "folder", v -> browse("~")), tiny);
        browseBar.addView(ui.iconButton("上一级目录", "back", v -> {
            String parent = Json.str(browse, "parent");
            if (!parent.isEmpty()) browse(parent);
        }), new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)));
        browseBar.addView(ui.iconButton("刷新目录", "rotate", v -> browse(Json.str(browse, "current", "~"))), new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)));
        browseBar.addView(ui.iconButton("新建文件夹", "new", v -> toggleFolder()), new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)));
        browseBar.addView(ui.iconButton("显示隐藏目录", "eye", v -> {
            hidden = !hidden;
            browse(Json.str(browse, "current", "~"));
        }), new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)));
        LinearLayout.LayoutParams browseUse = new LinearLayout.LayoutParams(0, ui.dp(44), 1);
        MaterialButton use = ui.compactPill("使用此目录", Ui.TINT, Ui.ACCENT, v -> {
            String current = Json.str(browse, "current");
            if (!current.isEmpty()) addDir(current, basename(current), true);
        });
        browseBar.addView(new View(activity), browseUse);
        browseBar.addView(use, new LinearLayout.LayoutParams(-2, ui.dp(44)));
        content.addView(browseBar);
        browsePath = ui.text("", 11, Ui.MUTED);
        browsePath.setPadding(ui.dp(2), ui.dp(6), 0, ui.dp(6));
        browsePath.setSingleLine(true);
        browsePath.setEllipsize(TextUtils.TruncateAt.START);
        content.addView(browsePath);
        browseBox = activity.column();
        content.addView(browseBox);
        newFolderRow = ui.row();
        folderName = activity.field("输入文件夹名称", "");
        newFolderRow.addView(folderName, new LinearLayout.LayoutParams(0, ui.dp(46), 1));
        MaterialButton create = ui.compactPill("创建", Ui.TINT, Ui.ACCENT, v -> createFolder());
        LinearLayout.LayoutParams createParams = new LinearLayout.LayoutParams(-2, ui.dp(44));
        createParams.leftMargin = ui.dp(8);
        newFolderRow.addView(create, createParams);
        newFolderRow.setVisibility(View.GONE);
        content.addView(newFolderRow);
        ui.gap(content, 14);

        syncDefault = new CheckBox(activity);
        syncDefault.setText("以后新任务默认使用此工作区配置");
        syncDefault.setTextColor(Ui.INK);
        syncDefault.setTextSize(13);
        syncDefault.setButtonTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        content.addView(syncDefault);

        error = ui.text("", 12, Ui.DANGER);
        error.setVisibility(View.GONE);
        content.addView(error);

        body.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout actions = ui.row();
        MaterialButton restore = ui.outlineButton("恢复默认", null, v -> restore());
        actions.addView(restore);
        actions.addView(new View(activity), new LinearLayout.LayoutParams(0, 1, 1));
        MaterialButton apply = ui.button("应用", null, true, v -> apply());
        actions.addView(apply, new LinearLayout.LayoutParams(ui.dp(104), ui.dp(48)));
        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(-1, -2);
        actionsParams.topMargin = ui.dp(10);
        body.addView(actions, actionsParams);

        dialog = activity.sheet("智能体工作区", "工具调用与命令默认在主工作目录中执行。", body);
        count.setText("");
        dirsBox.removeAllViews();dirsBox.addView(ui.loadingInline(22));
        load();
    }

    private TextView section(String text) {
        TextView label = ui.heading(text, 13);
        label.setTextColor(Ui.MUTED);
        label.setPadding(0, ui.dp(2), 0, ui.dp(8));
        return label;
    }

    private void load() {
        if (loading) return;
        loading = true;
        showError("");
        if (dirsBox != null) { dirsBox.removeAllViews(); dirsBox.addView(ui.loadingInline(22)); }
        c.task(api -> {
            JSONObject result = Json.object(api.call("GET", "/chats/" + ApiClient.enc(chatId) + "/project-dirs", null));
            JSONArray projectList = Json.array(api.call("GET", "/workspace/project-directory/list", null));
            JSONObject firstBrowse = Json.object(api.call("GET",
                "/workspace/project-directory/browse-dirs?path=" + ApiClient.enc("~") + "&show_hidden=false", null));
            Json.put(result, "projects", projectList);
            Json.put(result, "browse", firstBrowse);
            return result;
        }, result -> {
            loading = false;
            if (dialog == null || !dialog.isShowing()) return;
            clearArray(dirs);
            JSONArray source = Json.array(result.opt("project_dirs"));
            for (int i = 0; i < source.length(); i++) dirs.put(Json.object(source.opt(i)));
            projects = Json.array(result.opt("projects"));
            browse = Json.object(result.opt("browse"));
            renderDirs();
            renderProjects();
            renderBrowse();
        }, e -> {
            loading = false;
            if (dirsBox != null) dirsBox.removeAllViews();
            count.setText("");
            showError(StatusText.friendly(e));
        });
    }

    private void renderDirs() {
        if (dirsBox == null) return;
        dirsBox.removeAllViews();
        count.setText(dirs.length() + " 个目录");
        if (dirs.length() == 0) {
            TextView empty = ui.text("还没有绑定目录", 12, Ui.MUTED);
            empty.setPadding(0, ui.dp(8), 0, 0);
            dirsBox.addView(empty);
            return;
        }
        for (int i = 0; i < dirs.length(); i++) {
            final int index = i;
            JSONObject dir = Json.object(dirs.opt(i));
            LinearLayout card = ui.column();
            card.setPadding(ui.dp(12), ui.dp(10), ui.dp(8), ui.dp(10));
            card.setBackground(ui.shape(Ui.SURFACE, 14, i == 0 ? Ui.ACCENT : Ui.LINE));
            LinearLayout head = ui.row();
            head.addView(ui.icon("folder", i == 0 ? Ui.ACCENT : Ui.MUTED, 18));
            LinearLayout copy = ui.column();
            copy.setPadding(ui.dp(10), 0, ui.dp(8), 0);
            String label = Json.str(dir, "label");
            TextView name = ui.heading(label.isEmpty() ? basename(Json.str(dir, "path")) : label, 14);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            copy.addView(name);
            TextView value = ui.text(Json.str(dir, "path"), 11, Ui.MUTED);
            value.setSingleLine(true);
            value.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            copy.addView(value);
            if (!dir.optBoolean("exists", true)) {
                TextView missing = ui.text("目录不存在", 11, Ui.DANGER);
                copy.addView(missing);
            }
            head.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
            if (i == 0) {
                TextView primary = ui.text("主要目录", 11, Ui.ACCENT);
                primary.setPadding(ui.dp(8), ui.dp(3), ui.dp(8), ui.dp(3));
                primary.setBackground(ui.shape(Ui.TINT, 8, 0));
                head.addView(primary);
            } else {
                MaterialButton make = ui.compactPill("设为主要", Ui.TINT, Ui.ACCENT, v -> makePrimary(index));
                head.addView(make);
            }
            head.addView(ui.iconButton("删除目录", "close", v -> removeDir(index)));
            card.addView(head);
            String nested = Json.str(dir, "nested_with");
            if (!nested.isEmpty()) {
                TextView note = ui.text("与其他目录嵌套：" + nested, 11, Ui.WARNING);
                note.setPadding(ui.dp(28), ui.dp(6), 0, 0);
                card.addView(note);
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.bottomMargin = ui.dp(8);
            dirsBox.addView(card, params);
        }
    }

    private void renderProjects() {
        if (projectsBox == null) return;
        projectsBox.removeAllViews();
        if (projects.length() == 0) {
            projectsBox.addView(ui.text("暂无工作区项目", 12, Ui.MUTED));
            return;
        }
        for (int i = 0; i < projects.length(); i++) {
            JSONObject project = Json.object(projects.opt(i));
            LinearLayout row = ui.row();
            row.setPadding(ui.dp(10), ui.dp(9), ui.dp(10), ui.dp(9));
            row.setBackground(ui.shape(Ui.SURFACE, 12, Ui.LINE));
            row.addView(ui.icon("folder", Ui.MUTED, 18));
            LinearLayout copy = ui.column();
            copy.setPadding(ui.dp(10), 0, 0, 0);
            copy.addView(ui.heading(Json.str(project, "name", basename(Json.str(project, "path"))), 13));
            TextView path = ui.text(Json.str(project, "path"), 11, Ui.MUTED);
            path.setSingleLine(true);
            path.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            copy.addView(path);
            row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(ui.icon("plus", Ui.ACCENT, 18));
            row.setOnClickListener(v -> addDir(Json.str(project, "path"), Json.str(project, "name"), true));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.bottomMargin = ui.dp(6);
            projectsBox.addView(row, params);
        }
    }

    private void renderBrowse() {
        if (browseBox == null) return;
        browseBox.removeAllViews();
        String current = Json.str(browse, "current", "~");
        browsePath.setText(current);
        JSONArray entries = Json.array(browse.opt("dirs"));
        if (entries.length() == 0) {
            browseBox.addView(ui.text("当前目录没有子目录", 12, Ui.MUTED));
        }
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = Json.object(entries.opt(i));
            LinearLayout row = ui.row();
            row.setPadding(ui.dp(10), ui.dp(9), ui.dp(10), ui.dp(9));
            row.setBackground(ui.shape(Ui.SURFACE, 12, Ui.LINE));
            row.addView(ui.icon("folder", Ui.MUTED, 18));
            TextView name = ui.text(Json.str(entry, "name"), 13, Ui.INK);
            name.setPadding(ui.dp(10), 0, 0, 0);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(ui.icon("right", Ui.MUTED, 16));
            row.setOnClickListener(v -> browse(Json.str(entry, "path")));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.bottomMargin = ui.dp(6);
            browseBox.addView(row, params);
        }
    }

    private void addTyped() {
        String value = pathInput.getText().toString().trim();
        if (value.isEmpty()) return;
        if (addDir(value, basename(value), true)) pathInput.setText("");
    }

    private boolean addDir(String path, String label, boolean primary) {
        if (path == null || path.trim().isEmpty()) return false;
        path = path.trim();
        for (int i = 0; i < dirs.length(); i++) {
            JSONObject old = Json.object(dirs.opt(i));
            if (path.equals(Json.str(old, "path"))) {
                if (primary && i > 0) makePrimary(i);
                else renderDirs();
                return true;
            }
        }
        JSONObject dir = Json.obj("path", path, "label", label == null ? JSONObject.NULL : label, "exists", true);
        if (primary) dirs.put(dir); else dirs.put(dir);
        if (primary && dirs.length() > 1) {
            JSONArray reordered = new JSONArray();
            reordered.put(dir);
            for (int i = 0; i < dirs.length(); i++) {
                JSONObject item = Json.object(dirs.opt(i));
                if (!path.equals(Json.str(item, "path"))) reordered.put(item);
            }
            clearArray(dirs);
            for (int i = 0; i < reordered.length(); i++) dirs.put(reordered.opt(i));
        }
        renderDirs();
        return true;
    }

    private void makePrimary(int index) {
        if (index <= 0 || index >= dirs.length()) return;
        JSONObject selected = Json.object(dirs.opt(index));
        JSONArray reordered = new JSONArray();
        reordered.put(selected);
        for (int i = 0; i < dirs.length(); i++) if (i != index) reordered.put(dirs.opt(i));
        clearArray(dirs);
        for (int i = 0; i < reordered.length(); i++) dirs.put(reordered.opt(i));
        renderDirs();
    }

    private void removeDir(int index) {
        if (index < 0 || index >= dirs.length()) return;
        if (dirs.length() == 1) {
            showError("至少保留一个目录");
            return;
        }
        dirs.remove(index);
        renderDirs();
    }

    private void browse(String path) {
        if (path == null || path.isEmpty()) return;
        c.task(api -> Json.object(api.call("GET",
            "/workspace/project-directory/browse-dirs?path=" + ApiClient.enc(path) + "&show_hidden=" + hidden, null)),
            result -> {
                if (dialog == null || !dialog.isShowing()) return;
                browse = Json.object(result);
                renderBrowse();
            }, e -> showError(StatusText.friendly(e)));
    }

    private void toggleFolder() {
        showingFolder = !showingFolder;
        newFolderRow.setVisibility(showingFolder ? View.VISIBLE : View.GONE);
        if (showingFolder) folderName.requestFocus();
    }

    private void createFolder() {
        String name = folderName.getText().toString().trim();
        if (name.isEmpty()) return;
        String parent = Json.str(browse, "current", "~");
        c.task(api -> api.call("POST", "/workspace/project-directory/browse-dirs/create",
            Json.obj("parent", parent, "name", name)), result -> {
            if (dialog == null || !dialog.isShowing()) return;
            folderName.setText("");
            showingFolder = false;
            newFolderRow.setVisibility(View.GONE);
            browse(Json.str(browse, "current", "~"));
        }, e -> showError(StatusText.friendly(e)));
    }

    private void apply() {
        if (dirs.length() == 0) {
            showError("至少添加一个目录");
            return;
        }
        JSONArray payload = new JSONArray();
        for (int i = 0; i < dirs.length(); i++) {
            JSONObject dir = Json.object(dirs.opt(i));
            JSONObject item = Json.obj("path", Json.str(dir, "path"));
            String label = Json.str(dir, "label");
            if (!label.isEmpty()) Json.put(item, "label", label);
            payload.put(item);
        }
        JSONObject body = Json.obj("project_dirs", payload);
        c.task(api -> {
            Object result = api.call("PUT", "/chats/" + ApiClient.enc(chatId) + "/project-dirs", body);
            if (syncDefault.isChecked()) {
                api.call("PUT", "/workspace/project-directory/dirs", body);
            }
            return result;
        }, result -> {
            activity.notice("工作区已更新，下一条消息生效");
            if (dialog != null) dialog.dismiss();
        }, e -> showError(StatusText.friendly(e)));
    }

    private void restore() {
        c.task(api -> api.call("DELETE", "/chats/" + ApiClient.enc(chatId) + "/project-dirs", null),
            result -> {
                activity.notice("已恢复智能体默认工作区");
                if (dialog != null) dialog.dismiss();
            }, e -> showError(StatusText.friendly(e)));
    }

    private void showError(String message) {
        if (error == null) return;
        error.setText(message);
        error.setVisibility(message == null || message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private static void clearArray(JSONArray array) {
        while (array.length() > 0) array.remove(array.length() - 1);
    }
    private static String basename(String path) {
        if (path == null) return "";
        String value = path.replaceAll("/+$", "");
        int cut = Math.max(value.lastIndexOf('/'), value.lastIndexOf('\\'));
        return cut < 0 ? value : value.substring(cut + 1);
    }
}
