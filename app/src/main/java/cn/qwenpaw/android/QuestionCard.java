package cn.qwenpaw.android;

import org.json.*;

import java.util.*;

/**
 * Reads and writes the question-modal plugin's survey payloads.
 *
 * <p>The plugin blocks the tool call until an answer arrives over HTTP, so the app has to talk to
 * {@code /api/question-modal/*} itself rather than only rendering the arguments. Layout is kept
 * separate from transport so the paging and showIf rules stay unit-testable.
 *
 * <p>Since plugin 3.x the backend keeps an authoritative {@code SurveyState} (answers, cursor,
 * mode, per-question analysis) and the card is only a view of it: {@link #applyState} merges that
 * snapshot into the same {@code Survey} the form edits, and {@link #wireAnswers} produces the
 * full answer contract the plugin documents ({type, value, other, skipped, attachments}).
 */
final class QuestionCard {
    private QuestionCard() {}

    /** Sentinel the plugin uses when the free-text "其他" box is the selected answer. */
    static final String OTHER = "__other__";
    private static final String[] REQUIRED_WORDS = {"必须", "务必", "不得为空", "不能为空"};
    private static final String[] OPTIONAL_WORDS = {"可为空", "可留空", "选填", "可选", "非必填"};

    /** One page of the survey: a question, plus its options and free-text affordances. */
    static final class Question {
        String title = "";
        String type = "single";
        /** Declared options, verbatim, in server order. */
        final List<String> options = new ArrayList<>();
        /** Recommended answer(s) from the plugin, matched against {@link #options} by text. */
        final List<String> recommended = new ArrayList<>();
        /** showIf prerequisites: the referenced question must hold one of these values. */
        String dependsOn = "";
        final List<String> dependsValues = new ArrayList<>();
        boolean requiresHuman;
        /** Tri-state: null when the caller did not declare it, so the title keyword hints apply. */
        Boolean optional;
    }

    /** The whole survey plus UI bookkeeping for which page is showing. */
    static final class Survey {
        String requestId = "";
        String sessionId = "";
        String agentId = "";
        String title = "";
        final List<Question> questions = new ArrayList<>();
        final Map<Integer, Set<String>> selected = new LinkedHashMap<>();
        final Map<Integer, String> freeText = new LinkedHashMap<>();
        /** Files attached to a question's "其他" box (or the answer box of a text question). */
        final Map<Integer, List<JSONObject>> attachments = new LinkedHashMap<>();
        /** Questions the user explicitly skipped ("跳过本题"). */
        final Set<Integer> skipped = new HashSet<>();
        /** Files attached to the final "其他意见" box. */
        final List<JSONObject> finalAttachments = new ArrayList<>();
        String other = "";
        /** True once the server accepted the answers; the card then renders read-only. */
        boolean answered;
        String notice = "";
        // ── Mirror of the plugin's authoritative SurveyState ──
        String toolCallId = "";
        int rev = 0;
        int cursor = 0;
        String mode = "manual";
        String status = "pending";
        String skipReason = "";
        String submittedBy = "";
        String source = "";
        String modelOverride = "";
        boolean orphan = false;
        boolean released = false;
        JSONObject perQuestion = new JSONObject();
        JSONObject prefs = new JSONObject();
    }

    static Survey parse(JSONObject payload) {
        Survey survey = new Survey();
        survey.title = Json.str(payload, "title");
        readQuestions(survey, Json.array(payload.opt("questions")));
        return survey;
    }

    private static void readQuestions(Survey survey, JSONArray questions) {
        survey.questions.clear();
        survey.selected.clear();
        survey.freeText.clear();
        survey.attachments.clear();
        survey.skipped.clear();
        for (int i = 0; i < questions.length(); i++) {
            JSONObject raw = Json.object(questions.opt(i));
            Question question = new Question();
            question.title = Json.str(raw, "title");
            question.type = Json.str(raw, "type", "single");
            question.requiresHuman = raw.optBoolean("requires_human", false);
            Boolean optional = raw.has("optional") && !raw.isNull("optional") ? raw.optBoolean("optional") : null;
            question.optional = optional;
            JSONArray options = Json.array(raw.opt("options"));
            for (int j = 0; j < options.length(); j++) {
                String option = Json.text(options.opt(j));
                if (!option.isEmpty()) question.options.add(option);
            }
            Object recommended = raw.opt("recommended");
            if (recommended instanceof JSONArray list) {
                for (int j = 0; j < list.length(); j++) question.recommended.add(Json.text(list.opt(j)));
            } else if (recommended != null && recommended != JSONObject.NULL) {
                String single = Json.text(recommended);
                if (!single.isEmpty()) question.recommended.add(single);
            }
            readShowIf(question, raw.opt("showIf"));
            survey.questions.add(question);
            survey.selected.put(i, new LinkedHashSet<>());
            survey.freeText.put(i, "");
            survey.attachments.put(i, new ArrayList<>());
        }
    }

