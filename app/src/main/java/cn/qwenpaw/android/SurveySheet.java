package cn.qwenpaw.android;

import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.*;

/**
 * The question-modal survey as a sheet over the conversation, driven by the plugin's
 * authoritative {@code SurveyState}.
 *
 * <p>Plugin 3.x keeps answers / cursor / mode / per-question analysis on the server and lets the
 * card subscribe to {@code /survey-stream} (SSE). This sheet renders that state, sends every edit
 * back as a {@code /survey-action} ({@code set_answer}, {@code goto}, {@code set_mode}), and only
 * the final submit goes through {@code /answer}. That is what makes auto-analyze / recommend-only
 * modes, multi-device consistency and server-side progression work: closing the sheet does not
 * stop the backend.
 *
 * <p>The conversation itself only shows a banner ("有问卷待回答"); the form opens on demand and
 * closing it keeps all state on the server.
 */
final class SurveySheet {
    /** Told when answers land (true) or the user just closes the sheet (false). */
    interface Callback { void changed(boolean answered); }

    private final MainActivity activity;
    private final ChatController c;
    private final Transcript.Row row;
    private final String toolCallId;
    private final Callback callback;
    private final long scope;

    private final QuestionModalClient client;

    /** The survey form model, kept in sync with the plugin's SurveyState. */
    private final QuestionCard.Survey survey = new QuestionCard.Survey();
    /** Question indices whose free-text "other" field was opened through the 其他 row. */
    private final Set<Integer> others = new HashSet<>();
    /** Effective config (badges, gate, template, analysis options) as served by /effective-config. */
    private JSONObject config = new JSONObject();
    private JSONArray modelOptions = new JSONArray();
    private JSONArray templates = new JSONArray();

    /** Visible page index; the last page (== visible question count) is the final "other" page. */
    private int page = 0;
    private boolean loading = true, sending = false, skipping = false, releasing = false;
    private String loadError = "";
    private String gateMessage = "";
    private boolean dead = false;
    /** Question whose analysis panel is expanded, or -1. */
    private int analysisOpen = -1;
    /** Slow-question hint: which question the timer belongs to and whether it has fired. */
    private int slowStep = -1;
    private boolean slowFired = false;

    private BottomSheetDialog dialog;
    private TextView titleText, subtitle;
    private LinearLayout modeRow, card, footer;
    private ScrollView scroll;
    private EditText freeInput;
    private int focusFree = -1;

    // ── live state sync ──
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<String> dirtyKeys = new HashSet<>();
    private final Map<String, Integer> editSeq = new HashMap<>();
    private final Map<String, Runnable> pendingPush = new HashMap<>();
    private final Map<Integer, Boolean> analyzing = new HashMap<>();
    private final Map<Integer, String> analysisError = new HashMap<>();
    private volatile boolean closed = false;
    private volatile boolean streamStarted = false;
    private volatile int streamRev = 0;
    private volatile okhttp3.Call streamCall;
    /** Page the user jumped to locally; SSE echoes with the older cursor must not snap it back. */
    private int pendingCursor = -1;
    private boolean uploading = false;
    private String uploadError = "";

    private final Runnable slowCheck = () -> {
        if (closed) return;
        slowFired = true;
        render();
    };

