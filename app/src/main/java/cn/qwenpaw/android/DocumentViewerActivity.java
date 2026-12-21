package cn.qwenpaw.android;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Layout;
import android.text.Spanned;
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
import androidx.core.widget.NestedScrollView;

import com.google.android.material.button.MaterialButton;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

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
 * <p>Markdown is rendered per block rather than as one giant TextView: Markwon's TableSpan packs
 * every row against the same baseline, which turns multi-line cells into overlapping text. Tables
 * therefore use the same real grid (padded cells, tinted header, hairlines, horizontal scroll)
 * that chat messages use.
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

    private NestedScrollView scroll;
    private LinearLayout content;
    private Markwon markdown;

    /** Heading entries collected from the source, in document order. */
    private final List<String> outlineLabels = new ArrayList<>();
    private final List<Integer> outlineLevels = new ArrayList<>();
    /** Anchors captured while blocks are rendered: the view holding the heading + char offset. */
    private final List<View> outlineViews = new ArrayList<>();
    private final List<Integer> outlinePositions = new ArrayList<>();
    private int nextOutline;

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
        LinearLayout outlineRow = ui.row();
        outlineBar.addView(outlineRow);
        outlineBar.setVisibility(View.GONE);
        root.addView(outlineBar, new LinearLayout.LayoutParams(-1, -2));

        scroll = new NestedScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setPadding(0, 0, 0, ui.dp(24));
        content = ui.column();
        content.setBackground(ui.shape(Ui.SURFACE, 18, Ui.LINE));
        ui.padding(content, 16, 16);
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

            // Build any renderable pieces on this worker thread before touching views.
            List<MarkdownBlocks.Block> blocks = null;
            List<Spanned> renderedProse = null;
            if (isMarkdown) {
                collectOutline(text);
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
                    blocks = MarkdownBlocks.split(text);
                    renderedProse = new ArrayList<>(blocks.size());
                    for (MarkdownBlocks.Block block : blocks) {
                        if (block.kind() == MarkdownBlocks.Kind.PROSE) {
                            try {
                                renderedProse.add(markdown.toMarkdown(block.text()));
                            } catch (Exception e) {
                                renderedProse.add(null);
                            }
                        } else {
                            renderedProse.add(null);
                        }
                    }
                } catch (Exception e) {
                    blocks = null;
                    renderedProse = null;
                }
            }

            final List<MarkdownBlocks.Block> finalBlocks = blocks;
            final List<Spanned> finalProse = renderedProse;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (isMarkdown && finalBlocks != null) {
                    renderBlocks(finalBlocks, finalProse);
                } else {
                    TextView plain = ui.text(text, isMarkdown ? 15 : 13, Ui.INK);
                    plain.setTextIsSelectable(true);
                    plain.setLinkTextColor(Ui.ACCENT);
                    plain.setLineSpacing(ui.dp(4), 1);
                    if (!isMarkdown) plain.setTypeface(android.graphics.Typeface.MONOSPACE);
                    content.addView(plain);
                }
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

    private void renderBlocks(List<MarkdownBlocks.Block> blocks, List<Spanned> renderedProse) {
        boolean first = true;
        for (int i = 0; i < blocks.size(); i++) {
            MarkdownBlocks.Block block = blocks.get(i);
            if (!first) ui.gap(content, 10);
            first = false;
            if (block.kind() == MarkdownBlocks.Kind.TABLE) {
                tableBlock(block.text());
            } else if (block.kind() == MarkdownBlocks.Kind.CODE) {
                codeBlock(block.text(), block.info());
            } else {
                proseBlock(block.text(), renderedProse.get(i));
            }
        }
    }

    private void proseBlock(String source, Spanned parsed) {
        if (source.isBlank()) return;
        TextView text = ui.text("", 15, Ui.INK);
        text.setTextIsSelectable(true);
        text.setLinkTextColor(Ui.ACCENT);
        text.setLineSpacing(ui.dp(4), 1);
        if (parsed != null) markdown.setParsedMarkdown(text, parsed);
        else text.setText(source);
        text.setHorizontallyScrolling(false);
        text.setGravity(Gravity.START | Gravity.TOP);
        content.addView(text);
        anchorOutlineIfPresent(text);
    }

    /**
     * Records the first not-yet-anchored heading that appears in this prose block, so the outline
     * chip can scroll straight to it. Headings stay in source order across blocks.
     */
    private void anchorOutlineIfPresent(TextView view) {
        if (nextOutline >= outlineLabels.size()) return;
        CharSequence rendered = view.getText();
        if (rendered == null) return;
        String plain = rendered.toString();
        while (nextOutline < outlineLabels.size()) {
            String label = outlineLabels.get(nextOutline);
            String search = label.endsWith("…") ? label.substring(0, label.length() - 1) : label;
            int at = plain.indexOf(search);
            if (at < 0) break;
            outlineViews.add(view);
            outlinePositions.add(at);
            nextOutline++;
        }
    }

    /** Real grid for a markdown table, matching the chat renderer instead of TableSpan. */
    private void tableBlock(String table) {
        List<String[]> rows = new ArrayList<>();
        int columns = 0;
        boolean header = false;
        String[] lines = table.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String[] cells = MessageAdapter.tableCells(lines[i]);
            if (cells.length == 0) continue;
            if (i > 0 && rows.size() == 1 && MessageAdapter.isTableSeparator(cells)) { header = true; continue; }
            rows.add(cells);
            columns = Math.max(columns, cells.length);
        }
        if (rows.isEmpty()) return;
        int screen = getResources().getDisplayMetrics().widthPixels;
        int cellWidth = Math.max(ui.dp(104), (screen - ui.dp(64)) / Math.max(1, columns));
        LinearLayout card = ui.column();
        card.setBackground(ui.shape(Ui.SURFACE, 12, Ui.LINE));
        card.setClipToOutline(true);
        for (int r = 0; r < rows.size(); r++) {
            String[] cells = rows.get(r);
            LinearLayout row = ui.row();
            for (int c = 0; c < columns; c++) {
                String value = c < cells.length ? cells[c] : "";
                TextView cell = ui.text("", 13, Ui.INK);
                cell.setPadding(ui.dp(12), ui.dp(9), ui.dp(12), ui.dp(9));
                cell.setLineSpacing(ui.dp(2), 1);
                Spanned parsed = ChatMarkdown.fitCodeToWidth(markdown.toMarkdown(value), cell.getPaint(), cellWidth - ui.dp(24));
                markdown.setParsedMarkdown(cell, parsed);
                if (header && r == 0) {
                    cell.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
                    cell.setBackgroundColor(Ui.SOFT);
                }
                row.addView(cell, new LinearLayout.LayoutParams(cellWidth, -2));
                if (c < columns - 1) {
                    View divider = new View(this);
                    divider.setBackgroundColor(Ui.LINE);
                    row.addView(divider, new LinearLayout.LayoutParams(ui.dp(1), -1));
                }
            }
            card.addView(row, new LinearLayout.LayoutParams(-2, -2));
            if (r < rows.size() - 1) {
                View divider = new View(this);
                divider.setBackgroundColor(Ui.LINE);
                card.addView(divider, new LinearLayout.LayoutParams(-1, ui.dp(1)));
            }
        }
        HorizontalScrollView horizontal = new HorizontalScrollView(this);
        horizontal.setHorizontalScrollBarEnabled(false);
        horizontal.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        horizontal.setPadding(0, ui.dp(2), 0, ui.dp(2));
        horizontal.addView(card);
        content.addView(horizontal, new LinearLayout.LayoutParams(-1, -2));
    }

    /** Fenced block as a monospace card; no height cap here because this is a reader, not a chat. */
    private void codeBlock(String code, String language) {
        if (code.isBlank()) return;
        LinearLayout card = ui.column();
        card.setBackground(ui.shape(Ui.SOFT, 12, Ui.LINE));
        card.setClipToOutline(true);
        if (language != null && !language.isBlank()) {
            TextView label = ui.text(language, 11, Ui.MUTED);
            label.setTypeface(android.graphics.Typeface.MONOSPACE);
            label.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), 0);
            card.addView(label);
        }
        TextView body = ui.text("", 12, Ui.INK);
        body.setTypeface(android.graphics.Typeface.MONOSPACE);
        body.setText(code);
        body.setTextIsSelectable(true);
        body.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(10));
        body.setLineSpacing(ui.dp(3), 1);
        body.setHorizontallyScrolling(false);
        card.addView(body);
        content.addView(card, new LinearLayout.LayoutParams(-1, -2));
    }

    /** Collect ATX headings (# …) into the outline; fenced code blocks are skipped. */
    private void collectOutline(String text) {
        String[] lines = text.split("\n", -1);
        boolean fence = false;
        for (String line : lines) {
            int hashes = 0;
            while (hashes < line.length() && hashes < 7 && line.charAt(hashes) == '#') hashes++;
            boolean inFence = line.trim().startsWith("```") || line.trim().startsWith("~~~");
            if (inFence) fence = !fence;
            if (!fence && hashes > 0 && hashes <= 6 && hashes < line.length() && line.charAt(hashes) == ' ') {
                String label = line.substring(hashes + 1)
                    .replaceAll("\\[([^\\]]*)\\]\\([^)]*\\)", "$1")
                    .replaceAll("[#*`_]", "").trim();
                if (!label.isEmpty()) {
                    outlineLabels.add(label.length() > 24 ? label.substring(0, 24) + "…" : label);
                    outlineLevels.add(hashes);
                }
            }
        }
    }

    private void jumpTo(int index) {
        if (index < 0 || index >= outlineLabels.size()) return;
        if (index >= outlineViews.size() || index >= outlinePositions.size()) return;
        TextView view = (TextView) outlineViews.get(index);
        int position = Math.min(outlinePositions.get(index), Math.max(0, view.getText().length() - 1));
        view.post(() -> {
            Layout layout = view.getLayout();
            int y = layout == null ? 0 : layout.getLineTop(layout.getLineForOffset(position));
            scroll.smoothScrollTo(0, content.getTop() + content.getPaddingTop() + view.getTop() + y);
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
