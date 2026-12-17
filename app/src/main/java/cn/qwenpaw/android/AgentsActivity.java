package cn.qwenpaw.android;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import com.google.android.material.button.MaterialButton;
import org.json.*;

import java.util.*;

/**
 * Agent management, mirroring the desktop console's 智能体 page.
 *
 * <p>Cards show the agent's backend dot, name, active model and quick actions (edit, copy,
 * enable/disable, delete). The create/edit form mirrors the console's fields: architecture
 * (native vs. third-party backend), id, name, description, workspace path, mailbox mode,
 * default model and initial skills.
 */
public final class AgentsActivity extends ManagementActivity {
    private JSONArray agents = new JSONArray();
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
        head.addView(ui.button("+ 创建智能体", null, true, v -> openForm(null)),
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
        card.setBackground(ui.shape(selected ? Ui.TINT : Ui.SURFACE, 16, selected ? Ui.ACCENT : Ui.LINE));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.bottomMargin = ui.dp(10);
        body.addView(card, cardParams);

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

        card.addView(ui.heading(name, 20));

        TextView modelText = ui.text(modelLabel(agent), 13, Ui.MUTED);
        modelText.setPadding(0, ui.dp(4), 0, 0);
        card.addView(modelText);
        ui.gap(card, 12);

        LinearLayout actions = ui.row();
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.addView(ui.circleButton("编辑", "edit", false, v -> edit(agent)),
                new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)));
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40));
        gap.leftMargin = ui.dp(4);
        actions.addView(ui.circleButton("复制", "copy", false, v -> copyDialog(agent)), gap);
        LinearLayout.LayoutParams gap2 = new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40));
        gap2.leftMargin = ui.dp(4);
        actions.addView(ui.circleButton(enabled ? "停用" : "启用", enabled ? "ban" : "check", false,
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
            MaterialButton remove = ui.button("删除智能体", null, false,
                    v -> confirm("删除智能体", "将删除「" + name + "」及其工作区，无法恢复。", () -> delete(id)));
            ui.tone(remove, Ui.DANGER_BG, Ui.DANGER);
            remove.setStrokeWidth(ui.dp(1));
            remove.setStrokeColor(ColorStateList.valueOf(Ui.DANGER_LINE));
            danger.addView(remove, del);
            card.addView(danger);
        }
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

    /** Fetches the full config (PUT replaces the document) before opening the editor. */
    private void edit(JSONObject agent) {
        String id = Json.str(agent, "id", "");
        task("正在读取配置…", api -> object(api.call("GET", "/agents/" + ApiClient.enc(id), null)),
                config -> openForm(config));
    }

    /** Loads backends/models/skills, then opens the form. {@code existing} null means create. */
    private void openForm(JSONObject existing) {
        task("正在准备表单…", api -> {
            JSONObject meta = new JSONObject();
            Json.put(meta, "backends", Json.array(Json.object(api.call("GET", "/agents/backends", null)).opt("backends")));
            Json.put(meta, "models", Json.array(api.call("GET", "/models", null)));
            if (existing == null) Json.put(meta, "skills", Json.array(api.call("GET", "/skills/pool", null)));
            return meta;
        }, meta -> new AgentForm(existing, meta).show());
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

    /**
     * Console-parity create/edit form: architecture, id, name, description, workspace, mailbox
     * mode, default model and initial skills, inside a full-height scrolling sheet.
     */
    private final class AgentForm {
        private final JSONObject existing;
        private final JSONObject meta;
        private final Dialog dialog;
        private final LinearLayout root;
        private final LinearLayout body;
        private final boolean creating;

        private String backendId = "qwenpaw";
        private int mailMode; // 0 none, 1 personal, 2 dedicated
        private String modelProvider = "", modelModel = "";

        private EditText idInput, nameInput, descInput, wsInput, mailNameInput, mailDomainInput, mailAuthInput;
        private LinearLayout thirdSection, mailSection, modelSection, mailFields;
        private TextView nativeTitle, thirdTitle, mailHint;
        private FrameLayout nativeDot, thirdDot;
        private final ArrayList<TextView> mailLabels = new ArrayList<>();
        private final ArrayList<FrameLayout> mailDots = new ArrayList<>();
        private final ArrayList<String> skillNames = new ArrayList<>();
        private final ArrayList<CheckBox> skillBoxes = new ArrayList<>();

        AgentForm(JSONObject existing, JSONObject meta) {
            this.existing = existing;
            this.meta = meta;
            this.creating = existing == null;
            String backend = Json.str(existing, "backend", "qwenpaw");
            this.backendId = backend.isBlank() ? "qwenpaw" : backend;

            dialog = new Dialog(AgentsActivity.this, android.R.style.Theme_DeviceDefault_Light_NoActionBar);
            root = ui.column();
            root.setBackgroundColor(Ui.BG);

            LinearLayout header = ui.row();
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(8));
            TextView cancel = ui.link("取消", Ui.MUTED, v -> dialog.dismiss());
            cancel.setTextSize(15);
            header.addView(cancel, new LinearLayout.LayoutParams(-2, -2));
            TextView title = ui.heading(creating ? "创建新智能体" : "编辑智能体", 18);
            title.setGravity(Gravity.CENTER);
            header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            MaterialButton save = ui.button("保存", null, true, v -> submit());
            header.addView(save, new LinearLayout.LayoutParams(-2, ui.dp(40)));
            root.addView(header);

            ScrollView scroll = new ScrollView(AgentsActivity.this);
            body = ui.column();
            ui.padding(body, 16, 4);
            scroll.addView(body);
            root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

            build();

            dialog.setContentView(root);
            Window window = dialog.getWindow();
            if (window != null) {
                window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Ui.BG));
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                v.setPadding(0, insets.getSystemWindowInsetTop(), 0, insets.getSystemWindowInsetBottom());
                return insets;
            });
            root.requestApplyInsets();
        }

        void show() { dialog.show(); }

        private void build() {
            if (creating) architectureSection();
            else backendSummary();
            idSection();
            nameSection();
            descSection();
            workspaceSection();
            mailSection();
            modelSection();
            if (creating) skillsSection();
            // Sections are created after the architecture block, so re-apply visibility once all
            // of them exist (a third-party backend must hide mail/model).
            syncBackendSections();
        }

        // ---------- architecture ----------

        private void architectureSection() {
            TextView eyebrow = ui.text("智能体架构", 12, Ui.ACCENT);
            eyebrow.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            body.addView(eyebrow);
            ui.gap(body, 4);
            body.addView(ui.heading("选择智能体的工作方式", 18));
            TextView desc = ui.text("智能体类型决定它在 Chat、Coding 和所有 Channel 中的运行方式。", 12, Ui.MUTED);
            desc.setLineSpacing(ui.dp(2), 1);
            body.addView(desc);
            ui.gap(body, 10);

            boolean nativeBackend = "qwenpaw".equals(backendId);
            View[] nativeViews = optionCard("QwenPaw 原生智能体",
                    "使用已配置的 LLM、Skills、工具、记忆和 QwenPaw Runtime。", nativeBackend);
            LinearLayout nativeCard = (LinearLayout) nativeViews[0];
            nativeDot = (FrameLayout) nativeViews[1];
            nativeTitle = (TextView) nativeViews[2];
            nativeCard.setOnClickListener(v -> selectBackend("qwenpaw"));
            body.addView(nativeCard, new LinearLayout.LayoutParams(-1, -2));

            View[] thirdViews = optionCard("第三方智能体",
                    "使用已授权的外部 Agent Runtime，不依赖 QwenPaw 模型。", !nativeBackend);
            LinearLayout thirdCard = (LinearLayout) thirdViews[0];
            thirdDot = (FrameLayout) thirdViews[1];
            thirdTitle = (TextView) thirdViews[2];
            thirdCard.setOnClickListener(v -> {
                String third = firstThirdParty();
                if ("qwenpaw".equals(third)) { toast("没有可用的第三方智能体后端"); return; }
                selectBackend(third);
            });
            LinearLayout.LayoutParams thirdParams = new LinearLayout.LayoutParams(-1, -2);
            thirdParams.topMargin = ui.dp(8);
            body.addView(thirdCard, thirdParams);

            thirdSection = ui.column();
            body.addView(thirdSection);
            renderThirdParty();
            ui.gap(body, 8);
            syncBackendSections();
        }

        private void backendSummary() {
            TextView eyebrow = ui.text("智能体架构", 12, Ui.ACCENT);
            eyebrow.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            body.addView(eyebrow);
            ui.gap(body, 4);
            body.addView(ui.text("后端：" + ("qwenpaw".equals(backendId) ? "QwenPaw 原生智能体" : labelOf(backendId)),
                    13, Ui.INK));
            ui.gap(body, 12);
        }

        private String labelOf(String id) {
            JSONArray backends = Json.array(meta.opt("backends"));
            for (int i = 0; i < backends.length(); i++) {
                JSONObject b = backends.optJSONObject(i);
                if (b != null && id.equals(Json.str(b, "id", ""))) return Json.str(b, "label", id);
            }
            return id;
        }

        private View[] optionCard(String title, String desc, boolean selected) {
            LinearLayout card = ui.column();
            ui.padding(card, 14, 12);
            card.setBackground(ui.shape(selected ? Ui.TINT : Ui.SURFACE, 14, selected ? Ui.ACCENT : Ui.LINE));
            LinearLayout row = ui.row();
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView t = ui.heading(title, 15);
            t.setTextColor(selected ? Ui.ACCENT : Ui.INK);
            row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            FrameLayout dot = radioDot(selected);
            row.addView(dot, new LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)));
            card.addView(row);
            TextView d = ui.text(desc, 12, Ui.MUTED);
            d.setLineSpacing(ui.dp(2), 1);
            card.addView(d);
            return new View[]{card, dot, t};
        }

        private void selectBackend(String id) {
            backendId = id;
            boolean nativeBackend = "qwenpaw".equals(id);
            restyleOption(nativeDot, nativeTitle, nativeBackend);
            restyleOption(thirdDot, thirdTitle, !nativeBackend);
            renderThirdParty();
            syncBackendSections();
        }

        private void restyleOption(FrameLayout dot, TextView title, boolean selected) {
            if (title != null) title.setTextColor(selected ? Ui.ACCENT : Ui.INK);
            if (dot != null && dot.getParent() instanceof LinearLayout parent) {
                int index = parent.indexOfChild(dot);
                FrameLayout fresh = radioDot(selected);
                parent.removeView(dot);
                parent.addView(fresh, index, new LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)));
                if (dot == nativeDot) nativeDot = fresh;
                else if (dot == thirdDot) thirdDot = fresh;
            }
        }

        private void renderThirdParty() {
            if (thirdSection == null) return;
            thirdSection.removeAllViews();
            ui.padding(thirdSection, 0, 6);
            TextView title = ui.text("选择第三方智能体", 13, Ui.INK);
            title.setPadding(0, ui.dp(4), 0, ui.dp(4));
            thirdSection.addView(title);
            JSONArray backends = Json.array(meta.opt("backends"));
            boolean any = false;
            for (int i = 0; i < backends.length(); i++) {
                JSONObject b = backends.optJSONObject(i);
                if (b == null) continue;
                String id = Json.str(b, "id", "");
                if (id.isEmpty() || "qwenpaw".equals(id)) continue;
                any = true;
                boolean usable = "available".equals(Json.str(b, "status", "available"));
                boolean picked = id.equals(backendId);
                LinearLayout row = ui.row();
                row.setGravity(Gravity.CENTER_VERTICAL);
                ui.padding(row, 12, 10);
                row.setBackground(ui.shape(picked ? Ui.TINT : Ui.SURFACE, 12, picked ? Ui.ACCENT : Ui.LINE));
                TextView label = ui.heading(Json.str(b, "label", id), 14);
                label.setTextColor(picked ? Ui.ACCENT : Ui.INK);
                row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
                row.addView(ui.text(usable ? "" : statusLabel(Json.str(b, "status", "available")), 11, Ui.MUTED));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
                p.topMargin = ui.dp(6);
                thirdSection.addView(row, p);
                final String pick = id;
                if (usable) row.setOnClickListener(v -> selectBackend(pick));
            }
            if (!any) thirdSection.addView(ui.text("没有可用的第三方智能体后端。", 12, Ui.MUTED));
        }

        private String firstThirdParty() {
            JSONArray backends = Json.array(meta.opt("backends"));
            for (int i = 0; i < backends.length(); i++) {
                JSONObject b = backends.optJSONObject(i);
                String id = b == null ? "" : Json.str(b, "id", "");
                if (!id.isEmpty() && !"qwenpaw".equals(id)) return id;
            }
            return "qwenpaw";
        }

        private String statusLabel(String status) {
            return switch (status) {
                case "missing" -> "未安装";
                case "disabled" -> "已停用";
                case "failed" -> "激活失败";
                default -> status;
            };
        }

        private void syncBackendSections() {
            boolean nativeBackend = "qwenpaw".equals(backendId);
            if (thirdSection != null) thirdSection.setVisibility(nativeBackend ? View.GONE : View.VISIBLE);
            if (mailSection != null) mailSection.setVisibility(nativeBackend ? View.VISIBLE : View.GONE);
            if (modelSection != null) modelSection.setVisibility(nativeBackend ? View.VISIBLE : View.GONE);
        }

        // ---------- basic fields ----------

        private void idSection() {
            if (!creating) return;
            body.addView(fieldLabel("智能体 ID（可选）"));
            idInput = input(body, "例如：my-agent", false, "");
            TextView help = ui.text("留空则自动生成。仅允许字母、数字、连字符和下划线。", 12, Ui.MUTED);
            help.setLineSpacing(ui.dp(2), 1);
            body.addView(help);
            ui.gap(body, 12);
        }

        private void nameSection() {
            LinearLayout row = ui.row();
            row.addView(ui.text("*", 13, Ui.DANGER));
            TextView l = ui.text("名称", 13, Ui.INK);
            l.setPadding(ui.dp(2), 0, 0, ui.dp(6));
            row.addView(l);
            body.addView(row);
            nameInput = input(body, "例如：我的智能体", false, Json.str(existing, "name", ""));
        }

        private void descSection() {
            body.addView(fieldLabel("描述"));
            descInput = input(body, "简要描述这个智能体的用途...", true, Json.str(existing, "description", ""));
        }

        private void workspaceSection() {
            body.addView(fieldLabel("工作区路径"));
            wsInput = input(body, "~/.qwenpaw/workspaces/my-agent", false, Json.str(existing, "workspace_dir", ""));
            TextView help = ui.text("留空将自动生成在 ~/.qwenpaw/workspaces/<id> 目录", 12, Ui.MUTED);
            help.setLineSpacing(ui.dp(2), 1);
            body.addView(help);
            ui.gap(body, 12);
        }

        // ---------- mail ----------

        private void mailSection() {
            mailSection = ui.column();
            body.addView(mailSection);
            mailSection.addView(fieldLabel("邮箱管理"));

            String[] labels = {"不需要邮箱管理", "管理你的个人邮箱", "为智能体配备专属邮箱"};
            JSONObject mail = existing == null ? null : existing.optJSONObject("mail");
            if (mail != null) mailMode = mail.optBoolean("is_new_account", false) ? 2 : 1;
            for (int i = 0; i < labels.length; i++) {
                final int mode = i;
                LinearLayout row = ui.row();
                row.setGravity(Gravity.CENTER_VERTICAL);
                ui.padding(row, 2, 0);
                FrameLayout dot = radioDot(mailMode == mode);
                row.addView(dot, new LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)));
                TextView t = ui.text(labels[i], 13, Ui.INK);
                t.setPadding(ui.dp(8), 0, 0, 0);
                row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
                row.setOnClickListener(v -> {
                    mailMode = mode;
                    for (int k = 0; k < mailDots.size(); k++) {
                        FrameLayout old = mailDots.get(k);
                        if (!(old.getParent() instanceof LinearLayout parent)) continue;
                        int index = parent.indexOfChild(old);
                        FrameLayout fresh = radioDot(k == mailMode);
                        parent.removeView(old);
                        parent.addView(fresh, index, new LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)));
                        mailDots.set(k, fresh);
                    }
                    syncMailFields();
                });
                mailDots.add(dot);
                mailLabels.add(t);
                mailSection.addView(row, new LinearLayout.LayoutParams(-1, ui.dp(40)));
            }

            mailFields = ui.column();
            ui.padding(mailFields, 0, 4);
            mailSection.addView(mailFields);
            mailFields.addView(fieldLabel("邮箱名"));
            mailNameInput = input(mailFields, "例如：my-name", false,
                    mail == null ? "" : Json.str(mail.optJSONObject("credential"), "name", ""));
            TextView domainLabel = fieldLabel("邮箱后缀");
            mailFields.addView(domainLabel);
            mailDomainInput = input(mailFields, "例如：163.com", false,
                    mail == null ? "163.com" : Json.str(mail.optJSONObject("credential"), "domain", "163.com"));
            TextView authLabel = fieldLabel("授权码 / 应用专用密码");
            mailFields.addView(authLabel);
            mailAuthInput = input(mailFields, "填写在邮箱设置中生成的授权码", false, "");

            mailHint = ui.text("", 12, Ui.MUTED);
            mailHint.setLineSpacing(ui.dp(2), 1);
            mailSection.addView(mailHint);
            syncMailFields();
        }

        /** One shared credential field set; only hints/labels change between the two modes. */
        private void syncMailFields() {
            if (mailFields == null) return;
            mailFields.setVisibility(mailMode > 0 ? View.VISIBLE : View.GONE);
            boolean dedicated = mailMode == 2;
            if (mailAuthInput != null) {
                mailAuthInput.setHint(dedicated ? "16 位授权码（可选）" : "填写在邮箱设置中生成的授权码");
            }
            if (mailHint != null) {
                mailHint.setText(dedicated
                        ? "专属邮箱在注册前可留空，注册后填写授权码即可完成绑定。"
                        : "授权码不是邮箱登录密码：QQ / 163 等在邮箱设置里生成。");
                mailHint.setVisibility(mailMode > 0 ? View.VISIBLE : View.GONE);
            }
        }

        // ---------- model ----------

        private void modelSection() {
            modelSection = ui.column();
            body.addView(modelSection);
            modelSection.addView(fieldLabel("智能体模型"));
            ArrayList<String> options = new ArrayList<>();
            ArrayList<String> providers = new ArrayList<>();
            ArrayList<String> models = new ArrayList<>();
            options.add("使用全局默认");
            providers.add("");
            models.add("");
            JSONArray list = Json.array(meta.opt("models"));
            int selected = 0;
            JSONObject active = existing == null ? null : existing.optJSONObject("active_model");
            String wantProvider = active == null ? "" : Json.str(active, "provider_id", "");
            String wantModel = active == null ? "" : Json.str(active, "model", "");
            for (int i = 0; i < list.length(); i++) {
                JSONObject p = list.optJSONObject(i);
                if (p == null) continue;
                String pid = Json.str(p, "id", "");
                String pname = Json.str(p, "name", pid);
                for (String key : List.of("models", "extra_models")) {
                    JSONArray arr = Json.array(p.opt(key));
                    for (int j = 0; j < arr.length(); j++) {
                        JSONObject m = arr.optJSONObject(j);
                        if (m == null) continue;
                        String mid = Json.str(m, "id", "");
                        if (mid.isEmpty()) continue;
                        options.add(pname + " · " + Json.str(m, "name", mid));
                        providers.add(pid);
                        models.add(mid);
                        if (pid.equals(wantProvider) && mid.equals(wantModel)) selected = options.size() - 1;
                    }
                }
            }
            Spinner spinner = new Spinner(AgentsActivity.this);
            spinner.setAdapter(ui.fieldAdapter(options));
            spinner.setPopupBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Ui.WHITE));
            spinner.setSelection(selected);
            spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                public void onNothingSelected(AdapterView<?> parent) {}
                public void onItemSelected(AdapterView<?> parent, View v, int pos, long id) {
                    modelProvider = providers.get(pos);
                    modelModel = models.get(pos);
                }
            });
            modelProvider = providers.get(selected);
            modelModel = models.get(selected);
            // Boxed like the other inputs so the closed state reads as a field, not bare text.
            LinearLayout fieldBox = ui.row();
            fieldBox.setGravity(Gravity.CENTER_VERTICAL);
            ui.padding(fieldBox, 8, 0);
            fieldBox.setBackground(ui.shape(Ui.SURFACE, 12, Ui.LINE));
            fieldBox.addView(spinner, new LinearLayout.LayoutParams(0, ui.dp(48), 1));
            modelSection.addView(fieldBox, new LinearLayout.LayoutParams(-1, ui.dp(48)));
            TextView help = ui.text("留空则使用全局默认模型。", 12, Ui.MUTED);
            help.setLineSpacing(ui.dp(2), 1);
            modelSection.addView(help);
            ui.gap(body, 12);
        }

        // ---------- skills ----------

        private void skillsSection() {
            JSONArray pool = Json.array(meta.opt("skills"));
            if (pool.length() == 0) return;
            LinearLayout section = ui.column();
            body.addView(section);
            section.addView(fieldLabel("初始技能"));
            TextView help = ui.text("从技能池选择要添加的技能，之后可以随时增删。", 12, Ui.MUTED);
            help.setLineSpacing(ui.dp(2), 1);
            section.addView(help);
            ui.gap(section, 4);
            for (int i = 0; i < pool.length(); i++) {
                JSONObject s = pool.optJSONObject(i);
                if (s == null) continue;
                String name = Json.str(s, "name", "");
                if (name.isEmpty()) continue;
                CheckBox box = new CheckBox(AgentsActivity.this);
                String version = Json.str(s, "version_text", "");
                box.setText(name + (version.isEmpty() ? "" : " · " + version));
                box.setTextColor(Ui.INK);
                box.setTextSize(13);
                box.setButtonTintList(ColorStateList.valueOf(Ui.ACCENT));
                skillNames.add(name);
                skillBoxes.add(box);
                section.addView(box);
            }
            ui.gap(body, 12);
        }

        // ---------- submit ----------

        private void submit() {
            String name = nameInput.getText().toString().trim();
            if (name.isEmpty()) { toast("请输入名称"); return; }
            String idText = idInput == null ? "" : idInput.getText().toString().trim();
            if (!idText.isEmpty() && !idText.matches("[A-Za-z0-9_-]+")) {
                toast("ID 只能包含字母、数字、下划线和连字符");
                return;
            }
            boolean nativeBackend = "qwenpaw".equals(backendId);
            String mailName = mailNameInput == null ? "" : mailNameInput.getText().toString().trim();
            String mailDomain = mailDomainInput == null ? "" : mailDomainInput.getText().toString().trim();
            String mailAuth = mailAuthInput == null ? "" : mailAuthInput.getText().toString().trim();
            if (nativeBackend && mailMode == 1) {
                if (mailName.isEmpty()) { toast("请填写邮箱名"); return; }
                if (mailDomain.isEmpty()) { toast("请填写邮箱后缀"); return; }
                if (mailAuth.isEmpty()) { toast("请填写授权码"); return; }
            }
            if (nativeBackend && mailMode > 0 && mailDomain.toLowerCase(Locale.ROOT).contains("outlook")) {
                toast("不支持 Microsoft 邮箱（仅允许 OAuth2）");
                return;
            }

            String description = descInput.getText().toString().trim();
            String workspace = wsInput.getText().toString().trim();
            dialog.dismiss();

            if (creating) {
                JSONObject payload = new JSONObject();
                Json.put(payload, "name", name);
                Json.put(payload, "description", description);
                Json.put(payload, "backend", backendId);
                if (!idText.isEmpty()) Json.put(payload, "id", idText);
                if (!workspace.isEmpty()) Json.put(payload, "workspace_dir", workspace);
                if (nativeBackend) {
                    if (!modelProvider.isEmpty() && !modelModel.isEmpty())
                        Json.put(payload, "active_model", Json.obj("provider_id", modelProvider, "model", modelModel));
                    if (mailMode > 0) Json.put(payload, "mail", mailPayload(null, mailName, mailDomain, mailAuth));
                    if (!skillBoxes.isEmpty()) {
                        JSONArray picked = new JSONArray();
                        for (int i = 0; i < skillBoxes.size(); i++) if (skillBoxes.get(i).isChecked()) picked.put(skillNames.get(i));
                        if (picked.length() > 0) Json.put(payload, "skill_names", picked);
                    }
                }
                task("正在创建智能体…", api -> object(api.call("POST", "/agents", payload)), r -> {
                    toast("智能体已创建");
                    chat.reloadAgents(() -> load(true));
                });
            } else {
                String id = Json.str(existing, "id", "");
                Json.put(existing, "name", name);
                Json.put(existing, "description", description);
                if (!workspace.isEmpty()) Json.put(existing, "workspace_dir", workspace);
                if (nativeBackend) {
                    if (!modelProvider.isEmpty() && !modelModel.isEmpty())
                        Json.put(existing, "active_model", Json.obj("provider_id", modelProvider, "model", modelModel));
                    Json.put(existing, "mail", mailMode > 0
                            ? mailPayload(existing.optJSONObject("mail"), mailName, mailDomain, mailAuth) : JSONObject.NULL);
                }
                task("正在保存…", api -> object(api.call("PUT", "/agents/" + ApiClient.enc(id), existing)), r -> {
                    toast("已保存");
                    chat.reloadAgents(() -> load(true));
                });
            }
        }

        private JSONObject mailPayload(JSONObject oldMail, String name, String domain, String auth) {
            JSONObject mail = new JSONObject();
            Json.put(mail, "is_new_account", mailMode == 2);
            JSONObject credential = new JSONObject();
            Json.put(credential, "name", name);
            Json.put(credential, "domain", domain.isEmpty() ? "163.com" : domain);
            Json.put(credential, "auth_code", auth);
            Json.put(credential, "provider", "");
            Json.put(mail, "credential", credential);
            JSONObject push = oldMail == null ? null : oldMail.optJSONObject("push");
            Json.put(mail, "push", push != null ? push : Json.obj("mode", "off"));
            return mail;
        }

        // ---------- small blocks ----------

        private TextView fieldLabel(String value) {
            TextView l = ui.text(value, 13, Ui.INK);
            l.setPadding(0, 0, 0, ui.dp(6));
            return l;
        }

        private EditText input(LinearLayout parent, String hint, boolean multiline, String value) {
            EditText e = new EditText(AgentsActivity.this);
            e.setHint(hint);
            e.setText(value);
            e.setTextSize(14);
            e.setTextColor(Ui.INK);
            e.setHintTextColor(Ui.MUTED);
            e.setSingleLine(!multiline);
            e.setGravity(multiline ? (Gravity.TOP | Gravity.START) : Gravity.CENTER_VERTICAL);
            if (multiline) {
                e.setMinLines(3);
                e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            }
            e.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
            e.setBackground(ui.shape(Ui.SURFACE, 12, Ui.LINE));
            parent.addView(e, new LinearLayout.LayoutParams(-1, -2));
            ui.gap(parent, 12);
            return e;
        }

        /** Filled accent dot with a white core when selected; hollow hairline ring otherwise. */
        private FrameLayout radioDot(boolean selected) {
            FrameLayout box = new FrameLayout(AgentsActivity.this);
            View ring = new View(AgentsActivity.this);
            ring.setBackground(ui.shape(selected ? Ui.ACCENT : Ui.SURFACE, 99, selected ? 0 : Ui.LINE));
            box.addView(ring, new FrameLayout.LayoutParams(-1, -1));
            if (selected) {
                View core = new View(AgentsActivity.this);
                core.setBackground(ui.shape(Ui.SURFACE, 99, 0));
                FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(ui.dp(6), ui.dp(6));
                p.gravity = Gravity.CENTER;
                box.addView(core, p);
            }
            return box;
        }
    }

    /** Small reusable form used by the copy dialog: a title, one labelled field, primary action. */
    private final class DialogForm {
        private final LinearLayout column;
        private final androidx.appcompat.app.AlertDialog dialog;

        DialogForm(String title) {
            column = ui.column();
            ui.padding(column, 16, 8);
            ScrollView scroll = new ScrollView(AgentsActivity.this);
            scroll.addView(column);
            dialog = new com.google.android.material.dialog.MaterialAlertDialogBuilder(AgentsActivity.this)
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
            edit.setBackground(ui.shape(Ui.SURFACE, 12, Ui.LINE));
            column.addView(edit, new LinearLayout.LayoutParams(-1, -2));
            return edit;
        }

        void show(String action, Runnable submit) {
            dialog.setButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE, action, (d, w) -> {});
            dialog.setOnShowListener(d -> dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
                    .setOnClickListener(v -> {
                        if (busy) return;
                        dialog.dismiss();
                        submit.run();
                    }));
            dialog.show();
        }
    }
}