    private SurveySheet(MainActivity activity, ChatController c, Transcript.Row row, Callback callback) {
        this.activity = activity;
        this.c = c;
        this.row = row;
        this.callback = callback;
        this.toolCallId = idOf(row);
        this.scope = c.scope();
        this.client = new QuestionModalClient(c.api());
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

    /**
     * Whether the streamed tool arguments have fully arrived and parse into a real form. Auto-opening
     * on a half-streamed params string showed an empty "0 个问题" sheet that never filled in.
     */
    static boolean ready(Transcript.Row row) {
        if (!pending(row)) return false;
        Object payload = Json.parse(row.params);
        return payload instanceof JSONObject object
            && !QuestionCard.parse(object).questions.isEmpty();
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
        head.addView(activity.design.iconButton("更多操作", "more", v -> moreMenu()));
        head.addView(activity.design.iconButton("关闭问卷", "close", v -> dialog.dismiss()));
        box.addView(head);
        subtitle = activity.design.text("", 12, Ui.MUTED);
        subtitle.setLineSpacing(activity.dp(3), 1);
        box.addView(subtitle);
        activity.design.gap(box, 8);

        modeRow = activity.design.column();
        box.addView(modeRow);
        activity.design.gap(box, 8);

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
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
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
        dialog.setOnDismissListener(d -> {
            closeStream();
            activity.onSurveySheetDismissed(dialog);
        });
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

    private void closeStream() {
        closed = true;
        try { handler.removeCallbacksAndMessages(null); } catch (Exception ignored) { }
        try {
            if (streamCall != null) streamCall.cancel();
        } catch (Exception ignored) { }
    }

    private void copyInto(QuestionCard.Survey source) {
        if (source.title != null && !source.title.isEmpty()) survey.title = source.title;
        survey.questions.clear();
        survey.questions.addAll(source.questions);
        for (int i = 0; i < survey.questions.size(); i++) {
            survey.selected.computeIfAbsent(i, k -> new LinkedHashSet<>());
            survey.freeText.putIfAbsent(i, "");
            survey.attachments.computeIfAbsent(i, k -> new ArrayList<>());
        }
        for (Map.Entry<Integer, Set<String>> entry : source.selected.entrySet()) {
            Set<String> mine = survey.selected.computeIfAbsent(entry.getKey(), k -> new LinkedHashSet<>());
            if (mine.isEmpty()) mine.addAll(entry.getValue());
        }
        for (Map.Entry<Integer, String> entry : source.freeText.entrySet()) {
            if (survey.freeText.getOrDefault(entry.getKey(), "").isEmpty()) {
                survey.freeText.put(entry.getKey(), entry.getValue());
            }
        }
        for (Map.Entry<Integer, List<JSONObject>> entry : source.attachments.entrySet()) {
            List<JSONObject> mine = survey.attachments.computeIfAbsent(entry.getKey(), k -> new ArrayList<>());
            if (mine.isEmpty()) mine.addAll(entry.getValue());
        }
        if (survey.skipped.isEmpty()) survey.skipped.addAll(source.skipped);
        if (survey.finalAttachments.isEmpty()) survey.finalAttachments.addAll(source.finalAttachments);
        if (survey.other.isEmpty()) survey.other = source.other;
        survey.answered |= source.answered;
        if (!source.requestId.isEmpty()) survey.requestId = source.requestId;
        if (!source.sessionId.isEmpty()) survey.sessionId = source.sessionId;
        if (!source.agentId.isEmpty()) survey.agentId = source.agentId;
        if (survey.perQuestion.length() == 0) survey.perQuestion = source.perQuestion;
        if (survey.prefs.length() == 0) survey.prefs = source.prefs;
    }

    /** Loads the authoritative state, effective config, model list and templates, then streams. */
    private void load() {
        String sessionId = c.chat == null ? "" : Json.str(c.chat, "id");
        new Thread(() -> {
            JSONObject readyState = null;
            QuestionCard.Survey resolved = null;
            boolean answered = false, orphan = false;
            String error = "";
            JSONObject configValue = null;
            JSONArray modelsValue = new JSONArray();
            JSONArray templatesValue = new JSONArray();
            String template = "";
            try {
                QuestionModalClient api = new QuestionModalClient(c.api());
                JSONObject stateResponse = api.state(toolCallId);
                if (stateResponse.optBoolean("found", false)) {
                    readyState = Json.object(stateResponse.opt("state"));
                    if ("submitted".equals(Json.str(readyState, "status"))) answered = true;
                } else {
                    // No state record: either already answered, or the plugin restarted.
                    JSONObject pending = c.api().questionResolve(toolCallId, sessionId);
                    if (pending.optBoolean("found", false)) {
                        resolved = QuestionCard.parse(pending);
                        resolved.requestId = Json.str(pending, "request_id");
                        resolved.sessionId = Json.str(pending, "session_id", sessionId);
                        resolved.agentId = Json.str(pending, "agent_id", c.agent);
                    } else {
                        if (pending.optBoolean("orphan", false)) orphan = true;
                        JSONObject result = c.api().questionResult(toolCallId);
                        JSONObject decisions = Json.object(result.opt("decisions"));
                        if (result.optBoolean("found", false) && decisions != null && decisions.length() > 0) {
                            resolved = QuestionCard.parse(Json.object(Json.parse(row.params)));
                            QuestionCard.applyDecisions(resolved, decisions);
                            resolved.requestId = Json.str(result, "request_id");
                            answered = true;
                        }
                    }
                }
                try {
                    JSONObject effective = api.effectiveConfig(c.agent);
                    configValue = Json.object(effective.opt("config"));
                    template = Json.str(configValue, "template_id");
                } catch (Exception ignored) { }
                try {
                    templatesValue = Json.array(api.templates().opt("items"));
                } catch (Exception ignored) { }
                try {
                    modelsValue = QuestionModalClient.modelOptions(c.api().call("GET", "/models", null));
                } catch (Exception ignored) { }
            } catch (Exception e) {
                error = QuestionModalClient.friendlyError(e);
            }
            final JSONObject state = readyState;
            final QuestionCard.Survey resolvedSurvey = resolved;
            final boolean done = answered, isOrphan = orphan;
            final String failure = error;
            final JSONObject cfg = configValue;
            final JSONArray models = modelsValue, tpls = templatesValue;
            final String tpl = template;
            c.main.post(() -> {
                if (scope != c.scope() || closed || dialog == null || !dialog.isShowing()) return;
                loading = false;
                if (cfg != null) config = cfg;
                modelOptions = models;
                templates = tpls;
                if (effectiveTemplateId.isEmpty()) effectiveTemplateId = tpl;
                if (state != null) {
                    QuestionCard.applyState(survey, state, null);
                    if (survey.requestId.isEmpty()) survey.requestId = Json.str(state, "request_id");
                    if (survey.sessionId.isEmpty()) survey.sessionId = Json.str(state, "session_id", sessionId);
                    if (survey.agentId.isEmpty()) survey.agentId = Json.str(state, "agent_id", c.agent);
                    survey.rev = Math.max(survey.rev, state.optInt("rev", 0));
                    streamRev = survey.rev;
                    page = Math.max(0, Math.min(survey.cursor, QuestionCard.visiblePages(survey).size()));
                } else if (resolvedSurvey != null) {
                    copyInto(resolvedSurvey);
                    if (done) survey.answered = true;
                }
                String prefsTemplate = Json.str(survey.prefs, "template_id");
                if (!prefsTemplate.isEmpty()) effectiveTemplateId = prefsTemplate;
                if (survey.answered) contextDone();
                if (isOrphan && state == null && resolvedSurvey == null) dead = true;
                loadError = failure;
                render();
                if (state != null) startStream();
            });
        }, "question-resolve").start();
    }

    private String effectiveTemplateId = "";

    // ---------------------------------------------------------------- live stream

    private void startStream() {
        if (streamStarted) return;
        streamStarted = true;
        Thread thread = new Thread(() -> {
            int failures = 0;
            while (!closed && dialog != null) {
                try {
                    String path = QuestionModalClient.PREFIX + "/survey-stream?tool_call_id="
                        + ApiClient.enc(toolCallId) + "&since_rev=" + streamRev;
                    okhttp3.Call call = c.api().apiCall("GET", path, null);
                    streamCall = call;
                    try (okhttp3.Response response = call.execute()) {
                        if (closed) break;
                        if (!response.isSuccessful() || response.body() == null) {
                            throw new java.io.IOException("stream HTTP " + response.code());
                        }
                        failures = 0;
                        try (BufferedReader reader = new BufferedReader(response.body().charStream())) {
                            String line;
                            while (!closed && (line = reader.readLine()) != null) {
                                if (!line.startsWith("data:")) continue;
                                Object parsed = Json.parse(line.substring(5).trim());
                                if (!(parsed instanceof JSONObject event)) continue;
                                String kind = Json.str(event, "kind");
                                if ("ping".equals(kind)) continue;
                                if ("snapshot".equals(kind) || "change".equals(kind)) {
                                    onStreamState(event.optInt("rev", 0), event.optJSONObject("state"));
                                }
                            }
                        }
                    }
                } catch (Exception ignored) { /* reconnect with the last known rev */ }
                if (closed) break;
                try {
                    failures = Math.min(failures + 1, 5);
                    Thread.sleep(600L * failures);
                } catch (InterruptedException e) {
                    break;
                }
            }
        }, "survey-stream");
        thread.start();
    }

    private void onStreamState(int rev, JSONObject state) {
        if (state == null) return;
        streamRev = Math.max(streamRev, rev);
        c.main.post(() -> {
            if (closed || dialog == null) return;
            if (rev > 0 && rev < survey.rev) return;
            String before = signature() + "|" + answersSignature() + "|" + page;
            Set<String> protect = new HashSet<>();
            for (String key : dirtyKeys) protect.add(key);
            QuestionCard.applyState(survey, state, protect);
            survey.rev = Math.max(survey.rev, rev);
            if (survey.requestId.isEmpty()) survey.requestId = Json.str(state, "request_id", survey.requestId);
            int visibleCount = QuestionCard.visiblePages(survey).size();
            int serverPage = Math.max(0, Math.min(survey.cursor, visibleCount));
            if (pendingCursor >= 0) {
                if (survey.cursor == pendingCursor) pendingCursor = -1;
            } else if (serverPage != page) {
                page = serverPage;
            }
            String after = signature() + "|" + answersSignature() + "|" + page;
            boolean changed = !before.equals(after);
            if (changed) {
                render();
                if (survey.answered) {
                    contextDone();
                    callback.changed(true);
                }
            }
        });
    }

    private void contextDone() {
        // Once the server marked the survey as submitted (by us, by auto mode, or by skip) the
        // banner must not keep inviting the user to answer.
        if (survey.answered) callback.changed(true);
    }

    private String signature() {
        return Json.obj(
            "title", survey.title, "mode", survey.mode, "status", survey.status,
            "cursor", survey.cursor, "answered", survey.answered, "skip", survey.skipReason,
            "orphan", survey.orphan, "released", survey.released, "model", survey.modelOverride,
            "dead", dead, "per", survey.perQuestion.toString(), "questions", survey.questions.size(),
            "gate", gateMessage, "notice", survey.notice, "analysisOpen", analysisOpen,
            "analyzing", analyzing.toString(), "analysisError", analysisError.toString(),
            "template", effectiveTemplateId, "uploading", uploading, "uploadError", uploadError
        ).toString();
    }

    private String answersSignature() {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < survey.questions.size(); i++) {
            builder.append(i).append(':')
                .append(survey.selected.getOrDefault(i, Collections.emptySet()))
                .append('|').append(survey.freeText.getOrDefault(i, ""))
                .append('|').append(survey.attachments.getOrDefault(i, Collections.emptyList()))
                .append('|').append(survey.skipped.contains(i)).append(';');
        }
        builder.append("other|").append(survey.other).append('|').append(survey.finalAttachments);
        return builder.toString();
    }

    // ---------------------------------------------------------------- actions

    private void pushAction(String action, JSONObject payload) {
        final ApiClient api = c.api();
        new Thread(() -> {
            try {
                new QuestionModalClient(api).action(toolCallId, action, payload);
            } catch (Exception ignored) { }
        }, "survey-action").start();
    }

    /** Local edit on question index: mark dirty and queue a debounced set_answer action. */
    private void queueSetAnswer(int index) {
        String key = "q" + index;
        int seq = editSeq.getOrDefault(key, 0) + 1;
        editSeq.put(key, seq);
        dirtyKeys.add(key);
        Runnable previous = pendingPush.remove(key);
        if (previous != null) handler.removeCallbacks(previous);
        Runnable push = () -> {
            pendingPush.remove(key);
            pushAnswer(index, seq);
        };
        pendingPush.put(key, push);
        handler.postDelayed(push, 350);
    }

    private void pushAnswer(int index, int seq) {
        final String key = "q" + index;
        final JSONObject payload = QuestionCard.answerPayload(survey, index);
        final ApiClient api = c.api();
        new Thread(() -> {
            JSONObject state = null;
            try {
                JSONObject response = new QuestionModalClient(api).action(toolCallId, "set_answer",
                    Json.obj("key", key, "answer", payload));
                state = Json.object(response.opt("state"));
            } catch (Exception ignored) { }
            final JSONObject snapshot = state;
            c.main.post(() -> {
                if (editSeq.getOrDefault(key, 0) == seq) dirtyKeys.remove(key);
                // Apply this action's authoritative snapshot immediately so a slower SSE event
                // from an earlier answer (without the just-uploaded attachment) cannot win.
                if (snapshot != null && snapshot.length() > 0) {
                    onStreamState(snapshot.optInt("rev", 0), snapshot);
                }
            });
        }, "survey-set-answer").start();
    }

    private void queueGoto(int target) {
        pushAction("goto", Json.obj("cursor", target));
    }

    private String sessionId() {
        if (!survey.sessionId.isEmpty()) return survey.sessionId;
        return c.chat == null ? "" : Json.str(c.chat, "id");
    }

    // ---------------------------------------------------------------- config

    private boolean cfgBool(String key, boolean fallback) {
        if (config.has(key) && !config.isNull(key)) return config.optBoolean(key, fallback);
        if (survey.prefs.has(key) && !survey.prefs.isNull(key)) return survey.prefs.optBoolean(key, fallback);
        return fallback;
    }

    private String cfgStr(String key, String fallback) {
        if (config.has(key) && !config.isNull(key)) return Json.str(config, key, fallback);
        if (survey.prefs.has(key) && !survey.prefs.isNull(key)) return Json.str(survey.prefs, key, fallback);
        return fallback;
    }

    private int cfgInt(String key, int fallback) {
        if (config.has(key) && !config.isNull(key)) return config.optInt(key, fallback);
        if (survey.prefs.has(key) && !survey.prefs.isNull(key)) return survey.prefs.optInt(key, fallback);
        return fallback;
    }

    private String modeOf(String value) {
        return switch (value == null ? "" : value) {
            case "ai" -> "自动分析";
            case "recommend" -> "只用推荐";
            default -> "人工";
        };
    }

    private String currentModelId() {
        if (!survey.modelOverride.isEmpty()) return survey.modelOverride;
        String prefsModel = Json.str(survey.prefs, "model_id");
        if (!prefsModel.isEmpty()) return prefsModel;
        return cfgStr("model_id", "");
    }

    private String modelName() {
        String id = currentModelId();
        if (id.isEmpty()) return "跟随默认";
        return QuestionModalClient.modelLabel(modelOptions, id);
    }

    // ---------------------------------------------------------------- rendering

    private void renderModeRow() {
        modeRow.removeAllViews();
        if (survey.questions.isEmpty() || survey.answered) {
            modeRow.setVisibility(View.GONE);
            return;
        }
        modeRow.setVisibility(View.VISIBLE);
        // Mode chips split the full width evenly; the model picker gets its own selector row so a
        // long model name can never squeeze the three mode chips off the line.
        String[] modes = {"ai", "recommend", "manual"};
        String[] labels = {"自动分析", "只用推荐", "人工"};
        LinearLayout chips = activity.design.row();
        for (int i = 0; i < modes.length; i++) {
            final String mode = modes[i];
            boolean active = mode.equals(survey.mode);
            MaterialButton chip = activity.design.chip(labels[i], null, v -> chooseMode(mode));
            chip.setTextSize(12);
            chip.setSingleLine(true);
            chip.setMinHeight(activity.dp(38));
            chip.setMinimumHeight(activity.dp(38));
            chip.setCornerRadius(activity.dp(19));
            chip.setPadding(activity.dp(6), 0, activity.dp(6), 0);
            chip.setInsetTop(activity.dp(8));
            chip.setInsetBottom(activity.dp(8));
            if (active) activity.design.tone(chip, Ui.ACCENT, Ui.onAccent());
            else activity.design.tone(chip, Ui.SOFT, Ui.INK);
            chip.setContentDescription("答题模式：" + labels[i] + (active ? "，已选中" : ""));
            chips.addView(chip, new LinearLayout.LayoutParams(0, activity.dp(38), 1));
            if (i < modes.length - 1) activity.design.gapRow(chips, 6);
        }
        modeRow.addView(chips);
        activity.design.gap(modeRow, 8);

        LinearLayout modelRow = activity.design.row();
        modelRow.setMinimumHeight(activity.dp(42));
        modelRow.setPadding(activity.dp(12), activity.dp(8), activity.dp(10), activity.dp(8));
        modelRow.setBackground(activity.design.shape(Ui.SURFACE_ALT, 14, Ui.LINE));
        modelRow.setClickable(true);
        modelRow.setFocusable(true);
        modelRow.addView(activity.design.icon("spark", Ui.ACCENT, 16));
        TextView modelTitle = activity.design.text("分析模型", 12, Ui.MUTED);
        modelTitle.setPadding(activity.dp(8), 0, activity.dp(8), 0);
        modelRow.addView(modelTitle);
        TextView modelValue = activity.design.text(modelName(), 12, Ui.INK);
        modelValue.setSingleLine(true);
        modelValue.setEllipsize(TextUtils.TruncateAt.END);
        modelRow.addView(modelValue, new LinearLayout.LayoutParams(0, -2, 1));
        modelRow.addView(activity.design.icon("chevronDown", Ui.MUTED, 16));
        modelRow.setContentDescription("分析模型：" + modelName() + "，点击更换");
        modelRow.setOnClickListener(v -> pickModel());
        modeRow.addView(modelRow, new LinearLayout.LayoutParams(-1, -2));
        if (!"manual".equals(survey.mode)) {
            activity.design.gap(modeRow, 6);
            String hint = "ai".equals(survey.mode)
                ? "服务端自动推进：逐题调用模型分析、填入并自动提交，可随时切回人工接管"
                : "服务端自动推进：直接采用推荐选项并自动提交，不调用模型";
            TextView status = activity.design.text(hint, 12, Ui.ACCENT);
            status.setLineSpacing(activity.dp(2), 1);
            modeRow.addView(status);
        }
    }

    private void chooseMode(String mode) {
        if (mode == null || mode.equals(survey.mode) || sending) return;
        survey.mode = mode;
        pushAction("set_mode", Json.obj("mode", mode));
        render();
    }

    private void pickModel() {
        if (modelOptions.length() == 0 && !loading) {
            Toast.makeText(activity, "尚未加载到模型列表，请稍后重试", Toast.LENGTH_SHORT).show();
            return;
        }
        ArrayList<String> ids = new ArrayList<>(), labels = new ArrayList<>();
        ids.add("");
        labels.add("跟随默认（" + (cfgStr("model_id", "").isEmpty() ? "当前生效配置" : cfgStr("model_id", "")) + "）");
        for (int i = 0; i < modelOptions.length(); i++) {
            JSONObject option = modelOptions.optJSONObject(i);
            if (option == null) continue;
            String id = Json.str(option, "id");
            if (id.isEmpty()) continue;
            String provider = Json.str(option, "provider");
            String name = Json.str(option, "label", id);
            ids.add(id);
            labels.add(provider.isEmpty() ? name : name + "\n" + provider);
        }
        String current = survey.modelOverride;
        int checked = Math.max(0, ids.indexOf(current));
        String[] shown = labels.toArray(new String[0]);
        new MaterialAlertDialogBuilder(activity)
            .setTitle("选择本题问卷使用的模型")
            .setSingleChoiceItems(shown, checked, (d, which) -> {
                d.dismiss();
                String picked = ids.get(which);
                setModelOverride(picked);
            })
            .setNegativeButton("取消", null)
            .show();
    }

    private void setModelOverride(String modelId) {
        final String selected = modelId == null ? "" : modelId;
        if (selected.equals(survey.modelOverride)) return;
        survey.modelOverride = selected;
        render();
        final ApiClient api = c.api();
        new Thread(() -> {
            try {
                new QuestionModalClient(api).modelOverride(toolCallId, selected);
            } catch (Exception ignored) { }
        }, "survey-model").start();
    }

    private void render() {
        if (card == null) return;
        card.removeAllViews();
        footer.removeAllViews();
        freeInput = null;
        renderModeRow();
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
        if (dead) {
            card.addView(activity.design.text("本次问卷已失效：问卷服务在作答期间重启，等待已中断。\n无需再操作，请直接在对话中继续。", 13, Ui.MUTED));
            activity.design.gap(card, 12);
            card.addView(activity.design.text("如会话仍提示有任务在运行，可点下方「释放阻塞」。", 12, Ui.MUTED));
            footer.setVisibility(View.VISIBLE);
            endedFooter("问卷已失效");
            return;
        }
        if (survey.questions.isEmpty()) {
            card.addView(activity.design.text("问卷内容为空", 13, Ui.MUTED));
            footer.setVisibility(View.GONE);
            return;
        }
        List<Integer> visible = QuestionCard.visiblePages(survey);
        if (visible.isEmpty()) {
            card.addView(activity.design.text("这份问卷暂时没有可回答的问题", 13, Ui.MUTED));
            footer.setVisibility(View.GONE);
            return;
        }
        if (survey.answered) {
            handler.removeCallbacks(slowCheck);
            reviewBlock(visible);
            if (!survey.notice.isEmpty()) {
                activity.design.gap(card, 12);
                TextView notice = activity.design.text(survey.notice, 13, Ui.DANGER);
                notice.setLineSpacing(activity.dp(2), 1);
                card.addView(notice);
            }
            footer.setVisibility(View.VISIBLE);
            endedFooter(statusLabel());
            return;
        }
        int pages = visible.size() + 1;
        if (page < 0) page = 0;
        if (page >= pages) page = pages - 1;
        boolean finalPage = page >= visible.size();
        int step = finalPage || survey.answered ? -1 : visible.get(page);
        if (step != slowStep) {
            slowStep = step;
            slowFired = false;
            handler.removeCallbacks(slowCheck);
            int slowSeconds = cfgInt("slow_question_sec", 60);
            if (step >= 0 && slowSeconds > 0) handler.postDelayed(slowCheck, slowSeconds * 1000L);
        }
        if (survey.answered && !slowFired) handler.removeCallbacks(slowCheck);
        if (!gateMessage.isEmpty()) {
            TextView gate = activity.design.text(gateMessage, 13, Ui.DANGER);
            gate.setLineSpacing(activity.dp(2), 1);
            card.addView(gate);
            activity.design.gap(card, 10);
        }
        if (finalPage) finalBlock();
        else questionBlock(visible.get(page), visible.size());
        if (!survey.notice.isEmpty()) {
            activity.design.gap(card, 12);
            TextView notice = activity.design.text(survey.notice, 13, Ui.DANGER);
            notice.setLineSpacing(activity.dp(2), 1);
            card.addView(notice);
        }
        footer.setVisibility(View.VISIBLE);
        footer(visible, finalPage);
    }

    /**
     * Read-only summary shown when a finished survey is opened from "查看": every question with the
     * answer that was actually submitted, instead of dropping back into the last form page.
     */
    private void reviewBlock(List<Integer> visible) {
        if (!survey.skipReason.isEmpty()) {
            TextView reason = activity.design.text(survey.skipReason, 12, Ui.MUTED);
            reason.setLineSpacing(activity.dp(2), 1);
            card.addView(reason);
            activity.design.gap(card, 12);
        }
        for (int position = 0; position < visible.size(); position++) {
            int index = visible.get(position);
            QuestionCard.Question question = survey.questions.get(index);
            boolean skipped = survey.skipped.contains(index);
            List<String> lines = QuestionCard.reviewAnswers(survey, index);

            LinearLayout top = activity.design.row();
            top.addView(activity.design.text("第 " + (position + 1) + " 题", 12, Ui.MUTED));
            if (skipped) top.addView(badge("已跳过", Ui.MUTED, Ui.SOFT));
            else if (lines.isEmpty()) top.addView(badge("未作答", Ui.MUTED, Ui.SOFT));
            else top.addView(badge("已回答", Ui.SUCCESS, Ui.SUCCESS_BG));
            card.addView(top);
            activity.design.gap(card, 8);

            String stemText = question.title == null ? "" : question.title;
            if (stemText.trim().isEmpty()) stemText = "第 " + (position + 1) + " 题";
            TextView stem = activity.design.heading(stemText, 15);
            stem.setLineSpacing(activity.design.dp(3), 1);
            stem.setTextIsSelectable(true);
            card.addView(stem);

            if (!lines.isEmpty()) {
                activity.design.gap(card, 10);
                for (String line : lines) {
                    TextView answer = activity.design.text(line, 14, Ui.INK);
                    answer.setLineSpacing(activity.design.dp(2), 1);
                    answer.setTextIsSelectable(true);
                    answer.setPadding(activity.dp(12), activity.dp(9), activity.dp(12), activity.dp(9));
                    answer.setBackground(activity.design.shape(Ui.TINT, 12, 0));
                    card.addView(answer, new LinearLayout.LayoutParams(-1, -2));
                    activity.design.gap(card, 6);
                }
            }
            if (position < visible.size() - 1) {
                activity.design.gap(card, 10);
                View rule = new View(activity);
                rule.setBackgroundColor(Ui.LINE);
                card.addView(rule, new LinearLayout.LayoutParams(-1, activity.dp(1)));
                activity.design.gap(card, 14);
            }
        }
        String other = survey.other == null ? "" : survey.other.trim();
        if (!other.isEmpty() || !survey.finalAttachments.isEmpty()) {
            activity.design.gap(card, 14);
            card.addView(activity.design.text("其他意见", 12, Ui.MUTED));
            activity.design.gap(card, 8);
            if (!other.isEmpty()) {
                TextView text = activity.design.text(other, 14, Ui.INK);
                text.setLineSpacing(activity.design.dp(3), 1);
                text.setTextIsSelectable(true);
                card.addView(text);
                activity.design.gap(card, 6);
            }
            for (JSONObject file : survey.finalAttachments) {
                String name = Json.str(file, "file_name", "");
                if (!name.isEmpty()) {
                    card.addView(activity.design.text("附件：" + name, 12, Ui.MUTED));
                    activity.design.gap(card, 4);
                }
            }
        }
    }

    private String statusLabel() {
        if ("submitted".equals(survey.status)) {
            if (!survey.skipReason.isEmpty()) return "已跳过";
            return "已完成";
        }
        if ("skipped".equals(survey.status)) return "已跳过";
        if (survey.orphan) return "问卷已失效";
        return "已完成";
    }

    private void header() {
        titleText.setText(survey.title.isEmpty() ? "问卷" : survey.title);
        String summary = QuestionCard.summary(survey);
        if (survey.answered) summary += " · " + statusLabel();
        else if (requiresHuman()) summary += " · 人工作答";
        if ("subagent".equals(survey.source)) summary += " · 来自子代理";
        subtitle.setText(summary);
    }

    private boolean requiresHuman() {
        for (int index : QuestionCard.visiblePages(survey)) {
            if (survey.questions.get(index).requiresHuman) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- question page

    private void questionBlock(int index, int total) {
        QuestionCard.Question question = survey.questions.get(index);
        LinearLayout top = activity.design.row();
        top.addView(activity.design.text("第 " + (page + 1) + " / " + total + " 题", 13, Ui.MUTED));
        if (question.requiresHuman) top.addView(badge("需人工", Ui.WARNING, Ui.WARNING_BG));
        else if (QuestionCard.optionalLike(question)) top.addView(badge("选填", Ui.MUTED, Ui.SOFT));
        else top.addView(badge("必填", Ui.DANGER, Ui.DANGER_BG));
        top.addView(new View(activity), new LinearLayout.LayoutParams(0, 1, 1));
        if (survey.answered) {
            TextView done = activity.design.text("已回答", 12, Ui.SUCCESS);
            done.setTypeface(activity.design.medium());
            top.addView(done);
        } else if (survey.skipped.contains(index)) {
            top.addView(badge("已跳过本题", Ui.MUTED, Ui.SOFT));
        }
        card.addView(top);
        activity.design.gap(card, 14);

        String stemText = question.title == null ? "" : question.title;
        if (stemText.trim().isEmpty() && cfgBool("fallback_title", true)) stemText = "第 " + (index + 1) + " 题";
        TextView stem = activity.design.heading(stemText, 16);
        stem.setLineSpacing(activity.dp(4), 1);
        stem.setTextIsSelectable(true);
        card.addView(stem);
        activity.design.gap(card, 14);

        if (slowFired && slowStep == index && !survey.answered) {
            int slowSeconds = cfgInt("slow_question_sec", 60);
            TextView hint = activity.design.text("本题已超过 " + slowSeconds + "s，可直接跳过或继续作答；阻塞期间发新消息会报「A task is already running」。", 12, Ui.WARNING);
            hint.setLineSpacing(activity.dp(2), 1);
            card.addView(hint);
            activity.design.gap(card, 12);
        }

        boolean readOnly = survey.answered;
        Set<String> chosen = survey.selected.computeIfAbsent(index, k -> new LinkedHashSet<>());
        boolean multi = "multi".equals(question.type);
        boolean choice = !question.options.isEmpty() && !"text".equals(question.type);
        boolean showBadge = cfgBool("show_recommend_badge", true);
        boolean highlight = cfgBool("highlight_recommended", false);
        boolean numbering = cfgBool("auto_number_options", true);
        boolean badgeRight = "right".equals(cfgStr("badge_position", "left"));
        boolean roundBadge = "round".equals(cfgStr("badge_style", "rect"));

        int number = 1;
        if (choice) {
            for (String option : question.options) {
                card.addView(optionRow(index, option, number++, question, chosen, multi, readOnly,
                    showBadge, highlight, numbering, badgeRight, roundBadge));
                activity.design.gap(card, 10);
            }
            card.addView(otherRow(index, readOnly, numbering ? number : 0));
            activity.design.gap(card, 10);
            if (chosen.contains(QuestionCard.OTHER)) {
                card.addView(freeInput(index, readOnly, "请填写（可直接粘贴或上传文件）", true));
                activity.design.gap(card, 8);
                card.addView(attachmentRow(index, readOnly));
            } else if (!survey.freeText.getOrDefault(index, "").isBlank() && !readOnly) {
                card.addView(freeInput(index, readOnly, "请填写（可直接粘贴或上传文件）", true));
                activity.design.gap(card, 8);
                card.addView(attachmentRow(index, readOnly));
            }
        } else {
            // Text question: plain answer box + attachments.
            if (readOnly) {
                TextView answer = activity.design.text(survey.freeText.getOrDefault(index, ""), 14, Ui.INK);
                answer.setLineSpacing(activity.dp(3), 1);
                answer.setTextIsSelectable(true);
                card.addView(answer);
                activity.design.gap(card, 8);
            } else {
                card.addView(freeInput(index, false, "请输入回答…", false));
                activity.design.gap(card, 8);
            }
            card.addView(attachmentRow(index, readOnly));
        }

        activity.design.gap(card, 14);
        analysisBlock(index, readOnly);
    }

    /** The text/other input. {@code choiceOther} marks the "其他" box of a choice question. */
    private EditText freeInput(int index, boolean readOnly, String hint, boolean choiceOther) {
        EditText input = activity.field(hint, survey.freeText.getOrDefault(index, ""));
        input.setEnabled(!readOnly);
        input.setBackground(activity.design.shape(Ui.SURFACE_ALT, 14, Ui.LINE));
        input.addTextChangedListener(new SimpleWatcher(text -> {
            if (readOnly) return;
            survey.freeText.put(index, text);
            if (!text.trim().isEmpty()) {
                survey.skipped.remove(index);
                if (choiceOther) survey.selected.computeIfAbsent(index, k -> new LinkedHashSet<>()).add(QuestionCard.OTHER);
            }
            queueSetAnswer(index);
        }));
        freeInput = input;
        if (!readOnly && focusFree == index) {
            focusFree = -1;
            input.requestFocus();
            input.post(() -> {
                InputMethodManager ime = (InputMethodManager) activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
                if (ime != null) ime.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
                input.requestRectangleOnScreen(new Rect(0, 0, input.getWidth(), input.getHeight() + activity.dp(72)), true);
            });
        }
        return input;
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

    /** A single tappable option: optional numbered disc, label, and the plugin's recommendation badge. */
    private View optionRow(int index, String option, int number, QuestionCard.Question question,
                           Set<String> chosen, boolean multi, boolean readOnly,
                           boolean showBadge, boolean highlight, boolean numbering,
                           boolean badgeRight, boolean roundBadge) {
        boolean picked = chosen.contains(option);
        boolean recommended = question.recommended.contains(option);
        int background = picked ? Ui.TINT : (highlight && recommended ? Ui.TINT : Ui.SURFACE_ALT);
        int border = picked ? Ui.ACCENT : (highlight && recommended ? Ui.ACCENT : Ui.LINE);
        LinearLayout line = activity.design.row();
        line.setMinimumHeight(activity.dp(56));
        line.setPadding(activity.dp(12), activity.dp(9), activity.dp(12), activity.dp(9));
        line.setBackground(activity.design.shape(background, 16, border));

        if (numbering) {
            TextView disc = activity.design.text(String.valueOf(number), 13, picked ? Ui.onAccent() : Ui.MUTED);
            disc.setTypeface(activity.design.medium());
            disc.setGravity(Gravity.CENTER);
            disc.setBackground(activity.design.shape(picked ? Ui.ACCENT : Ui.SOFT, 14, 0));
            line.addView(disc, new LinearLayout.LayoutParams(activity.dp(28), activity.dp(28)));
        }
        if (recommended && showBadge && !badgeRight) line.addView(recommendedBadge(roundBadge));

        TextView label = activity.design.text(option, 15, picked ? Ui.ACCENT : Ui.INK);
        label.setMaxLines(6);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setLineSpacing(activity.dp(2), 1);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1);
        if (numbering || (recommended && showBadge && !badgeRight)) labelParams.leftMargin = activity.dp(12);
        line.addView(label, labelParams);

        if (recommended && showBadge && badgeRight) line.addView(recommendedBadge(roundBadge));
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
                survey.skipped.remove(index);
                gateMessage = "";
                queueSetAnswer(index);
                render();
            });
        }
        return line;
    }

