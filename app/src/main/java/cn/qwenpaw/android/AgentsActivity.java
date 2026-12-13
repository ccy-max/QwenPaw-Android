package cn.qwenpaw.android;

import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.json.*;

import java.util.*;

/**
 * Agent management, mirroring the desktop console's 智能体 page.
 *
 * <p>Cards show the agent's backend dot, name, active model and a row of quick actions (pin, edit,
 * copy, enable/disable). Creating, renaming and deleting go through the server's /agents API; the
 * agent list is reloaded afterwards so the drawer and home header pick up the change.
 */
public final class AgentsActivity extends ManagementActivity {
    private JSONArray agents = new JSONArray();
    /** id of the agent the chat controller currently uses; tapping a card switches to it. */
    private String current = "default";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (account == null) return;
        screen("智能体", false, () -> load(true));
        showList();
        load(false);
    }

    @Override protected void onAgentChanged() { load(false); }

    private void load(boolean quiet) {
        task("正在读取智能体…", api -> object(api.call("GET", "/agents", null)), data -> {
            agents = Json.array(data.opt("agents"));
            current = chat.agent;
            showList();
        }, e -> { if (!quiet) showError(e); });
    }

    private void showList() {
        body.removeAllViews();

        LinearLayout intro = card(body);
        LinearLayout head = ui.row();
        head.addView(ui.heading("智能体", 20), new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(ui.button("+ 创建智能体", null, true, v -> createDialog()),
                new LinearLayout.LayoutParams(-2, ui.dp(44)));
        intro.addView(head);
        ui.gap(intro, 6);
        text(intro, "切换与当前对话一起工作的智能体；在这里可以新建、编辑、复制或停用它们。");

        if (agents.length() == 0) {
            text(body, "还没有智能体。点击右上角创建第一个。");
            return;
        }
        for (int i = 0; i < agents.length(); i++) {
            JSONObject agent = agents.optJSONObject(i);
            if (agent != null) agentCard(agent);
        }
    }

    private void agentCard(JSONObject agent) {
        String id = Json.str(agent, "id", "");
        String name = Json.str(agent, "name", id);
        boolean enabled = agent.optBoolean("enabled", true);
        boolean selected = id.equals(current);
        boolean isDefault = "default".equals(id);

        LinearLayout card = ui.column();
        ui.padding(card, 16, 14);
        // Selected agent gets the same tinted, accent-bordered card the model picker uses.
        card.setBackground(ui.shape(selected ? Ui.TINT : Ui.SURFACE, 16, selected ? Ui.ACCENT : Ui.LINE));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.bottomMargin = ui.dp(10);
        body.addView(card, cardParams);

        // Header: backend dot + backend label; pin / power shortcuts on the right.
        LinearLayout top = ui.row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        dot.setBackground(ui.shape(enabled ? Ui.SUCCESS : Ui.MUTED, 99, 0));
        top.addView(dot, new LinearLayout.LayoutParams(ui.dp(8), ui.dp(8)));
        TextView backendLabel = ui.text(backendName(agent), 12, Ui.MUTED);
        backendLabel.setPadding(ui.dp(6), 0, 0, 0);
        top.addView(backendLabel, new LinearLayout.LayoutParams(0, -2, 1));
        if (agent.optBoolean("pinned", false)) {
            top.addView(ui.icon("pin", Ui.ACCENT, 15), new LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)));
        }
        card.addView(top);
        ui.gap(card, 10);

        LinearLayout nameRow = ui.row();
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        nameRow.addView(ui.heading(name, 20), new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(nameRow);

        String model = modelLabel(agent);
        TextView modelText = ui.text(model, 13, Ui.MUTED);
        modelText.setPadding(0, ui.dp(4), 0, 0);
        card.addView(modelText);
        ui.gap(card, 12);

        LinearLayout actions = ui.row();
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.addView(actionIcon("编辑", "edit", false, v -> editDialog(agent)),
                new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)));
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40));
        gap.leftMargin = ui.dp(4);
        actions.addView(actionIcon("复制", "copy", false, v -> copyDialog(agent)), gap);
        LinearLayout.LayoutParams gap2 = new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40));
        gap2.leftMargin = ui.dp(4);
        actions.addView(actionIcon(enabled ? "停用" : "启用", enabled ? "ban" : "check", false,
                v -> toggle(id, enabled)), gap2);
        actions.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        if (selected) {
            actions.addView(ui.text("当前", 12, Ui.ACCENT));
        } else if (enabled) {
            actions.addView(ui.link("切换到此智能体", Ui.ACCENT, v -> switchTo(id)), new LinearLayout.LayoutParams(-2, -2));
        }
        card.addView(actions);

        if (!isDefault) {
            LinearLayout danger = ui.row();
            LinearLayout.LayoutParams del = new LinearLayout.LayoutParams(-1, ui.dp(44));
            del.topMargin = ui.dp(10);
            com.google.android.material.button.MaterialButton remove = ui.button("删除智能体", null, false,
                    v -> confirm("删除智能体", "将删除「" + name + "」及其工作区，无法恢复。", () -> delete(id)));
            ui.tone(remove, Ui.DANGER_BG, Ui.DANGER);
            remove.setStrokeWidth(ui.dp(1));
            remove.setStrokeColor(android.content.res.ColorStateList.valueOf(Ui.DANGER_LINE));
            danger.addView(remove, del);
            card.addView(danger);
        }
    }

    private com.google.android.material.button.MaterialButton actionIcon(String label, String icon, boolean accent, View.OnClickListener click) {
        return ui.circleButton(label, icon, accent, click);
    }

    private String backendName(JSONObject agent) {
        String backend = Json.str(agent, "backend", "qwenpaw");
        return backend.isBlank() ? "QwenPaw" : backend;
    }

    private String modelLabel(JSONObject agent) {
        JSONObject active = agent.optJSONObject("active_model");
        if (active != null) {
            String model = Json.str(active, "model", "");
            if (!model.isBlank()) return model;
        }
        String backendModel = Json.str(agent, "backend_model", "");
        if (!backendModel.isBlank()) return backendModel;
        return "使用全局默认";
    }

    private void switchTo(String id) {
        chat.selectAgent(id, false);
        current = id;
        toast("已切换到 " + agentName(id));
        showList();
    }

    private String agentName(String id) {
        for (int i = 0; i < agents.length(); i++) {
            JSONObject a = agents.optJSONObject(i);
            if (a != null && id.equals(Json.str(a, "id", ""))) return Json.str(a, "name", id);
        }
        return id;
    }

    private void createDialog() {
        DialogForm form = new DialogForm("创建智能体");
        EditText name = form.field("名称", "给智能体起个名字", false, "");
        EditText description = form.field("描述", "可选：它擅长什么", true, "");
        EditText id = form.field("ID（可选）", "留空自动生成", false, "");
        form.show("创建", () -> {
            String n = name.getText().toString().trim();
            if (n.isEmpty()) { toast("请输入名称"); return; }
            JSONObject payload = Json.obj("name", n, "description", description.getText().toString().trim());
            String customId = id.getText().toString().trim();
            if (!customId.isEmpty()) Json.put(payload, "id", customId);
            task("正在创建智能体…", api -> object(api.call("POST", "/agents", payload)), r -> {
                toast("智能体已创建");
                chat.reloadAgents(() -> load(true));
            });
        });
    }

    private void editDialog(JSONObject agent) {
        String id = Json.str(agent, "id", "");
        // Fetch the full config first: PUT replaces the whole document, so a partial body would
        // wipe model routing and other settings.
        task("正在读取配置…", api -> object(api.call("GET", "/agents/" + ApiClient.enc(id), null)), config -> {
            DialogForm form = new DialogForm("编辑智能体");
            EditText name = form.field("名称", "", false, Json.str(config, "name", ""));
            EditText description = form.field("描述", "", true, Json.str(config, "description", ""));
            form.show("保存", () -> {
                String n = name.getText().toString().trim();
                if (n.isEmpty()) { toast("请输入名称"); return; }
                try {
                    Json.put(config, "name", n);
                    Json.put(config, "description", description.getText().toString().trim());
                } catch (Exception ignored) {}
                task("正在保存…", api -> object(api.call("PUT", "/agents/" + ApiClient.enc(id), config)), r -> {
                    toast("已保存");
                    chat.reloadAgents(() -> load(true));
                });
            });
        });
    }

    private void copyDialog(JSONObject agent) {
        String id = Json.str(agent, "id", "");
        String base = Json.str(agent, "name", id) + " 副本";
        DialogForm form = new DialogForm("复制智能体");
        EditText name = form.field("新名称", "", false, base);
        form.show("复制", () -> {
            String n = name.getText().toString().trim();
            if (n.isEmpty()) { toast("请输入名称"); return; }
            JSONObject payload = Json.obj("name", n);
            task("正在复制…", api -> object(api.call("POST", "/agents/" + ApiClient.enc(id) + "/copy", payload)), r -> {
                toast("已复制");
                chat.reloadAgents(() -> load(true));
            });
        });
    }

    private void toggle(String id, boolean enabled) {
        task(enabled ? "正在停用…" : "正在启用…",
                api -> object(api.call("PATCH", "/agents/" + ApiClient.enc(id) + "/toggle", Json.obj("enabled", !enabled))),
                r -> {
                    toast(enabled ? "已停用" : "已启用");
                    load(true);
                });
    }

    private void delete(String id) {
        task("正在删除…", api -> {
            api.call("DELETE", "/agents/" + ApiClient.enc(id), null);
            return new JSONObject();
        }, r -> {
            toast("已删除");
            chat.reloadAgents(() -> load(true));
        });
    }

    /** Small reusable form: a title, one or more labelled fields, and a primary action. */
    private final class DialogForm {
        private final LinearLayout column;
        private final AlertDialog dialog;

        DialogForm(String title) {
            column = ui.column();
            ui.padding(column, 16, 8);
            ScrollView scroll = new ScrollView(AgentsActivity.this);
            scroll.addView(column);
            dialog = new MaterialAlertDialogBuilder(AgentsActivity.this)
                    .setTitle(title).setView(scroll).setNegativeButton("取消", null).create();
        }

        EditText field(String label, String hint, boolean multiline, String value) {
            TextView caption = ui.text(label, 12, Ui.MUTED);
            caption.setPadding(0, ui.dp(8), 0, ui.dp(4));
            column.addView(caption);
            EditText edit = new EditText(AgentsActivity.this);
            edit.setHint(hint);
            edit.setText(value);
            edit.setTextSize(14);
            edit.setSingleLine(!multiline);
            if (multiline) {
                edit.setMinLines(3);
                edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            }
            ui.padding(edit, 12, 10);
            edit.setBackground(ui.shape(Ui.WHITE, 12, Ui.LINE));
            column.addView(edit, new LinearLayout.LayoutParams(-1, -2));
            return edit;
        }

        void show(String action, Runnable submit) {
            dialog.setButton(AlertDialog.BUTTON_POSITIVE, action, (d, w) -> {});
            dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (busy) return;
                dialog.dismiss();
                submit.run();
            }));
            dialog.show();
        }
    }
}