    /**
     * showIf accepts either {@code {"q0": ["A"]}} or {@code {"题干原文": ["A"]}}, and the value may be
     * a bare string. Keys are resolved once here so the UI never re-parses conditions per render.
     */
    private static void readShowIf(Question question, Object raw) {
        if (!(raw instanceof JSONObject condition)) return;
        for (Iterator<String> keys = condition.keys(); keys.hasNext(); ) {
            String key = keys.next();
            question.dependsOn = key;
            Object value = condition.opt(key);
            if (value instanceof JSONArray list) {
                for (int i = 0; i < list.length(); i++) question.dependsValues.add(Json.text(list.opt(i)));
            } else if (value != null && value != JSONObject.NULL) {
                question.dependsValues.add(Json.text(value));
            }
            break;
        }
    }

    /** Resolves a showIf key ("q0" or the referenced question's title) to an index, or -1. */
    static int indexOf(Survey survey, String key) {
        if (key == null || key.isEmpty()) return -1;
        if (key.length() > 1 && (key.charAt(0) == 'q' || key.charAt(0) == 'Q')) {
            try {
                int index = Integer.parseInt(key.substring(1));
                if (index >= 0 && index < survey.questions.size()) return index;
            } catch (NumberFormatException ignored) { /* fall through to a title match */ }
        }
        for (int i = 0; i < survey.questions.size(); i++) {
            if (survey.questions.get(i).title.equals(key)) return i;
        }
        return -1;
    }

    /**
     * Whether a question should be shown. Mirrors the plugin's rule: the referenced question must
     * currently hold one of the listed values, matched loosely because answers are free text too.
     */
    static boolean visible(Survey survey, int index) {
        Question question = survey.questions.get(index);
        if (question.dependsOn.isEmpty()) return true;
        int parent = indexOf(survey, question.dependsOn);
        if (parent < 0) return true;
        Set<String> chosen = survey.selected.getOrDefault(parent, Collections.emptySet());
        String typed = survey.freeText.getOrDefault(parent, "").trim();
        for (String wanted : question.dependsValues) {
            if (wanted.isEmpty()) continue;
            for (String value : chosen) if (looseMatch(value, wanted)) return true;
            if (looseMatch(typed, wanted)) return true;
        }
        return false;
    }

    /** Exact match first, then containment, so "选项B" also matches a longer description. */
    private static boolean looseMatch(String actual, String wanted) {
        if (actual == null || actual.isEmpty()) return false;
        return actual.equals(wanted) || actual.contains(wanted) || wanted.contains(actual);
    }

    /** Indices of the questions currently on screen, in order. */
    static List<Integer> visiblePages(Survey survey) {
        List<Integer> pages = new ArrayList<>();
        for (int i = 0; i < survey.questions.size(); i++) if (visible(survey, i)) pages.add(i);
        return pages;
    }

    static int answeredCount(Survey survey) {
        int count = 0;
        for (int index : visiblePages(survey)) {
            if (!answer(survey, index).isEmpty()) count++;
        }
        return count;
    }

    /** The chosen options plus any typed text for one question, as a display-ready list. */
    static List<String> answer(Survey survey, int index) {
        List<String> values = new ArrayList<>(survey.selected.getOrDefault(index, Collections.emptySet()));
        String typed = survey.freeText.getOrDefault(index, "").trim();
        if (!typed.isEmpty()) values.add(typed);
        return values;
    }

    /**
     * What the finished survey should show for one question: the picked options, the typed text
     * (with the "其他" sentinel resolved to what the user actually wrote), and attachment names.
     */
    static List<String> reviewAnswers(Survey survey, int index) {
        List<String> lines = new ArrayList<>();
        Set<String> chosen = survey.selected.getOrDefault(index, Collections.emptySet());
        String typed = survey.freeText.getOrDefault(index, "").trim();
        for (String value : chosen) {
            if (OTHER.equals(value)) continue;
            lines.add(value);
        }
        if (!typed.isEmpty()) lines.add(typed);
        else if (chosen.contains(OTHER)) lines.add("其他");
        for (JSONObject file : survey.attachments.getOrDefault(index, Collections.emptyList())) {
            String name = Json.str(file, "file_name", "");
            if (!name.isEmpty()) lines.add("附件：" + name);
        }
        return lines;
    }