    private TextView recommendedBadge(boolean round) {
        TextView badge = activity.design.text("AI 推荐", 11, Ui.ACCENT);
        badge.setPadding(activity.dp(8), activity.dp(3), activity.dp(8), activity.dp(3));
        badge.setBackground(activity.design.shape(Ui.TINT, round ? 12 : 8, 0));
        return badge;
    }

    /** "其他" row: it is an option itself (the plugin's __other__ sentinel) and opens the text box. */
    private View otherRow(int index, boolean readOnly, int number) {
        Set<String> chosen = survey.selected.computeIfAbsent(index, k -> new LinkedHashSet<>());
        boolean open = chosen.contains(QuestionCard.OTHER) || others.contains(index);
        LinearLayout line = activity.design.row();
        line.setMinimumHeight(activity.dp(56));
        line.setPadding(activity.dp(12), activity.dp(9), activity.dp(12), activity.dp(9));
        line.setBackground(activity.design.shape(open ? Ui.TINT : Ui.SURFACE_ALT, 16,
            open ? Ui.ACCENT : Ui.LINE));

        if (number > 0) {
            TextView disc = activity.design.text(String.valueOf(number), 13, open ? Ui.onAccent() : Ui.MUTED);
            disc.setTypeface(activity.design.medium());
            disc.setGravity(Gravity.CENTER);
            disc.setBackground(activity.design.shape(open ? Ui.ACCENT : Ui.SOFT, 14, 0));
            line.addView(disc, new LinearLayout.LayoutParams(activity.dp(28), activity.dp(28)));
        }

        String typed = survey.freeText.getOrDefault(index, "");
        String labelText = typed.isBlank() ? "其他" : typed;
        TextView label = activity.design.text(labelText, 15, open ? Ui.ACCENT : Ui.INK);
        label.setMaxLines(3);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1);
        if (number > 0) labelParams.leftMargin = activity.dp(12);
        line.addView(label, labelParams);
        if (open) line.addView(activity.design.icon("check", Ui.ACCENT, 18));

