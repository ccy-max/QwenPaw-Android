package cn.qwenpaw.android;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import io.noties.markwon.Markwon;

/**
 * Full-screen reader for a text/markdown attachment, replacing the old paging dialog.
 *
 * <p>Conversations can contain long design docs and reports. A small dialog with 12k-character
 * pages made those unreadable: you lost your place, could not select across pages, and the 400dp
 * viewport wasted most of the screen. This page renders the whole document in one scrollable
 * canvas, keeps the plain-text mode for code/log files, and adds a table of contents for markdown
 * headings so a long document can be navigated.
 *
 * <p>The file is a decoded cache file handed over by {@link MainActivity#previewFile}; this
 * activity owns and deletes it when it closes.
 */
public final class DocumentViewerActivity extends AppCompatActivity {
    public static final String EXTRA_PATH = "doc_path";
    public static final String EXTRA_NAME = "doc_name";

    private Ui ui;
    private File file;
    private String name = "";
    private boolean isMarkdown;

    private ScrollView scroll;
    private LinearLayout content;
    private TextView contentView;
    private Markwon markdown;
    /** Heading text → character offset in the source, used by the outline jump list. */
    private final java.util.List<String> outlineLabels = new java.util.ArrayList<>();
    private final java.util.List<Integer> outlineOffsets = new java.util.ArrayList<>();
    private final java.util.List<Integer> outlineLevels = new java.util.ArrayList<>();
    private String fullText = "";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new Ui(this);
        String path = getIntent().getStringExtra(EXTRA_PATH);
        name = getIntent().getStringExtra(EXTRA_NAME);
        if (name == null || name.isBlank()) name = "文档";
        if (path == null || path.isBlank()) { finish(); return; }
        file = new File(path);
        if (!file.exists()) { Toast.makeText(this, "文件已失效", Toast.LENGTH_SHORT).show(); finish(); return; }
        isMarkdown = AttachmentPreview.markdown(name);

