package cn.qwenpaw.android;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;

import org.json.JSONObject;

import java.util.*;

/**
 * The question-modal survey as a sheet over the conversation instead of a block appended to the
 * transcript.
 *
 * <p>The tool call stays parked until the plugin receives answers, so pinning the form to the end of
 * the message list put a tall card in the way of every later turn: it scrolled away, it re-rendered
 * with the list, and it pushed the real reply off screen. A survey is a conversation-level event, so
 * the chat now shows a banner at the top ("有问卷待回答") and the form opens on demand. Closing the
 * sheet keeps the answers in memory; the banner stays until the plugin accepts them.
 */
final class SurveySheet {
    /** Told when answers land (true) or the user just closes the sheet (false). */
    interface Callback { void changed(boolean answered); }

    private final MainActivity activity;
    private final ChatController c;
    private final Transcript.Row row;
    private final String toolCallId;
    private final Callback callback;

    private final QuestionCard.Survey survey = new QuestionCard.Survey();
    /** Question indices whose free-text field was opened through the "其他" row. */
    private final Set<Integer> others = new HashSet<>();
    private int page = 0;
    private boolean loading = true, sending = false;
    private String loadError = "";

    private BottomSheetDialog dialog;
    private TextView titleText, subtitle;
    private LinearLayout card, footer;
    private ScrollView scroll;
    /** The free-text field of the current page, so "其他" can focus it after a rebuild. */
    private EditText freeInput;
    /** Set when the rebuild that follows should hand focus to the free-text field. */
    private int focusFree = -1;

    private SurveySheet(MainActivity activity, ChatController c, Transcript.Row row, Callback callback) {
        this.activity = activity;
        this.c = c;
        this.row = row;
        this.callback = callback;
        this.toolCallId = idOf(row);
    }

    static void open(MainActivity activity, ChatController c, Transcript.Row row, Callback callback) {
        new SurveySheet(activity, c, row, callback).show();
    }

    /** The bare tool-call id; transcript rows prefix it with {@code call:}. */
    static String idOf(Transcript.Row row) {
        return row.id.startsWith("call:") ? row.id.substring(5) : row.id;
    }

    /** Whether this row is a survey whose tool call is still waiting for an answer. */
    static boolean pending(Transcript.Row row) {
        return survey(row) && !row.done && !row.failed && !row.interrupted;
    }

    /** Whether this row carries a survey payload at all. */
    static boolean survey(Transcript.Row row) {
        return (row.kind.equals("tool") || row.kind.equals("plugin"))
            && "question_modal".equals(row.title) && !row.params.isBlank();
    }

    /** Title read straight from the tool arguments, so the banner needs no round trip. */
    static String title(Transcript.Row row) {
        if (!survey(row)) return "";
        try {
            return QuestionCard.parse(Json.object(Json.parse(row.params))).title;
        } catch (Exception ignored) {
            return "";
        }
    }

    /**
     * One line for the transcript: the survey's name, never the form itself. The state is carried by
     * the trailing action ("去回答" / "查看"), so the label stays short.
     */
    static String label(Transcript.Row row) {
        String name = title(row);
        if (name.isEmpty()) name = "问卷";
        if (row.failed) return "问卷 · " + name + " · 失败";
        if (row.interrupted) return "问卷 · " + name + " · 已中断";
        return "问卷 · " + name;
    }

    // ---------------------------------------------------------------- sheet