    /**
     * The legacy flat payload (kept for older tests / servers). Multi-select becomes an array,
     * single/text become strings, and unanswered optional questions are omitted.
     */
    static JSONObject answers(Survey survey) {
        JSONObject out = new JSONObject();
        try {
            for (int index : visiblePages(survey)) {
                Question question = survey.questions.get(index);
                List<String> values = answer(survey, index);
                if (values.isEmpty()) continue;
                boolean multi = "multi".equals(question.type);
                if (multi) {
                    JSONArray array = new JSONArray();
                    for (String value : values) array.put(value);
                    out.put("q" + index, array);
                } else {
                    out.put("q" + index, values.get(0));
                }
            }
        } catch (JSONException ignored) { /* JSONObject only rejects NaN-style values. */ }
        return out;
    }

    // ────────────────────────────── full answer contract ──────────────────────────────

    /** Whether a question is optional-like: explicit flag first, then the title keyword hints. */
    static boolean optionalLike(Question question) {
        if (question == null) return false;
        if (question.optional != null) return question.optional;
        String title = question.title == null ? "" : question.title;
        if (title.isEmpty()) return false;
        for (String word : REQUIRED_WORDS) if (title.contains(word)) return false;
        for (String word : OPTIONAL_WORDS) if (title.contains(word)) return true;
        return false;
    }

    /**
     * One question's answer as the plugin's documented object:
     * {@code {type, value, other, skipped, attachments}}. The "其他" box maps to the plugin's
     * {@code __other__} sentinel so the free text and its files survive on the server side.
     */
    static JSONObject answerPayload(Survey survey, int index) {
        Question question = survey.questions.get(index);
        String type = question.type == null || question.type.isEmpty() ? "single" : question.type;
        Set<String> chosen = new LinkedHashSet<>(survey.selected.getOrDefault(index, Collections.emptySet()));
        String typed = survey.freeText.getOrDefault(index, "");
        boolean skip = survey.skipped.contains(index);
        JSONObject out = new JSONObject();
        Json.put(out, "type", type);
        if ("multi".equals(type)) {
            boolean other = chosen.contains(OTHER) || !typed.trim().isEmpty();
            JSONArray values = new JSONArray();
            for (String value : chosen) if (!OTHER.equals(value)) values.put(value);
            if (other) values.put(OTHER);
            Json.put(out, "value", values);
            Json.put(out, "other", other ? typed : "");
            if (other) Json.put(out, "attachments", filesArray(survey.attachments.get(index)));
        } else if ("text".equals(type)) {
            Json.put(out, "value", skip && typed.trim().isEmpty() ? "" : typed);
            Json.put(out, "other", "");
            List<JSONObject> files = survey.attachments.get(index);
            if (files != null && !files.isEmpty()) Json.put(out, "attachments", filesArray(files));
        } else {
            boolean other = chosen.contains(OTHER) || (chosen.isEmpty() && !typed.trim().isEmpty());
            String value = other ? OTHER : (chosen.isEmpty() ? "" : chosen.iterator().next());
            Json.put(out, "value", skip && chosen.isEmpty() && typed.trim().isEmpty() ? "" : value);
            Json.put(out, "other", other ? typed : "");
            if (other) Json.put(out, "attachments", filesArray(survey.attachments.get(index)));
        }
        if (skip) Json.put(out, "skipped", true);
        return out;
    }

    private static JSONArray filesArray(List<JSONObject> files) {
        JSONArray array = new JSONArray();
        if (files != null) for (JSONObject file : files) if (file != null && file.length() > 0) array.put(file);
        return array;
    }

    /** Mirrors the plugin card's {@code It()}: does this answer count as answered / skipped? */
    static boolean meaningful(Survey survey, int index) {
        if (survey.skipped.contains(index)) return true;
        JSONObject answer = answerPayload(survey, index);
        if ("multi".equals(Json.str(answer, "type"))) return Json.array(answer.opt("value")).length() > 0;
        String value = Json.str(answer, "value");
        return !value.trim().isEmpty() || !Json.str(answer, "other").trim().isEmpty()
            || Json.array(answer.opt("attachments")).length() > 0;
    }

