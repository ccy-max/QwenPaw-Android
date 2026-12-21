package cn.qwenpaw.android;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Native settings for the question-modal plugin (问卷工具).
 *
 * <p>Mirrors the console's 问卷设置 modal: 时间策略 / 运行参数 (默认参数, 问卷参数组, 通知配置, 自定义 API,
 * 行为参数, 提示词, 备份恢复) / 问卷清理. Everything is stored server-side by the plugin, so the same
 * configuration is shared with the PC console in real time; nothing here is persisted locally.
 */
public final class QuestionModalSettingsActivity extends ManagementActivity {
    private static final int REQ_EXPORT = 3101, REQ_IMPORT = 3102;

    private static final String[] MODE_VALUES = {"manual", "recommend", "ai"};
    private static final String[] MODE_LABELS = {"人工", "只用推荐", "自动分析"};
    private static final String[] SKIP_VALUES = {"per_question", "whole"};
    private static final String[] SKIP_LABELS = {"逐题跳过", "整份跳过"};
    private static final String[] PC_CHANNELS = {"off", "browser", "wechat", "dingtalk", "feishu", "custom_api"};
    private static final String[] PC_CHANNEL_LABELS = {"关闭", "浏览器通知", "微信", "钉钉", "飞书", "自定义 API"};
    private static final String[] BG_CHANNELS = {"off", "wechat", "dingtalk", "feishu", "custom_api"};
    private static final String[] BG_CHANNEL_LABELS = {"关闭", "微信", "钉钉", "飞书", "自定义 API"};
    private static final String[] CHANNEL_LABELS = {"关闭", "微信", "钉钉", "飞书", "自定义 API", "浏览器"};

    private boolean loading = true;
    private String loadError = "";

    private JSONObject effective = new JSONObject();
    private JSONObject config = new JSONObject();
    private JSONObject base = new JSONObject();
    private JSONObject libraries = new JSONObject();
    private JSONArray templates = new JSONArray();
    private JSONArray modelOptions = new JSONArray();
    private JSONArray channels = new JSONArray();
    private JSONObject pluginInfo = new JSONObject();
    private String dataDir = "";

    private int tab = 0;       // 0 时间策略, 1 运行参数, 2 问卷清理
    private int subTab = 0;    // 0 默认参数, 1 问卷参数组, 2 通知配置, 3 自定义 API, 4 行为参数, 5 提示词, 6 备份恢复

    // Default-param picks that live across a re-render.
    private String defModel = "", defTemplate = "", defNotifyProfile = "";
    // Behavior params live across re-renders (a pick re-renders the page).
    private int behaviorTimeout = 120, behaviorWaitHint = 180, behaviorGateLog = 200,
        behaviorPause = 5, behaviorRelease = 1800;