    private void show() {
        dialog = new BottomSheetDialog(activity);
        LinearLayout box = activity.column();
        box.setPadding(activity.dp(18), activity.dp(10), activity.dp(18), activity.dp(14));
        box.setBackground(activity.design.shapeTop(Ui.BG, 28));
        View handle = new View(activity);
        handle.setBackground(activity.design.shape(Ui.LINE, 3, 0));
        LinearLayout.LayoutParams handleParams =
            new LinearLayout.LayoutParams(activity.dp(32), activity.dp(4));
        handleParams.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(handle, handleParams);
        activity.design.gap(box, 14);

        LinearLayout head = activity.design.row();
        titleText = activity.design.heading("问卷", 20);
        titleText.setMaxLines(2);
        titleText.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(titleText, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(activity.design.iconButton("关闭问卷", "close", v -> dialog.dismiss()));
        box.addView(head);
        subtitle = activity.design.text("", 12, Ui.MUTED);
        subtitle.setLineSpacing(activity.dp(3), 1);
        box.addView(subtitle);
        activity.design.gap(box, 12);

        // The card scrolls; the paging buttons stay pinned so "下一题" never moves out of reach.
        scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        card = activity.column();
        card.setBackground(activity.design.shape(Ui.SURFACE, 20, 0));
        card.setPadding(activity.dp(16), activity.dp(16), activity.dp(16), activity.dp(16));
        scroll.addView(card);
        box.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        activity.design.gap(box, 10);
        footer = activity.design.row();
        box.addView(footer, new LinearLayout.LayoutParams(-1, -2));

        dialog.setContentView(box, new ViewGroup.LayoutParams(-1, -1));
        dialog.getWindow().setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        View frame = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (frame != null) {
            frame.setBackground(activity.design.shapeTop(Ui.BG, 28));
            frame.getLayoutParams().height = ViewGroup.LayoutParams.MATCH_PARENT;
            frame.requestLayout();
        }
        BottomSheetBehavior<?> behavior = dialog.getBehavior();
        behavior.setFitToContents(false);
        behavior.setSkipCollapsed(true);
        behavior.setDraggable(false);
        behavior.setExpandedOffset(activity.dp(44));
        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        dialog.getWindow().setDimAmount(0.4f);
        activity.trackSurveySheet(dialog);
        dialog.show();
        if (frame != null) {
            // A MATCH_PARENT sheet overflows the bottom by the expanded offset; size it to the
            // container instead so the footer sits exactly above the navigation bar.
            frame.post(() -> {
                View container = dialog.findViewById(com.google.android.material.R.id.container);
                if (container == null || container.getHeight() == 0) return;
                int usable = container.getHeight() - activity.dp(44);
                if (usable > 0 && frame.getLayoutParams().height != usable) {
                    frame.getLayoutParams().height = usable;
                    frame.requestLayout();
                }
            });
        }
        // Seed from the tool arguments so the first frame is already readable.
        QuestionCard.Survey local = QuestionCard.parse(Json.object(Json.parse(row.params)));
        if (!local.questions.isEmpty()) copyInto(local);
        render();
        load();
    }

    private void copyInto(QuestionCard.Survey source) {
        survey.title = source.title;
        survey.questions.clear();
        survey.questions.addAll(source.questions);
        for (int i = 0; i < survey.questions.size(); i++) {
            survey.selected.putIfAbsent(i, new LinkedHashSet<>());
            survey.freeText.putIfAbsent(i, "");
        }
        // Answers that came back from the server (an already-answered survey, or a re-open) have to
        // land in our map: without this the read-only card showed every option unselected even
        // though the plugin had recorded a choice.
        for (Map.Entry<Integer, Set<String>> entry : source.selected.entrySet()) {
            Set<String> mine = survey.selected.computeIfAbsent(entry.getKey(), k -> new LinkedHashSet<>());
            if (mine.isEmpty()) mine.addAll(entry.getValue());
        }
        for (Map.Entry<Integer, String> entry : source.freeText.entrySet()) {
            if (survey.freeText.getOrDefault(entry.getKey(), "").isEmpty()) {
                survey.freeText.put(entry.getKey(), entry.getValue());
            }
        }
    }

    /** Asks the plugin for the live record: request id, resolved questions, and whether it is open. */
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
                if (scope != c.scope() || dialog == null || !dialog.isShowing()) return;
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

    // ---------------------------------------------------------------- rendering

    private void render() {
        if (card == null) return;
        card.removeAllViews();
        footer.removeAllViews();
        freeInput = null;
        header();
        if (loading) {
            card.addView(activity.design.text("正在读取问卷…", 13, Ui.MUTED));
            footer.setVisibility(View.GONE);
            return;
        }
        if (!loadError.isEmpty()) {
            card.addView(activity.design.text(loadError, 13, Ui.DANGER));
            activity.design.gap(card, 10);
            card.addView(activity.design.button("重试", "rotate", false, v -> {
                loading = true;
                loadError = "";
                render();
                load();
            }));
            footer.setVisibility(View.GONE);
            return;
        }
        if (survey.questions.isEmpty()) {
            card.addView(activity.design.text("问卷内容为空", 13, Ui.MUTED));
            footer.setVisibility(View.GONE);
            return;
        }
        List<Integer> pages = QuestionCard.visiblePages(survey);
        if (pages.isEmpty()) {
            // Every question is hidden by a showIf whose parent was never answered.
            card.addView(activity.design.text("这份问卷暂时没有可回答的问题", 13, Ui.MUTED));
            footer.setVisibility(View.GONE);
            return;
        }
        if (page >= pages.size()) page = Math.max(0, pages.size() - 1);
        questionBlock(pages.get(page), pages.size());
        if (!survey.notice.isEmpty()) {
            activity.design.gap(card, 12);
            TextView notice = activity.design.text(survey.notice, 13, Ui.DANGER);
            notice.setLineSpacing(activity.dp(2), 1);
            card.addView(notice);
        }
        if (survey.answered) {
            footer.setVisibility(View.GONE);
            return;
        }
        footer.setVisibility(View.VISIBLE);
        footer(pages);
    }

    private void header() {
        titleText.setText(survey.title.isEmpty() ? "问卷" : survey.title);
        String summary = QuestionCard.summary(survey);
        if (survey.answered) summary += " · 已提交";
        else if (requiresHuman()) summary += " · 人工作答";
        subtitle.setText(summary);
    }

    private boolean requiresHuman() {
        for (int index : QuestionCard.visiblePages(survey)) {
            if (survey.questions.get(index).requiresHuman) return true;
        }
        return false;
    }

    /** One question: its stem, tappable options, the plugin's recommended badge, and free text. */
    private void questionBlock(int index, int total) {
        QuestionCard.Question question = survey.questions.get(index);
        LinearLayout top = activity.design.row();
        top.addView(activity.design.text("第 " + (page + 1) + " / " + total + " 题", 13, Ui.MUTED));
        if (question.requiresHuman) top.addView(badge("需人工", Ui.WARNING, Ui.WARNING_BG));
        else if (question.optional) top.addView(badge("选填", Ui.MUTED, Ui.SOFT));
        else top.addView(badge("必填", Ui.DANGER, Ui.DANGER_BG));
        top.addView(new View(activity), new LinearLayout.LayoutParams(0, 1, 1));
        if (survey.answered) {
            TextView done = activity.design.text("已回答", 12, Ui.SUCCESS);
            done.setTypeface(activity.design.medium());
            top.addView(done);
        }
        card.addView(top);
        activity.design.gap(card, 14);

        TextView stem = activity.design.heading(question.title, 16);
        stem.setLineSpacing(activity.dp(4), 1);
        stem.setTextIsSelectable(true);
        card.addView(stem);
        activity.design.gap(card, 14);

        Set<String> chosen = survey.selected.computeIfAbsent(index, k -> new LinkedHashSet<>());
        boolean multi = "multi".equals(question.type);
        boolean readOnly = survey.answered;
        int number = 1;
        for (String option : question.options) {
            card.addView(optionRow(index, option, number++, question, chosen, multi, readOnly));
            activity.design.gap(card, 10);
        }

        // Free text: choice questions hide it behind an "其他" row (one tap to open), text questions
        // are nothing but this field.
        if (!question.options.isEmpty()) {
            card.addView(otherRow(index, readOnly));
            if (!others.contains(index) && survey.freeText.getOrDefault(index, "").isBlank()) {
                return;
            }
            activity.design.gap(card, 10);
        }
        String hint = "其他 / 补充说明（可留空）";
        if (question.type.equals("text") || question.options.isEmpty()) hint = "请输入回答…";
        EditText input = activity.field(hint, survey.freeText.getOrDefault(index, ""));
        input.setEnabled(!readOnly);
        input.setBackground(activity.design.shape(Ui.SURFACE_ALT, 14, Ui.LINE));
        input.addTextChangedListener(new SimpleWatcher(text -> survey.freeText.put(index, text)));
        card.addView(input, new LinearLayout.LayoutParams(-1, -2));
        freeInput = input;
        if (!readOnly && focusFree == index) {
            focusFree = -1;
            // The "其他" row rebuilt the card, which drops focus; give it back and raise the IME so
            // the tap does not look like it did nothing.
            input.requestFocus();
            input.post(() -> {
                android.view.inputmethod.InputMethodManager ime =
                    (android.view.inputmethod.InputMethodManager) activity.getSystemService(
                        android.content.Context.INPUT_METHOD_SERVICE);
                if (ime != null) ime.showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                // The keyboard shrinks the sheet, so the field itself may end up under it.
                input.requestRectangleOnScreen(new android.graphics.Rect(0, 0, input.getWidth(),
                    input.getHeight() + activity.dp(72)), true);
            });
        }
    }

    private TextView badge(String label, int ink, int background) {
        TextView badge = activity.design.text(label, 11, ink);
        badge.setPadding(activity.dp(8), activity.dp(3), activity.dp(8), activity.dp(3));
        badge.setBackground(activity.design.shape(background, 8, 0));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.leftMargin = activity.dp(8);
        badge.setLayoutParams(params);
        return badge;
    }

    /** A single tappable option: numbered disc, label, and the plugin's recommendation badge. */
    private View optionRow(int index, String option, int number, QuestionCard.Question question,
                           Set<String> chosen, boolean multi, boolean readOnly) {
        boolean picked = chosen.contains(option);
        boolean recommended = question.recommended.contains(option);
        LinearLayout line = activity.design.row();
        line.setMinimumHeight(activity.dp(56));
        line.setPadding(activity.dp(12), activity.dp(9), activity.dp(12), activity.dp(9));
        line.setBackground(activity.design.shape(picked ? Ui.TINT : Ui.SURFACE_ALT, 16,
            picked ? Ui.ACCENT : Ui.LINE));

        TextView disc = activity.design.text(String.valueOf(number), 13, picked ? Ui.onAccent() : Ui.MUTED);
        disc.setTypeface(activity.design.medium());
        disc.setGravity(Gravity.CENTER);
        disc.setBackground(activity.design.shape(picked ? Ui.ACCENT : Ui.SOFT, 14, 0));
        line.addView(disc, new LinearLayout.LayoutParams(activity.dp(28), activity.dp(28)));

        TextView label = activity.design.text(option, 15, picked ? Ui.ACCENT : Ui.INK);
        label.setMaxLines(4);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setLineSpacing(activity.dp(2), 1);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1);
        labelParams.leftMargin = activity.dp(12);
        line.addView(label, labelParams);

        if (recommended) line.addView(recommendedBadge());
        else if (picked) line.addView(activity.design.icon("check", Ui.ACCENT, 18));

        line.setContentDescription(option + (recommended ? "，AI 推荐" : "") + (picked ? "，已选中" : ""));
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

    private TextView recommendedBadge() {
        TextView badge = activity.design.text("AI 推荐", 11, Ui.ACCENT);
        badge.setPadding(activity.dp(8), activity.dp(3), activity.dp(8), activity.dp(3));
        badge.setBackground(activity.design.shape(Ui.TINT, 8, 0));
        return badge;
    }

    /** "其他" row: opens the free-text field, and echoes whatever was typed. */
    private View otherRow(int index, boolean readOnly) {
        String typed = survey.freeText.getOrDefault(index, "");
        boolean open = others.contains(index) || !typed.isEmpty();
        LinearLayout line = activity.design.row();
        line.setMinimumHeight(activity.dp(56));
        line.setPadding(activity.dp(12), activity.dp(9), activity.dp(12), activity.dp(9));
        line.setBackground(activity.design.shape(open ? Ui.TINT : Ui.SURFACE_ALT, 16,
            open ? Ui.ACCENT : Ui.LINE));

        TextView disc = activity.design.text("…", 13, open ? Ui.onAccent() : Ui.MUTED);
        disc.setTypeface(activity.design.medium());
        disc.setGravity(Gravity.CENTER);
        disc.setBackground(activity.design.shape(open ? Ui.ACCENT : Ui.SOFT, 14, 0));
        line.addView(disc, new LinearLayout.LayoutParams(activity.dp(28), activity.dp(28)));

        TextView label = activity.design.text(typed.isBlank() ? "其他" : typed, 15,
            typed.isBlank() ? (open ? Ui.ACCENT : Ui.INK) : Ui.INK);
        label.setMaxLines(3);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1);
        labelParams.leftMargin = activity.dp(12);
        line.addView(label, labelParams);
        if (!readOnly) line.addView(activity.design.icon(open ? "chevronUp" : "chevron", Ui.MUTED, 16));

        line.setContentDescription(open ? "收起其他输入" : "输入其他内容");
        if (!readOnly) {
            line.setOnClickListener(v -> {
                if (others.contains(index)) {
                    others.remove(index);
                    focusFree = -1;
                } else {
                    others.add(index);
                    focusFree = index;
                }
                render();
            });
        }
        return line;
    }