    /**
     * The payload posted to {@code /answer}: visible questions only; answered or explicitly
     * skipped ones carry their full object, unanswered optional questions become
     * {@code skipped_by=optional}, and missing required questions are omitted (the strict gate
     * is the caller's job).
     */
    static JSONObject wireAnswers(Survey survey) {
        JSONObject out = new JSONObject();
        for (int index : visiblePages(survey)) {
            Question question = survey.questions.get(index);
            String key = "q" + index;
            JSONObject item;
            if (meaningful(survey, index)) {
                item = answerPayload(survey, index);
            } else if (optionalLike(question)) {
                item = Json.obj("type", question.type, "value", "multi".equals(question.type) ? new JSONArray() : "",
                    "other", "", "skipped", true, "skipped_by", "optional");
            } else {
                continue;
            }
            try { out.put(key, item); } catch (JSONException ignored) { /* keys are plain ASCII */ }
        }
        return out;
    }

    /** Numbers (1-based) of visible questions that still block the gate; empty = clear. */
    static List<Integer> missingQuestions(Survey survey) {
        List<Integer> missing = new ArrayList<>();
        for (int index : visiblePages(survey)) {
            if (survey.skipped.contains(index)) continue;
            if (meaningful(survey, index)) continue;
            if (optionalLike(survey.questions.get(index))) continue;
            missing.add(index + 1);
        }
        return missing;
    }

    // ────────────────────────────── authoritative state ──────────────────────────────

    /**
     * Merges the plugin's {@code SurveyState} snapshot (from {@code /survey-state} or an SSE change
     * event) into the form. Keys in {@code protectedKeys} are being edited locally and are left
     * alone, so an echo never overwrites text the user is still typing.
     */
    static void applyState(Survey survey, JSONObject state, Set<String> protectedKeys) {
        if (state == null) return;
        survey.toolCallId = Json.str(state, "tool_call_id", survey.toolCallId);
        survey.requestId = Json.str(state, "request_id", survey.requestId);
        survey.sessionId = Json.str(state, "session_id", survey.sessionId);
        survey.agentId = Json.str(state, "agent_id", survey.agentId);
        String title = Json.str(state, "title");
        if (!title.isEmpty()) survey.title = title;
        JSONArray questions = Json.array(state.opt("questions"));
        if (questions.length() > 0 && questions.length() != survey.questions.size()) readQuestions(survey, questions);
        survey.cursor = Math.max(0, state.optInt("cursor", survey.cursor));
        String mode = Json.str(state, "mode");
        if (!mode.isEmpty()) survey.mode = mode;
        survey.status = Json.str(state, "status", survey.status);
        survey.rev = Math.max(survey.rev, state.optInt("rev", survey.rev));
        survey.skipReason = Json.str(state, "skip_reason", survey.skipReason);
        survey.submittedBy = Json.str(state, "submitted_by", survey.submittedBy);
        survey.source = Json.str(state, "source", survey.source);
        survey.modelOverride = Json.str(state, "model_override", survey.modelOverride);
        survey.orphan = state.optBoolean("orphan", survey.orphan);
        survey.released = state.optBoolean("released", survey.released);
        JSONObject perQuestion = Json.object(state.opt("per_question"));
        if (perQuestion.length() > 0) survey.perQuestion = perQuestion;
        JSONObject prefs = Json.object(state.opt("prefs"));
        if (prefs.length() > 0) survey.prefs = prefs;
        JSONObject answers = Json.object(state.opt("answers"));
        for (int index = 0; index < survey.questions.size(); index++) {
            String key = "q" + index;
            if (protectedKeys != null && protectedKeys.contains(key)) continue;
            readAnswer(survey, index, answers.opt(key));
        }
        if ("submitted".equals(survey.status)) survey.answered = true;
    }

    private static void readAnswer(Survey survey, int index, Object raw) {
        Question question = survey.questions.get(index);
        Set<String> chosen = survey.selected.computeIfAbsent(index, k -> new LinkedHashSet<>());
        chosen.clear();
        survey.freeText.put(index, "");
        survey.skipped.remove(index);
        List<JSONObject> files = survey.attachments.computeIfAbsent(index, k -> new ArrayList<>());
        files.clear();
        if (raw == null || raw == JSONObject.NULL) return;
        if (raw instanceof JSONObject object) {
            String type = Json.str(object, "type", question.type);
            Object value = object.opt("value");
            String other = Json.str(object, "other");
            if (object.optBoolean("skipped", false)) survey.skipped.add(index);
            if ("multi".equalsIgnoreCase(type)) {
                JSONArray array = Json.array(value);
                for (int i = 0; i < array.length(); i++) {
                    String item = Json.text(array.opt(i));
                    if (!item.isEmpty()) chosen.add(item);
                }
                survey.freeText.put(index, other);
            } else if ("text".equalsIgnoreCase(type)) {
                survey.freeText.put(index, value == null || value == JSONObject.NULL ? "" : Json.text(value));
            } else {
                String single = value == null || value == JSONObject.NULL ? "" : Json.text(value);
                if (!single.isEmpty()) chosen.add(single);
                survey.freeText.put(index, other);
            }
            JSONArray attached = Json.array(object.opt("attachments"));
            for (int i = 0; i < attached.length(); i++) {
                JSONObject file = Json.object(attached.opt(i));
                if (file.length() > 0) files.add(file);
            }
        } else {
            String value = Json.text(raw);
            if ("multi".equals(question.type)) chosen.add(value);
            else if ("text".equals(question.type)) survey.freeText.put(index, value);
            else if (!value.isEmpty()) chosen.add(value);
        }
    }

