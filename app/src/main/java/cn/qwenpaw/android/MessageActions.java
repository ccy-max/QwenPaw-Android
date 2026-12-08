package cn.qwenpaw.android;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Native action slot mirroring the official chat.requestActions / chat.actions extension points.
 * Only copy is built in; retry/delete/other buttons must be contributed by a plugin provider.
 */
final class MessageActions {
    interface Handler { void run(MainActivity activity, Transcript.Row row); }
    interface Provider { List<Action> actions(Transcript.Row row, boolean user); }

    static final class Action {
        final String id, label, icon, pluginId;
        final Handler handler;
        Action(String id, String label, String icon, String pluginId, Handler handler) {
            this.id = id; this.label = label; this.icon = icon; this.pluginId = pluginId; this.handler = handler;
        }
    }

    static final class Registry {
        private final List<Provider> providers = new ArrayList<>();

        void addProvider(Provider provider) {
            if (provider != null && !providers.contains(provider)) providers.add(provider);
        }

        void removeProvider(Provider provider) { providers.remove(provider); }

        List<Action> actions(Transcript.Row row, boolean user) {
            Map<String, Action> merged = new LinkedHashMap<>();
            if (!row.text.isBlank()) {
                merged.put("builtin.copy", new Action("builtin.copy", "复制", "copy", null,
                    (activity, source) -> activity.copy(source.text)));
            }
            for (Provider provider : providers) {
                List<Action> contributed = provider.actions(row, user);
                if (contributed == null) continue;
                for (Action action : contributed) {
                    if (action != null && action.id != null && !action.id.isBlank()) merged.put(action.id, action);
                }
            }
            return new ArrayList<>(merged.values());
        }
    }
}
