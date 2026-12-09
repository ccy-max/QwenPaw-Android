package cn.qwenpaw.android;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.*;
import android.widget.*;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.json.*;

import java.io.*;
import java.util.*;

/** Installed plugins, official catalog, market search, URL/ZIP install and enable/disable. */
public final class PluginsActivity extends ManagementActivity {
    private static final int PICK_ZIP = 1001;
    private JSONArray installed = new JSONArray();
    private boolean frontendOnly;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (account == null) return;
        screen("插件管理", false, () -> load(false));
        showList();
        load(false);
    }

    @Override protected void onAgentChanged() {}

    private void load(boolean quiet) {
        task("正在读取插件…", api -> {
            try {
                frontendOnly = false;
                return array(api.call("GET", "/plugins", null));
            } catch (ApiClient.ApiException auth) {
                if (auth.status == 401) throw auth;
                frontendOnly = true;
                return array(api.publicGet("/frontend_plugin"));
            } catch (Exception other) {
                frontendOnly = true;
                return array(api.publicGet("/frontend_plugin"));
            }
        }, data -> {
            installed = data;
            showList();
        }, e -> {
            if (!quiet) showError(e);
        });
    }

    private void showList() {
        body.removeAllViews();
        LinearLayout intro = card(body);
        intro.addView(ui.heading("插件", 20));
        ui.gap(intro, 6);
        text(intro, "管理已安装插件、官方目录、插件市场与安装。插件在服务端安装并热加载，不需要重启。");
        if (frontendOnly) text(intro, "完整插件列表暂不可用，当前仅显示带前端入口的已启用插件。");

        LinearLayout primary = ui.row();
        primary.addView(ui.button("官方目录", "download", false, v -> catalog()), new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, -2, 1);
        second.leftMargin = ui.dp(8);
        primary.addView(ui.button("市场搜索", "search", false, v -> market()), second);
        body.addView(primary);
        LinearLayout secondary = ui.row();
        secondary.addView(ui.button("从 URL 安装", null, false, v -> installUrl()), new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams uploadParams = new LinearLayout.LayoutParams(0, -2, 1);
        uploadParams.leftMargin = ui.dp(8);
        secondary.addView(ui.button("上传 ZIP", "plus", false, v -> pickZip()), uploadParams);
        body.addView(secondary);
        action(body, "打开 Web 控制台（插件自定义 UI）", () -> openWeb("/"));

        LinearLayout heading = ui.row();
        heading.addView(ui.heading("已安装", 18), new LinearLayout.LayoutParams(0, -2, 1));
        heading.addView(ui.text(String.valueOf(installed.length()), 12, Ui.MUTED));
        body.addView(heading);
        ui.gap(body, 4);
        if (installed.length() == 0) {
            text(body, "还没有安装插件。可以从官方目录、市场或 ZIP 导入。");
            return;
        }
        for (int i = 0; i < installed.length(); i++) {
            JSONObject plugin = installed.optJSONObject(i);
            if (plugin != null) installedCard(plugin);
        }
    }

    private void installedCard(JSONObject plugin) {
        String id = PluginCatalog.id(plugin), name = PluginCatalog.name(plugin), version = PluginCatalog.version(plugin);
        LinearLayout card = card(body);
        boolean enabled = plugin.optBoolean("enabled", true);
        LinearLayout head = ui.row();
        head.addView(ui.heading(name, 16), new LinearLayout.LayoutParams(0, -2, 1));
        // Same anchor as the tools and skills lists: the on/off control lives in the title row.
        head.addView(ui.compactPill(enabled ? "禁用" : "启用",
                enabled ? Ui.SOFT : Ui.TINT, enabled ? Ui.INK : Ui.ACCENT,
                v -> toggle(id, !enabled)), new LinearLayout.LayoutParams(-2, ui.dp(48)));
        card.addView(head);
        String description = PluginCatalog.description(plugin);
        if (!description.isBlank()) summary(card, description);
        String type = PluginCatalog.type(plugin), author = PluginCatalog.author(plugin);
        String status = Json.str(plugin, "status");
        text(card, (version.isBlank() ? "" : "v" + version + " · ")
            + (type.isBlank() ? "插件" : type) + (author.isBlank() ? "" : " · " + author)
            + " · " + (enabled ? "已启用" : "已禁用")
            + (status.isBlank() ? "" : " · " + status)
            + (Json.str(plugin, "frontend_entry").isBlank() ? "" : " · 自定义 UI"));
        if (Json.array(plugin.opt("diagnostics")).length()>0) text(card, "诊断：" + Json.text(plugin.opt("diagnostics")));
        LinearLayout actions = ui.row();
        LinearLayout.LayoutParams removeParams = new LinearLayout.LayoutParams(-1, -2);
        com.google.android.material.button.MaterialButton remove=ui.button("卸载", null, false, v -> confirm("卸载插件", "将卸载并删除插件 " + name + "。", () -> uninstall(id)));
        // Reads as the destructive choice next to the reversible "禁用".
        ui.tone(remove, Ui.DANGER_BG, Ui.DANGER);
        remove.setStrokeWidth(ui.dp(1));
        remove.setStrokeColor(android.content.res.ColorStateList.valueOf(Ui.DANGER_LINE));
        actions.addView(remove, removeParams);
        card.addView(actions);
        if (!Json.str(plugin, "frontend_entry").isBlank()) {
            card.addView(ui.outlineButton("打开插件 UI", "right", v -> openWeb(PluginWebHost.route(id))),
                new LinearLayout.LayoutParams(-1, -2));
        }
    }

    private void openWeb(String path) {
        startActivity(new Intent(this, PluginWebActivity.class).putExtra("path", path));
    }

    private void toggle(String id, boolean enabled) {
        task("正在更新插件…", api -> object(api.call("POST", "/plugins/" + ApiClient.enc(id) + "/enabled",
            Json.obj("enabled", enabled))), result -> {
            toast(enabled ? "插件已启用" : "插件已禁用");
            load(true);
        });
    }

    private void uninstall(String id) {
        task("正在卸载插件…", api -> {
            api.call("DELETE", "/plugins/" + ApiClient.enc(id), null);
            return new JSONObject();
        }, result -> {
            toast("插件已卸载");
            load(true);
        });
    }

    private void installUrl() {
        EditText input = new EditText(this);
        input.setHint("https://example.com/plugin.zip 或服务器路径");
        input.setTextSize(14);
        ui.padding(input, 12, 12);
        LinearLayout wrapper = ui.column();
        ui.padding(wrapper, 16, 8);
        wrapper.addView(input, new LinearLayout.LayoutParams(-1, -2));
        new MaterialAlertDialogBuilder(this).setTitle("从 URL 安装插件").setView(wrapper)
            .setNegativeButton("取消", null)
            .setPositiveButton("安装", (dialog, which) -> {
                String source = input.getText().toString().trim();
                if (source.isEmpty()) {
                    toast("请输入插件地址");
                    return;
                }
                installSource(source);
            }).show();
    }

    private void installSource(String source) {
        task("正在安装插件…", api -> object(api.call("POST", "/plugins/install",
            Json.obj("source", source, "force", false))), result -> {
            toast("插件已安装");
            load(true);
        });
    }

    private void pickZip() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        startActivityForResult(intent, PICK_ZIP);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_ZIP || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        String name = "plugin.zip";
        try (android.database.Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) name = cursor.getString(index);
            }
        } catch (Exception ignored) {}
        File target = new File(getCacheDir(), "plugin-" + System.currentTimeMillis() + "-" + name);
        try (InputStream in = getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(target)) {
            if (in == null) throw new IOException("无法读取文件");
            byte[] buffer = new byte[32768];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
        } catch (Exception e) {
            showError(e);
            return;
        }
        final String uploadName = name;
        task("正在安装插件…", api -> api.upload("/plugins/upload", target, uploadName, "application/zip"), result -> {
            target.delete();
            toast("插件已安装");
            load(true);
        }, e -> {
            target.delete();
            showError(e);
        });
    }

    private void catalog() {
        task("正在读取官方目录…", api -> object(api.call("GET", "/plugins/catalog", null)), result -> {
            JSONArray entries = PluginCatalog.latest(PluginCatalog.list(result));
            showEntries("官方插件目录", entries);
        });
    }

    private void market() {
        EditText input = new EditText(this);
        input.setHint("搜索插件名称或描述");
        input.setTextSize(14);
        ui.padding(input, 12, 12);
        LinearLayout wrapper = ui.column();
        ui.padding(wrapper, 16, 8);
        wrapper.addView(input, new LinearLayout.LayoutParams(-1, -2));
        new MaterialAlertDialogBuilder(this).setTitle("插件市场").setView(wrapper)
            .setNegativeButton("取消", null)
            .setPositiveButton("搜索", (dialog, which) -> {
                String query = input.getText().toString().trim();
                task("正在搜索插件市场…", api -> object(api.call("GET",
                    "/plugins/market/search?page_size=20" + (query.isEmpty() ? "" : "&search=" + ApiClient.enc(query)), null)),
                    result -> showEntries("市场搜索结果", PluginCatalog.latest(PluginCatalog.list(result))));
            }).show();
    }

    private void showEntries(String title, JSONArray entries) {
        body.removeAllViews();
        LinearLayout nav = ui.row();
        nav.addView(ui.iconButton("返回插件列表", "back", v -> showList()));
        nav.addView(ui.heading(title, 20), new LinearLayout.LayoutParams(0, -2, 1));
        body.addView(nav);
        ui.gap(body, 4);
        if (entries.length() == 0) {
            text(body, "没有可显示的插件。");
            return;
        }
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.optJSONObject(i);
            if (entry != null) entryCard(entry);
        }
    }

    private void entryCard(JSONObject entry) {
        String id = PluginCatalog.id(entry), name = PluginCatalog.name(entry), version = PluginCatalog.version(entry);
        LinearLayout card = card(body);
        LinearLayout head = ui.row();
        head.addView(ui.heading(name, 16), new LinearLayout.LayoutParams(0, -2, 1));
        if (!version.isBlank()) head.addView(ui.text("v" + version, 12, Ui.MUTED));
        card.addView(head);
        String description = PluginCatalog.description(entry);
        if (!description.isBlank()) summary(card, description);
        String author = PluginCatalog.author(entry), type = PluginCatalog.type(entry);
        text(card, (type.isBlank() ? "插件" : type) + (author.isBlank() ? "" : " · " + author));
        String source = PluginCatalog.installSource(entry);
        boolean present = PluginCatalog.installed(entry) || installedContains(id);
        LinearLayout actions = ui.row();
        if (!source.isBlank()) {
            actions.addView(ui.button(present ? "重新安装 / 更新" : "安装", "download", false,
                v -> installSource(source)), new LinearLayout.LayoutParams(0, -2, 1));
        } else {
            TextView unavailable = ui.text("未提供安装地址", 12, Ui.MUTED);
            actions.addView(unavailable, new LinearLayout.LayoutParams(0, -2, 1));
        }
        if (present) actions.addView(ui.text("已安装", 12, Ui.ACCENT));
        card.addView(actions);
    }

    private boolean installedContains(String id) {
        if (id.isBlank()) return false;
        for (int i = 0; i < installed.length(); i++) {
            JSONObject plugin = installed.optJSONObject(i);
            if (plugin != null && id.equals(PluginCatalog.id(plugin))) return true;
        }
        return false;
    }
}
