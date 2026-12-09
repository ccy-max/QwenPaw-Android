package cn.qwenpaw.android;

import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import org.json.JSONObject;

import java.util.*;

/**
 * Renders a question-modal survey as native controls, and submits it to the plugin's HTTP API.
 *
 * <p>The web console renders these cards from the plugin's own bundle, which the app cannot reuse,
 * so this mirrors the same behaviour: one question per page, tappable options with the plugin's
 * recommended badge, a free-text box, conditional pages that appear as earlier answers change, and
 * a submit that wakes the blocked tool call.
 */
final class QuestionnaireView {
    private final MainActivity activity;
    private final ChatController c;
    private final MessageAdapter adapter;
    private final Transcript.Row row;
    private final String toolCallId;
    private final LinearLayout root;

    private final QuestionCard.Survey survey = new QuestionCard.Survey();
    private int page = 0;
    private boolean loading = true, sending = false;
    private String loadError = "";

    QuestionnaireView(MainActivity activity, ChatController c, MessageAdapter adapter, Transcript.Row row) {
        this.activity = activity;
        this.c = c;
        this.adapter = adapter;
        this.row = row;
        this.toolCallId = row.id.startsWith("call:") ? row.id.substring(5) : row.id;
        this.root = activity.column();
    }

    /** The card itself; the caller adds it to the transcript. */
    View build() {
        root.setBackground(activity.design.shape(Color.WHITE, 16, Ui.LINE));
        root.setPadding(activity.dp(14), activity.dp(12), activity.dp(14), activity.dp(12));
        // Seed from the tool arguments so the card is readable before the HTTP lookup returns.
        QuestionCard.Survey local = QuestionCard.parse(Json.object(Json.parse(row.params)));
        if (!local.questions.isEmpty()) copyInto(local);
        render();
        load();
        return root;
    }

    private void copyInto(QuestionCard.Survey source) {
        survey.title = source.title;
        survey.questions.clear();
        survey.questions.addAll(source.questions);
        for (int i = 0; i < survey.questions.size(); i++) {
            survey.selected.putIfAbsent(i, new LinkedHashSet<>());
            survey.freeText.putIfAbsent(i, "");
        }
    }

    /** Asks the plugin for the live record: request id, resolved questions, and whether it is still open. */
    private void load() {
        long scope = c.scope();
        String sessionId = c.chat == null ? "" : Json.str(c.chat, "id");
        new Thread(() -> {
            QuestionCard.Survey resolved = null;
            String error = "";
            boolean answered = false;
            try {
                JSONObject pending = c.api().questionResolve(toolCallId, sessionId);
                if (pending.optBoolean("found")) {
                    resolved = QuestionCard.parse(pending);
                    resolved.requestId = Json.str(pending, "request_id");
                    resolved.sessionId = Json.str(pending, "session_id", sessionId);
                    resolved.agentId = Json.str(pending, "agent_id", c.agent);
                } else {
                    // Not pending any more: either answered earlier or the plugin restarted.
                    JSONObject result = c.api().questionResult(toolCallId);
                    JSONObject decisions = Json.object(result.opt("decisions"));
                    if (result.optBoolean("found") && decisions != null) {
                        resolved = QuestionCard.parse(Json.object(Json.parse(row.params)));
                        QuestionCard.applyDecisions(resolved, decisions);
                        answered = true;
                    }
                }
            } catch (Exception e) {
                error = e.getMessage() == null ? "无法连接问卷服务" : e.getMessage();
            }
            QuestionCard.Survey ready = resolved;
            boolean done = answered;
            String failure = error;
            c.main.post(() -> {
                if (scope != c.scope()) return;
                loading = false;
                if (ready != null) {
                    copyInto(ready);
                    survey.requestId = ready.requestId;
                    survey.sessionId = ready.sessionId;
                    survey.agentId = ready.agentId;
                    survey.answered = done;
                }
                loadError = failure;
                render();
            });
        }, "question-resolve").start();
    }