    /** Seeds a read-only card from a survey that was already answered. */
    static void applyDecisions(Survey survey, JSONObject decisions) {
        if (decisions == null) return;
        String title = Json.str(decisions, "title");
        if (!title.isEmpty()) survey.title = title;
        JSONArray perQuestion = Json.array(decisions.opt("per_question"));
        for (int i = 0; i < perQuestion.length(); i++) {
            JSONObject item = Json.object(perQuestion.opt(i));
            int index = item.optInt("index", i);
            if (index < 0 || index >= survey.questions.size()) continue;
            String answer = Json.str(item, "answer");
            if (answer.isEmpty()) continue;
            Set<String> chosen = survey.selected.computeIfAbsent(index, k -> new LinkedHashSet<>());
            Question question = survey.questions.get(index);
            if ("multi".equals(question.type)) {
                for (String option : question.options) if (answer.contains(option)) chosen.add(option);
            } else {
                chosen.add(answer);
            }
        }
    }

    /** Summarises the answers for the collapsed state, e.g. "3 个问题 · 已作答". */
    static String summary(Survey survey) {
        int total = visiblePages(survey).size();
        if (survey.answered) return total + " 个问题 · 已作答";
        int done = answeredCount(survey);
        return total + " 个问题 · 已回答 " + done + "/" + total;
    }

    /**
     * Applies an analysis "choice" string to the form, mirroring the console: option text is
     * matched loosely (exact, then normalised, then containment); an unmatched single answer falls
     * back to the "其他" sentinel with the text filled in; multi answers split on 、 , ，.
     */
    static void applyChoice(Survey survey, int index, String choice) {
        Question question = survey.questions.get(index);
        String raw = choice == null ? "" : choice.trim();
        String cleaned = normalizeOption(raw);
        Set<String> chosen = survey.selected.computeIfAbsent(index, k -> new LinkedHashSet<>());
        if ("multi".equals(question.type)) {
            List<String> parts = new ArrayList<>();
            for (String part : raw.split("[、,，]")) {
                String text = part.trim();
                if (!text.isEmpty()) parts.add(text);
            }
            if (parts.isEmpty()) return;
            chosen.clear();
            for (String part : parts) {
                String match = matchOption(question.options, part);
                chosen.add(match != null ? match : normalizeOption(part));
            }
        } else if ("text".equals(question.type)) {
            survey.freeText.put(index, raw);
        } else {
            String match = matchOption(question.options, raw);
            chosen.clear();
            if (match != null) {
                chosen.add(match);
            } else if (!cleaned.isEmpty()) {
                chosen.add(OTHER);
                survey.freeText.put(index, cleaned);
            }
        }
        survey.skipped.remove(index);
    }

    private static String normalizeOption(String text) {
        return text == null ? "" : text.replaceFirst("^\\s*推荐\\s*[·:：\\-]\\s*", "")
            .replaceAll("[*_`\"'「」『』\\s]", "").trim();
    }

    private static String matchOption(List<String> options, String text) {
        if (text == null) return null;
        String normal = normalizeOption(text);
        for (String option : options) if (option.equals(text)) return option;
        for (String option : options) if (normalizeOption(option).equals(normal)) return option;
        if (normal.length() >= 4) {
            for (String option : options) {
                String candidate = normalizeOption(option);
                if (candidate.contains(normal) || normal.contains(candidate)) return option;
            }
        }
        return null;
    }

    /** Client-side optional flag from a raw question object (tri-state aware). */
    static boolean optionalFrom(JSONObject raw) {
        if (raw == null) return false;
        Question question = new Question();
        question.title = Json.str(raw, "title");
        question.optional = raw.has("optional") && !raw.isNull("optional") ? raw.optBoolean("optional") : null;
        return optionalLike(question);
    }
}