    private JSONObject stale;
    private String staleMessage = "";
    private JSONArray backups = new JSONArray();
    private String exportPayload = "";
    private String pendingExportName = "question-modal-config.json";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (account == null) return;
        screen("问卷工具", false, this::load);
        load();
    }

    @Override protected void onAgentChanged() { load(); }

    // ---------------------------------------------------------------- loading

    private void load() {
        loading = true;
        loadError = "";
        body.removeAllViews();
        body.addView(ui.text("正在读取问卷工具配置…", 13, Ui.MUTED));
        task("正在读取问卷工具配置…", api -> {
            QuestionModalClient client = new QuestionModalClient(api);
            JSONObject eff = client.effectiveConfig(api.agent);
            JSONObject tplResponse = new JSONObject();
            try { tplResponse = client.templates(); } catch (Exception ignored) { }
            JSONArray models = new JSONArray();
            try { models = QuestionModalClient.modelOptions(api.call("GET", "/models", null)); } catch (Exception ignored) { }
            JSONArray channelList = new JSONArray();
            try { channelList = Json.array(client.notifyChannels().opt("channels")); } catch (Exception ignored) { }
            JSONObject info = new JSONObject();
            try {
                JSONArray list = PluginCatalog.list(api.call("GET", "/plugins", null));
                for (int i = 0; i < list.length(); i++) {
                    JSONObject entry = list.optJSONObject(i);
                    if (entry != null && QuestionModalClient.PLUGIN_ID.equals(PluginCatalog.id(entry))) { info = entry; break; }
                }
            } catch (Exception ignored) { }
            JSONObject backups = new JSONObject();
            try { backups = client.backups(); } catch (Exception ignored) { }
            return Json.obj("eff", eff, "tpl", tplResponse, "models", models, "channels", channelList, "info", info, "backups", backups);
        }, result -> {
            effective = Json.object(result.opt("eff"));
            config = Json.object(effective.opt("config"));
            base = Json.object(effective.opt("base_config"));
            libraries = Json.object(effective.opt("libraries"));
            JSONObject tpl = Json.object(result.opt("tpl"));
            templates = Json.array(tpl.opt("items"));
            modelOptions = Json.array(result.opt("models"));
            channels = Json.array(result.opt("channels"));
            pluginInfo = Json.object(result.opt("info"));
            JSONObject backupResponse = Json.object(result.opt("backups"));
            backups = Json.array(backupResponse.opt("items"));
            dataDir = Json.str(backupResponse, "data_dir");
            defModel = Json.str(base, "model_id", "");
            defTemplate = Json.str(base, "template_id", "");
            defNotifyProfile = Json.str(base, "notify_profile_id", "");
            behaviorTimeout = base.optInt("model_timeout_sec", 120);
            behaviorWaitHint = base.optInt("wait_hint_sec", 180);
            behaviorGateLog = base.optInt("gate_log_limit", 200);
            behaviorPause = base.optInt("schedule_pause_min", 5);
            behaviorRelease = base.optInt("release_after_sec", 1800);
            loading = false;
            render();
        }, e -> {
            loading = false;
            loadError = QuestionModalClient.friendlyError(e);
            render();
        });
    }

    private void reload() { load(); }

    // ---------------------------------------------------------------- shell

    private void render() {
        body.removeAllViews();
        if (loading) {
            body.addView(ui.text("正在读取问卷工具配置…", 13, Ui.MUTED));
            return;
        }
        if (!loadError.isEmpty()) {
            TextView err = ui.text(loadError, 13, Ui.DANGER);
            err.setLineSpacing(ui.dp(3), 1);
            body.addView(err);
            ui.gap(body, 12);
            body.addView(ui.outlineButton("重试", "loop", v -> reload()), new LinearLayout.LayoutParams(-1, ui.dp(44)));
            return;
        }
        renderIntro();
        ArrayList<String> tabs = new ArrayList<>(List.of("时间策略", "运行参数", "问卷清理"));
        addChips(tabs, tab, index -> {
            if (index == tab) return;
            tab = index;
            render();
        });
        if (tab == 0) renderSchedules();
        else if (tab == 1) renderParams();
        else renderCleanup();
    }

    private void renderIntro() {
        LinearLayout c = card(body);
        String version = PluginCatalog.version(pluginInfo);
        boolean found = pluginInfo.length() > 0;
        boolean enabled = found && pluginInfo.optBoolean("enabled", true);
        LinearLayout head = ui.row();
        head.addView(ui.heading("问卷工具 Question Modal", 16), new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(badge(!found ? "未检测到插件" : enabled ? "已启用" : "已禁用", enabled ? Ui.ACCENT : Ui.MUTED, enabled ? Ui.TINT : Ui.SOFT));
        c.addView(head);
        ui.gap(c, 5);
        String meta = found && !version.isEmpty() ? "v" + version + " · " : "";
        c.addView(ui.text(meta + "配置保存在服务端，与 PC 端实时共享；作答模式、自动分析、通知与定时策略都由服务端执行。", 11, Ui.MUTED));
        if (!found) {
            ui.gap(c, 8);
            c.addView(ui.outlineButton("打开插件管理", "plug", v -> startActivity(new Intent(this, PluginsActivity.class))),
                new LinearLayout.LayoutParams(-1, ui.dp(40)));
        }
    }

    // ---------------------------------------------------------------- shared widgets

    private void addChips(List<String> labels, int selectedIndex, java.util.function.IntConsumer onPick) {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = ui.row();
        for (int i = 0; i < labels.size(); i++) {
            final int index = i;
            MaterialButton chip = ui.chip(labels.get(i), null, v -> onPick.accept(index));
            chip.setMinHeight(ui.dp(36));
            chip.setMinimumHeight(ui.dp(36));
            chip.setCornerRadius(ui.dp(18));
            chip.setInsetTop(ui.dp(9));
            chip.setInsetBottom(ui.dp(9));
            chip.setTextSize(12);
            if (i == selectedIndex) ui.tone(chip, Ui.ACCENT, Ui.onAccent());
            else ui.tone(chip, Ui.SOFT, Ui.INK);
            chip.setContentDescription(labels.get(i) + (i == selectedIndex ? "，已选中" : ""));
            row.addView(chip);
            ui.gapRow(row, 8);
        }
        scroll.addView(row);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = ui.dp(10);
        body.addView(scroll, params);
    }

    private TextView badge(String label, int ink, int background) {
        TextView v = ui.text(label, 11, ink);
        v.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        ui.padding(v, 8, 3);
        v.setBackground(ui.shape(background, 9, 0));
        return v;
    }

    private void pick(String title, List<String> labels, int checked, java.util.function.IntConsumer onPick) {
        new MaterialAlertDialogBuilder(this).setTitle(title)
            .setSingleChoiceItems(labels.toArray(new String[0]), Math.max(0, checked),
                (d, which) -> { d.dismiss(); onPick.accept(which); })
            .setNegativeButton("取消", null)
            .show();
    }

    private void modelPicker(String current, java.util.function.Consumer<String> selected) {
        ArrayList<String> ids = new ArrayList<>(), labels = new ArrayList<>();
        ids.add("");
        labels.add("跟随默认（当前对话模型）");
        for (int i = 0; i < modelOptions.length(); i++) {
            JSONObject option = modelOptions.optJSONObject(i);
            if (option == null) continue;
            String id = Json.str(option, "id");
            if (id.isEmpty()) continue;
            String provider = Json.str(option, "provider");
            ids.add(id);
            labels.add(Json.str(option, "label", id) + (provider.isEmpty() ? "" : " · " + provider));
        }
        int checked = Math.max(0, ids.indexOf(current == null ? "" : current));
        pick("选择模型", labels, checked, which -> selected.accept(ids.get(which)));
    }

    private void templatePicker(String current, java.util.function.Consumer<String> selected) {
        ArrayList<String> ids = new ArrayList<>(), labels = new ArrayList<>();
        ids.add("");
        labels.add("默认（内置六步思维链）");
        for (int i = 0; i < templates.length(); i++) {
            JSONObject tpl = templates.optJSONObject(i);
            if (tpl == null) continue;
            String id = Json.str(tpl, "id");
            if (id.isEmpty()) continue;
            ids.add(id);
            labels.add(Json.str(tpl, "name", id) + (tpl.optBoolean("builtin", false) ? "（内置）" : ""));
        }
        int checked = Math.max(0, ids.indexOf(current == null ? "" : current));
        pick("选择提示词模板", labels, checked, which -> selected.accept(ids.get(which)));
    }

    private String templateName(String id) {
        if (id == null || id.isEmpty()) return "默认（内置）";
        for (int i = 0; i < templates.length(); i++) {
            JSONObject tpl = templates.optJSONObject(i);
            if (tpl != null && id.equals(Json.str(tpl, "id"))) return Json.str(tpl, "name", id);
        }
        return id;
    }

    private JSONArray profiles() { return Json.array(libraries.opt("notify_profiles")); }
    private JSONArray schedules() { return Json.array(libraries.opt("schedules")); }
    private JSONArray paramSets() { return Json.array(libraries.opt("param_sets")); }

    private String profileName(String id) {
        if (id == null || id.isEmpty()) return "不覆盖";
        for (int i = 0; i < profiles().length(); i++) {
            JSONObject item = profiles().optJSONObject(i);
            if (item != null && id.equals(Json.str(item, "id"))) return Json.str(item, "name", id);
        }
        return "（已删除）" + id;
    }

    private String paramSetName(String id) {
        if (id == null || id.isEmpty()) return "不覆盖";
        for (int i = 0; i < paramSets().length(); i++) {
            JSONObject item = paramSets().optJSONObject(i);
            if (item != null && id.equals(Json.str(item, "id"))) return Json.str(item, "name", id);
        }
        return "（已删除）" + id;
    }

    private String channelLabel(String key) {
        return switch (key == null ? "off" : key) {
            case "browser" -> "浏览器";
            case "wechat" -> "微信";
            case "dingtalk" -> "钉钉";
            case "feishu" -> "飞书";
            case "custom_api" -> "自定义 API";
            default -> "关闭";
        };
    }

    private int indexOf(String[] values, String value) {
        for (int i = 0; i < values.length; i++) if (values[i].equals(value)) return i;
        return 0;
    }

    private void savePrefs(JSONObject patch, String okMessage) {
        task("正在保存…", api -> new QuestionModalClient(api).savePrefs(patch), response -> {
            String rejected = QuestionModalClient.rejectedText(response);
            if (!rejected.isEmpty()) notice("部分设置未生效", rejected);
            else toast(okMessage);
            load();
        }, e -> notice("保存失败", QuestionModalClient.friendlyError(e)));
    }

    // ---------------------------------------------------------------- 时间策略

    private void renderSchedules() {
        JSONObject current = Json.object(effective.opt("schedule"));
        JSONObject pauses = Json.object(effective.opt("pauses"));
        LinearLayout c = card(body);
        c.addView(ui.heading("按时段自动切换", 16));
        ui.gap(c, 6);
        if (current.length() == 0) {
            c.addView(ui.text("当前时刻没有命中任何时间策略 → 使用「运行参数 › 默认参数」。", 12, Ui.MUTED));
            c.addView(ui.text("如需按时间段自动切换（如夜间全自动、白天人工），添加一条即可。", 12, Ui.MUTED));
        } else {
            String scheduleId = Json.str(current, "id");
            JSONObject pause = Json.object(pauses.opt(scheduleId));
            String line = "当前时间命中「" + Json.str(current, "name", scheduleId) + "」";
            if (pause.length() > 0) {
                long remain = pause.optLong("remain", 0);
                line += "（暂停中，剩余 " + (remain / 60 + 1) + " 分钟）";
            }
            TextView hit = ui.text(line, 13, Ui.ACCENT);
            hit.setLineSpacing(ui.dp(2), 1);
            c.addView(hit);
        }
        ui.gap(c, 10);
        c.addView(ui.button("＋ 添加时间策略", "plus", true, v -> scheduleEditor(null)), new LinearLayout.LayoutParams(-1, ui.dp(44)));

        JSONArray list = schedules();
        if (list.length() == 0) {
            ui.gap(body, 4);
            TextView empty = ui.text("尚未配置时间策略 → 所有会话都使用默认参数运行。", 12, Ui.MUTED);
            empty.setGravity(android.view.Gravity.CENTER);
            ui.padding(empty, 10, 14);
            body.addView(empty);
            return;
        }
        int pauseMinutes = base.optInt("schedule_pause_min", 5);
        for (int i = 0; i < list.length(); i++) {
            JSONObject schedule = list.optJSONObject(i);
            if (schedule == null) continue;
            String id = Json.str(schedule, "id");
            String name = Json.str(schedule, "name", "未命名策略");
            String start = Json.str(schedule, "start", "00:00");
            String end = Json.str(schedule, "end", "23:59");
            boolean cross = crossMidnight(start, end);
            JSONObject pause = Json.object(pauses.opt(id));
            boolean paused = pause.length() > 0;

            LinearLayout card = card(body);
            LinearLayout head = ui.row();
            head.addView(ui.heading(name, 15), new LinearLayout.LayoutParams(0, -2, 1));
            if (paused) head.addView(badge("暂停中", Ui.WARNING, Ui.WARNING_BG));
            else if (current.length() > 0 && id.equals(Json.str(current, "id"))) head.addView(badge("当前生效", Ui.ACCENT, Ui.TINT));
            card.addView(head);
            ui.gap(card, 6);
            card.addView(ui.text("时段 " + start + " – " + end + (cross ? "（跨零点）" : "") + (paused ? " · 剩余 " + (pause.optLong("remain", 0) / 60 + 1) + " 分钟" : ""), 12, Ui.MUTED));
            card.addView(ui.text("参数组：" + paramSetName(Json.str(schedule, "param_set_id")) + " · 通知：" + profileName(Json.str(schedule, "notify_profile_id")), 12, Ui.MUTED));
            ui.gap(card, 10);
            LinearLayout actions = ui.row();
            actions.addView(ui.outlineButton(paused ? "恢复" : ("暂停 " + pauseMinutes + " 分钟"), null, v -> toggleSchedulePause(id, paused, pauseMinutes)),
                new LinearLayout.LayoutParams(0, -2, 1));
            ui.gapRow(actions, 8);
            actions.addView(ui.outlineButton("编辑", "edit", v -> scheduleEditor(schedule)), new LinearLayout.LayoutParams(0, -2, 1));
            ui.gapRow(actions, 8);
            actions.addView(ui.outlineButton("删除", null, v -> deleteSchedule(schedule)), new LinearLayout.LayoutParams(0, -2, 1));
            card.addView(actions);
        }
    }

    private boolean crossMidnight(String start, String end) {
        return secondsOf(start) > secondsOf(end);
    }

    private int secondsOf(String hhmm) {
        try {
            String[] parts = hhmm.split(":");
            int h = Integer.parseInt(parts[0].trim());
            int m = parts.length > 1 ? Integer.parseInt(parts[1].trim()) : 0;
            int s = parts.length > 2 ? Integer.parseInt(parts[2].trim()) : 0;
            return h * 3600 + m * 60 + s;
        } catch (Exception e) { return 0; }
    }

    private void toggleSchedulePause(String id, boolean paused, int minutes) {
        task(paused ? "正在恢复策略…" : "正在暂停策略…", api -> new QuestionModalClient(api).pauseSchedule(id, paused ? "resume" : "pause", minutes),
            r -> { toast(paused ? "已恢复该时间策略" : "已暂停该时间策略"); load(); });
    }

    private void deleteSchedule(JSONObject schedule) {
        String id = Json.str(schedule, "id");
        confirm("删除时间策略", "确定删除「" + Json.str(schedule, "name", id) + "」？删除后该时段将回落到默认参数。", () -> {
            task("正在删除时间策略…", api -> new QuestionModalClient(api).deleteSchedule(id),
                r -> { toast("已删除"); load(); });
        });
    }

    private void scheduleEditor(JSONObject existing) {
        boolean editing = existing != null;
        String id = editing ? Json.str(existing, "id") : "";
        String[] selectedParamSet = { editing ? Json.str(existing, "param_set_id") : "" };
        String[] selectedProfile = { editing ? Json.str(existing, "notify_profile_id") : "" };

        LinearLayout form = ui.column();
        ui.padding(form, 20, 8);
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setHint("策略名称（如：夜间值守）");
        name.setText(editing ? Json.str(existing, "name") : "");
        form.addView(fieldRow("名称", name));
        EditText start = new EditText(this);
        start.setSingleLine(true);
        start.setHint("22:00 或 22:00:00");
        start.setText(editing ? Json.str(existing, "start", "00:00") : "22:00");
        form.addView(fieldRow("开始时间（HH:MM[:SS]）", start));
        EditText end = new EditText(this);
        end.setSingleLine(true);
        end.setHint("08:00 或 08:00:00");
        end.setText(editing ? Json.str(existing, "end", "23:59") : "08:00");
        form.addView(fieldRow("结束时间（HH:MM[:SS]，小于开始即跨零点）", end));

        LinearLayout paramRow = ui.column();
        ui.gap(paramRow, 4);
        paramRow.addView(ui.text("参数组", 12, Ui.MUTED));
        MaterialButton paramBtn = ui.outlineButton(paramSetName(selectedParamSet[0]), "chevronDown", null);
        paramBtn.setOnClickListener(v -> {
            ArrayList<String> ids = new ArrayList<>(), labels = new ArrayList<>();
            ids.add(""); labels.add("不覆盖参数");
            for (int i = 0; i < paramSets().length(); i++) {
                JSONObject item = paramSets().optJSONObject(i);
                if (item == null) continue;
                ids.add(Json.str(item, "id")); labels.add(Json.str(item, "name", "未命名参数组"));
            }
            pick("选择参数组", labels, Math.max(0, ids.indexOf(selectedParamSet[0])), which -> {
                selectedParamSet[0] = ids.get(which);
                paramBtn.setText(paramSetName(selectedParamSet[0]));
            });
        });
        paramRow.addView(paramBtn, new LinearLayout.LayoutParams(-1, ui.dp(40)));
        ui.gap(paramRow, 10);
        form.addView(paramRow);

        LinearLayout profileRow = ui.column();
        ui.gap(profileRow, 4);
        profileRow.addView(ui.text("通知配置", 12, Ui.MUTED));
        MaterialButton profileBtn = ui.outlineButton(profileName(selectedProfile[0]), "chevronDown", null);
        profileBtn.setOnClickListener(v -> {
            ArrayList<String> ids = new ArrayList<>(), labels = new ArrayList<>();
            ids.add(""); labels.add("不覆盖通知");
            for (int i = 0; i < profiles().length(); i++) {
                JSONObject item = profiles().optJSONObject(i);
                if (item == null) continue;
                ids.add(Json.str(item, "id")); labels.add(Json.str(item, "name", "未命名通知配置"));
            }
            pick("选择通知配置", labels, Math.max(0, ids.indexOf(selectedProfile[0])), which -> {
                selectedProfile[0] = ids.get(which);
                profileBtn.setText(profileName(selectedProfile[0]));
            });
        });
        profileRow.addView(profileBtn, new LinearLayout.LayoutParams(-1, ui.dp(40)));
        ui.gap(profileRow, 4);
        form.addView(profileRow);
        form.addView(ui.text("时段左闭右开 [开始, 结束)；命中策略时按策略引用的参数与通知运行。", 11, Ui.MUTED));

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
            .setTitle(editing ? "编辑时间策略" : "添加时间策略")
            .setView(wrapScroll(form))
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", null)
            .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String startText = start.getText().toString().trim();
            String endText = end.getText().toString().trim();
            if (!validTime(startText) || !validTime(endText)) { toast("时间格式应为 HH:MM 或 HH:MM:SS"); return; }
            JSONObject body = Json.obj("name", name.getText().toString().trim(), "start", startText, "end", endText,
                "param_set_id", selectedParamSet[0], "notify_profile_id", selectedProfile[0]);
            if (!id.isEmpty()) Json.put(body, "id", id);
            dialog.dismiss();
            task("正在保存时间策略…", api -> new QuestionModalClient(api).saveSchedule(body),
                r -> { toast(editing ? "策略已保存" : "策略已添加"); load(); });
        }));
        dialog.show();
    }

    private boolean validTime(String value) {
        return value != null && value.matches("^([01]\\d|2[0-3]):[0-5]\\d(:[0-5]\\d)?$");
    }

    private LinearLayout fieldRow(String label, View input) {
        LinearLayout box = ui.column();
        ui.gap(box, 4);
        box.addView(ui.text(label, 12, Ui.MUTED));
        box.addView(input);
        ui.gap(box, 10);
        return box;
    }

    private android.widget.ScrollView wrapScroll(View content) {
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(content);
        return scroll;
    }

    // ---------------------------------------------------------------- 运行参数

    private void renderParams() {
        ArrayList<String> subs = new ArrayList<>(List.of("默认参数", "问卷参数组", "通知配置", "自定义 API", "行为参数", "提示词", "备份恢复"));
        addChips(subs, subTab, index -> {
            if (index == subTab) return;
            subTab = index;
            render();
        });
        switch (subTab) {
            case 0 -> renderDefaults();
            case 1 -> renderParamSets();
            case 2 -> renderNotifyProfiles();
            case 3 -> renderCustomApi();
            case 4 -> renderBehavior();
            case 5 -> renderTemplates();
            default -> renderBackups();
        }
    }

    // ── 默认参数 ──

    private void renderDefaults() {
        JSONObject c = base;
        LinearLayout card = card(body);
        card.addView(ui.heading("默认参数", 16));
        ui.gap(card, 6);
        card.addView(ui.text("所有时间策略都未命中时生效的全局参数。在此页保存会立即对全部会话生效。", 11, Ui.MUTED));
        ui.gap(card, 12);

        Spinner mode = select(card, "默认答题模式", List.of(MODE_LABELS), indexOf(MODE_VALUES, Json.str(c, "mode", "manual")));
        Spinner skip = select(card, "跳过方式", List.of(SKIP_LABELS), indexOf(SKIP_VALUES, Json.str(c, "skip_mode", "per_question")));

        LinearLayout modelRow = ui.row();
        modelRow.setPadding(0, ui.dp(4), 0, ui.dp(4));
        modelRow.addView(ui.text("默认模型", 13, Ui.INK), new LinearLayout.LayoutParams(0, -2, 1));
        MaterialButton modelBtn = ui.outlineButton(QuestionModalClient.modelLabel(modelOptions, defModel), "chevronDown", null);
        modelBtn.setOnClickListener(v -> modelPicker(defModel, selected -> {
            defModel = selected;
            modelBtn.setText(QuestionModalClient.modelLabel(modelOptions, defModel));
        }));
        modelBtn.setCornerRadius(ui.dp(14));
        modelBtn.setTextSize(12);
        modelRow.addView(modelBtn, new LinearLayout.LayoutParams(-2, ui.dp(38)));
        card.addView(modelRow);

        LinearLayout tplRow = ui.row();
        tplRow.setPadding(0, ui.dp(4), 0, ui.dp(8));
        tplRow.addView(ui.text("提示词模板", 13, Ui.INK), new LinearLayout.LayoutParams(0, -2, 1));
        MaterialButton tplBtn = ui.outlineButton(templateName(defTemplate), "chevronDown", null);
        tplBtn.setOnClickListener(v -> templatePicker(defTemplate, selected -> {
            defTemplate = selected;
            tplBtn.setText(templateName(defTemplate));
        }));
        tplBtn.setCornerRadius(ui.dp(14));
        tplBtn.setTextSize(12);
        tplRow.addView(tplBtn, new LinearLayout.LayoutParams(-2, ui.dp(38)));
        card.addView(tplRow);

        LinearLayout profileRow = ui.row();
        profileRow.setPadding(0, ui.dp(4), 0, ui.dp(4));
        profileRow.addView(ui.text("通知方式引用", 13, Ui.INK), new LinearLayout.LayoutParams(0, -2, 1));
        MaterialButton profileBtn = ui.outlineButton(defNotifyProfile.isEmpty() ? "关闭（不通知）" : profileName(defNotifyProfile), "chevronDown", null);
        profileBtn.setOnClickListener(v -> {
            ArrayList<String> ids = new ArrayList<>(), labels = new ArrayList<>();
            ids.add(""); labels.add("关闭（不通知）");
            for (int i = 0; i < profiles().length(); i++) {
                JSONObject item = profiles().optJSONObject(i);
                if (item == null) continue;
                ids.add(Json.str(item, "id")); labels.add(Json.str(item, "name", "未命名通知配置"));
            }
            pick("通知方式引用", labels, Math.max(0, ids.indexOf(defNotifyProfile)), which -> {
                defNotifyProfile = ids.get(which);
                profileBtn.setText(defNotifyProfile.isEmpty() ? "关闭（不通知）" : profileName(defNotifyProfile));
            });
        });
        profileBtn.setCornerRadius(ui.dp(14));
        profileBtn.setTextSize(12);
        profileRow.addView(profileBtn, new LinearLayout.LayoutParams(-2, ui.dp(38)));
        card.addView(profileRow);
        ui.gap(card, 4);
        card.addView(ui.text("引用「通知配置」中已配置的通知策略；时间策略自身引用时优先，未选择即关闭。", 11, Ui.MUTED));
        ui.gap(card, 10);

        CheckBox context = check(card, "携带上下文（附带上次决策与会话历史）", c.optBoolean("with_context", false));
        CheckBox parallel = check(card, "并行分析各题", c.optBoolean("parallel", false));
        CheckBox gate = check(card, "未作答时拦截翻页/提交", c.optBoolean("gate_unsaved", true));
        CheckBox showBadge = check(card, "显示 AI 推荐标记", c.optBoolean("show_recommend_badge", true));
        CheckBox highlight = check(card, "高亮推荐项底色", c.optBoolean("highlight_recommended", false));
        CheckBox numbering = check(card, "选项自动编号", c.optBoolean("auto_number_options", true));
        CheckBox fallback = check(card, "缺题干时显示「第 N 题」", c.optBoolean("fallback_title", true));

        Spinner badgePos = select(card, "推荐徽章位置", List.of("左侧", "右侧"), "right".equals(Json.str(c, "badge_position", "left")) ? 1 : 0);
        Spinner badgeStyle = select(card, "徽章外观", List.of("方角", "圆角"), "round".equals(Json.str(c, "badge_style", "rect")) ? 1 : 0);

        EditText slow = field(card, "题级计时提示（秒，0 关闭，0–600）", String.valueOf(c.optInt("slow_question_sec", 60)), false);
        slow.setInputType(InputType.TYPE_CLASS_NUMBER);

        ui.gap(card, 8);
        card.addView(ui.button("保存默认参数", "check", true, v -> {
            JSONObject patch = new JSONObject();
            Json.put(patch, "mode", MODE_VALUES[mode.getSelectedItemPosition()]);
            Json.put(patch, "skip_mode", SKIP_VALUES[skip.getSelectedItemPosition()]);
            Json.put(patch, "model_id", defModel);
            Json.put(patch, "template_id", defTemplate);
            Json.put(patch, "notify_profile_id", defNotifyProfile);
            Json.put(patch, "with_context", context.isChecked());
            Json.put(patch, "parallel", parallel.isChecked());
            Json.put(patch, "gate_unsaved", gate.isChecked());
            Json.put(patch, "show_recommend_badge", showBadge.isChecked());
            Json.put(patch, "highlight_recommended", highlight.isChecked());
            Json.put(patch, "auto_number_options", numbering.isChecked());
            Json.put(patch, "fallback_title", fallback.isChecked());
            Json.put(patch, "badge_position", badgePos.getSelectedItemPosition() == 1 ? "right" : "left");
            Json.put(patch, "badge_style", badgeStyle.getSelectedItemPosition() == 1 ? "round" : "rect");
            try {
                int seconds = Integer.parseInt(slow.getText().toString().trim());
                if (seconds < 0 || seconds > 600) { toast("题级计时提示应在 0–600 秒之间"); return; }
                Json.put(patch, "slow_question_sec", seconds);
            } catch (NumberFormatException e) { toast("题级计时提示需为数字"); return; }
            savePrefs(patch, "默认参数已保存，立即对全部会话生效");
        }), new LinearLayout.LayoutParams(-1, ui.dp(46)));
    }

    // ── 问卷参数组 ──

    private void renderParamSets() {
        LinearLayout head = card(body);
        head.addView(ui.heading("问卷参数组", 16));
        ui.gap(head, 6);
        head.addView(ui.text("具名的参数组合（如「夜间全自动」），供时间策略按时间段引用。", 11, Ui.MUTED));
        ui.gap(head, 10);
        head.addView(ui.button("＋ 新建问卷参数组", "plus", true, v -> paramSetEditor(null)), new LinearLayout.LayoutParams(-1, ui.dp(44)));

        JSONArray list = paramSets();
        if (list.length() == 0) {
            body.addView(ui.text("尚未创建参数组。", 12, Ui.MUTED));
            return;
        }
        for (int i = 0; i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if (item == null) continue;
            String id = Json.str(item, "id");
            JSONObject params = Json.object(item.opt("params"));
            JSONArray usedBy = Json.array(item.opt("used_by"));
            LinearLayout card = card(body);
            LinearLayout top = ui.row();
            top.addView(ui.heading(Json.str(item, "name", "未命名参数组"), 15), new LinearLayout.LayoutParams(0, -2, 1));
            top.addView(badge(usedBy.length() > 0 ? "被 " + usedBy.length() + " 条策略引用" : "未被引用",
                usedBy.length() > 0 ? Ui.WARNING : Ui.MUTED, usedBy.length() > 0 ? Ui.WARNING_BG : Ui.SOFT));
            card.addView(top);
            ui.gap(card, 6);
            card.addView(ui.text(paramSetSummary(params), 12, Ui.MUTED));
            ui.gap(card, 10);
            LinearLayout actions = ui.row();
            actions.addView(ui.outlineButton("编辑", "edit", v -> paramSetEditor(item)), new LinearLayout.LayoutParams(0, -2, 1));
            ui.gapRow(actions, 8);
            actions.addView(ui.outlineButton("删除", null, v -> deleteParamSet(item)), new LinearLayout.LayoutParams(0, -2, 1));
            card.addView(actions);
        }
    }

    private String paramSetSummary(JSONObject params) {
        if (params.length() == 0) return "未设置任何参数（不覆盖默认）";
        ArrayList<String> parts = new ArrayList<>();
        if (params.has("mode")) parts.add("模式：" + MODE_LABELS[indexOf(MODE_VALUES, Json.str(params, "mode"))]);
        if (params.has("model_id")) parts.add("模型：" + QuestionModalClient.modelLabel(modelOptions, Json.str(params, "model_id")));
        if (params.has("template_id")) parts.add("模板：" + templateName(Json.str(params, "template_id")));
        if (params.has("with_context")) parts.add("上下文：" + (params.optBoolean("with_context") ? "开" : "关"));
        if (params.has("parallel")) parts.add("并行：" + (params.optBoolean("parallel") ? "开" : "关"));
        return String.join(" · ", parts);
    }

    private void deleteParamSet(JSONObject item) {
        String id = Json.str(item, "id"), name = Json.str(item, "name", id);
        confirm("删除参数组", "确定删除「" + name + "」？删除后不可恢复。", () -> {
            task("正在删除参数组…", api -> new QuestionModalClient(api).deleteParamSet(id, false), r -> {
                toast("已删除参数组");
                load();
            }, e -> {
                if (e instanceof ApiClient.ApiException a && a.status == 409) {
                    confirm("该参数组正被引用", a.getMessage() + "\n\n仍要强制删除并清空这些策略的引用吗？", () -> {
                        task("正在强制删除参数组…", api -> new QuestionModalClient(api).deleteParamSet(id, true), r -> {
                            JSONArray cleared = Json.array(r.opt("cleared_in"));
                            toast("已删除" + (cleared.length() > 0 ? "，并清空了 " + cleared.length() + " 条策略的引用" : ""));
                            load();
                        });
                    });
                } else showError(e);
            });
        });
    }

    private void paramSetEditor(JSONObject existing) {
        boolean editing = existing != null;
        String id = editing ? Json.str(existing, "id") : "";
        JSONObject params = Json.object(editing ? existing.opt("params") : null);
        final String[] model = { Json.str(params, "model_id") };
        final String[] template = { Json.str(params, "template_id") };

        LinearLayout form = ui.column();
        ui.padding(form, 20, 8);
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setHint("参数组名称（如：夜间全自动）");
        name.setText(editing ? Json.str(existing, "name") : "");
        form.addView(fieldRow("名称", name));

        Spinner mode = select(form, "答题模式", List.of("不覆盖", "人工", "只用推荐", "自动分析"),
            params.has("mode") ? indexOf(MODE_VALUES, Json.str(params, "mode")) + 1 : 0);

        LinearLayout modelBox = ui.column();
        ui.gap(modelBox, 4);
        modelBox.addView(ui.text("默认模型", 12, Ui.MUTED));
        MaterialButton modelBtn = ui.outlineButton(QuestionModalClient.modelLabel(modelOptions, model[0]), "chevronDown", null);
        modelBtn.setOnClickListener(v -> modelPicker(model[0], selected -> {
            model[0] = selected;
            modelBtn.setText(QuestionModalClient.modelLabel(modelOptions, model[0]));
        }));
        modelBox.addView(modelBtn, new LinearLayout.LayoutParams(-1, ui.dp(40)));
        ui.gap(modelBox, 10);
        form.addView(modelBox);

        LinearLayout tplBox = ui.column();
        ui.gap(tplBox, 4);
        tplBox.addView(ui.text("提示词模板", 12, Ui.MUTED));
        MaterialButton tplBtn = ui.outlineButton(templateName(template[0]), "chevronDown", null);
        tplBtn.setOnClickListener(v -> templatePicker(template[0], selected -> {
            template[0] = selected;
            tplBtn.setText(templateName(template[0]));
        }));
        tplBox.addView(tplBtn, new LinearLayout.LayoutParams(-1, ui.dp(40)));
        ui.gap(tplBox, 10);
        form.addView(tplBox);

        Spinner context = select(form, "携带上下文", List.of("不覆盖", "开启", "关闭"),
            params.has("with_context") ? (params.optBoolean("with_context") ? 1 : 2) : 0);
        Spinner parallel = select(form, "并行分析各题", List.of("不覆盖", "开启", "关闭"),
            params.has("parallel") ? (params.optBoolean("parallel") ? 1 : 2) : 0);

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
            .setTitle(editing ? "编辑问卷参数组" : "新建问卷参数组")
            .setView(wrapScroll(form))
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", null)
            .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            JSONObject out = new JSONObject();
            if (mode.getSelectedItemPosition() > 0) Json.put(out, "mode", MODE_VALUES[mode.getSelectedItemPosition() - 1]);
            if (!model[0].isEmpty()) Json.put(out, "model_id", model[0]);
            if (!template[0].isEmpty()) Json.put(out, "template_id", template[0]);
            if (context.getSelectedItemPosition() > 0) Json.put(out, "with_context", context.getSelectedItemPosition() == 1);
            if (parallel.getSelectedItemPosition() > 0) Json.put(out, "parallel", parallel.getSelectedItemPosition() == 1);
            String nameText = name.getText().toString().trim();
            if (nameText.isEmpty()) { toast("名称不能为空"); return; }
            JSONObject body = Json.obj("name", nameText, "params", out);
            if (!id.isEmpty()) Json.put(body, "id", id);
            dialog.dismiss();
            task("正在保存参数组…", api -> new QuestionModalClient(api).saveParamSet(body),
                r -> { toast(editing ? "参数组已保存" : "参数组已创建"); load(); });
        }));
        dialog.show();
    }

    // ── 通知配置 ──

    private void renderNotifyProfiles() {
        LinearLayout head = card(body);
        head.addView(ui.heading("通知配置", 16));
        ui.gap(head, 6);
        head.addView(ui.text("具名的「PC 端 + 后台」渠道组合，供默认参数与时间策略引用。合同一场景只走一个渠道。", 11, Ui.MUTED));
        ui.gap(head, 10);
        head.addView(ui.button("＋ 新建通知配置", "plus", true, v -> notifyProfileEditor(null)), new LinearLayout.LayoutParams(-1, ui.dp(44)));

        JSONArray list = profiles();
        if (list.length() == 0) {
            body.addView(ui.text("尚未创建通知配置。", 12, Ui.MUTED));
        }
        for (int i = 0; i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if (item == null) continue;
            JSONObject ch = Json.object(item.opt("channels"));
            JSONArray usedBy = Json.array(item.opt("used_by"));
            LinearLayout card = card(body);
            LinearLayout top = ui.row();
            top.addView(ui.heading(Json.str(item, "name", "未命名通知配置"), 15), new LinearLayout.LayoutParams(0, -2, 1));
            top.addView(badge(usedBy.length() > 0 ? "被 " + usedBy.length() + " 处引用" : "未被引用",
                usedBy.length() > 0 ? Ui.WARNING : Ui.MUTED, usedBy.length() > 0 ? Ui.WARNING_BG : Ui.SOFT));
            card.addView(top);
            ui.gap(card, 6);
            card.addView(ui.text("PC 端：" + channelLabel(Json.str(ch, "pc", "off")) + " · 后台运行：" + channelLabel(Json.str(ch, "bg", "off")), 12, Ui.MUTED));
            ui.gap(card, 10);
            LinearLayout actions = ui.row();
            actions.addView(ui.outlineButton("编辑", "edit", v -> notifyProfileEditor(item)), new LinearLayout.LayoutParams(0, -2, 1));
            ui.gapRow(actions, 8);
            actions.addView(ui.outlineButton("删除", null, v -> deleteNotifyProfile(item)), new LinearLayout.LayoutParams(0, -2, 1));
            card.addView(actions);
        }

        // Channel availability + tests (mirrors the console's channels panel).
        LinearLayout channelsCard = card(body);
        channelsCard.addView(ui.heading("通知渠道状态", 16));
        ui.gap(channelsCard, 6);
        channelsCard.addView(ui.text("渠道可用性取决于宿主配置；测试成功（delivered=true）才会允许该渠道投递。", 11, Ui.MUTED));
        if (channels.length() == 0) {
            ui.gap(channelsCard, 8);
            channelsCard.addView(ui.text("未取到渠道状态，请下拉刷新。", 12, Ui.MUTED));
        }
        for (int i = 0; i < channels.length(); i++) {
            JSONObject ch = channels.optJSONObject(i);
            if (ch == null) continue;
            String key = Json.str(ch, "channel");
            if ("off".equals(key)) continue;
            LinearLayout row = ui.row();
            row.setPadding(0, ui.dp(8), 0, ui.dp(8));
            LinearLayout words = ui.column();
            words.addView(ui.text(Json.str(ch, "label", channelLabel(key)), 13, Ui.INK));
            boolean ready = ch.optBoolean("ready", false);
            String reason = Json.str(ch, "reason");
            JSONObject lastTest = Json.object(ch.opt("last_test"));
            StringBuilder meta = new StringBuilder(ready ? "可用" : ("不可用：" + (reason.isEmpty() ? "缺少配置" : reason)));
            if (lastTest.length() > 0) {
                meta.append(" · 上次测试 ").append(Json.str(lastTest, "at_text", ""))
                    .append(lastTest.optBoolean("delivered", false) ? " 成功" : " 失败");
                String error = Json.str(lastTest, "error");
                if (!error.isEmpty()) meta.append("（").append(error).append("）");
            }
            TextView detail = ui.text(meta.toString(), 11, ready ? Ui.MUTED : Ui.WARNING);
            detail.setLineSpacing(ui.dp(2), 1);
            words.addView(detail);
            row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(ui.outlineButton("测试", null, v -> testChannel(ch)), new LinearLayout.LayoutParams(ui.dp(72), ui.dp(36)));
            channelsCard.addView(row);
        }
    }

    private void testChannel(JSONObject channel) {
        String key = Json.str(channel, "channel");
        task("正在测试「" + channelLabel(key) + "」…", api -> new QuestionModalClient(api).notifyTest(key), result -> {
            boolean ok = result.optBoolean("delivered", false);
            String detail = ok ? Json.str(result, "note", "发送成功")
                : (Json.str(result, "error", "发送失败"));
            notice(ok ? "测试成功" : "测试失败", channelLabel(key) + "：" + detail);
            load();
        }, e -> notice("测试失败", QuestionModalClient.friendlyError(e)));
    }

    private void deleteNotifyProfile(JSONObject item) {
        String id = Json.str(item, "id"), name = Json.str(item, "name", id);
        confirm("删除通知配置", "确定删除「" + name + "」？删除后不可恢复。", () -> {
            task("正在删除通知配置…", api -> new QuestionModalClient(api).deleteNotifyProfile(id, false), r -> {
                toast("已删除通知配置");
                load();
            }, e -> {
                if (e instanceof ApiClient.ApiException a && a.status == 409) {
                    confirm("该通知配置正被引用", a.getMessage() + "\n\n仍要强制删除并清空这些位置的引用吗？", () -> {
                        task("正在强制删除通知配置…", api -> new QuestionModalClient(api).deleteNotifyProfile(id, true), r -> {
                            JSONArray cleared = Json.array(r.opt("cleared_in"));
                            toast("已删除" + (cleared.length() > 0 ? "，并清空了 " + cleared.length() + " 处引用" : ""));
                            load();
                        });
                    });
                } else showError(e);
            });
        });
    }

    private void notifyProfileEditor(JSONObject existing) {
        boolean editing = existing != null;
        String id = editing ? Json.str(existing, "id") : "";
        JSONObject ch = Json.object(editing ? existing.opt("channels") : null);
        LinearLayout form = ui.column();
        ui.padding(form, 20, 8);
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setHint("配置名称（如：值班号通知）");
        name.setText(editing ? Json.str(existing, "name") : "");
        form.addView(fieldRow("名称", name));

        ArrayList<String> pcLabels = new ArrayList<>(), bgLabels = new ArrayList<>();
        for (String label : PC_CHANNEL_LABELS) pcLabels.add(label);
        for (String label : BG_CHANNEL_LABELS) bgLabels.add(label);
        Spinner pc = select(form, "PC 端打开时提醒频道", pcLabels, indexOf(PC_CHANNELS, Json.str(ch, "pc", "off")));
        Spinner bg = select(form, "后台运行时提醒频道", bgLabels, indexOf(BG_CHANNELS, Json.str(ch, "bg", "off")));
        form.addView(ui.text("页面已不在时浏览器通知不可达，故后台场景不提供「浏览器」选项。", 11, Ui.MUTED));

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
            .setTitle(editing ? "编辑通知配置" : "新建通知配置")
            .setView(wrapScroll(form))
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", null)
            .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String nameText = name.getText().toString().trim();
            if (nameText.isEmpty()) { toast("名称不能为空"); return; }
            JSONObject channelsOut = Json.obj("pc", PC_CHANNELS[pc.getSelectedItemPosition()], "bg", BG_CHANNELS[bg.getSelectedItemPosition()]);
            JSONObject body = Json.obj("name", nameText, "channels", channelsOut);
            if (!id.isEmpty()) Json.put(body, "id", id);
            dialog.dismiss();
            task("正在保存通知配置…", api -> new QuestionModalClient(api).saveNotifyProfile(body),
                r -> { toast(editing ? "通知配置已保存" : "通知配置已创建"); load(); });
        }));
        dialog.show();
    }

    // ── 自定义 API ──

    private void renderCustomApi() {
        JSONObject c = base;
        LinearLayout card = card(body);
        card.addView(ui.heading("自定义 API 通知", 16));
        ui.gap(card, 6);
        card.addView(ui.text("把通知发到自建 HTTP 端点，可在通知配置里作为 PC / 后台任一场景的渠道。", 11, Ui.MUTED));
        ui.gap(card, 10);

        CheckBox enabled = check(card, "启用自定义 API 渠道", c.optBoolean("custom_api_enabled", false));
        EditText url = field(card, "请求地址（可用 {{title}} {{content}} {{count}} {{stamp}} 占位符）", Json.str(c, "custom_api_url"), false);
        Spinner method = select(card, "请求方法", List.of("POST（JSON body）", "GET（Query 参数）"),
            "get_query".equals(Json.str(c, "custom_api_method", "post_json")) ? 1 : 0);
        Spinner mode = select(card, "参数模式", List.of("基础参数行", "高级模式（自己写完整 body 模板）"),
            "advanced".equals(Json.str(c, "custom_api_mode", "basic")) ? 1 : 0);

        // Parameter rows: [{key, value, required}]
        ArrayList<JSONObject> rows = new ArrayList<>();
        JSONArray saved = Json.array(c.opt("custom_api_params"));
        for (int i = 0; i < saved.length(); i++) {
            JSONObject row = saved.optJSONObject(i);
            if (row != null) rows.add(row);
        }
        LinearLayout rowsBox = ui.column();
        card.addView(ui.text("请求参数行", 12, Ui.MUTED));
        ui.gap(card, 4);
        card.addView(rowsBox);
        Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            rowsBox.removeAllViews();
            for (int i = 0; i < rows.size(); i++) {
                final int index = i;
                JSONObject row = rows.get(i);
                LinearLayout line = ui.row();
                EditText keyField = new EditText(this);
                keyField.setSingleLine(true);
                keyField.setHint("参数名");
                keyField.setText(Json.str(row, "key"));
                EditText valueField = new EditText(this);
                valueField.setSingleLine(true);
                valueField.setHint("参数值");
                valueField.setText(Json.str(row, "value"));
                keyField.addTextChangedListener(new SimpleWatcher(text -> Json.put(row, "key", text)));
                valueField.addTextChangedListener(new SimpleWatcher(text -> Json.put(row, "value", text)));
                line.addView(keyField, new LinearLayout.LayoutParams(0, ui.dp(42), 1));
                ui.gapRow(line, 6);
                line.addView(valueField, new LinearLayout.LayoutParams(0, ui.dp(42), 1));
                CheckBox required = new CheckBox(this);
                required.setText("必填");
                required.setTextColor(Ui.INK);
                required.setChecked(row.optBoolean("required", false));
                required.setOnCheckedChangeListener((b, on) -> Json.put(row, "required", on));
                line.addView(required);
                line.addView(ui.iconButton("删除此行", "close", v -> { rows.remove(index); rebuild[0].run(); }),
                    new LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)));
                rowsBox.addView(line);
            }
            if (rows.size() < 20) {
                rowsBox.addView(ui.link("＋ 新增参数行", Ui.ACCENT, v -> {
                    rows.add(Json.obj("key", "", "value", "", "required", false));
                    rebuild[0].run();
                }));
            }
        };
        rebuild[0].run();

        EditText body = field(card, "body 模板（高级模式，可用 {{title}} {{content}} {{count}} {{stamp}}）", Json.str(c, "custom_api_body"), true);
        boolean tokenSet = c.optBoolean("custom_api_token_set", false) || !Json.str(c, "custom_api_token").isEmpty();
        EditText token = field(card, tokenSet ? "Token（已设置，留空则不修改）" : "Token（可选）", "", false);
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        Spinner tokenPos = select(card, "Token 位置", List.of("不发送", "Authorization: Bearer", "Query 参数"),
            indexOf(new String[]{"none", "bearer", "query"}, Json.str(c, "custom_api_token_pos", "none")));

        ui.gap(card, 8);
        card.addView(ui.button("保存自定义 API 配置", "check", true, v -> {
            JSONObject patch = new JSONObject();
            Json.put(patch, "custom_api_enabled", enabled.isChecked());
            Json.put(patch, "custom_api_url", url.getText().toString().trim());
            Json.put(patch, "custom_api_method", method.getSelectedItemPosition() == 1 ? "get_query" : "post_json");
            Json.put(patch, "custom_api_mode", mode.getSelectedItemPosition() == 1 ? "advanced" : "basic");
            JSONArray outRows = new JSONArray();
            for (JSONObject row : rows) {
                String key = Json.str(row, "key").trim();
                if (key.isEmpty()) continue;
                outRows.put(Json.obj("key", key, "value", Json.str(row, "value"), "required", row.optBoolean("required", false)));
            }
            Json.put(patch, "custom_api_params", outRows);
            Json.put(patch, "custom_api_body", body.getText().toString());
            String tokenText = token.getText().toString();
            if (!tokenText.isEmpty()) Json.put(patch, "custom_api_token", tokenText);
            Json.put(patch, "custom_api_token_pos", new String[]{"none", "bearer", "query"}[tokenPos.getSelectedItemPosition()]);
            savePrefs(patch, "自定义 API 配置已保存");
        }), new LinearLayout.LayoutParams(-1, ui.dp(46)));
    }

    // ── 行为参数 ──

    private void renderBehavior() {
        LinearLayout card = card(body);
        card.addView(ui.heading("行为参数", 16));
        ui.gap(card, 6);
        card.addView(ui.text("全局行为参数，不随时段变化，对全部会话统一生效。", 11, Ui.MUTED));
        ui.gap(card, 10);

        choiceRow(card, "单题分析超时", secondsLabel(behaviorTimeout), new int[]{30, 60, 120, 300, 600},
            new String[]{"30 秒", "60 秒", "120 秒（默认）", "300 秒", "600 秒"}, behaviorTimeout, value -> behaviorTimeout = value);
        choiceRow(card, "等待提示阈值", secondsLabel(behaviorWaitHint), new int[]{30, 60, 120, 180, 300},
            new String[]{"30 秒", "60 秒", "120 秒", "180 秒（默认）", "300 秒"}, behaviorWaitHint, value -> behaviorWaitHint = value);
        choiceRow(card, "拦截记录", behaviorGateLog <= 0 ? "不保留" : "最近 " + behaviorGateLog + " 条", new int[]{0, 50, 200, 500, 1000},
            new String[]{"不保留", "最近 50 条", "最近 200 条（默认）", "最近 500 条", "最近 1000 条"}, behaviorGateLog, value -> behaviorGateLog = value);
        choiceRow(card, "暂停时长", behaviorPause + " 分钟", new int[]{5, 10, 30, 60, 120},
            new String[]{"5 分钟", "10 分钟", "30 分钟", "1 小时", "2 小时"}, behaviorPause, value -> behaviorPause = value);
        choiceRow(card, "挂起自动释放", behaviorRelease <= 0 ? "关闭（不自动释放）" : releaseLabel(behaviorRelease),
            new int[]{0, 1800, 3600, 14400, 28800},
            new String[]{"关闭", "30 分钟（默认）", "1 小时", "4 小时", "8 小时"}, behaviorRelease, value -> behaviorRelease = value);

        ui.gap(card, 12);
        card.addView(ui.button("保存行为参数", "check", true, v -> {
            JSONObject patch = new JSONObject();
            Json.put(patch, "model_timeout_sec", behaviorTimeout);
            Json.put(patch, "wait_hint_sec", behaviorWaitHint);
            Json.put(patch, "gate_log_limit", behaviorGateLog);
            Json.put(patch, "schedule_pause_min", behaviorPause);
            Json.put(patch, "release_after_sec", behaviorRelease);
            savePrefs(patch, "行为参数已保存");
        }), new LinearLayout.LayoutParams(-1, ui.dp(46)));
    }

    private String secondsLabel(int value) {
        if (value == 120) return "120 秒（默认）";
        if (value == 180) return "180 秒（默认）";
        return value + " 秒";
    }

    private String releaseLabel(int value) {
        return switch (value) {
            case 3600 -> "1 小时";
            case 14400 -> "4 小时";
            case 28800 -> "8 小时";
            default -> "30 分钟（默认）";
        };
    }

    private void choiceRow(LinearLayout card, String label, String currentText, int[] values, String[] labels, int current, java.util.function.IntConsumer onPick) {
        LinearLayout row = ui.row();
        row.setPadding(0, ui.dp(4), 0, ui.dp(4));
        row.addView(ui.text(label, 13, Ui.INK), new LinearLayout.LayoutParams(0, -2, 1));
        MaterialButton button = ui.outlineButton(currentText, "chevronDown", v -> {
            int checked = 0;
            for (int i = 0; i < values.length; i++) if (values[i] == current) checked = i;
            new MaterialAlertDialogBuilder(this).setTitle(label)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    d.dismiss();
                    onPick.accept(values[which]);
                    render();
                }).setNegativeButton("取消", null).show();
        });
        button.setCornerRadius(ui.dp(14));
        button.setTextSize(12);
        row.addView(button, new LinearLayout.LayoutParams(-2, ui.dp(38)));
        card.addView(row);
    }

    // ── 提示词 ──

    private void renderTemplates() {
        LinearLayout head = card(body);
        head.addView(ui.heading("提示词模板库", 16));
        ui.gap(head, 6);
        head.addView(ui.text("模板库全局共享；内置模板不可删除（可编辑覆盖，删除自定义覆盖后恢复出厂）。", 11, Ui.MUTED));
        ui.gap(head, 10);
        head.addView(ui.button("＋ 新建模板", "plus", true, v -> templateEditor(null)), new LinearLayout.LayoutParams(-1, ui.dp(44)));

        for (int i = 0; i < templates.length(); i++) {
            JSONObject tpl = templates.optJSONObject(i);
            if (tpl == null) continue;
            LinearLayout card = card(body);
            LinearLayout top = ui.row();
            top.addView(ui.heading(Json.str(tpl, "name", "未命名模板"), 15), new LinearLayout.LayoutParams(0, -2, 1));
            if (tpl.optBoolean("builtin", false)) top.addView(badge("内置", Ui.MUTED, Ui.SOFT));
            card.addView(top);
            ui.gap(card, 6);
            String system = Json.str(tpl, "system");
            String preview = system.length() > 90 ? system.substring(0, 90) + "…" : system;
            if (!preview.isEmpty()) {
                TextView p = ui.text(preview.replace("\n", " "), 12, Ui.MUTED);
                p.setMaxLines(2);
                p.setEllipsize(TextUtils.TruncateAt.END);
                card.addView(p);
            }
            ui.gap(card, 10);
            LinearLayout actions = ui.row();
            actions.addView(ui.outlineButton("编辑", "edit", v -> templateEditor(tpl)), new LinearLayout.LayoutParams(0, -2, 1));
            if (!tpl.optBoolean("builtin", false)) {
                ui.gapRow(actions, 8);
                actions.addView(ui.outlineButton("删除", null, v -> deleteTemplate(tpl)), new LinearLayout.LayoutParams(0, -2, 1));
            }
            card.addView(actions);
        }
    }

    private void deleteTemplate(JSONObject tpl) {
        String id = Json.str(tpl, "id");
        confirm("删除模板", "确定删除「" + Json.str(tpl, "name", id) + "」？删除后不可恢复。", () -> {
            task("正在删除模板…", api -> new QuestionModalClient(api).deleteTemplate(id),
                r -> { toast("模板已删除"); load(); });
        });
    }

    private void templateEditor(JSONObject existing) {
        boolean editing = existing != null;
        String id = editing ? Json.str(existing, "id") : "";
        boolean builtin = editing && existing.optBoolean("builtin", false);

        LinearLayout form = ui.column();
        ui.padding(form, 20, 8);
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setHint("如：简短结论版");
        name.setText(editing ? Json.str(existing, "name") : "");
        form.addView(fieldRow("模板名称", name));
        EditText system = new EditText(this);
        system.setMinLines(5);
        system.setMaxLines(14);
        system.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        system.setHint("系统提示词（必须保留 {choice, confidence, reasoning} JSON 契约）");
        system.setText(editing ? Json.str(existing, "system") : "");
        form.addView(fieldRow("系统提示词", system));
        EditText user = new EditText(this);
        user.setMinLines(3);
        user.setMaxLines(10);
        user.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        user.setHint("用户提示词模板（可选）");
        user.setText(editing ? Json.str(existing, "user") : "");
        form.addView(fieldRow("用户提示词模板", user));

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
            .setTitle(editing ? (builtin ? "编辑内置模板（保存为覆盖）" : "编辑模板") : "新建模板")
            .setView(wrapScroll(form))
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", null)
            .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String nameText = name.getText().toString().trim();
            if (nameText.isEmpty()) { toast("模板名称不能为空"); return; }
            JSONObject body = Json.obj("id", id, "name", nameText,
                "system", system.getText().toString(), "user", user.getText().toString());
            dialog.dismiss();
            task("正在保存模板…", api -> new QuestionModalClient(api).saveTemplate(body), r -> {
                if (!r.optBoolean("ok", true)) { notice("保存失败", Json.str(r, "error", "模板校验未通过")); return; }
                toast(editing ? "模板已更新" : "模板已创建");
                load();
            }, e -> notice("保存失败", QuestionModalClient.friendlyError(e)));
        }));
        dialog.show();
    }

    // ── 备份恢复 ──

    private void renderBackups() {
        LinearLayout card = card(body);
        card.addView(ui.heading("备份恢复", 16));
        ui.gap(card, 6);
        String where = dataDir.isEmpty() ? "" : "：" + dataDir;
        card.addView(ui.text("配置保存在插件安装目录之外" + where + "。商店更新插件不会清除这里的配置。", 11, Ui.MUTED));
        ui.gap(card, 10);

        card.addView(ui.button("＋ 立即备份", "plus", true, v -> createBackup()), new LinearLayout.LayoutParams(-1, ui.dp(44)));
        ui.gap(card, 8);
        LinearLayout io = ui.row();
        io.addView(ui.outlineButton("导出到文件", "download", v -> exportConfig()), new LinearLayout.LayoutParams(0, -2, 1));
        ui.gapRow(io, 8);
        io.addView(ui.outlineButton("从文件导入", "file", v -> importConfig()), new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(io);

        if (backups.length() == 0) {
            TextView empty = ui.text("尚无备份。点「＋ 立即备份」创建第一份，配置可随时从这里恢复。", 12, Ui.MUTED);
            empty.setGravity(android.view.Gravity.CENTER);
            ui.padding(empty, 10, 18);
            body.addView(empty);
            return;
        }
        for (int i = 0; i < backups.length(); i++) {
            JSONObject item = backups.optJSONObject(i);
            if (item == null) continue;
            String name = Json.str(item, "name");
            JSONArray files = Json.array(item.opt("files"));
            LinearLayout backupCard = card(body);
            String label = Json.str(item, "label");
            backupCard.addView(ui.heading(label.isEmpty() ? name : label, 14));
            ui.gap(backupCard, 4);
            backupCard.addView(ui.text(Json.str(item, "created_at", name) + " · " + files.length() + " 个配置文件 · " + formatSize(item.optLong("size", 0)), 11, Ui.MUTED));
            ui.gap(backupCard, 8);
            LinearLayout actions = ui.row();
            actions.addView(ui.outlineButton("恢复", "rotate", v -> restoreBackup(item)), new LinearLayout.LayoutParams(0, -2, 1));
            ui.gapRow(actions, 8);
            actions.addView(ui.outlineButton("删除", null, v -> deleteBackup(item)), new LinearLayout.LayoutParams(0, -2, 1));
            backupCard.addView(actions);
        }
    }

    private String formatSize(long size) {
        if (size < 1024) return size + " B";
        if (size < 1024 * 1024) return String.format(Locale.ROOT, "%.1f KB", size / 1024.0);
        return String.format(Locale.ROOT, "%.1f MB", size / 1024.0 / 1024.0);
    }

    private void createBackup() {
        LinearLayout form = ui.column();
        ui.padding(form, 20, 8);
        EditText label = new EditText(this);
        label.setSingleLine(true);
        label.setHint("备份备注（可选）");
        form.addView(label);
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
            .setTitle("立即备份")
            .setView(wrapScroll(form))
            .setNegativeButton("取消", null)
            .setPositiveButton("备份", null)
            .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String text = label.getText().toString().trim();
            dialog.dismiss();
            task("正在创建备份…", api -> new QuestionModalClient(api).backup(text), r -> {
                if (!r.optBoolean("ok", true)) { notice("备份失败", Json.str(r, "error", "未知错误")); return; }
                toast("备份已创建：" + Json.str(r, "name", ""));
                load();
            });
        }));
        dialog.show();
    }

    private void restoreBackup(JSONObject item) {
        String name = Json.str(item, "name");
        confirm("恢复配置", "确定从「" + name + "」恢复？当前配置会先自动备份一份。", () -> {
            task("正在恢复配置…", api -> new QuestionModalClient(api).restore(name), r -> {
                if (!r.optBoolean("ok", true)) { notice("恢复失败", Json.str(r, "error", "未知错误")); return; }
                JSONArray restored = Json.array(r.opt("restored"));
                toast("已恢复 " + restored.length() + " 个配置文件");
                load();
            });
        });
    }

    private void deleteBackup(JSONObject item) {
        String name = Json.str(item, "name");
        confirm("删除备份", "确定删除这份备份？删除后不可恢复。", () -> {
            task("正在删除备份…", api -> new QuestionModalClient(api).deleteBackup(name), r -> {
                if (!r.optBoolean("ok", true)) { notice("删除失败", Json.str(r, "error", "未知错误")); return; }
                toast("备份已删除");
                load();
            });
        });
    }

    private void exportConfig() {
        task("正在导出配置…", api -> new QuestionModalClient(api).exportConfig(), response -> {
            JSONObject payload = Json.object(response.opt("payload"));
            if (payload.length() == 0) { notice("导出失败", "服务器未返回配置内容"); return; }
            try { exportPayload = payload.toString(2); } catch (Exception e) { exportPayload = payload.toString(); }
            pendingExportName = "question-modal-config-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date()) + ".json";
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, pendingExportName);
            startActivityForResult(intent, REQ_EXPORT);
        });
    }

    private void importConfig() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        startActivityForResult(intent, REQ_IMPORT);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (request == REQ_EXPORT) {
            final String payload = exportPayload;
            new Thread(() -> {
                String error = "";
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new java.io.IOException("无法写入所选位置");
                    out.write(payload.getBytes(StandardCharsets.UTF_8));
                } catch (Exception e) {
                    error = e.getMessage() == null ? "导出失败" : e.getMessage();
                }
                final String failure = error;
                runOnUiThread(() -> {
                    if (!failure.isEmpty()) notice("导出失败", failure);
                    else toast("配置已导出到本地文件");
                });
            }, "qm-export").start();
        } else if (request == REQ_IMPORT) {
            new Thread(() -> {
                String error = "";
                boolean ok = false, rejected = false;
                String message = "";
                try {
                    StringBuilder text = new StringBuilder();
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new java.io.IOException("无法读取所选文件");
                        byte[] buffer = new byte[8192];
                        int n;
                        while ((n = in.read(buffer)) != -1) {
                            text.append(new String(buffer, 0, n, StandardCharsets.UTF_8));
                            if (text.length() > 8 * 1024 * 1024) throw new java.io.IOException("文件过大，不是合法配置备份");
                        }
                    }
                    Object parsed = Json.parse(text.toString());
                    if (!(parsed instanceof JSONObject payload)) {
                        error = "文件不是合法 JSON";
                    } else {
                        JSONObject response = new QuestionModalClient(new ApiClient(account.base, account.token, agent)).importConfig(payload);
                        ok = response.optBoolean("ok", false);
                        if (!ok) { error = Json.str(response, "error", "导入失败"); rejected = true; }
                        else {
                            JSONArray restored = Json.array(response.opt("restored"));
                            message = "已恢复 " + restored.length() + " 个配置文件";
                        }
                    }
                } catch (Exception e) {
                    error = e.getMessage() == null ? "导入失败" : e.getMessage();
                    rejected = true;
                }
                final boolean success = ok;
                final String failure = error, successMessage = message;
                runOnUiThread(() -> {
                    if (success) { toast(successMessage.isEmpty() ? "导入成功" : successMessage); load(); }
                    else notice("导入失败", failure);
                });
            }, "qm-import").start();
        }
    }

    // ---------------------------------------------------------------- 问卷清理

    private void renderCleanup() {
        LinearLayout card = card(body);
        card.addView(ui.heading("问卷清理", 16));
        ui.gap(card, 6);
        card.addView(ui.text("扫描挂起 / 残留的问卷记录，按条释放（唤醒对应会话）或终止会话。", 11, Ui.MUTED));
        ui.gap(card, 10);
        card.addView(ui.button("扫描挂起问卷", "search", true, v -> scanStale()), new LinearLayout.LayoutParams(-1, ui.dp(44)));

        if (!staleMessage.isEmpty()) {
            ui.gap(body, 4);
            TextView msg = ui.text(staleMessage, 12, Ui.MUTED);
            msg.setGravity(android.view.Gravity.CENTER);
            ui.padding(msg, 8, 10);
            body.addView(msg);
        }
        if (stale == null) return;

        boolean disabled = stale.optBoolean("threshold_disabled", false);
        double threshold = stale.optDouble("threshold_sec", 1800);
        JSONArray exceeded = Json.array(stale.opt("exceeded"));
        JSONArray within = Json.array(stale.opt("within"));

        LinearLayout info = card(body);
        if (disabled) {
            info.addView(ui.text("自动释放已关闭，请逐条释放。", 12, Ui.WARNING));
        } else {
            long minutes = Math.max(1, Math.round(threshold / 60.0));
            info.addView(ui.text("阈值 " + minutes + " 分钟：已超阈值 " + exceeded.length() + " 条，观察期内 " + within.length() + " 条。", 12, Ui.MUTED));
        }
        if (exceeded.length() > 0 && !disabled) {
            ui.gap(info, 8);
            info.addView(ui.outlineButton("全部释放已超阈值（" + exceeded.length() + "）", null, v -> releaseAllExceeded()), new LinearLayout.LayoutParams(-1, ui.dp(40)));
        }

        if (exceeded.length() > 0 && !disabled) {
            addSectionTitle("已超阈值");
            for (int i = 0; i < exceeded.length(); i++) staleRow(Json.object(exceeded.opt(i)), true);
        }
        if (within.length() > 0) {
            addSectionTitle(disabled ? "全部挂起问卷" : "观察期内");
            for (int i = 0; i < within.length(); i++) staleRow(Json.object(within.opt(i)), false);
        }
        if (exceeded.length() == 0 && within.length() == 0) {
            TextView empty = ui.text("当前没有挂起的问卷。", 12, Ui.MUTED);
            empty.setGravity(android.view.Gravity.CENTER);
            ui.padding(empty, 10, 16);
            body.addView(empty);
        }
    }

    private void addSectionTitle(String label) {
        TextView title = ui.heading(label, 14);
        title.setTextColor(Ui.MUTED);
        ui.padding(title, 4, 10);
        body.addView(title);
    }

    private void scanStale() {
        staleMessage = "";
        task("正在扫描挂起问卷…", api -> new QuestionModalClient(api).staleSurveys(), result -> {
            stale = result;
            if (Json.array(result.opt("items")).length() == 0) staleMessage = "当前没有挂起的问卷。";
            render();
        });
    }

    private String reasonLabel(String code) {
        return switch (code == null ? "" : code) {
            case "orphan-no-pending" -> "孤儿·无待答记录";
            case "orphan-future-dead" -> "孤儿·唤醒已失效";
            case "no-future" -> "无唤醒句柄";
            case "future-done" -> "已结束未收尾";
            case "stale-pending" -> "已超阈值";
            default -> code == null ? "" : code;
        };
    }

    private void staleRow(JSONObject row, boolean exceeded) {
        String toolCallId = Json.str(row, "tool_call_id");
        boolean blocking = "blocking".equals(Json.str(row, "nature"));
        boolean terminable = row.optBoolean("terminable", false);
        boolean liveSubscriber = row.optBoolean("has_live_subscriber", false);
        boolean analyzingNow = row.optBoolean("in_flight", false);
        LinearLayout card = card(body);
        LinearLayout top = ui.row();
        top.addView(ui.heading(Json.str(row, "title", "（无标题）"), 14), new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(badge(blocking ? "正在阻塞会话" : "残留", blocking ? Ui.WARNING : Ui.MUTED, blocking ? Ui.WARNING_BG : Ui.SOFT));
        card.addView(top);
        ui.gap(card, 6);
        StringBuilder meta = new StringBuilder();
        meta.append("挂起 ").append(Json.str(row, "idle_text", ""));
        String mode = Json.str(row, "mode");
        if (!mode.isEmpty()) meta.append(" · 模式 ").append(mode);
        meta.append(" · ").append(reasonLabel(Json.str(row, "reason_code")));
        if (liveSubscriber) meta.append(" · 正在作答");
        if (analyzingNow) meta.append(" · 模型分析中");
        TextView metaText = ui.text(meta.toString(), 12, Ui.MUTED);
        metaText.setLineSpacing(ui.dp(2), 1);
        card.addView(metaText);
        String session = Json.str(row, "session_id");
        if (!session.isEmpty()) card.addView(ui.text("会话：" + session, 11, Ui.MUTED));
        String tcid = Json.str(row, "tool_call_id");
        if (!tcid.isEmpty()) card.addView(ui.text("问卷 ID：" + tcid, 11, Ui.MUTED));
        ui.gap(card, 10);

        LinearLayout actions = ui.row();
        String releaseLabel = blocking ? "释放该问卷" : "清理残留";
        actions.addView(ui.outlineButton(releaseLabel, null, v -> releaseStale(row, exceeded)), new LinearLayout.LayoutParams(0, -2, 1));
        if (terminable) {
            ui.gapRow(actions, 8);
            actions.addView(ui.outlineButton("终止会话", null, v -> terminateStale(row)), new LinearLayout.LayoutParams(0, -2, 1));
        }
        card.addView(actions);
    }

    private void releaseStale(JSONObject row, boolean exceeded) {
        String toolCallId = Json.str(row, "tool_call_id");
        Runnable action = () -> task("正在释放问卷…", api -> new QuestionModalClient(api).staleRelease(Json.obj("tool_call_ids", Json.arr(toolCallId))), r -> {
            int released = r.optInt("released", 0), already = r.optInt("already", 0), failed = r.optInt("failed", 0);
            String msg = released > 0 ? "已释放" : already > 0 ? "该问卷此前已收尾" : "释放失败";
            if (failed > 0 && released == 0 && already == 0) msg = "释放失败，请重试";
            toast(msg);
            scanStale();
        });
        if (!exceeded) {
            confirm("仍在观察期内", "这份问卷尚未超出阈值，确认仍要释放它吗？", action);
        } else action.run();
    }

    private void releaseAllExceeded() {
        confirm("全部释放", "释放全部已超阈值的挂起问卷并唤醒对应会话？", () ->
            task("正在批量释放…", api -> new QuestionModalClient(api).staleRelease(Json.obj("all", true)), r -> {
                int released = r.optInt("released", 0), already = r.optInt("already", 0), failed = r.optInt("failed", 0);
                toast("已释放 " + released + " 条" + (already > 0 ? "，" + already + " 条已收尾" : "") + (failed > 0 ? "，" + failed + " 条失败" : ""));
                scanStale();
            }));
    }

    private void terminateStale(JSONObject row) {
        String toolCallId = Json.str(row, "tool_call_id");
        confirm("终止会话", "终止该问卷对应的会话并取消其前台工具调用？该操作不可撤销。", () ->
            task("正在终止会话…", api -> new QuestionModalClient(api).staleTerminate(Json.obj(
                    "tool_call_ids", Json.arr(toolCallId),
                    "chat_id", Json.str(row, "chat_id", Json.str(row, "session_id")),
                    "session_id", Json.str(row, "session_id"))),
                r -> {
                    JSONArray results = Json.array(r.opt("results"));
                    JSONObject first = results.optJSONObject(0);
                    boolean stopped = first != null && first.optBoolean("stopped", false);
                    notice("终止会话", stopped ? "已终止该会话" : "该问卷已无活跃等待，对应会话通常也已不存在，无需终止");
                    scanStale();
                }));
    }

    /** Minimal TextWatcher so a lambda can update a row object. */
    private static final class SimpleWatcher implements android.text.TextWatcher {
        interface Sink { void accept(String text); }
        private final Sink sink;
        SimpleWatcher(Sink sink) { this.sink = sink; }
        public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
        public void afterTextChanged(android.text.Editable e) { }
        public void onTextChanged(CharSequence s, int a, int b, int c) { sink.accept(s.toString()); }
    }
}