    private void render() {
        root.removeAllViews();
        header();
        if (loading) {
            root.addView(activity.design.text("正在读取问卷…", 12, Ui.MUTED));
            return;
        }
        if (!loadError.isEmpty()) {
            root.addView(activity.design.text(loadError, 12, Ui.DANGER));
            ui_gap(6);
            MaterialButton retry = activity.design.button("重试", "rotate", false, v -> {
                loading = true;
                loadError = "";
                render();
                load();
            });
            root.addView(retry);
            return;
        }
        if (survey.questions.isEmpty()) {
            root.addView(activity.design.text("问卷内容为空", 12, Ui.MUTED));
            return;
        }

        List<Integer> pages = QuestionCard.visiblePages(survey);
        if (page >= pages.size()) page = Math.max(0, pages.size() - 1);
        int index = pages.get(page);
        questionBlock(index, pages.size());

        // Footer turns read-only once the survey has been answered on the server.
        if (survey.answered) return;
        ui_gap(10);
        footer(pages);
    }

    private void header() {
        LinearLayout head = activity.design.row();
        head.addView(activity.design.icon("question", Ui.ACCENT, 17));
        String title = survey.title.isEmpty() ? "问卷" : survey.title;
        TextView name = activity.design.heading(title, 14);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(activity.dp(8), 0, 0, 0);
        head.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        TextView summary = activity.design.text(QuestionCard.summary(survey), 11,
            survey.answered ? Ui.SUCCESS : Ui.MUTED);
        head.addView(summary);
        root.addView(head);

        // The plugin records which model produced the survey and whether a human is required.
        if (row.done || survey.answered) {
            ui_gap(4);
            TextView state = activity.design.text(survey.answered ? "✓ 已回答" : "等待回答", 11,
                survey.answered ? Ui.SUCCESS : Ui.WARNING);
            root.addView(state);
        }
        ui_gap(10);
    }

    /** One question: its stem, tappable options, the recommended badge, and a free-text box. */
    private void questionBlock(int index, int total) {
        QuestionCard.Question question = survey.questions.get(index);
        LinearLayout row = activity.design.row();
        TextView counter = activity.design.text((page + 1) + "/" + total, 11, Ui.MUTED);
        row.addView(counter);
        if (question.requiresHuman) {
            TextView badge = activity.design.text("需人工", 10, Ui.WARNING);
            badge.setPadding(activity.dp(6), activity.dp(1), activity.dp(6), activity.dp(1));
            badge.setBackground(activity.design.shape(Ui.WARNING_BG, 6, 0));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.leftMargin = activity.dp(6);
            row.addView(badge, params);
        }
        if (question.optional) {
            TextView badge = activity.design.text("可选", 10, Ui.MUTED);
            badge.setPadding(activity.dp(6), activity.dp(1), activity.dp(6), activity.dp(1));
            badge.setBackground(activity.design.shape(Ui.SOFT, 6, 0));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.leftMargin = activity.dp(6);
            row.addView(badge, params);
        }
        root.addView(row);
        ui_gap(6);

        TextView stem = activity.design.text(question.title, 14, MainActivity.INK);
        stem.setTextIsSelectable(true);
        stem.setLineSpacing(activity.dp(3), 1);
        root.addView(stem);
        ui_gap(10);

        Set<String> chosen = survey.selected.computeIfAbsent(index, k -> new LinkedHashSet<>());
        boolean multi = "multi".equals(question.type);
        boolean readOnly = survey.answered;
        int number = 1;
        for (String option : question.options) {
            root.addView(optionRow(index, option, number++, question, chosen, multi, readOnly));
            ui_gap(6);
        }

        // Free-text box: all choice questions allow it, and text questions are nothing but this.
        String hint = question.type.equals("text") ? "请输入回答…"
            : question.options.isEmpty() ? "请输入回答…" : "其他 / 补充说明（可留空）";
        android.widget.EditText input = activity.field(hint, survey.freeText.getOrDefault(index, ""));
        input.setEnabled(!readOnly);
        input.setTag("q-free-" + index);
        input.addTextChangedListener(new SimpleWatcher(text -> survey.freeText.put(index, text)));
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(-1, -2);
        inputParams.topMargin = activity.dp(2);
        root.addView(input, inputParams);
    }