        LinearLayout root = ui.column();
        root.setBackgroundColor(Ui.BG);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(ui.dp(16), insets.getSystemWindowInsetTop(), ui.dp(16),
                Math.max(ui.dp(8), insets.getSystemWindowInsetBottom()));
            return insets;
        });
        root.requestApplyInsets();

        LinearLayout head = ui.row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setMinimumHeight(ui.dp(56));
        head.addView(ui.backButton("返回会话", v -> finish()));
        LinearLayout words = ui.column();
        words.setPadding(ui.dp(12), 0, ui.dp(8), 0);
        words.addView(ui.heading(name, 17));
        TextView meta = ui.text(isMarkdown ? "Markdown 文档" : "文本文档", 11, Ui.MUTED);
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(meta);
        head.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(ui.topCircleButton("复制全部内容", "copy", v -> copyAll()));
        head.addView(spacer(ui.dp(6)));
        head.addView(ui.topCircleButton("分享文件", "share", v -> shareFile()));
        root.addView(head, new LinearLayout.LayoutParams(-1, ui.dp(58)));

        // Outline strip for markdown: horizontally scrollable heading chips. Stays hidden when a
        // document has no headings, so short notes are not cluttered.
        HorizontalScrollView outlineBar = new HorizontalScrollView(this);
        outlineBar.setHorizontalScrollBarEnabled(false);
        final LinearLayout outlineRow = ui.row();
        outlineBar.addView(outlineRow);
        outlineBar.setVisibility(View.GONE);
        root.addView(outlineBar, new LinearLayout.LayoutParams(-1, -2));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setPadding(0, 0, 0, ui.dp(24));
        content = ui.column();
        content.setBackground(ui.shape(Ui.SURFACE, 18, Ui.LINE));
        ui.padding(content, 16, 16);
        contentView = ui.text("", isMarkdown ? 15 : 13, Ui.INK);
        contentView.setTextIsSelectable(true);
        contentView.setLinkTextColor(Ui.ACCENT);
        contentView.setLineSpacing(ui.dp(4), 1);
        if (!isMarkdown) contentView.setTypeface(android.graphics.Typeface.MONOSPACE);
        content.addView(contentView);
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        setContentView(root);
        load(outlineBar, outlineRow);
    }

    private View spacer(int width) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(width, 1));
        return v;
    }

    /** Decode and render off the main thread; a multi-megabyte document must not stall the page. */
    private void load(HorizontalScrollView outlineBar, LinearLayout outlineRow) {
        new Thread(() -> {
            String body;
            try {
                int size = (int) file.length();
                byte[] bytes = new byte[size];
                try (InputStream in = new FileInputStream(file)) {
                    int off = 0, n;
                    while (off < bytes.length && (n = in.read(bytes, off, bytes.length - off)) != -1) off += n;
                    if (off != bytes.length) throw new java.io.IOException("文档读取不完整");
                }
                body = new String(bytes, StandardCharsets.UTF_8);
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(this, "读取失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
                });
                return;
            }
            final String text = body;
            fullText = text;
            if (isMarkdown) collectOutline(text);
            final CharSequence rendered = isMarkdown ? renderMarkdown(text) : text;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                contentView.setText(rendered);
                if (!outlineLabels.isEmpty()) {
                    for (int i = 0; i < outlineLabels.size(); i++) {
                        final int target = i;
                        MaterialButton chip = ui.chip(outlineLabels.get(i), null, v -> jumpTo(target));
                        if (outlineLevels.get(i) > 1) chip.setTextSize(11);
                        outlineRow.addView(chip);
                        ui.gapRow(outlineRow, 6);
                    }
                    outlineBar.setVisibility(View.VISIBLE);
                }
            });
        }, "document-viewer").start();
    }

    private CharSequence renderMarkdown(String text) {
        try {
            markdown = ChatMarkdown.createForPage(this, link -> {
                if (isFinishing() || isDestroyed()) return;
                if (link.startsWith("file://") || link.startsWith("/api/files/") || link.startsWith("/files/") || link.startsWith("/")) {
                    Toast.makeText(this, "文件链接：" + link, Toast.LENGTH_SHORT).show();
                    return;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link)));
                } catch (Exception e) {
                    Toast.makeText(this, "无法打开链接：" + link, Toast.LENGTH_SHORT).show();
                }
            });
            return markdown.toMarkdown(text);
        } catch (Exception e) {
            // A malformed document must still be readable as raw text.
            return text;
        }
    }

    /** Collect ATX headings (# …) into the outline; fenced code blocks are skipped. */
    private void collectOutline(String text) {
        String[] lines = text.split("\n", -1);
        int offset = 0;
        boolean fence = false;
        for (String line : lines) {
            int hashes = 0;
            while (hashes < line.length() && hashes < 7 && line.charAt(hashes) == '#') hashes++;
            boolean inFence = line.trim().startsWith("```") || line.trim().startsWith("~~~");
            if (inFence) fence = !fence;
            if (!fence && hashes > 0 && hashes <= 6 && hashes < line.length() && line.charAt(hashes) == ' ') {
                String label = line.substring(hashes + 1).replaceAll("[#*`_]", "").trim();
                if (!label.isEmpty()) {
                    outlineLabels.add(label.length() > 24 ? label.substring(0, 24) + "…" : label);
                    outlineOffsets.add(offset);
                    outlineLevels.add(hashes);
                }
            }
            offset += line.length() + 1;
        }
    }

    /** Outline offsets are source characters; markdown spans lengthen the rendered text, so find
     * the heading by its label in the rendered content instead of using the raw offset. */
    private void jumpTo(int index) {
        if (index < 0 || index >= outlineLabels.size()) return;
        String heading = outlineLabels.get(index);
        if (heading.endsWith("…")) heading = heading.substring(0, heading.length() - 1);
        CharSequence rendered = contentView.getText();
        String plain = rendered.toString();
        int pos = plain.indexOf(heading);
        if (pos < 0) {
            // Fallback: proportional position from the source offset.
            int sourceLen = Math.max(1, fullText.length());
            pos = (int) ((long) outlineOffsets.get(index) * plain.length() / sourceLen);
        }
        final int target = Math.max(0, Math.min(pos, plain.length() - 1));
        contentView.post(() -> {
            int lines = contentView.getLayout() == null ? 0 : contentView.getLayout().getLineForOffset(target);
            int y = lines > 0 ? contentView.getLayout().getLineTop(lines) : 0;
            scroll.smoothScrollTo(0, contentView.getTop() + y);
        });
    }

    private void copyAll() {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(name, fullText));
            Toast.makeText(this, "已复制全部内容", Toast.LENGTH_SHORT).show();
        }
    }

    private void shareFile() {
        try {
            Uri uri = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".updates", file);
            Intent intent = new Intent(Intent.ACTION_SEND).setType("*/*")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, "分享 " + name));
        } catch (Exception e) {
            Toast.makeText(this, "无法分享此文件", Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onDestroy() {
        // This activity owns the decoded cache file; clean it up when the reader closes.
        if (file != null && file.exists()) file.delete();
        super.onDestroy();
    }
}