        line.setContentDescription(open ? "其他（已选中）" : "其他");
        if (!readOnly) {
            line.setOnClickListener(v -> {
                boolean multi = "multi".equals(survey.questions.get(index).type);
                if (multi) {
                    if (!chosen.remove(QuestionCard.OTHER)) chosen.add(QuestionCard.OTHER);
                } else {
                    boolean was = chosen.contains(QuestionCard.OTHER);
                    chosen.clear();
                    if (!was) chosen.add(QuestionCard.OTHER);
                }
                if (chosen.contains(QuestionCard.OTHER)) {
                    others.add(index);
                    focusFree = index;
                } else {
                    others.remove(index);
                    survey.freeText.put(index, "");
                }
                survey.skipped.remove(index);
                gateMessage = "";
                queueSetAnswer(index);
                render();
            });
        }
        return line;
    }

    // ---------------------------------------------------------------- attachments

    private LinearLayout attachmentRow(int index, boolean readOnly) {
        return attachmentRow(index, survey.attachments.computeIfAbsent(index, k -> new ArrayList<>()), readOnly, uri -> {
            queueUpload(index, survey.attachments.computeIfAbsent(index, k -> new ArrayList<>()), uri);
        });
    }

    private LinearLayout attachmentRowForFinal() {
        return attachmentRow(-1, survey.finalAttachments, survey.answered, uri -> queueUpload(-1, survey.finalAttachments, uri));
    }

    private LinearLayout attachmentRow(int index, List<JSONObject> files, boolean readOnly, java.util.function.Consumer<android.net.Uri> onPick) {
        LinearLayout box = activity.design.column();
        if (files.isEmpty() && !uploading && uploadError.isEmpty()) {
            if (!readOnly) {
                box.addView(activity.design.link("＋ 添加附件", Ui.ACCENT, v -> activity.pickSurveyAttachment(onPick)));
            }
            return box;
        }
        for (int i = 0; i < files.size(); i++) {
            JSONObject file = files.get(i);
            LinearLayout chip = activity.design.row();
            chip.setBackground(activity.design.shape(Ui.SOFT, 10, Ui.LINE));
            chip.setPadding(activity.dp(10), activity.dp(6), activity.dp(6), activity.dp(6));
            TextView name = activity.design.text(Json.str(file, "file_name", "附件"), 12, Ui.INK);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            chip.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            if (!readOnly) {
                final int removeIndex = i;
                chip.addView(activity.design.iconButton("移除附件", "close", v -> {
                    files.remove(removeIndex);
                    if (index >= 0) queueSetAnswer(index);
                    render();
                }), new LinearLayout.LayoutParams(activity.dp(28), activity.dp(28)));
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.bottomMargin = activity.dp(6);
            box.addView(chip, params);
        }
        if (uploading) box.addView(activity.design.text("上传中…", 12, Ui.MUTED));
        if (!uploadError.isEmpty()) box.addView(activity.design.text(uploadError, 12, Ui.DANGER));
        if (!readOnly) box.addView(activity.design.link("＋ 添加附件", Ui.ACCENT, v -> activity.pickSurveyAttachment(onPick)));
        return box;
    }

    private void queueUpload(int index, List<JSONObject> target, android.net.Uri uri) {
        if (uploading) { Toast.makeText(activity, "请等待当前上传完成", Toast.LENGTH_SHORT).show(); return; }
        uploading = true;
        uploadError = "";
        render();
        String filename = "attachment", mime = activity.getContentResolver().getType(uri);
        try (android.database.Cursor cursor = activity.getContentResolver().query(uri,
            new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) filename = cursor.getString(0);
        } catch (Exception ignored) { }
        final String safe = filename == null || filename.isBlank() ? "attachment" : filename;
        final ApiClient api = c.api();
        final MainActivity host = activity;
        new Thread(() -> {
            File tmp = null;
            JSONObject attachment = null;
            String error = "";
            try {
                tmp = File.createTempFile("survey-", ".bin", host.getCacheDir());
                long size = 0;
                try (InputStream in = host.getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(tmp)) {
                    if (in == null) throw new java.io.IOException("无法读取文件");
                    byte[] buffer = new byte[32768];
                    int n;
                    while ((n = in.read(buffer)) != -1) {
                        size += n;
                        if (size > 25L * 1024 * 1024) throw new java.io.IOException("单个附件不能超过 25 MiB");
                        out.write(buffer, 0, n);
                    }
                }
                JSONObject uploaded = api.upload("/console/upload", tmp, safe, mime);
                String url = Json.str(uploaded, "url");
                if (url.isEmpty()) throw new java.io.IOException("上传响应缺少 url");
                attachment = Json.obj("url", url, "file_name", Json.str(uploaded, "file_name", safe),
                    "size", uploaded.has("size") ? uploaded.opt("size") : size);
            } catch (Exception e) {
                error = e.getMessage() == null ? "上传失败" : e.getMessage();
            } finally {
                if (tmp != null) tmp.delete();
            }
            final JSONObject added = attachment;
            final String failure = error;
            c.main.post(() -> {
                if (closed) return;
                uploading = false;
                if (added != null) {
                    target.add(added);
                    // Publish the new attachment to the server right away: SSE snapshots replace
                    // the local answer for this key, so an upload that never reached the state
                    // store gets silently wiped before /answer runs.
                    if (index >= 0) queueSetAnswer(index);
                } else uploadError = failure;
                render();
            });
        }, "survey-upload").start();
    }

    // ---------------------------------------------------------------- analysis

    private String templateName(String id) {
        if (id == null || id.isEmpty()) return "默认模板";
        for (int i = 0; i < templates.length(); i++) {
            JSONObject tpl = templates.optJSONObject(i);
            if (tpl != null && id.equals(Json.str(tpl, "id"))) return Json.str(tpl, "name", id);
        }
        return id;
    }

    private void pickAnalysisTemplate() {
        ArrayList<String> ids = new ArrayList<>(), labels = new ArrayList<>();
        ids.add("");
        labels.add("默认模板（内置六步思维链）");
        for (int i = 0; i < templates.length(); i++) {
            JSONObject tpl = templates.optJSONObject(i);
            if (tpl == null) continue;
            String id = Json.str(tpl, "id");
            if (id.isEmpty()) continue;
            ids.add(id);
            labels.add(Json.str(tpl, "name", id) + (tpl.optBoolean("builtin", false) ? "（内置）" : ""));
        }
        int checked = Math.max(0, ids.indexOf(effectiveTemplateId));
        new MaterialAlertDialogBuilder(activity)
            .setTitle("选择分析提示词模板")
            .setSingleChoiceItems(labels.toArray(new String[0]), checked, (d, which) -> {
                d.dismiss();
                effectiveTemplateId = ids.get(which);
                render();
            })
            .setNegativeButton("取消", null)
            .show();
    }

    private JSONObject analysisFor(int index) {
        JSONObject item = survey.perQuestion.optJSONObject(String.valueOf(index));
        if (item == null || item.length() == 0) return null;
        return item;
    }

    private void analysisBlock(int index, boolean readOnly) {
        JSONObject analysis = analysisFor(index);
        boolean busy = analyzing.getOrDefault(index, false);
        boolean open = analysisOpen == index;

        LinearLayout line = activity.design.row();
        TextView title = activity.design.text("AI 分析", 13, Ui.MUTED);
        title.setTypeface(activity.design.medium());
        line.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if (busy) {
            line.addView(activity.design.text("分析中…", 12, Ui.ACCENT));
        } else if (analysis != null) {
            boolean failed = analysis.optBoolean("failed", false);
            line.addView(activity.design.text(failed ? "分析未返回有效推荐" : "已分析", 12, failed ? Ui.WARNING : Ui.SUCCESS));
        } else {
            line.addView(activity.design.text("未分析", 12, Ui.MUTED));
        }
        card.addView(line);
        activity.design.gap(card, 8);

        if (readOnly && analysis == null && !busy) {
            String pastError = analysisError.get(index);
            if (pastError != null && !pastError.isEmpty()) {
                activity.design.gap(card, 8);
                card.addView(activity.design.text(pastError, 12, Ui.DANGER));
            }
            return;
        }
        LinearLayout meta = activity.design.row();
        meta.addView(activity.design.text("分析模板", 12, Ui.MUTED), new LinearLayout.LayoutParams(0, -2, 1));
        MaterialButton tplBtn = activity.design.outlineButton(templateName(effectiveTemplateId), "chevronDown", null);
        tplBtn.setTextSize(12);
        tplBtn.setCornerRadius(activity.dp(14));
        tplBtn.setOnClickListener(v -> pickAnalysisTemplate());
        meta.addView(tplBtn, new LinearLayout.LayoutParams(-2, activity.dp(36)));
        card.addView(meta);
        activity.design.gap(card, 8);

        LinearLayout actions = activity.design.row();
        if (busy) {
            actions.addView(activity.design.outlineButton("终止分析", "stop", v -> cancelAnalysis(index)),
                new LinearLayout.LayoutParams(0, -2, 1));
        } else if (analysis == null) {
            actions.addView(activity.design.outlineButton("开始分析", "spark", v -> startAnalysis(index)),
                new LinearLayout.LayoutParams(0, -2, 1));
        } else if (!open) {
            actions.addView(activity.design.outlineButton("查看分析", "eye", v -> {
                analysisOpen = index;
                render();
            }), new LinearLayout.LayoutParams(0, -2, 1));
        } else {
            actions.addView(activity.design.outlineButton("收起", "chevronUp", v -> {
                analysisOpen = -1;
                render();
            }), new LinearLayout.LayoutParams(0, -2, 1));
        }
        activity.design.gapRow(actions, 8);
        if (!busy && analysis != null && !readOnly) {
            actions.addView(activity.design.outlineButton("重新分析", "rotate", v -> startAnalysis(index)),
                new LinearLayout.LayoutParams(0, -2, 1));
        }
        card.addView(actions);

        String error = analysisError.get(index);
        if (error != null && !error.isEmpty()) {
            activity.design.gap(card, 8);
            TextView err = activity.design.text(error, 12, Ui.DANGER);
            err.setLineSpacing(activity.dp(2), 1);
            card.addView(err);
        }

        if (analysis != null && open) {
            activity.design.gap(card, 10);
            String choice = Json.str(analysis, "choice");
            String reasoning = Json.str(analysis, "reasoning");
            String raw = Json.str(analysis, "raw");
            String model = Json.str(analysis, "model_id");
            if (!choice.isEmpty()) {
                TextView pick = activity.design.text("推荐：" + choice, 14, Ui.ACCENT);
                pick.setLineSpacing(activity.dp(2), 1);
                card.addView(pick);
                activity.design.gap(card, 6);
                if (!readOnly) {
                    card.addView(activity.design.outlineButton("套用推荐", "check", v -> {
                        QuestionCard.applyChoice(survey, index, choice);
                        gateMessage = "";
                        queueSetAnswer(index);
                        render();
                        Toast.makeText(activity, "已套用 AI 推荐", Toast.LENGTH_SHORT).show();
                    }), new LinearLayout.LayoutParams(-1, -2));
                    activity.design.gap(card, 8);
                }
            } else if (analysis.optBoolean("failed", false)) {
                card.addView(activity.design.text("本题未得到有效推荐，请点「重新分析」或更换模型", 13, Ui.WARNING));
                activity.design.gap(card, 6);
            }
            String body = reasoning.isEmpty() ? raw : reasoning;
            if (!body.isEmpty()) {
                TextView text = activity.design.text(body, 12, Ui.INK);
                text.setLineSpacing(activity.dp(3), 1);
                text.setTextIsSelectable(true);
                card.addView(text);
                activity.design.gap(card, 6);
            }
            if (!model.isEmpty()) {
                card.addView(activity.design.text("模型：" + QuestionModalClient.modelLabel(modelOptions, model), 11, Ui.MUTED));
                activity.design.gap(card, 4);
            }
        }
    }

    private void startAnalysis(int index) {
        if (analyzing.getOrDefault(index, false) || sending) return;
        analyzing.put(index, true);
        analysisError.remove(index);
        analysisOpen = index;
        render();
        JSONObject body = Json.obj(
            "request_id", survey.requestId,
            "tool_call_id", toolCallId,
            "session_id", sessionId(),
            "title", survey.title,
            "model_id", currentModelId(),
            "mode", "manual",
            "with_context", survey.prefs.has("with_context") ? survey.prefs.optBoolean("with_context") : cfgBool("with_context", false),
            "parallel", false,
            "question_index", index,
            "answers", QuestionCard.wireAnswers(survey),
            "template_id", effectiveTemplateId,
            "timeout_sec", cfgInt("model_timeout_sec", 120)
        );
        final ApiClient api = c.api();
        final String requestId = survey.requestId;
        new Thread(() -> {
            JSONObject result = null;
            String error = "";
            boolean cancelled = false;
            try {
                JSONObject response = new QuestionModalClient(api).analyze(body);
                cancelled = response.optBoolean("cancelled", false);
                JSONObject analysis = Json.object(response.opt("analysis"));
                JSONArray per = Json.array(analysis.opt("per_question"));
                JSONObject mine = per.optJSONObject(0);
                if (mine != null) result = mine;
                error = Json.str(response, "error", Json.str(analysis, "error"));
            } catch (Exception e) {
                error = QuestionModalClient.friendlyError(e);
            }
            final JSONObject item = result;
            final String failure = error;
            final boolean wasCancelled = cancelled;
            c.main.post(() -> {
                if (closed) return;
                analyzing.remove(index);
                if (wasCancelled) {
                    analysisError.put(index, "已终止分析");
                } else if (item != null) {
                    try { survey.perQuestion.put(String.valueOf(index), item); } catch (Exception ignored) { }
                    if (requestId.equals(survey.requestId) && !survey.requestId.isEmpty()) {
                        pushAction("set_analysis", Json.obj("index", index, "result", item));
                    }
                } else if (failure != null && !failure.isEmpty()) {
                    analysisError.put(index, failure);
                }
                render();
            });
        }, "survey-analysis").start();
    }

    private void cancelAnalysis(int index) {
        if (!analyzing.getOrDefault(index, false)) return;
        final ApiClient api = c.api();
        final String requestId = survey.requestId;
        new Thread(() -> {
            try { new QuestionModalClient(api).cancelAnalysis(toolCallId, requestId, index); }
            catch (Exception ignored) { }
        }, "survey-analysis-cancel").start();
    }

    // ---------------------------------------------------------------- final page

    private void finalBlock() {
        TextView title = activity.design.heading("其他意见（可选）", 16);
        card.addView(title);
        activity.design.gap(card, 10);

        List<Integer> missing = QuestionCard.missingQuestions(survey);
        if (!missing.isEmpty() && cfgBool("gate_unsaved", true)) {
            StringBuilder parts = new StringBuilder();
            for (int i = 0; i < missing.size(); i++) {
                if (i > 0) parts.append("、");
                parts.append(missing.get(i));
            }
            TextView warn = activity.design.text("第 " + parts + " 题尚未作答；如需跳过，请点「跳过并提交」或回到该题点「跳过本题」。", 12, Ui.WARNING);
            warn.setLineSpacing(activity.dp(2), 1);
            card.addView(warn);
            activity.design.gap(card, 10);
        }

        if (survey.answered) {
            TextView answer = activity.design.text(survey.other, 14, Ui.INK);
            answer.setLineSpacing(activity.dp(3), 1);
            answer.setTextIsSelectable(true);
            card.addView(answer);
        } else {
            EditText input = activity.field("补充意见（可选，可上传文件）", survey.other);
            input.setBackground(activity.design.shape(Ui.SURFACE_ALT, 14, Ui.LINE));
            input.addTextChangedListener(new SimpleWatcher(text -> survey.other = text));
            card.addView(input, new LinearLayout.LayoutParams(-1, -2));
        }
        activity.design.gap(card, 8);
        card.addView(attachmentRowForFinal());
    }

    // ---------------------------------------------------------------- footer

    private void goPage(int target) {
        int pages = QuestionCard.visiblePages(survey).size() + 1;
        target = Math.max(0, Math.min(target, pages - 1));
        if (target == page) return;
        page = target;
        pendingCursor = target;
        focusFree = -1;
        gateMessage = "";
        queueGoto(page);
        render();
        if (scroll != null) scroll.post(() -> scroll.scrollTo(0, 0));
    }

    /** Strict gate → whether leaving this page is allowed. Mirrors the plugin card's rule. */
    private boolean gateAllows(int index) {
        if (!cfgBool("gate_unsaved", true)) return true;
        QuestionCard.Question question = survey.questions.get(index);
        if (QuestionCard.optionalLike(question)) return true;
        if (QuestionCard.meaningful(survey, index)) return true;
        gateMessage = "第 " + (index + 1) + " 题尚未选择。请选择后再继续；如需跳过，请点「跳过本题」。";
        reportGateBlock(Collections.singletonList(index + 1));
        render();
        return false;
    }

    private boolean submitGate() {
        if (!cfgBool("gate_unsaved", true)) return true;
        List<Integer> missing = QuestionCard.missingQuestions(survey);
        if (missing.isEmpty()) return true;
        StringBuilder parts = new StringBuilder();
        for (int i = 0; i < missing.size(); i++) {
            if (i > 0) parts.append("、");
            parts.append(missing.get(i));
        }
        gateMessage = "第 " + parts + " 题尚未选择。请选择后再提交；如需跳过，请点「跳过并提交」或逐题「跳过本题」。";
        reportGateBlock(missing);
        render();
        return false;
    }

    private void reportGateBlock(List<Integer> missing) {
        JSONArray array = new JSONArray();
        for (Integer item : missing) array.put(item);
        int visible = QuestionCard.visiblePages(survey).size();
        JSONObject body = Json.obj("request_id", survey.requestId, "tool_call_id", toolCallId,
            "session_id", sessionId(), "missing", array,
            "answered", Math.max(0, visible - missing.size()), "total", visible, "bundle", "android");
        final ApiClient api = c.api();
        new Thread(() -> {
            try { new QuestionModalClient(api).gateBlock(body); } catch (Exception ignored) { }
        }, "survey-gate-block").start();
    }

    private void footer(List<Integer> visible, boolean finalPage) {
        boolean last = page >= visible.size() - 1;
        MaterialButton previous = activity.design.button("上一题", null, false, v -> {
            if (page > 0) goPage(page - 1);
        });
        previous.setEnabled(page > 0);
        previous.setMinHeight(activity.dp(52));
        previous.setCornerRadius(activity.dp(26));
        previous.setTextSize(15);
        footer.addView(previous, new LinearLayout.LayoutParams(0, activity.dp(52), 1));

        activity.design.gapRow(footer, 8);

        if (finalPage) {
            MaterialButton skipAll = activity.design.outlineButton("跳过并提交", null, v -> submit(true));
            skipAll.setEnabled(!sending);
            skipAll.setMinHeight(activity.dp(52));
            skipAll.setCornerRadius(activity.dp(26));
            skipAll.setTextSize(15);
            footer.addView(skipAll, new LinearLayout.LayoutParams(0, activity.dp(52), 1.2f));
            activity.design.gapRow(footer, 8);
            MaterialButton submit = activity.design.button(sending ? "提交中…" : "提交", null, true, v -> submit(false));
            submit.setEnabled(!sending);
            submit.setMinHeight(activity.dp(52));
            submit.setCornerRadius(activity.dp(26));
            submit.setTextSize(15);
            footer.addView(submit, new LinearLayout.LayoutParams(0, activity.dp(52), 1.4f));
        } else {
            int current = visible.get(page);
            MaterialButton skip = activity.design.outlineButton("跳过本题", null, v -> skipQuestion(current));
            skip.setEnabled(!sending);
            skip.setMinHeight(activity.dp(52));
            skip.setCornerRadius(activity.dp(26));
            skip.setTextSize(15);
            footer.addView(skip, new LinearLayout.LayoutParams(0, activity.dp(52), 1.1f));
            activity.design.gapRow(footer, 8);
            MaterialButton next = activity.design.button(last ? "下一题" : "下一题", null, true, v -> {
                if (!gateAllows(current)) return;
                goPage(page + 1);
            });
            next.setTextSize(15);
            next.setMinHeight(activity.dp(52));
            next.setCornerRadius(activity.dp(26));
            if (last) next.setText("去提交");
            footer.addView(next, new LinearLayout.LayoutParams(0, activity.dp(52), 1.4f));
        }
    }

    private void endedFooter(String status) {
        boolean finished = "已完成".equals(status) || "已跳过".equals(status);
        if (finished) {
            // Submitted/skipped surveys already woke the parked tool call; a full-width 关闭 keeps
            // the footer calm, and 释放阻塞 stays available from the 更多 menu if it is ever needed.
            footer.addView(activity.design.button("关闭", null, true, v -> dialog.dismiss()),
                new LinearLayout.LayoutParams(0, activity.dp(48), 1));
            return;
        }
        // Dead / orphan survey: releasing the parked call is the action the card points at.
        footer.addView(activity.design.outlineButton("关闭", null, v -> dialog.dismiss()),
            new LinearLayout.LayoutParams(0, activity.dp(48), 1));
        activity.design.gapRow(footer, 8);
        footer.addView(activity.design.button("释放阻塞", null, true, v -> confirmRelease()),
            new LinearLayout.LayoutParams(0, activity.dp(48), 1.2f));
    }

    // ---------------------------------------------------------------- skip / submit / release

    private void skipQuestion(int index) {
        survey.skipped.add(index);
        survey.selected.computeIfAbsent(index, k -> new LinkedHashSet<>()).clear();
        survey.freeText.put(index, "");
        others.remove(index);
        gateMessage = "";
        queueSetAnswer(index);
        render();
        if (page < QuestionCard.visiblePages(survey).size() - 1) goPage(page + 1);
    }

    /** Posts the answers; the plugin wakes the parked tool call, so the turn then finishes. */
    private void submit(boolean skipUnanswered) {
        if (sending) return;
        if (!skipUnanswered && !submitGate()) return;
        if (survey.requestId.isEmpty()) {
            survey.notice = "问卷已失效，请让智能体重新发起";
            render();
            return;
        }
        sending = true;
        gateMessage = "";
        render();
        JSONObject body = Json.obj("request_id", survey.requestId, "session_id", sessionId(),
            "answers", QuestionCard.wireAnswers(survey), "other", survey.other,
            "attachments", toArray(survey.finalAttachments));
        final ApiClient api = c.api();
        new Thread(() -> {
            String error = "";
            boolean ok = false, orphan = false;
            try {
                JSONObject response = api.questionAnswer(body);
                ok = response.optBoolean("ok", true);
                orphan = response.optBoolean("orphan", false);
                if (!ok) error = Json.str(response, "message", "提交失败");
                if (orphan) error = Json.str(response, "message", "本次问卷已失效");
            } catch (ApiClient.ApiException e) {
                if (e.status == 404) orphan = true;
                error = e.getMessage() == null ? "提交失败" : e.getMessage();
            } catch (Exception e) {
                error = e.getMessage() == null ? "提交失败" : e.getMessage();
            }
            final boolean done = ok, isOrphan = orphan;
            final String failure = error;
            c.main.post(() -> {
                if (closed || scope != c.scope()) return;
                sending = false;
                if (done && !isOrphan) {
                    survey.answered = true;
                    survey.status = "submitted";
                    survey.notice = "";
                    render();
                    callback.changed(true);
                    activity.notice("问卷已提交");
                    if (dialog != null) dialog.dismiss();
                } else if (isOrphan) {
                    dead = true;
                    survey.answered = true;
                    render();
                    callback.changed(true);
                    activity.notice("本次问卷已失效，已关闭");
                } else {
                    survey.notice = failure;
                    render();
                }
            });
        }, "question-answer").start();
    }

    private void confirmSkipAll() {
        new MaterialAlertDialogBuilder(activity)
            .setTitle("跳过整份问卷")
            .setMessage("跳过后本次问卷立即结束，未答题目不再收集，不可恢复。")
            .setNegativeButton("取消", null)
            .setPositiveButton("跳过问卷", (d, w) -> skipAll())
            .show();
    }

    private void skipAll() {
        if (skipping) return;
        if (survey.requestId.isEmpty()) {
            dead = true;
            render();
            return;
        }
        skipping = true;
        survey.notice = "";
        final ApiClient api = c.api();
        new Thread(() -> {
            boolean ok = false, orphan = false;
            String error = "";
            try {
                JSONObject response = new QuestionModalClient(api).skip(survey.requestId, sessionId());
                ok = response.optBoolean("ok", true);
                orphan = response.optBoolean("orphan", false);
                if (!ok) error = Json.str(response, "message", "跳过失败");
            } catch (Exception e) {
                error = e.getMessage() == null ? "跳过失败" : e.getMessage();
            }
            final boolean done = ok, isOrphan = orphan;
            final String failure = error;
            c.main.post(() -> {
                if (closed || scope != c.scope()) return;
                skipping = false;
                if (done) {
                    survey.answered = true;
                    survey.status = "submitted";
                    if (survey.skipReason.isEmpty()) survey.skipReason = "用户跳过了本次问卷";
                    render();
                    callback.changed(true);
                    activity.notice("已跳过本次问卷");
                } else {
                    if (isOrphan) dead = true;
                    survey.notice = failure.isEmpty() ? "跳过失败" : failure;
                    render();
                }
            });
        }, "question-skip").start();
    }

    private void confirmRelease() {
        new MaterialAlertDialogBuilder(activity)
            .setTitle("确认释放阻塞")
            .setMessage("释放后问卷将按当前进度收尾，会话恢复正常问答；此操作不可撤销。")
            .setNegativeButton("取消", null)
            .setPositiveButton("确定", (d, w) -> releaseBlocker())
            .show();
    }

    private void releaseBlocker() {
        if (releasing) return;
        releasing = true;
        final ApiClient api = c.api();
        new Thread(() -> {
            boolean accepted = false;
            String error = "";
            try {
                JSONObject response = new QuestionModalClient(api).action(toolCallId, "release",
                    Json.obj("by", "user", "reason", "用户在卡片上点了「释放阻塞」"));
                accepted = response.optBoolean("accepted", false);
                if (!accepted) error = Json.str(response, "reason", "");
            } catch (Exception e) {
                error = e.getMessage() == null ? "网络不可达，未能释放；请稍后重试" : e.getMessage();
            }
            final boolean ok = accepted;
            final String failure = error;
            c.main.post(() -> {
                if (closed || scope != c.scope()) return;
                releasing = false;
                if (ok) {
                    survey.answered = true;
                    survey.skipReason = "用户在卡片上点了「释放阻塞」";
                    survey.status = "submitted";
                    render();
                    callback.changed(true);
                    activity.notice("已释放本次问卷，会话可继续");
                    if (dialog != null) dialog.dismiss();
                } else if ("already_submitted".equals(failure)) {
                    activity.notice("后端已无这条记录的阻塞，无需释放");
                    callback.changed(true);
                    if (dialog != null) dialog.dismiss();
                } else {
                    activity.notice(failure.isEmpty() ? "释放失败" : failure);
                    render();
                }
            });
        }, "survey-release").start();
    }

    private void moreMenu() {
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        if (!survey.answered && !dead) {
            labels.add("跳过整份问卷");
            actions.add(this::confirmSkipAll);
        }
        if (!dead) {
            labels.add("释放阻塞");
            actions.add(this::confirmRelease);
        }
        if (labels.isEmpty()) {
            dialog.dismiss();
            return;
        }
        new MaterialAlertDialogBuilder(activity)
            .setTitle("更多操作")
            .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
            .setNegativeButton("取消", null)
            .show();
    }

    private static JSONArray toArray(List<JSONObject> items) {
        JSONArray array = new JSONArray();
        if (items != null) for (JSONObject item : items) if (item != null && item.length() > 0) array.put(item);
        return array;
    }

    /** Minimal TextWatcher so a lambda can update the answer map. */
    private static final class SimpleWatcher implements TextWatcher {
        interface Sink { void accept(String text); }
        private final Sink sink;
        SimpleWatcher(Sink sink) { this.sink = sink; }
        public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
        public void afterTextChanged(Editable e) { }
        public void onTextChanged(CharSequence s, int a, int b, int c) { sink.accept(s.toString()); }
    }
}