    /** Paging and submit, mirroring the console's 上一题 / 下一题 + 提交. */
    /** Paging resets the card's scroll: the next question should start at its stem, not mid-way. */
    private void goPage(int target) {
        page = target;
        focusFree = -1;
        render();
        if (scroll != null) scroll.post(() -> scroll.scrollTo(0, 0));
    }

    private void footer(List<Integer> pages) {
        boolean last = page >= pages.size() - 1;
        MaterialButton previous = activity.design.button("上一题", null, false, v -> {
            if (page > 0) goPage(page - 1);
        });
        previous.setEnabled(page > 0);
        previous.setMinHeight(activity.dp(52));
        previous.setCornerRadius(activity.dp(26));
        previous.setTextSize(15);
        footer.addView(previous, new LinearLayout.LayoutParams(0, activity.dp(52), 1));

        activity.design.gapRow(footer, 10);

        MaterialButton next = activity.design.button(last ? (sending ? "提交中…" : "提交") : "下一题",
            null, true, v -> {
                if (!last) goPage(page + 1);
                else submit();
            });
        next.setEnabled(!sending);
        next.setMinHeight(activity.dp(52));
        next.setCornerRadius(activity.dp(26));
        next.setTextSize(15);
        footer.addView(next, new LinearLayout.LayoutParams(0, activity.dp(52), 1.4f));
    }

    /** Posts the answers; the plugin wakes the parked tool call, so the turn then finishes. */
    private void submit() {
        if (sending) return;
        if (survey.requestId.isEmpty()) {
            // Nothing to post against: the plugin never registered this call (it restarted, or the
            // survey expired). Say so instead of doing nothing when 提交 is tapped.
            survey.notice = "问卷已失效，请让智能体重新发起";
            render();
            return;
        }
        sending = true;
        render();
        long scope = c.scope();
        String sessionId = survey.sessionId.isEmpty()
            ? (c.chat == null ? "" : Json.str(c.chat, "id")) : survey.sessionId;
        JSONObject body = Json.obj("request_id", survey.requestId, "session_id", sessionId,
            "answers", QuestionCard.answers(survey), "other", survey.other,
            "attachments", new org.json.JSONArray());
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
                    render();
                    callback.changed(true);
                    activity.notice("问卷已提交");
                    if (dialog != null) dialog.dismiss();
                } else {
                    // Keep the form on screen: replacing it with the error page threw away the
                    // answers the user had just typed.
                    survey.notice = failure;
                    render();
                }
            });
        }, "question-answer").start();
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
