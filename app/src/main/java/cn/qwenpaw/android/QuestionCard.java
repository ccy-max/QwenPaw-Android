package cn.qwenpaw.android;

import org.json.*;

import java.util.*;

/**
 * Reads and writes the question-modal plugin's survey payloads.
 *
 * <p>The plugin blocks the tool call until an answer arrives over HTTP, so the app has to talk to
 * {@code /api/question-modal/*} itself rather than only rendering the arguments. Layout is kept
 * separate from transport so the paging and showIf rules stay unit-testable.
 */
final class QuestionCard {
    private QuestionCard() {}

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
        boolean optional;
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
        String other = "";
        /** True once the server accepted the answers; the card then renders read-only. */
        boolean answered;
        String notice = "";
    }

    static Survey parse(JSONObject payload) {
        Survey survey = new Survey();
        survey.title = Json.str(payload, "title");
        JSONArray questions = Json.array(payload.opt("questions"));
        for (int i = 0; i < questions.length(); i++) {
            JSONObject raw = Json.object(questions.opt(i));
            Question question = new Question();
            question.title = Json.str(raw, "title");
            question.type = Json.str(raw, "type", "single");
            question.requiresHuman = raw.optBoolean("requires_human", false);
            question.optional = raw.optBoolean("optional", false);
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
        }
        return survey;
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
     * The wire payload. Multi-select becomes an array, single/text become strings, and unanswered
     * optional questions are omitted so the plugin's own "optional" handling stays authoritative.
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
}
