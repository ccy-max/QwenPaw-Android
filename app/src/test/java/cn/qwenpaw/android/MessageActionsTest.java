package cn.qwenpaw.android;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class MessageActionsTest {
    private Transcript.Row row(String text) {
        Transcript.Row row = new Transcript.Row("id", "text", "assistant");
        row.text = text;
        return row;
    }

    @Test public void onlyCopyIsBuiltIn() {
        MessageActions.Registry registry = new MessageActions.Registry();
        List<MessageActions.Action> actions = registry.actions(row("hello"), false);
        assertEquals(1, actions.size());
        assertEquals("builtin.copy", actions.get(0).id);
        assertEquals("复制", actions.get(0).label);
        assertTrue(actions.stream().noneMatch(a -> a.label.contains("重试") || a.label.contains("删除")));
    }

    @Test public void emptyTextHasNoCopyButton() {
        MessageActions.Registry registry = new MessageActions.Registry();
        assertTrue(registry.actions(row(""), true).isEmpty());
    }

    @Test public void pluginProviderAddsActionsForRequestAndResponse() {
        MessageActions.Registry registry = new MessageActions.Registry();
        MessageActions.Provider provider = (source, user) -> List.of(new MessageActions.Action(
            user ? "plugin.retry" : "plugin.star", user ? "重试" : "收藏", "loop", "demo",
            (activity, row) -> {}));
        registry.addProvider(provider);
        List<MessageActions.Action> user = registry.actions(row("hi"), true);
        List<MessageActions.Action> assistant = registry.actions(row("hi"), false);
        assertEquals("plugin.retry", user.get(user.size() - 1).id);
        assertEquals("plugin.star", assistant.get(assistant.size() - 1).id);
    }

    @Test public void providerCanReplaceAnIdWithoutDuplicates() {
        MessageActions.Registry registry = new MessageActions.Registry();
        registry.addProvider((source, user) -> List.of(new MessageActions.Action(
            "builtin.copy", "复制为 Markdown", "copy", "demo", (activity, row) -> {})));
        List<MessageActions.Action> actions = registry.actions(row("hi"), false);
        assertEquals(1, actions.size());
        assertEquals("复制为 Markdown", actions.get(0).label);
    }
}