    /** A single tappable option row: checkbox/radio affordance, text, and the recommended badge. */
    private View optionRow(int index, String option, int number, QuestionCard.Question question,
                           Set<String> chosen, boolean multi, boolean readOnly) {
        boolean picked = chosen.contains(option);
        boolean recommended = question.recommended.contains(option);
        LinearLayout line = activity.design.row();
        line.setPadding(activity.dp(10), activity.dp(10), activity.dp(10), activity.dp(10));
        line.setBackground(activity.design.shape(picked ? Ui.TINT : Ui.SOFT, 10, picked ? Ui.ACCENT : 0));

        TextView label = activity.design.text(number + ". " + option, 13, picked ? Ui.ACCENT : MainActivity.INK);
        label.setMaxLines(4);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setLineSpacing(activity.dp(2), 1);
        line.addView(label, new LinearLayout.LayoutParams(0, -2, 1));

        if (recommended) {
            TextView badge = activity.design.text("推荐", 10, Ui.SUCCESS);
            badge.setPadding(activity.dp(5), activity.dp(1), activity.dp(5), activity.dp(1));
            badge.setBackground(activity.design.shape(Ui.SUCCESS_BG, 6, 0));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.leftMargin = activity.dp(6);
            line.addView(badge, params);
        }
        if (picked) {
            line.addView(activity.design.icon("check", Ui.ACCENT, 15));
        }
        line.setContentDescription(option + (recommended ? "，推荐项" : "") + (picked ? "，已选中" : ""));
        if (!readOnly) {
            line.setOnClickListener(v -> {
                if (multi) {
                    if (!chosen.remove(option)) chosen.add(option);
                } else {
                    chosen.clear();
                    chosen.add(option);
                }
                render();
            });
        }
        return line;
    }

    /** Paging and submit, mirroring the console's 上一步 / 下一步 + 提交. */
    private void footer(List<Integer> pages) {
        LinearLayout bar = activity.design.row();
        MaterialButton previous = activity.design.button("上一步", null, false, v -> {
            if (page > 0) {
                page--;
                render();
            }
        });
        previous.setEnabled(page > 0);
        bar.addView(previous);
        bar.addView(new View(activity), new LinearLayout.LayoutParams(0, 1, 1));

        boolean last = page >= pages.size() - 1;
        MaterialButton next = activity.design.button(last ? (sending ? "提交中…" : "提交") : "下一步", null, true, v -> {
            if (!last) {
                page++;
                render();
            } else submit();
        });
        next.setEnabled(!sending);
        bar.addView(next);
        root.addView(bar);
    }

    /** Posts the answers; the plugin wakes the parked tool call, so the transcript then shows its result. */
    private void submit() {
        if (sending || survey.requestId.isEmpty()) return;
        sending = true;
        render();
        long scope = c.scope();
        String sessionId = survey.sessionId.isEmpty()
            ? (c.chat == null ? "" : Json.str(c.chat, "id")) : survey.sessionId;
        JSONObject body = Json.obj("request_id", survey.requestId, "session_id", sessionId,
            "answers", QuestionCard.answers(survey), "other", survey.other, "attachments", new org.json.JSONArray());
        new Thread(() -> {
            String error = "";
            boolean ok = false;
            try {
                JSONObject response = c.api().questionAnswer(body);
                ok = response.optBoolean("ok", true);
                if (!ok) error = Json.str(response, "message", "提交失败");
            } catch (Exception e) {
                error = e.getMessage() == null ? "提交失败" : e.getMessage();
            }
            boolean done = ok;
            String failure = error;
            c.main.post(() -> {
                if (scope != c.scope()) return;
                sending = false;
                if (done) {
                    survey.answered = true;
                    survey.notice = "";
                } else {
                    survey.notice = failure;
                }
                render();
                adapter.update(c.transcript.rows());
            });
        }, "question-answer").start();
    }

    private void ui_gap(int dp) {
        root.addView(new View(activity), new LinearLayout.LayoutParams(1, activity.dp(dp)));
    }

    /** Minimal TextWatcher so a lambda can update the answer map. */
    private static final class SimpleWatcher implements android.text.TextWatcher {
        interface Sink { void accept(String text); }
        private final Sink sink;
        SimpleWatcher(Sink sink) { this.sink = sink; }
        public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
        public void afterTextChanged(android.text.Editable e) {}
        public void onTextChanged(CharSequence s, int a, int b, int c) { sink.accept(s.toString()); }
    }
}
